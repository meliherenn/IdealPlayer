#!/usr/bin/env python3
"""Match packaged native bytes to resolved Maven AARs; this is not license/CVE clearance."""
import argparse
import datetime
import hashlib
import json
import os
from pathlib import Path
import sys
import zipfile

from audit_dependencies import packages_from_bom

MAX_LIBRARY_BYTES = 128 * 1024 * 1024


def digest_file(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def native_entries(archive, prefix):
    entries = {}
    for info in archive.infolist():
        if not info.filename.startswith(prefix) or not info.filename.endswith(".so"):
            continue
        relative = info.filename[len(prefix):]
        parts = relative.split("/")
        if len(parts) != 2 or any(part in ("", ".", "..") for part in parts):
            raise ValueError("Unexpected native archive path")
        if relative in entries or not 0 < info.file_size <= MAX_LIBRARY_BYTES:
            raise ValueError("Duplicate, empty or oversized native library")
        entries[relative] = info
    return entries


def digest_entry(archive, info):
    # Stream without extraction; bounded reads also verify ZIP CRC at EOF.
    digest = hashlib.sha256()
    total = 0
    with archive.open(info) as stream:
        while chunk := stream.read(1024 * 1024):
            total += len(chunk)
            if total > MAX_LIBRARY_BYTES:
                raise ValueError("Native library exceeded read limit")
            digest.update(chunk)
    if total != info.file_size:
        raise ValueError("Native library size mismatch")
    return digest.hexdigest()


def inventory(bundle, bom, cache, maven_repositories=()):
    packages_from_bom(bom)  # Reject malformed/unscanned coordinates before filesystem use.
    with zipfile.ZipFile(bundle) as archive:
        packaged = native_entries(archive, "base/lib/")
        if not packaged:
            raise ValueError("Bundle has no base native libraries")
        # Dynamic feature libraries must also be inventoried before claiming completeness.
        if any("/lib/" in i.filename and i.filename.endswith(".so") and
               not i.filename.startswith("base/lib/") for i in archive.infolist()):
            raise ValueError("Native libraries outside base are not supported")
        libraries = {name: {"path": "base/lib/" + name, "bytes": info.file_size,
                            "sha256": digest_entry(archive, info), "matches": []}
                     for name, info in sorted(packaged.items())}
    for component in bom["components"]:
        group, name, version = (component[key] for key in ("group", "name", "version"))
        if any(part in (".", "..") for part in (group, name, version)):
            raise ValueError("Unsafe coordinate path")
        coordinate = f"{group}:{name}:{version}"
        aars = set((cache / group / name / version).glob("*/*.aar"))
        for repository in maven_repositories:
            aars.update(repository.joinpath(*group.split("."), name, version).glob("*.aar"))
        for aar in sorted(aars):
            with zipfile.ZipFile(aar) as archive:
                candidates = native_entries(archive, "jni/")
                matched = []
                for path in candidates.keys() & libraries.keys():
                    info, packaged_info = candidates[path], libraries[path]
                    if info.file_size == packaged_info["bytes"] and digest_entry(archive, info) == packaged_info["sha256"]:
                        matched.append(path)
                if matched:
                    record = {"coordinate": coordinate, "aar_sha256": digest_file(aar),
                              "declared_licenses": component.get("licenses", [])}
                    for path in matched:
                        if record not in libraries[path]["matches"]:
                            libraries[path]["matches"].append(record)
    unmatched = [value["path"] for value in libraries.values() if not value["matches"]]
    return {"status": "INCOMPLETE" if unmatched else "INVENTORIED",
            "libraries": list(libraries.values()), "unmatched": unmatched,
            "limitations": ["Exact byte provenance only; not security or license clearance",
                            "Package license declarations do not inventory statically linked components",
                            "Stripped or otherwise transformed libraries require separate provenance review",
                            "Multiple identical AAR matches are retained; no unique owner is inferred"]}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--aab", required=True, type=Path)
    parser.add_argument("--sbom", required=True, type=Path)
    parser.add_argument("--gradle-cache", type=Path,
                        default=Path(os.environ.get("GRADLE_USER_HOME", str(Path.home() / ".gradle"))) /
                        "caches/modules-2/files-2.1")
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--maven-repo", action="append", type=Path, default=[],
                        help="Additional resolved-artifact source using Maven repository layout")
    args = parser.parse_args(argv)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    report = {"status": "INCOMPLETE", "checked_at": datetime.datetime.now(datetime.timezone.utc).isoformat()}
    try:
        report.update(aab_sha256=digest_file(args.aab), sbom_sha256=digest_file(args.sbom),
                      script_sha256=digest_file(Path(__file__)))
        report.update(inventory(args.aab, json.loads(args.sbom.read_text()), args.gradle_cache,
                                args.maven_repo))
    except (OSError, ValueError, KeyError, TypeError, zipfile.BadZipFile) as error:
        report["error"] = f"{type(error).__name__}: {error}"
    args.out.write_text(json.dumps(report, indent=2) + "\n")
    print(f"{report['status']}: {args.out}")
    return 0 if report["status"] == "INVENTORIED" else 1


if __name__ == "__main__":
    sys.exit(main())
