/**
 * TypeScript/JavaScript SDK. Wraps the same CLI used by the MCP server.
 * Core device logic stays in the CLI, not in this client.
 */
import { spawnSync } from "node:child_process";
import path from "node:path";
import { fileURLToPath } from "node:url";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const cli = path.join(root, "cli", "va_cli.py");

export class VaClient {
  constructor({ serial } = {}) {
    this.serial = serial;
  }

  devices() {
    return this.#cli(["devices"]);
  }

  deviceInfo() {
    return this.#cli(["device-info"]);
  }

  uiTree() {
    return this.#cli(["ui-tree"]);
  }

  launch(packageName) {
    return this.#cli(["launch", packageName]);
  }

  tap(x, y) {
    return this.#cli(["tap", String(x), String(y)]);
  }

  typeText(text) {
    return this.#cli(["type", text]);
  }

  #cli(args) {
    const command = ["python3", cli];
    if (this.serial) command.push("--serial", this.serial);
    command.push(...args);
    const result = spawnSync(command[0], command.slice(1), { encoding: "utf8" });
    const payload = (result.stdout || result.stderr || "").trim();
    try {
      return JSON.parse(payload);
    } catch {
      return { ok: result.status === 0, output: payload };
    }
  }
}
