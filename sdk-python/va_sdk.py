"""Python SDK for the VA host CLI and optional on-device control API."""

from __future__ import annotations

import json
import urllib.request
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
CLI = ROOT / "cli" / "va_cli.py"


class VaClient:
    def __init__(self, serial: str | None = None, base_url: str | None = None, token: str | None = None):
        self.serial = serial
        self.base_url = base_url
        self.token = token

    def devices(self):
        return self._cli(["devices"])

    def device_info(self):
        return self._cli(["device-info"])

    def ui_tree(self):
        return self._cli(["ui-tree"])

    def launch(self, package_name: str):
        return self._cli(["launch", package_name])

    def tap(self, x: int, y: int):
        return self._cli(["tap", str(x), str(y)])

    def type_text(self, text: str):
        return self._cli(["type", text])

    def call_local_tool(self, name: str, args: dict | None = None):
        if not self.base_url or not self.token:
            raise RuntimeError("Local API calls require base_url and token.")
        request = urllib.request.Request(
            self.base_url.rstrip("/") + f"/v1/tools/{name}",
            data=json.dumps(args or {}).encode(),
            headers={
                "Content-Type": "application/json",
                "Authorization": f"Bearer {self.token}",
            },
            method="POST",
        )
        with urllib.request.urlopen(request, timeout=30) as response:
            return json.loads(response.read().decode())

    def _cli(self, args: list[str]):
        command = [sys.executable, str(CLI)]
        if self.serial:
            command += ["--serial", self.serial]
        command += args
        completed = subprocess.run(command, capture_output=True, text=True)
        payload = completed.stdout.strip() or completed.stderr.strip()
        try:
            parsed = json.loads(payload)
        except json.JSONDecodeError:
            parsed = {"ok": completed.returncode == 0, "output": payload}
        if completed.returncode != 0 and parsed.get("ok") is not False:
            parsed = {"ok": False, "error": payload}
        return parsed
