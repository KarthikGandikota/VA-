# MCP integration

## What is implemented

The host process `mcp-server/src/server.js` uses the official package `@modelcontextprotocol/sdk` version **1.32.3**.

Verified API:

- `McpServer`
- `registerTool`
- `StdioServerTransport`

A client handshake in this environment listed these tools:

`get_devices`, `get_device_info`, `get_screen`, `get_ui_tree`, `launch_app`, `find_element`, `tap_element`, `swipe`, `type_text`, `press_back`, `press_home`.

The server does not call VA's LLM. It shells out to `cli/va_cli.py`, which uses ADB.

## Transport and auth

Stdio is the default. The MCP client launches the server as a subprocess. That is the local transport; it is not a network listener.

The Android app also has a localhost JSON API for the same tool registry. It binds to `127.0.0.1` and requires a bearer token from encrypted storage. That API is **not** an MCP server. To reach it from a host:

```bash
adb forward tcp:17831 tcp:17831
```

Do not expose the port on a LAN without an additional authenticated tunnel.

## Connect an external agent

```bash
cd mcp-server
npm install
```

Client config example:

```json
{
  "mcpServers": {
    "va-android": {
      "command": "node",
      "args": ["/absolute/path/to/mcp-server/src/server.js"],
      "env": { "VA_SERIAL": "optional-device-serial" }
    }
  }
}
```

`adb` must be on the PATH of that process.

## How to test

```bash
cd mcp-server
node --input-type=module -e '
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { StdioClientTransport } from "@modelcontextprotocol/sdk/client/stdio.js";
const transport = new StdioClientTransport({ command: "node", args: ["src/server.js"] });
const client = new Client({ name: "test", version: "1.0.0" });
await client.connect(transport);
console.log(await client.listTools());
await client.close();
'
```

With a phone attached, call `get_ui_tree` and confirm the result contains real nodes. Without a phone, tools that need a device must return an error, not a fake hierarchy.
