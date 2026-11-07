#!/usr/bin/env python3
"""Check release APK and exact AAB manifest contracts, without source-text inference."""
import argparse
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

ANDROID = "{http://schemas.android.com/apk/res/android}"
PACKAGE = "com.idealplayer.app"
FORBIDDEN_PERMISSIONS = {
    "android.permission.REQUEST_INSTALL_PACKAGES",
    "android.permission.READ_EXTERNAL_STORAGE",
    "android.permission.WRITE_EXTERNAL_STORAGE",
    "android.permission.READ_MEDIA_VIDEO",
    "android.permission.RECORD_AUDIO",
    "android.permission.MANAGE_EXTERNAL_STORAGE",
}


def attr(element, name, default=None):
    return element.get(ANDROID + name, default) if element is not None else default


def check_manifest(xml):
    root = ET.fromstring(xml)
    if root.get("package") != PACKAGE:
        raise ValueError("Unexpected release application ID")
    sdk = root.find("uses-sdk")
    if attr(sdk, "minSdkVersion") != "26" or attr(sdk, "targetSdkVersion") != "36":
        raise ValueError("Unexpected release SDK contract (expected min 26 / target 36)")
    permissions = sorted({attr(e, "name") for e in root if e.tag.startswith("uses-permission")})
    if FORBIDDEN_PERMISSIONS.intersection(permissions):
        raise ValueError("Forbidden release permission")
    features = {attr(e, "name"): attr(e, "required", "true") for e in root.findall("uses-feature")}
    for name in ("android.hardware.touchscreen", "android.software.leanback"):
        if features.get(name) != "false":
            raise ValueError(f"Feature must be declared optional: {name}")
    app = root.find("application")
    if app is None or attr(app, "debuggable", "false") != "false" or attr(app, "testOnly", "false") != "false":
        raise ValueError("Release application is missing, debuggable, or test-only")
    if attr(app, "allowBackup") != "false" or not attr(app, "banner"):
        raise ValueError("Release backup/banner contract is missing")
    if any("BenchmarkFixture" in attr(e, "name", "") for e in app.iter()):
        raise ValueError("Benchmark fixture component leaked into release")

    launchers = []
    for suffix, category in (("MainActivity", "LAUNCHER"), ("TvMainActivity", "LEANBACK_LAUNCHER")):
        activity = next((e for e in app.findall("activity") if attr(e, "name") in (f".{suffix}", f"{PACKAGE}.{suffix}")), None)
        if activity is None or attr(activity, "exported") != "true":
            raise ValueError(f"Missing exported launcher: {suffix}")
        if suffix == "TvMainActivity" and attr(activity, "screenOrientation") not in ("landscape", "0"):
            raise ValueError("TV launcher itself must be landscape")
        if suffix == "MainActivity" and attr(activity, "supportsPictureInPicture") != "true":
            raise ValueError("Mobile PiP contract is missing")
        if not any(
            any(attr(e, "name") == "android.intent.action.MAIN" for e in intent.findall("action")) and
            any(attr(e, "name") == f"android.intent.category.{category}" for e in intent.findall("category"))
            for intent in activity.findall("intent-filter")
        ):
            raise ValueError(f"Launcher action/category must belong to {suffix}")
        launchers.append(suffix)
    version_code, version_name = attr(root, "versionCode"), attr(root, "versionName")
    if not version_code or int(version_code) <= 0 or not version_name:
        raise ValueError("Missing release version")
    return {"package": root.get("package"), "version_code": version_code,
            "version_name": version_name, "permissions": permissions, "launchers": launchers}


def check_pair(apk_xml, bundle_xml):
    apk, bundle = check_manifest(apk_xml), check_manifest(bundle_xml)
    if apk != bundle:
        raise ValueError("APK/AAB package, version or permission mismatch")
    return bundle


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk_manifest", type=Path)
    parser.add_argument("bundle_manifest", type=Path)
    args = parser.parse_args()
    try:
        result = check_pair(args.apk_manifest.read_text(), args.bundle_manifest.read_text())
    except (ValueError, OSError, ET.ParseError) as error:
        print(f"Release manifest check failed: {error}", file=sys.stderr)
        return 1
    print(f"APK and exact AAB manifests passed: {result['package']} version {result['version_code']}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
