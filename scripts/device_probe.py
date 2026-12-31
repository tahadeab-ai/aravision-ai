"""Read-only telemetry for an already running ARM64 preview. Never touches production."""
import argparse
import json
import re
import subprocess
import time

APP = "ai.tahadeab.aravision.preview23"


def number(pattern, output):
    match = re.search(pattern, output, re.MULTILINE)
    return int(match[1]) if match else None


def sample(shell):
    pid = shell("pidof", APP).strip()
    if not pid.isdecimal():
        raise RuntimeError("A running isolated preview is required")
    memory = shell("dumpsys", "meminfo", APP)
    frames = shell("dumpsys", "gfxinfo", APP)
    battery = shell("dumpsys", "battery")
    if shell("pidof", APP).strip() != pid:
        raise RuntimeError("Preview restarted during sampling")
    return pid, {
        "pss_kib": number(r"TOTAL PSS:\s*(\d+)", memory),
        "native_heap_pss_kib": number(r"^\s*Native Heap\s+(\d+)", memory),
        "frames": number(r"Total frames rendered:\s*(\d+)", frames),
        "janky_frames": number(r"Janky frames:\s*(\d+)", frames),
        "battery_percent": number(r"^\s*level:\s*(\d+)", battery),
        "battery_temperature_tenths_c": number(r"^\s*temperature:\s*(-?\d+)", battery),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial")
    parser.add_argument("--samples", type=int, default=1, choices=range(1, 122), metavar="1..121")
    args = parser.parse_args()
    adb = ["adb"] + (["-s", args.serial] if args.serial else [])

    def shell(*cmd):
        return subprocess.check_output(adb + ["shell", *cmd], timeout=12, text=True,
                                       stderr=subprocess.DEVNULL).strip()

    if shell("getprop", "ro.kernel.qemu") == "1" or shell("getprop", "ro.boot.qemu") == "1":
        raise SystemExit("Emulator detected. Use the separate CI runtime suite.")
    sdk = int(shell("getprop", "ro.build.version.sdk"))
    if sdk < 26 or "arm64-v8a" not in shell("getprop", "ro.product.cpu.abilist").split(","):
        raise SystemExit("SDK 26+ and ARM64 required")
    start = time.monotonic()
    first = None
    for i in range(args.samples):
        time.sleep(max(0, start + 15 * i - time.monotonic()))
        pid, row = sample(shell)
        first = first or pid
        if pid != first:
            raise SystemExit("Process changed during observation")
        print(json.dumps(dict(row, sdk=sdk, elapsed_s=round(time.monotonic()-start, 2))), flush=True)


if __name__ == "__main__":
    main()
