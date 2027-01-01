#!/usr/bin/env python3
"""Benchmark runner. Reports only measurements that actually ran."""

from __future__ import annotations

import json
import statistics
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CLI = ROOT / "cli" / "va_cli.py"


def run(args):
    started = time.perf_counter()
    completed = subprocess.run([sys.executable, str(CLI), *args], capture_output=True, text=True)
    elapsed = (time.perf_counter() - started) * 1000
    ok = completed.returncode == 0
    return ok, elapsed, (completed.stdout or completed.stderr)


def main():
    devices_ok, devices_ms, devices_out = run(["devices"])
    report = {
        "tested": True,
        "physical_device_available": False,
        "cases": [],
    }
    report["cases"].append(
        {
            "name": "list_devices",
            "ok": devices_ok,
            "latency_ms": round(devices_ms, 1),
            "output": devices_out.strip()[:500],
        }
    )
    try:
        parsed = json.loads(devices_out)
        connected = [d for d in parsed.get("devices", []) if d.get("state") == "device"]
    except json.JSONDecodeError:
        connected = []
    report["physical_device_available"] = bool(connected)
    if not connected:
        report["note"] = (
            "No authorized Android device was connected. "
            "Task success, selector accuracy, and P95 completion times were not measured."
        )
        print(json.dumps(report, indent=2))
        return 0

    samples = []
    successes = 0
    for _ in range(3):
        ok, elapsed, _ = run(["device-info"])
        samples.append(elapsed)
        successes += int(ok)
    report["cases"].append(
        {
            "name": "device_info",
            "success_rate": successes / 3,
            "median_ms": round(statistics.median(samples), 1),
        }
    )
    print(json.dumps(report, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
