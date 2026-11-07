#!/usr/bin/env python3
"""Run a check with source, command, device, result and artifact evidence (stdlib only)."""
import argparse
import datetime
import glob
import hashlib
import json
import os
from pathlib import Path
import signal
import shutil
import subprocess
import struct
import sys
import time
import xml.etree.ElementTree as ET


def sha256(path):
    digest = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def capture(command, cwd=None):
    return subprocess.check_output(command, cwd=cwd, stderr=subprocess.STDOUT, timeout=30).decode().strip()


def source_snapshot(root):
    names = capture(["git", "ls-files", "--cached", "--others", "--exclude-standard", "-z"], root).split("\0")
    files = {name: sha256(root / name) if (root / name).is_file() else None for name in names if name}
    return {
        "head": capture(["git", "rev-parse", "HEAD"], root),
        "status": capture(["git", "status", "--short"], root),
        "files": files,
        "source_sha256": hashlib.sha256(json.dumps(files, sort_keys=True).encode()).hexdigest(),
        "tracked_diff_sha256": hashlib.sha256(subprocess.check_output(["git", "diff", "--binary"], cwd=root)).hexdigest(),
    }


def collect_files(patterns, root):
    paths = sorted({Path(p).resolve() for pattern in patterns for p in glob.glob(str(root / pattern), recursive=True) if Path(p).is_file()})
    return [{"path": str(p), "sha256": sha256(p), "bytes": p.stat().st_size, "mtime_ns": p.stat().st_mtime_ns} for p in paths]


def retain_evidence(patterns, root, output, started_ns):
    """Keep this stage's diagnostics before a later connected-test task replaces them."""
    retained, stale = [], []
    for record in collect_files(patterns, root):
        path = Path(record["path"])
        relative = path.relative_to(root.resolve())
        if record["mtime_ns"] < started_ns:
            stale.append(str(relative))
            continue
        destination = output / "retained" / relative
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(path, destination)
        if sha256(destination) != record["sha256"]:
            raise ValueError("Evidence changed while archiving")
        retained.append({**record, "archived_path": str(destination.resolve())})
    return {"files": retained, "stale_files_excluded": stale}


def junit_summary(patterns, root, started_ns):
    reports = collect_files(patterns, root)
    summary = {"tests": 0, "failures": [], "skipped": [], "reports": reports, "problems": []}
    for pattern in patterns:
        if not glob.glob(str(root / pattern), recursive=True):
            summary["problems"].append(f"Missing JUnit reports: {pattern}")
    for report in reports:
        if report["mtime_ns"] < started_ns:
            summary["problems"].append(f"Stale JUnit report: {report['path']}; rerun the test task")
            continue
        try:
            document = ET.parse(report["path"])
            cases = document.findall(".//testcase")
            if not cases:
                summary["problems"].append(f"No test cases: {report['path']}")
            for case in cases:
                summary["tests"] += 1
                name = f"{case.get('classname', '')}#{case.get('name', '')}"
                if case.find("failure") is not None or case.find("error") is not None:
                    summary["failures"].append(name)
                if case.find("skipped") is not None:
                    summary["skipped"].append(name)
        except (OSError, ET.ParseError) as error:
            summary["problems"].append(f"Unreadable JUnit report: {type(error).__name__}")
    if patterns and not summary["tests"]:
        summary["problems"].append("No fresh test cases recorded")
    return summary


def auxv_page_size(data):
    """Read AT_PAGESZ from a little-endian Android process, supporting 32/64-bit shells."""
    candidates = set()
    for encoding in ("<II", "<QQ"):
        width = struct.calcsize(encoding)
        if not data or len(data) % width:
            continue
        page_size = None
        for key, value in struct.iter_unpack(encoding, data):
            if key == 0:  # AT_NULL: a complete vector must have its terminator.
                if page_size in (4096, 16384, 65536):
                    candidates.add(page_size)
                break
            if key == 6:  # AT_PAGESZ
                page_size = value
    if len(candidates) != 1:
        raise ValueError("Missing or ambiguous kernel page size in device auxv")
    return str(candidates.pop())


def device_page_size(prefix):
    try:
        value = capture(prefix + ["shell", "getconf", "PAGE_SIZE"])
    except subprocess.CalledProcessError:
        # Android 8's toybox does not expose getconf. Read the actual cat process's auxv,
        # not a host value or a page-size assumption based on API level/ABI.
        raw = subprocess.check_output(prefix + ["exec-out", "cat", "/proc/self/auxv"], timeout=30)
        return auxv_page_size(raw), "/proc/self/auxv:AT_PAGESZ"
    if value not in ("4096", "16384", "65536"):
        raise ValueError("Invalid device getconf page size")
    return value, "getconf PAGE_SIZE"


def device_info(adb, serial):
    prefix = [adb, "-s", serial]
    if capture(prefix + ["get-state"]) != "device":
        raise ValueError("Selected emulator is not online")
    if capture(prefix + ["shell", "getprop", "ro.kernel.qemu"]) != "1":
        raise ValueError("This lab accepts emulators only")
    values = {"serial": serial}
    for key in ["ro.build.version.sdk", "ro.build.version.release", "ro.product.cpu.abilist", "ro.build.fingerprint", "ro.build.characteristics"]:
        values[key] = capture(prefix + ["shell", "getprop", key])
    for command in [["wm", "size"], ["wm", "density"]]:
        values[" ".join(command)] = capture(prefix + ["shell"] + command)
    values["getconf PAGE_SIZE"], values["page_size_source"] = device_page_size(prefix)
    values["pm list features"] = capture(prefix + ["shell", "pm", "list", "features"])
    return values


def skip_policy(path, profile, device):
    """Allow only named cases on the verified device family, never a broad class glob."""
    if path is None:
        return {}
    policy = json.loads(path.read_text())
    if policy.get("schema_version") != 1 or profile not in policy.get("profiles", {}):
        raise ValueError("Unknown skip policy version/profile")
    selected = policy["profiles"][profile]
    characteristics = (device or {}).get("ro.build.characteristics", "")
    features = set((device or {}).get("pm list features", "").splitlines())
    if not characteristics and not features:
        raise ValueError("Skip policy requires verified emulator device characteristics")
    television = set(characteristics.split(",")) & {"tv", "television"} or features & {
        "feature:android.hardware.type.television", "feature:android.software.leanback",
        "feature:android.software.leanback_only",
    }
    family = "tv" if television else "mobile"
    if selected.get("device_family") != family:
        raise ValueError("Skip policy does not match the selected emulator family")
    allowed = selected.get("allowed_skips")
    if not isinstance(allowed, dict) or any(
        not isinstance(case, str) or "#" not in case or "*" in case or "?" in case or
        not isinstance(reason, str) or not reason.strip() for case, reason in allowed.items()
    ):
        raise ValueError("Skip allowances require exact class#method names and reasons")
    return allowed


def evaluate_skips(summary, allowed):
    expected = {case: allowed[case] for case in summary["skipped"] if case in allowed}
    unexpected = [case for case in summary["skipped"] if case not in allowed]
    return {"expected": expected, "unexpected": unexpected,
            "executed_cases": summary["tests"] - len(summary["skipped"])}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", required=True, type=Path, help="New directory; previous results are never overwritten")
    parser.add_argument("--variant", required=True)
    parser.add_argument("--fixture", default="none")
    parser.add_argument("--serial")
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--junit", action="append", default=[])
    parser.add_argument("--artifact", action="append", default=[])
    parser.add_argument("--retain", action="append", default=[], help="Archive fresh diagnostic files; missing optional diagnostics do not pass or fail tests")
    parser.add_argument("--skip-policy", type=Path)
    parser.add_argument("--skip-profile")
    parser.add_argument("command", nargs=argparse.REMAINDER)
    args = parser.parse_args(argv)
    command = args.command[1:] if args.command[:1] == ["--"] else args.command
    if not command:
        parser.error("A command after -- is required")
    if bool(args.skip_policy) != bool(args.skip_profile):
        parser.error("--skip-policy and --skip-profile must be supplied together")
    args.out.mkdir(parents=True, exist_ok=False)
    root = Path.cwd()
    result = {
        "schema_version": 1, "status": "INCOMPLETE", "command": command, "cwd": str(root),
        "variant": args.variant, "fixture": args.fixture, "started_at": datetime.datetime.now(datetime.timezone.utc).isoformat(),
        "host": {"platform": sys.platform, "cpu_count": os.cpu_count(), "load_average": os.getloadavg() if hasattr(os, "getloadavg") else None},
    }
    child = None
    interrupted = None

    def interrupt(signum, _frame):
        nonlocal interrupted
        interrupted = signum
        raise KeyboardInterrupt

    previous = {sig: signal.signal(sig, interrupt) for sig in (signal.SIGTERM, signal.SIGINT)}
    started_ns = time.time_ns()
    try:
        result["source_before"] = source_snapshot(root)
        result["input_artifacts"] = collect_files(args.artifact, root)
        result["java"] = capture(["java", "-version"])
        if args.serial:
            result["device"] = device_info(args.adb, args.serial)
        allowed_skips = skip_policy(args.skip_policy, args.skip_profile, result.get("device"))
        result["skip_policy"] = {"profile": args.skip_profile, "allowed": allowed_skips}
        (args.out / "result.json").write_text(json.dumps(result, indent=2) + "\n")
        environment = os.environ.copy()
        if args.serial:
            environment["ANDROID_SERIAL"] = args.serial
        with (args.out / "command.log").open("wb") as log:
            child = subprocess.Popen(command, stdout=log, stderr=subprocess.STDOUT, env=environment, start_new_session=True)
            result["exit_code"] = child.wait()
        result["junit"] = junit_summary(args.junit, root, started_ns)
        result["skip_evaluation"] = evaluate_skips(result["junit"], allowed_skips)
        for report in result["junit"]["reports"]:
            archived = args.out / "junit" / Path(report["path"]).relative_to(root)
            archived.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(report["path"], archived)
            report["archived_path"] = str(archived.resolve())
        result["artifacts"] = collect_files(args.artifact, root)
        missing = [p for p in args.artifact if not glob.glob(str(root / p), recursive=True)]
        result["missing_artifacts"] = missing
        result["status"] = "PASS"
        if result["exit_code"] != 0 or result["junit"]["failures"] or result["junit"]["problems"] or missing:
            result["status"] = "FAIL"
        elif result["skip_evaluation"]["unexpected"] or (args.junit and result["skip_evaluation"]["executed_cases"] == 0):
            result["status"] = "FAIL"
        elif result["junit"]["skipped"]:
            result["status"] = "PASS_WITH_EXPECTED_SKIPS"
    except KeyboardInterrupt:
        result["interrupted_signal"] = interrupted or signal.SIGINT
        if child is not None and child.poll() is None:
            os.killpg(child.pid, signal.SIGTERM)
            try:
                child.wait(timeout=10)
            except subprocess.TimeoutExpired:
                os.killpg(child.pid, signal.SIGKILL)
                child.wait()
        result["status"] = "INCOMPLETE"
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        result["status"] = "FAIL"
        result["error"] = str(error)
    finally:
        for sig, handler in previous.items():
            signal.signal(sig, handler)
        try:
            result["retained_evidence"] = retain_evidence(args.retain, root, args.out, started_ns)
        except (OSError, ValueError) as error:
            result["evidence_error"] = str(error)
            if result["status"] in ("PASS", "PASS_WITH_EXPECTED_SKIPS"):
                result["status"] = "INCOMPLETE"
        result["finished_at"] = datetime.datetime.now(datetime.timezone.utc).isoformat()
        result["duration_seconds"] = round((time.time_ns() - started_ns) / 1e9, 3)
        try:
            result["source_after"] = source_snapshot(root)
            result["source_changed_during_run"] = result["source_before"]["source_sha256"] != result["source_after"]["source_sha256"]
            if result["source_changed_during_run"] and result["status"].startswith("PASS"):
                result["status"] = "FAIL"
        except (KeyError, OSError, subprocess.SubprocessError):
            result["source_snapshot_incomplete"] = True
            if result["status"].startswith("PASS"):
                result["status"] = "FAIL"
        (args.out / "result.json").write_text(json.dumps(result, indent=2) + "\n")
    print(f"{result['status']}: {args.out / 'result.json'}", flush=True)
    return 0 if result["status"].startswith("PASS") else (128 + result["interrupted_signal"] if "interrupted_signal" in result else 1)


if __name__ == "__main__":
    sys.exit(main())
