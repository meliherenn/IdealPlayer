#!/usr/bin/env python3
"""Run a command in a fresh emulator cloned from a local AVD's hardware config only."""
import argparse
import datetime
import json
import os
from pathlib import Path
import signal
import subprocess
import sys
import time


def properties(path):
    return dict(line.split("=", 1) for line in path.read_text().splitlines() if "=" in line and not line.startswith("#"))


def discard_generated_disks(lab_data):
    """Retire this stopped lab's mutable disks, retaining config and diagnostics."""
    if lab_data.is_symlink():
        raise ValueError("Refusing cleanup through a symlink")
    root = lab_data.resolve()
    removed = []
    for directory, folders, files in os.walk(root, followlinks=False):
        folders[:] = [name for name in folders if not (Path(directory) / name).is_symlink()]
        for name in files:
            path = Path(directory) / name
            relative = path.relative_to(root)
            if path.is_symlink() or not path.is_file():
                continue
            if path.suffix not in (".img", ".qcow2") and "snapshots" not in relative.parts[:-1]:
                continue
            stat = path.stat()
            record = {"path": str(relative), "bytes": stat.st_size, "disk_bytes": stat.st_blocks * 512}
            path.unlink()
            removed.append(record)
    return {"files": removed, "disk_bytes_reclaimed": sum(item["disk_bytes"] for item in removed)}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--avd", required=True)
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--sdk", type=Path)
    parser.add_argument("--port", type=int, default=5556)
    parser.add_argument("--memory", type=int, default=1536)
    parser.add_argument("--keep-disks", action="store_true",
                        help="Keep a successful lab's mutable disks for follow-up diagnostics (failed labs are always kept)")
    parser.add_argument("command", nargs=argparse.REMAINDER)
    args = parser.parse_args()
    command = args.command[1:] if args.command[:1] == ["--"] else args.command
    if not command or args.port % 2 or not 5554 <= args.port <= 5682:
        parser.error("A command and an even emulator port (5554–5682) are required")
    sdk = args.sdk or Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or properties(Path("local.properties"))["sdk.dir"])
    avd_home = Path(os.environ.get("ANDROID_AVD_HOME", str(Path.home() / ".android/avd")))
    original = properties(avd_home / f"{args.avd}.ini")
    config_path = Path(original["path"]) / "config.ini"
    config = properties(config_path)
    args.out = args.out.resolve()
    args.out.mkdir(parents=True, exist_ok=False)
    lab_home = args.out / "avd"
    lab_data = lab_home / "IdealPlayerLab.avd"
    lab_data.mkdir(parents=True)
    config.update({
        "AvdId": "IdealPlayerLab", "avd.ini.displayname": "IdealPlayer isolated lab",
        "disk.dataPartition.path": str(lab_data / "userdata-qemu.img"),
        "hw.sdCard": "no", "hw.ramSize": str(args.memory),
    })
    # Never share a mutable disk/snapshot/sdcard from the source AVD.
    for key in list(config):
        if key.startswith(
            (
                "sdcard.",
                "snapshot.",
                "disk.cachePartition.path",
                "disk.cachePartition.initPath",
                "disk.encryptionKeyPartition.path",
                "disk.encryptionKeyPartition.initPath",
                "disk.dataPartition.initPath",
            )
        ):
            del config[key]
    (lab_data / "config.ini").write_text("\n".join(f"{k}={v}" for k, v in config.items()) + "\n")
    (lab_home / "IdealPlayerLab.ini").write_text(f"avd.ini.encoding=UTF-8\npath={lab_data}\ntarget={original['target']}\n")
    environment = os.environ.copy()
    environment.update({"ANDROID_AVD_HOME": str(lab_home), "ANDROID_SERIAL": f"emulator-{args.port}", "ANDROID_HOME": str(sdk), "PATH": f"{sdk / 'platform-tools'}:{environment.get('PATH', '')}"})
    adb = [str(sdk / "platform-tools/adb"), "-s", environment["ANDROID_SERIAL"]]
    launch = [str(sdk / "emulator/emulator"), "-avd", "IdealPlayerLab", "-port", str(args.port), "-no-snapshot", "-no-window", "-noaudio", "-no-boot-anim", "-gpu", "swiftshader", "-cores", "2", "-memory", str(args.memory)]
    record = {"status": "INCOMPLETE", "started_at": datetime.datetime.now(datetime.timezone.utc).isoformat(), "template_config": str(config_path), "system_image": config.get("image.sysdir.1"), "fresh_userdata": True, "launch_command": launch, "test_command": command, "serial": environment["ANDROID_SERIAL"], "memory_mb": args.memory, "setup": []}
    emulator = None
    child = None
    exit_code = 1

    def stop(_signal, _frame):
        raise KeyboardInterrupt

    signal.signal(signal.SIGTERM, stop)
    try:
        # Refuse a port already in use; never send stop/clear commands to another emulator.
        devices = subprocess.check_output([adb[0], "devices"], text=True)
        if environment["ANDROID_SERIAL"] in devices:
            raise RuntimeError("Requested emulator serial is already in use")
        with (args.out / "emulator.log").open("wb") as log:
            emulator = subprocess.Popen(launch, env=environment, stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
        deadline = time.monotonic() + 240
        while True:
            if emulator.poll() is not None:
                raise RuntimeError("Emulator exited before boot; see emulator.log")
            boot = subprocess.run(adb + ["shell", "getprop", "sys.boot_completed"], capture_output=True, text=True, timeout=10)
            if boot.stdout.strip() == "1":
                packages = subprocess.run(adb + ["shell", "pm", "path", "android"], capture_output=True, text=True, timeout=10)
                if "package:" in packages.stdout:
                    break
            if time.monotonic() > deadline:
                raise RuntimeError("Fresh emulator boot timed out")
            time.sleep(2)
        setup = [
            ["settings", "put", "global", "device_provisioned", "1"],
            ["settings", "put", "secure", "user_setup_complete", "1"],
            ["settings", "put", "global", "window_animation_scale", "0"],
            ["settings", "put", "global", "transition_animation_scale", "0"],
            ["settings", "put", "global", "animator_duration_scale", "0"],
            ["input", "keyevent", "82"], ["wm", "dismiss-keyguard"],
        ]
        installed = subprocess.check_output(adb + ["shell", "pm", "list", "packages"], text=True)
        features = subprocess.check_output(adb + ["shell", "pm", "list", "features"], text=True)
        if "android.software.leanback" in features:
            # TV's window policy also checks this separate flag before handling Home.
            setup.append(["settings", "put", "secure", "tv_user_setup_complete", "1"])
        if "package:com.google.android.setupwizard\n" in installed:
            setup.append(["pm", "disable-user", "--user", "0", "com.google.android.setupwizard"])
        for operation in setup:
            # The first boot may briefly restart adbd after sys.boot_completed becomes 1.
            # These settings/key operations are idempotent; retain every attempt as evidence.
            for attempt in range(1, 4):
                response = subprocess.run(adb + ["shell"] + operation, capture_output=True, text=True, timeout=20)
                record["setup"].append({"command": operation, "attempt": attempt,
                    "exit_code": response.returncode, "stdout": response.stdout, "stderr": response.stderr})
                if response.returncode == 0:
                    break
                time.sleep(3)
            if response.returncode:
                raise RuntimeError("Emulator provisioning failed")
        subprocess.run(adb + ["shell", "input", "keyevent", "3"], check=True, timeout=10)
        # Boot-time dexopt/setup must settle before the measured/reproduction command.
        time.sleep(20)
        record["host_load_before_test"] = os.getloadavg()
        (args.out / "lab.json").write_text(json.dumps(record, indent=2) + "\n")
        child = subprocess.Popen(command, env=environment, start_new_session=True)
        exit_code = child.wait()
        record["exit_code"] = exit_code
        record["status"] = "PASS" if exit_code == 0 else "FAIL"
    except KeyboardInterrupt:
        record["status"] = "INCOMPLETE"
        exit_code = 130
    except (OSError, KeyError, RuntimeError, subprocess.SubprocessError) as error:
        record["status"] = "FAIL"
        record["error"] = str(error)
    finally:
        if child is not None and child.poll() is None:
            os.killpg(child.pid, signal.SIGTERM)
            try:
                child.wait(timeout=10)
            except subprocess.TimeoutExpired:
                os.killpg(child.pid, signal.SIGKILL)
                child.wait()
        if emulator is not None and emulator.poll() is None:
            subprocess.run(adb + ["emu", "kill"], capture_output=True, timeout=10)
            try:
                emulator.wait(timeout=20)
            except subprocess.TimeoutExpired:
                emulator.kill()
                emulator.wait()
        if record["status"] == "PASS" and not args.keep_disks:
            record["disk_cleanup"] = discard_generated_disks(lab_data)
        record["finished_at"] = datetime.datetime.now(datetime.timezone.utc).isoformat()
        (args.out / "lab.json").write_text(json.dumps(record, indent=2) + "\n")
    return exit_code


if __name__ == "__main__":
    sys.exit(main())
