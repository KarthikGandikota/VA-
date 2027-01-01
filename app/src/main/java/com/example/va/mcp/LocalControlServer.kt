package com.example.va.mcp

import com.example.va.agent.ActionResult
import com.example.va.agent.JsonLite
import com.example.va.agent.JsonValue
import com.example.va.agent.ToolCall
import com.example.va.agent.ToolExecutor
import com.example.va.agent.ToolRegistry
import com.example.va.security.TokenStore
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking

/**
 * Localhost-only JSON tool API. It is not an MCP server. External MCP clients
 * talk to the host MCP process, which can call this API after `adb forward`.
 * Requests without the bearer token are rejected. The socket binds to 127.0.0.1.
 */
class LocalControlServer(
    private val registry: ToolRegistry,
    private val executor: ToolExecutor,
    private val tokens: TokenStore,
    private val port: Int = DEFAULT_PORT,
) {
    private val running = AtomicBoolean(false)
    private val executorService = Executors.newCachedThreadPool()
    private var serverSocket: ServerSocket? = null

    val isRunning: Boolean get() = running.get()
    val boundPort: Int get() = serverSocket?.localPort ?: port

    fun start() {
        if (!running.compareAndSet(false, true)) return
        executorService.execute {
            try {
                val socket = ServerSocket(port, 8, InetAddress.getByName("127.0.0.1"))
                serverSocket = socket
                while (running.get()) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    executorService.execute { handle(client) }
                }
            } catch (_: Throwable) {
                running.set(false)
            }
        }
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun handle(socket: Socket) {
        socket.use { client ->
            val reader = BufferedReader(InputStreamReader(client.getInputStream()))
            val requestLine = reader.readLine() ?: return
            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isBlank()) break
                val idx = line.indexOf(':')
                if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            val body = CharArray(length)
            if (length > 0) reader.read(body, 0, length)
            val auth = headers["authorization"].orEmpty().removePrefix("Bearer ").trim()
            val response = if (!tokens.matches(auth)) {
                jsonResponse(401, """{"ok":false,"error":"Unauthorized"}""")
            } else {
                route(requestLine, String(body))
            }
            client.getOutputStream().write(response.toByteArray())
        }
    }

    private fun route(requestLine: String, body: String): String {
        val parts = requestLine.split(" ")
        val method = parts.getOrNull(0).orEmpty()
        val path = parts.getOrNull(1).orEmpty()
        return when {
            method == "GET" && path == "/v1/health" ->
                jsonResponse(200, """{"ok":true,"service":"va-local-control"}""")
            method == "GET" && path == "/v1/tools" -> {
                val tools = registry.canonicalTools().joinToString(",") { tool ->
                    """{"name":${quote(tool.name)},"description":${quote(tool.description)}}"""
                }
                jsonResponse(200, """{"ok":true,"tools":[$tools]}""")
            }
            method == "POST" && path.startsWith("/v1/tools/") -> {
                val name = path.removePrefix("/v1/tools/")
                val argsObj = JsonLite.parseOrNull(body.ifBlank { "{}" })?.asObject()
                val args = argsObj?.let { JsonLite.stringMap(it) }.orEmpty()
                val result = runBlocking { executor.execute(ToolCall(name, args)) }
                jsonResponse(if (result.ok) 200 else 400, JsonLite.stringify(result.toJson()))
            }
            else -> jsonResponse(404, """{"ok":false,"error":"Not found"}""")
        }
    }

    private fun jsonResponse(code: Int, body: String): String {
        val reason = if (code == 200) "OK" else "ERROR"
        return "HTTP/1.1 $code $reason\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body"
    }

    private fun quote(value: String): String = JsonLite.stringify(JsonValue.Str(value))

    companion object {
        const val DEFAULT_PORT = 17831
    }
}
