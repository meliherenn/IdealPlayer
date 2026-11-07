#!/usr/bin/env python3
"""Classify Android event-log ANR/crash records without retaining event text."""
import argparse
import hashlib
import json
from pathlib import Path
import re


EVENT_RE = re.compile(r"\bam_(anr|crash)(?:\(\s*\d+\))?\s*:\s*(.*)$")
# Android event payloads begin with user ID, PID and process/package name. Error text
# later in the record may mention another app and must not determine ownership.
PROCESS_RE = re.compile(r"^\[\s*-?\d+\s*,\s*\d+\s*,\s*([^,\]\s]+)\s*,")


def analyze(path: Path, package: str) -> dict:
    raw = path.read_bytes()
    target_packages = {package, package + ".debug"}
    records = []
    for line in raw.decode("utf-8", errors="replace").splitlines():
        match = EVENT_RE.search(line)
        if match is None:
            continue
        payload = match.group(2).strip()
        process = PROCESS_RE.match(payload) if payload.endswith("]") else None
        target = (process.group(1).split(":", 1)[0] in target_packages) if process else None
        records.append(
            {
                "kind": match.group(1),
                "target": target,
                "line_sha256": hashlib.sha256(line.encode("utf-8")).hexdigest(),
            }
        )
    target = [record for record in records if record["target"]]
    external = [record for record in records if record["target"] is False]
    unclassified = [record for record in records if record["target"] is None]
    return {
        "schema_version": 1,
        "package": package,
        "input_sha256": hashlib.sha256(raw).hexdigest(),
        "event_count": len(records),
        "target_event_count": len(target),
        "external_event_count": len(external),
        "unclassified_event_count": len(unclassified),
        "target_anr_count": sum(record["kind"] == "anr" for record in target),
        "target_crash_count": sum(record["kind"] == "crash" for record in target),
        "external_anr_count": sum(record["kind"] == "anr" for record in external),
        "external_crash_count": sum(record["kind"] == "crash" for record in external),
        "records": records,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", required=True, type=Path)
    parser.add_argument("--package", required=True)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    result = analyze(args.input, args.package)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(result, indent=2) + "\n")
    print(
        f"Android events: target_anr={result['target_anr_count']} "
        f"target_crash={result['target_crash_count']} "
        f"external={result['external_event_count']} "
        f"unclassified={result['unclassified_event_count']}"
    )
    return 1 if result["target_event_count"] or result["unclassified_event_count"] else 0


if __name__ == "__main__":
    raise SystemExit(main())
