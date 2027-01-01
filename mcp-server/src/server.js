#!/usr/bin/env node
/**
 * VA MCP server.
 *
 * Uses the official @modelcontextprotocol/sdk (stdio transport).
 * Device actions go through the VA CLI / ADB. The server does not use VA's LLM.
 * Stdio is a local subprocess transport: the MCP client launches this process.
 * HTTP is not opened by default. Do not bind a remote control port without auth.
 */

import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";
import { spawnSync } from "node:child_process";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { z } from "zod";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..", "..");
const cli = path.join(root, "cli", "va_cli.py");

function runCli(args) {
  const serial = process.env.VA_SERIAL;
  const command = ["python3", cli];
  if (serial) command.push("--serial", serial);
  command.push(...args);
  const result = spawnSync(command[0], command.slice(1), { encoding: "utf8" });
  const stdout = (result.stdout || "").trim();
  const stderr = (result.stderr || "").trim();
  if (result.status !== 0) {
    return {
      ok: false,
      error: stderr || stdout || `CLI exited ${result.status}`,
    };
  }
  try {
    return JSON.parse(stdout);
  } catch {
    return { ok: true, output: stdout };
  }
}

function textResult(payload) {
  return {
    content: [{ type: "text", text: JSON.stringify(payload, null, 2) }],
    isError: payload && payload.ok === false,
  };
}

const server = new McpServer({ name: "va-android", version: "1.0.0" });

server.registerTool("get_devices", { description: "List ADB devices visible to this host." }, async () =>
  textResult(runCli(["devices"])),
);

server.registerTool("get_device_info", { description: "Read model, Android version, and screen size." }, async () =>
  textResult(runCli(["device-info"])),
);

server.registerTool("get_screen", { description: "Capture a screenshot through ADB." }, async () =>
  textResult(runCli(["screen", "--out", "/tmp/va-mcp-screen.png"])),
);

server.registerTool("get_ui_tree", { description: "Dump the current UIAutomator hierarchy." }, async () =>
  textResult(runCli(["ui-tree"])),
);

server.registerTool(
  "launch_app",
  {
    description: "Launch an installed package.",
    inputSchema: { package_name: z.string() },
  },
  async ({ package_name }) => textResult(runCli(["launch", package_name])),
);

server.registerTool(
  "find_element",
  {
    description: "Find a UI node by visible text in the current UIAutomator dump.",
    inputSchema: { text: z.string() },
  },
  async ({ text }) => {
    const tree = runCli(["ui-tree"]);
    if (tree.ok === false) return textResult(tree);
    const match = (tree.nodes || []).find((node) =>
      `${node.text} ${node.content_description}`.toLowerCase().includes(text.toLowerCase()),
    );
    if (!match) return textResult({ ok: false, error: "No UI element matched the query.", tree });
    return textResult({ ok: true, match });
  },
);

server.registerTool(
  "tap_element",
  {
    description: "Tap the center of a previously observed element_id from get_ui_tree.",
    inputSchema: { element_id: z.string() },
  },
  async ({ element_id }) => {
    const tree = runCli(["ui-tree"]);
    if (tree.ok === false) return textResult(tree);
    const match = (tree.nodes || []).find((node) => node.element_id === element_id);
    if (!match) return textResult({ ok: false, error: `Unknown element_id ${element_id}. Observe the UI tree first.` });
    const bounds = /\[(\d+),(\d+)\]\[(\d+),(\d+)\]/.exec(match.bounds || "");
    if (!bounds) return textResult({ ok: false, error: "Element bounds were unavailable." });
    const x = Math.floor((Number(bounds[1]) + Number(bounds[3])) / 2);
    const y = Math.floor((Number(bounds[2]) + Number(bounds[4])) / 2);
    return textResult(runCli(["tap", String(x), String(y)]));
  },
);

server.registerTool(
  "swipe",
  {
    description: "Swipe between two points.",
    inputSchema: { start_x: z.number(), start_y: z.number(), end_x: z.number(), end_y: z.number() },
  },
  async ({ start_x, start_y, end_x, end_y }) =>
    textResult(runCli(["swipe", String(start_x), String(start_y), String(end_x), String(end_y)])),
);

server.registerTool(
  "type_text",
  {
    description: "Type text into the focused field.",
    inputSchema: { text: z.string() },
  },
  async ({ text }) => textResult(runCli(["type", text])),
);

server.registerTool("press_back", { description: "Press Back." }, async () => textResult(runCli(["back"])));
server.registerTool("press_home", { description: "Press Home." }, async () => textResult(runCli(["home"])));

const transport = new StdioServerTransport();
await server.connect(transport);
