#!/usr/bin/env python3
"""Retain line/branch counts from a JaCoCo XML report; no invented percentage gate."""
import argparse
import json
from pathlib import Path
import xml.etree.ElementTree as ET

CORE_CLASSES = (
    "com/idealplayer/app/core/player/PlayerManager",
    "com/idealplayer/app/data/repository/PlaylistRepository",
    "com/idealplayer/app/core/security/ParentalControlManager",
    "com/idealplayer/app/ui/catalog/CatalogPager",
)


def missing_core_execution(report):
    return [name for name in CORE_CLASSES
            if not report["classes"].get(name, {}).get("line", {}).get("covered", 0)]


def counters(node):
    result = {}
    for counter in node.findall("counter"):
        if counter.get("type") not in ("LINE", "BRANCH"):
            continue
        missed, covered = int(counter.get("missed")), int(counter.get("covered"))
        total = missed + covered
        result[counter.get("type").lower()] = {
            "covered": covered, "missed": missed,
            "percent": round(100 * covered / total, 2) if total else None,
        }
    return result


def summarize(path):
    root = ET.parse(path).getroot()
    total = counters(root)
    if not total.get("line", {}).get("covered", 0):
        raise ValueError("Coverage report has no covered lines")
    return {
        "scope": "debug JVM tests; CatalogStressBenchmarkTest excluded because instrumentation changes timing",
        "status": "MEASURED_NOT_A_RELEASE_THRESHOLD",
        "total": total,
        "packages": {p.get("name"): counters(p) for p in root.findall("package")},
        "classes": {c.get("name"): counters(c) for c in root.findall(".//class")},
        "limitations": ["JVM coverage does not certify native engines or device behavior",
                       "Generated Compose, coroutine, Room and Hilt bytecode can affect totals"],
    }


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("report", type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    result = summarize(args.report)
    result["missing_core_execution"] = missing_core_execution(result)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(result, indent=2) + "\n")
    print(json.dumps(result["total"]))
    if result["missing_core_execution"]:
        raise SystemExit("Coverage measurement missed exercised core classes: " +
                         ", ".join(result["missing_core_execution"]))
