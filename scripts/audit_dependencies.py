#!/usr/bin/env python3
"""Query OSV for the exact public Maven versions in a release CycloneDX SBOM.

Only package coordinates/version are sent. App code, repository metadata and SBOM metadata
never leave the machine. No-match means no known OSV match, not absence of vulnerabilities.
"""
import argparse
import datetime
import hashlib
import json
from pathlib import Path
import re
import sys
import time
from urllib.error import URLError
from urllib.parse import unquote, quote
from urllib.request import Request, urlopen

API = "https://api.osv.dev/v1/"


def packages_from_bom(bom):
    if not isinstance(bom, dict) or bom.get("bomFormat") != "CycloneDX" or not isinstance(bom.get("components"), list) or not bom["components"]:
        raise ValueError("Expected a nonempty CycloneDX inventory")
    packages = {}
    for component in bom["components"]:
        if not isinstance(component, dict):
            raise ValueError("Invalid inventory component")
        group, name, version = (component.get(key) for key in ("group", "name", "version"))
        if not all(isinstance(value, str) and re.fullmatch(r"[A-Za-z0-9_.+\-]+", value)
                   for value in (group, name, version)):
            raise ValueError("Unsupported or incomplete dependency coordinates; inventory was not fully scanned")
        purl = component.get("purl", "").split("?", 1)[0]
        if unquote(purl) != f"pkg:maven/{group}/{name}@{version}":
            raise ValueError("Non-Maven or inconsistent purl; inventory was not fully scanned")
        packages[(group, name, version)] = {"package": {"ecosystem": "Maven", "name": f"{group}:{name}"}, "version": version}
    return [packages[key] for key in sorted(packages)]


def query_packages(packages, request):
    """Follow per-query pagination without losing the original package association."""
    findings = [set() for _ in packages]
    for offset in range(0, len(packages), 100):
        pending = [(i, dict(packages[i])) for i in range(offset, min(offset + 100, len(packages)))]
        seen_tokens = set()
        for _ in range(20):
            response = request("querybatch", {"queries": [query for _, query in pending]})
            results = response.get("results") if isinstance(response, dict) else None
            if not isinstance(results, list) or len(results) != len(pending):
                raise ValueError("OSV batch is missing results; cannot certify a partial scan")
            next_pending = []
            for (index, query), result in zip(pending, results):
                if not isinstance(result, dict) or "error" in result:
                    raise ValueError("OSV returned an invalid package result")
                vulnerabilities = result.get("vulns", [])
                if not isinstance(vulnerabilities, list):
                    raise ValueError("Invalid OSV vulnerability list")
                for vulnerability in vulnerabilities:
                    identifier = vulnerability.get("id") if isinstance(vulnerability, dict) else None
                    if not isinstance(identifier, str) or not re.fullmatch(r"[A-Za-z0-9_.\-]+", identifier):
                        raise ValueError("OSV returned an invalid advisory ID")
                    findings[index].add(identifier)
                token = result.get("next_page_token")
                if token:
                    if not isinstance(token, str) or (index, token) in seen_tokens:
                        raise ValueError("OSV pagination did not advance")
                    seen_tokens.add((index, token))
                    next_pending.append((index, {**query, "page_token": token}))
            pending = next_pending
            if not pending:
                break
        if pending:
            raise ValueError("OSV pagination limit reached; scan incomplete")
    return [{**package, "advisory_ids": sorted(ids)} for package, ids in zip(packages, findings)]


class OsvClient:
    def __init__(self, directory):
        self.directory = directory
        self.count = 0

    def __call__(self, path, payload=None):
        self.count += 1
        prefix = self.directory / f"request-{self.count:03d}"
        prefix.with_suffix(".json").write_text(json.dumps({"path": path, "payload": payload}, indent=2) + "\n")
        request = Request(API + path, data=json.dumps(payload).encode() if payload is not None else None,
                          headers={"Content-Type": "application/json", "User-Agent": "IdealPlayer-release-audit/1"})
        for attempt in range(3):
            try:
                with urlopen(request, timeout=20) as response:
                    data = response.read(16 * 1024 * 1024 + 1)
                if len(data) > 16 * 1024 * 1024:
                    raise ValueError("OSV response exceeded limit")
                prefix.with_suffix(".response.json").write_bytes(data)
                return json.loads(data)
            except (URLError, TimeoutError):
                if attempt == 2:
                    raise
                time.sleep(attempt + 1)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sbom", required=True, type=Path)
    parser.add_argument("--out", required=True, type=Path)
    args = parser.parse_args(argv)
    args.out.mkdir(parents=True, exist_ok=False)
    report = {"status": "INCOMPLETE", "checked_at": datetime.datetime.now(datetime.timezone.utc).isoformat(),
              "script_sha256": hashlib.sha256(Path(__file__).read_bytes()).hexdigest(),
              "source": API, "scope": "public Maven coordinates from the release runtime SBOM",
              "limitations": ["No-match does not prove vulnerability absence",
                              "Embedded native libraries/backports require separate upstream review",
                              "Does not audit build tools, web/edge runtimes or secrets"]}
    exit_code = 2
    try:
        raw = args.sbom.read_bytes()
        report["sbom_sha256"] = hashlib.sha256(raw).hexdigest()
        packages = packages_from_bom(json.loads(raw))
        client = OsvClient(args.out)
        report["packages"] = query_packages(packages, client)
        identifiers = sorted({identifier for p in report["packages"] for identifier in p["advisory_ids"]})
        report["advisories"] = {}
        for identifier in identifiers:
            advisory = client("vulns/" + quote(identifier, safe=""))
            if not isinstance(advisory, dict) or advisory.get("id") != identifier:
                raise ValueError("OSV advisory detail is missing or mismatched")
            datetime.datetime.fromisoformat(advisory["modified"].replace("Z", "+00:00"))
            if not isinstance(advisory.get("affected"), list):
                raise ValueError("OSV advisory detail lacks affected-package data")
            if advisory.get("withdrawn"):
                datetime.datetime.fromisoformat(advisory["withdrawn"].replace("Z", "+00:00"))
            report["advisories"][identifier] = advisory
        report["active_advisory_ids"] = [key for key, value in report["advisories"].items() if not value.get("withdrawn")]
        report["package_count"] = len(packages)
        report["status"] = "REVIEW_REQUIRED" if report["active_advisory_ids"] else "NO_KNOWN_OSV_MATCHES"
        exit_code = 1 if report["active_advisory_ids"] else 0
    except (OSError, ValueError, TypeError, KeyError, AttributeError) as error:
        report["error"] = f"{type(error).__name__}: {error}"
    finally:
        (args.out / "result.json").write_text(json.dumps(report, indent=2) + "\n")
    print(f"{report['status']}: {args.out / 'result.json'}")
    return exit_code


if __name__ == "__main__":
    sys.exit(main())
