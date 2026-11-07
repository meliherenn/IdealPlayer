#!/usr/bin/env python3
"""Resolve a single APK from AGP output metadata, never from a filename/glob guess."""
import argparse
import json
from pathlib import Path


def resolve_apk(metadata: Path, variant: str = "release") -> Path:
    data = json.loads(metadata.read_text())
    if data.get("artifactType", {}).get("type") != "APK" or data.get("variantName") != variant:
        raise ValueError(f"Expected APK metadata for variant {variant}")
    elements = data.get("elements", [])
    if len(elements) != 1 or elements[0].get("filters"):
        raise ValueError("Expected one unfiltered APK; split APKs need explicit device selection")
    directory = metadata.resolve().parent
    output = (directory / elements[0]["outputFile"]).resolve()
    if output.parent != directory or output.suffix != ".apk" or not output.is_file():
        raise ValueError("Metadata must reference an existing APK in its output directory")
    return output


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("metadata", type=Path)
    parser.add_argument("--variant", default="release")
    args = parser.parse_args()
    try:
        print(resolve_apk(args.metadata, args.variant))
    except (OSError, ValueError, KeyError) as error:
        parser.exit(1, f"APK selection failed: {error}\n")
