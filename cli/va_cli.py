#!/usr/bin/env python3
"""VA host CLI. Controls a USB or wireless ADB device. Does not invent success."""

from __future__ import annotations

import argparse
import json
import os
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET
from typing import Any


class AdbError(RuntimeError):
    pass


def adb_bin() -> str:
    path = shutil.which("adb")
    if not path:
        raise AdbError("adb is not on PATH. Install Android platform-tools.")
    return path


def run_adb(args: list[str], serial: str | None = None, timeout: int = 30) -> str:
    command = [adb_bin()]
    if serial:
        command += ["-s", serial]
    command += args
    try:
        completed = subprocess.run(
            command,
            check=False,
            capture_output=True,
            text=True,
            timeout=timeout,
        )
    except subprocess.TimeoutExpired as error:
        raise AdbError(f"adb timed out: {' '.join(command)}") from error
    if completed.returncode != 0:
        detail = (completed.stderr or completed.stdout or "adb failed").strip()
        raise AdbError(detail)
    return completed.stdout


def devices() -> list[dict[str, str]]:
    output = run_adb(["devices", "-l"])
    found = []
    for line in output.splitlines()[1:]:
        line = line.strip()
        if not line:
            continue
        parts = line.split()
        found.append(
            {
                "id": parts[0],
                "state": parts[1] if len(parts) > 1 else "unknown",
                "detail": " ".join(parts[2:]),
            }
        )
    return found


def require_serial(serial: str | None) -> str:
    connected = [item for item in devices() if item["state"] == "device"]
    if serial:
        if not any(item["id"] == serial for item in connected):
            raise AdbError(f"Device {serial} is not connected.")
        return serial
    if not connected:
        raise AdbError("No authorized Android device is connected.")
    if len(connected) > 1:
        raise AdbError("Multiple devices connected. Pass --serial.")
    return connected[0]["id"]


def prop(serial: str, name: str) -> str:
    return run_adb(["shell", "getprop", name], serial).strip()


def device_info(serial: str) -> dict[str, Any]:
    size = run_adb(["shell", "wm", "size"], serial).strip()
    density = run_adb(["shell", "wm", "density"], serial).strip()
    return {
        "id": serial,
        "manufacturer": prop(serial, "ro.product.manufacturer"),
        "model": prop(serial, "ro.product.model"),
        "android_version": prop(serial, "ro.build.version.release"),
        "sdk": prop(serial, "ro.build.version.sdk"),
        "size": size,
        "density": density,
        "state": "device",
    }


def screenshot(serial: str, dest: str) -> dict[str, Any]:
    remote = "/sdcard/va-screen.png"
    run_adb(["shell", "screencap", "-p", remote], serial)
    run_adb(["pull", remote, dest], serial)
    if not os.path.isfile(dest) or os.path.getsize(dest) == 0:
        raise AdbError("Screenshot pull produced an empty file.")
    return {"path": os.path.abspath(dest), "bytes": os.path.getsize(dest)}


def ui_tree(serial: str) -> dict[str, Any]:
    remote = "/sdcard/va-ui.xml"
    run_adb(["shell", "uiautomator", "dump", remote], serial, timeout=45)
    xml = run_adb(["shell", "cat", remote], serial, timeout=45)
    nodes = []
    try:
        root = ET.fromstring(xml)
    except ET.ParseError as error:
        raise AdbError(f"UIAutomator dump was not valid XML: {error}") from error
    for index, node in enumerate(root.iter("node")):
        text = node.attrib.get("text", "")
        desc = node.attrib.get("content-desc", "")
        clickable = node.attrib.get("clickable") == "true"
        if not (text or desc or clickable or node.attrib.get("scrollable") == "true"):
            continue
        nodes.append(
            {
                "element_id": f"n{len(nodes)}",
                "text": text,
                "content_description": desc,
                "view_id": node.attrib.get("resource-id", ""),
                "class_name": node.attrib.get("class", ""),
                "package_name": node.attrib.get("package", ""),
                "clickable": clickable,
                "enabled": node.attrib.get("enabled") != "false",
                "bounds": node.attrib.get("bounds", ""),
            }
        )
        if len(nodes) >= 140:
            break
    package = nodes[0]["package_name"] if nodes else ""
    return {"package_name": package, "node_count": len(nodes), "nodes": nodes}


def launch_app(serial: str, package: str) -> dict[str, Any]:
    output = run_adb(
        ["shell", "monkey", "-p", package, "-c", "android.intent.category.LAUNCHER", "1"],
        serial,
    )
    if "No activities found" in output or "monkey aborted" in output.lower():
        raise AdbError(output.strip() or f"Could not launch {package}.")
    return {"package_name": package, "launched": True, "output": output.strip()}


def input_cmd(serial: str, args: list[str]) -> None:
    run_adb(["shell", "input", *args], serial)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="va", description="VA Android device CLI")
    parser.add_argument("--serial", default=os.environ.get("VA_SERIAL"))
    sub = parser.add_subparsers(dest="command", required=True)

    sub.add_parser("devices")
    sub.add_parser("device-info")
    connect = sub.add_parser("connect")
    connect.add_argument("address", help="host:port for wireless ADB")
    screen = sub.add_parser("screen")
    screen.add_argument("--out", default="va-screen.png")
    sub.add_parser("ui-tree")
    sub.add_parser("apps")
    launch = sub.add_parser("launch")
    launch.add_argument("package")
    tap = sub.add_parser("tap")
    tap.add_argument("x", type=int)
    tap.add_argument("y", type=int)
    swipe = sub.add_parser("swipe")
    swipe.add_argument("x1", type=int)
    swipe.add_argument("y1", type=int)
    swipe.add_argument("x2", type=int)
    swipe.add_argument("y2", type=int)
    typed = sub.add_parser("type")
    typed.add_argument("text")
    sub.add_parser("back")
    sub.add_parser("home")

    args = parser.parse_args(argv)
    try:
        if args.command == "devices":
            print(json.dumps({"ok": True, "devices": devices()}, indent=2))
            return 0
        if args.command == "connect":
            print(run_adb(["connect", args.address]).strip())
            return 0
        serial = require_serial(args.serial)
        if args.command == "device-info":
            print(json.dumps({"ok": True, "device": device_info(serial)}, indent=2))
        elif args.command == "screen":
            print(json.dumps({"ok": True, **screenshot(serial, args.out)}, indent=2))
        elif args.command == "ui-tree":
            print(json.dumps({"ok": True, **ui_tree(serial)}, indent=2))
        elif args.command == "apps":
            output = run_adb(["shell", "pm", "list", "packages", "-3"], serial)
            packages = [line.replace("package:", "").strip() for line in output.splitlines() if line.strip()]
            print(json.dumps({"ok": True, "packages": packages}, indent=2))
        elif args.command == "launch":
            print(json.dumps({"ok": True, **launch_app(serial, args.package)}, indent=2))
        elif args.command == "tap":
            input_cmd(serial, ["tap", str(args.x), str(args.y)])
            print(json.dumps({"ok": True, "tapped": [args.x, args.y]}))
        elif args.command == "swipe":
            input_cmd(serial, ["swipe", str(args.x1), str(args.y1), str(args.x2), str(args.y2), "280"])
            print(json.dumps({"ok": True}))
        elif args.command == "type":
            escaped = args.text.replace(" ", "%s")
            input_cmd(serial, ["text", escaped])
            print(json.dumps({"ok": True, "typed_chars": len(args.text)}))
        elif args.command == "back":
            input_cmd(serial, ["keyevent", "4"])
            print(json.dumps({"ok": True}))
        elif args.command == "home":
            input_cmd(serial, ["keyevent", "3"])
            print(json.dumps({"ok": True}))
        return 0
    except AdbError as error:
        print(json.dumps({"ok": False, "error": str(error)}), file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
