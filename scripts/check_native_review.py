#!/usr/bin/env python3
"""Check recorded native reviews against exact inventoried AARs; performs no advisory scan."""
import argparse
import hashlib
import json
from pathlib import Path
import re
from audit_dependencies import packages_from_bom

SHA256 = re.compile(r"[0-9a-f]{64}")


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def identity(record):
    coordinate, sha = record["coordinate"], record["aar_sha256"]
    if (not isinstance(coordinate, str) or len(coordinate.split(":")) != 3
            or not all(coordinate.split(":"))):
        raise ValueError("Invalid native coordinate")
    if not isinstance(sha, str) or not SHA256.fullmatch(sha):
        raise ValueError("Invalid AAR digest")
    return coordinate, sha


def evidence_valid(entries, root):
    if not isinstance(entries, list) or not entries:
        return False
    for entry in entries:
        relative = Path(entry["path"])
        path = (root / relative).resolve()
        if relative.is_absolute() or not path.is_relative_to(root.resolve()):
            return False
        if not path.is_file() or digest(path) != entry["sha256"]:
            return False
    return True


def review(inventory, ledger, root):
    if inventory.get("status") != "INVENTORIED" or inventory.get("unmatched") != []:
        raise ValueError("Native inventory is incomplete")
    if ledger["schema_version"] != 1:
        raise ValueError("Unsupported review schema")
    excluded = ledger.get("excluded_components", [])
    if not isinstance(excluded, list) or any(
        not isinstance(value, str) or len(value.split(":")) != 2 for value in excluded
    ):
        raise ValueError("Invalid excluded component policy")
    owners = set()
    libraries = inventory["libraries"]
    if not libraries:
        raise ValueError("Native inventory is empty")
    for library in libraries:
        if not library["matches"]:
            raise ValueError("Library has no recorded owner")
        owners.update(identity(owner) for owner in library["matches"])
    reviews = {}
    for component in ledger["components"]:
        key = identity(component)
        if key in reviews:
            raise ValueError("Duplicate native review identity")
        reviews[key] = component
    pending = []
    for key in sorted(owners):
        component = reviews.get(key)
        reasons = []
        if key[0].rsplit(":", 1)[0] in excluded:
            reasons.append("Component is excluded by the distribution policy")
        if component is None:
            reasons.append("Exact AAR has no recorded review")
        else:
            for area in ("security", "licenses"):
                decision = component[area]
                if decision["status"] not in ("REVIEW_REQUIRED", "REVIEWED"):
                    raise ValueError("Unknown review status")
                if decision["status"] != "REVIEWED":
                    reasons.append(f"{area}: review remains open")
                elif not evidence_valid(decision["evidence"], root):
                    reasons.append(f"{area}: reviewed evidence is missing or changed")
            for finding in component["findings"]:
                if finding["status"] not in ("REVIEW_REQUIRED", "FIXED", "NOT_APPLICABLE"):
                    raise ValueError("Unknown finding disposition")
                if finding["status"] == "REVIEW_REQUIRED":
                    reasons.append(f"{finding['id']}: review remains open")
                elif not evidence_valid(finding["evidence"], root):
                    reasons.append(f"{finding['id']}: resolution evidence is missing or changed")
        if reasons:
            pending.append({"coordinate": key[0], "aar_sha256": key[1], "reasons": reasons})
    return {"status": "REVIEW_REQUIRED" if pending else "RECORDED_REVIEWS_COMPLETE",
            "owner_count": len(owners), "pending": pending,
            "limitations": ["Checks recorded decisions and evidence hashes; does not audit their conclusions",
                            "Not a fresh advisory scan, license opinion or release authorization"]}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--inventory", required=True, type=Path)
    parser.add_argument("--aab", required=True, type=Path)
    parser.add_argument("--sbom", required=True, type=Path)
    parser.add_argument("--ledger", type=Path, default=Path("scripts/native_review.json"))
    parser.add_argument("--root", type=Path, default=Path.cwd())
    parser.add_argument("--out", required=True, type=Path)
    args = parser.parse_args(argv)
    report = {"status": "INCOMPLETE"}
    try:
        inventory = json.loads(args.inventory.read_text())
        report.update(aab_sha256=digest(args.aab), sbom_sha256=digest(args.sbom),
                      inventory_sha256=digest(args.inventory), ledger_sha256=digest(args.ledger),
                      script_sha256=digest(Path(__file__)))
        for key in ("aab_sha256", "sbom_sha256"):
            if inventory[key] != report[key]:
                raise ValueError("Inventory belongs to different artifact bytes")
        ledger = json.loads(args.ledger.read_text())
        report.update(review(inventory, ledger, args.root))
        # A dependency can remain in DEX even if packaging removes its native binaries.
        # Check the resolved graph as well as the native byte owners.
        report["excluded_packages"] = [
            f"{package['package']['name']}:{package['version']}"
            for package in packages_from_bom(json.loads(args.sbom.read_text()))
            if package["package"]["name"] in ledger.get("excluded_components", [])
        ]
        if report["excluded_packages"]:
            report["status"] = "REVIEW_REQUIRED"
    except (OSError, ValueError, KeyError, TypeError) as error:
        report["error"] = f"{type(error).__name__}: {error}"
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(report, indent=2) + "\n")
    print(f"{report['status']}: {args.out}")
    return 0 if report["status"] == "RECORDED_REVIEWS_COMPLETE" else 1


if __name__ == "__main__":
    raise SystemExit(main())
