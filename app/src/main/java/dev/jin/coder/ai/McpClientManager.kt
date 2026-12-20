package dev.jin.coder.ai

import dev.jin.coder.proot.ProotProcessManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

enum class McpTransport {
    REMOTE_HTTP,
    LOCAL_STDIO
}

data class McpServerConfig(
    val name: String,
    val transport: McpTransport = McpTransport.REMOTE_HTTP,
    val url: String = "",
    val bearerToken: String = "",
    val commandArgs: List<String> = emptyList(),
    val env: Map<String, String> = emptyMap(),
    val enabled: Boolean = true
)

data class McpDiscoveredTool(
    val serverName: String,
    val originalName: String,
    val qualifiedName: String,
    val description: String,
    val inputSchema: JSONObject,
    val readOnly: Boolean = false
)

class McpClientManager(
    private val prootManager: ProotProcessManager? = null,
    private val httpClient: OkHttpClient = dev.jin.coder.egress.ProxyRouterHolder.buildDynamicClient(
        connectTimeoutSec = 15L,
        readTimeoutSec = 30L
    )
) {
    private val rpcIdGen = AtomicLong(100L)

    suspend fun discoverTools(servers: List<McpServerConfig>): Pair<List<McpDiscoveredTool>, List<String>> =
        withContext(Dispatchers.IO) {
            val allTools = mutableListOf<McpDiscoveredTool>()
            val statusNotes = mutableListOf<String>()

            for (server in servers.filter { it.enabled }) {
                val isConfigured = when (server.transport) {
                    McpTransport.REMOTE_HTTP -> server.url.isNotBlank()
                    McpTransport.LOCAL_STDIO -> server.commandArgs.isNotEmpty()
                }
                if (!isConfigured) continue

                runCatching {
                    val response = rpcCall(server, "tools/list", JSONObject())
                    val toolsArr = response.optJSONObject("result")?.optJSONArray("tools") ?: JSONArray()
                    var count = 0
                    for (i in 0 until toolsArr.length()) {
                        val toolObj = toolsArr.optJSONObject(i) ?: continue
                        val origName = toolObj.optString("name")
                        if (origName.isBlank()) continue
                        val safeServer = server.name.lowercase().replace(Regex("[^a-z0-9_]"), "_")
                        val safeTool = origName.lowercase().replace(Regex("[^a-z0-9_]"), "_")
                        allTools.add(
                            McpDiscoveredTool(
                                serverName = server.name,
                                originalName = origName,
                                qualifiedName = "mcp_${safeServer}_$safeTool",
                                description = "[MCP:${server.name}] ${toolObj.optString("description")}",
                                inputSchema = toolObj.optJSONObject("inputSchema")
                                    ?: JSONObject().apply {
                                        put("type", "object")
                                        put("properties", JSONObject())
                                    },
                                readOnly = toolObj.optJSONObject("annotations")?.optBoolean("readOnlyHint", false) == true
                            )
                        )
                        count++
                    }
                    val modeTag = if (server.transport == McpTransport.LOCAL_STDIO) "stdio" else "http"
                    statusNotes.add("${server.name} ($modeTag): $count herramientas")
                }.onFailure { err ->
                    statusNotes.add("${server.name}: error (${err.localizedMessage})")
                }
            }
            allTools to statusNotes
        }

    suspend fun callTool(
        server: McpServerConfig,
        toolName: String,
        arguments: JSONObject
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val params = JSONObject().apply {
                put("name", toolName)
                put("arguments", arguments)
            }
            val resp = rpcCall(server, "tools/call", params)
            val result = resp.optJSONObject("result")
                ?: throw IllegalStateException(resp.optJSONObject("error")?.optString("message") ?: "Respuesta MCP inválida")

            val contentArr = result.optJSONArray("content")
            if (contentArr != null) {
                buildString {
                    for (i in 0 until contentArr.length()) {
                        val item = contentArr.optJSONObject(i) ?: continue
                        val text = item.optString("text")
                        if (text.isNotBlank()) appendLine(text)
                    }
                }.trim().ifEmpty { result.toString(2) }
            } else {
                result.toString(2)
            }
        }
    }

    private fun rpcCall(server: McpServerConfig, method: String, params: JSONObject): JSONObject {
        return when (server.transport) {
            McpTransport.REMOTE_HTTP -> remoteHttpRpc(server, method, params)
            McpTransport.LOCAL_STDIO -> localStdioRpc(server, method, params)
        }
    }

    private fun remoteHttpRpc(server: McpServerConfig, method: String, params: JSONObject): JSONObject {
        val rpc = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", rpcIdGen.incrementAndGet())
            put("method", method)
            put("params", params)
        }
        val reqBuilder = Request.Builder()
            .url(server.url.trim())
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .post(rpc.toString().toRequestBody("application/json".toMediaType()))

        if (server.bearerToken.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${server.bearerToken.trim()}")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}: ${raw.take(180)}")
            }
            val jsonPayload = if (raw.trimStart().startsWith("data:") || raw.contains("\ndata:")) {
                raw.lineSequence()
                    .map { it.trim() }
                    .filter { it.startsWith("data:") }
                    .map { it.removePrefix("data:").trim() }
                    .lastOrNull { it.startsWith("{") }
                    ?: raw
            } else {
                raw
            }
            return JSONObject(jsonPayload)
        }
    }

    /**
     * Executes local stdio MCP servers inside Debian PRoot using standard MCP newline-delimited
     * JSON-RPC 2.0 (initialize -> notifications/initialized -> method).
     */
    private fun localStdioRpc(server: McpServerConfig, method: String, params: JSONObject): JSONObject {
        val mgr = prootManager ?: throw IllegalStateException("ProotProcessManager no disponible para MCP stdio")
        val process = mgr.startStdioProcessInDebian(server.commandArgs, server.env)
        return try {
            val writer = BufferedWriter(OutputStreamWriter(process.outputStream, StandardCharsets.UTF_8))
            val reader = BufferedReader(InputStreamReader(process.inputStream, StandardCharsets.UTF_8))

            val initId = rpcIdGen.incrementAndGet()
            val initMsg = JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", initId)
                put("method", "initialize")
                put("params", JSONObject().apply {
                    put("protocolVersion", "2024-11-05")
                    put("capabilities", JSONObject())
                    put("clientInfo", JSONObject().apply {
                        put("name", "jincoder-android")
                        put("version", "1.0.0")
                    })
                })
            }
            writer.write(initMsg.toString())
            writer.newLine()
            writer.flush()
            readJsonRpcById(reader, initId)

            val initializedNote = JSONObject().apply {
                put("jsonrpc", "2.0")
                put("method", "notifications/initialized")
            }
            writer.write(initializedNote.toString())
            writer.newLine()
            writer.flush()

            val callId = rpcIdGen.incrementAndGet()
            val reqMsg = JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", callId)
                put("method", method)
                put("params", params)
            }
            writer.write(reqMsg.toString())
            writer.newLine()
            writer.flush()

            readJsonRpcById(reader, callId)
                ?: throw IllegalStateException("El servidor MCP stdio '${server.name}' cerró sin responder")
        } finally {
            runCatching { process.destroyForcibly() }
        }
    }

    private fun readJsonRpcById(reader: BufferedReader, expectedId: Long): JSONObject? {
        val deadline = System.currentTimeMillis() + 18_000L
        while (System.currentTimeMillis() < deadline) {
            val line = reader.readLine() ?: return null
            val trimmed = line.trim()
            if (!trimmed.startsWith("{")) continue
            val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: continue
            if (obj.optLong("id", -1L) == expectedId) {
                return obj
            }
        }
        return null
    }

    companion object {
        fun encodeList(servers: List<McpServerConfig>): String {
            val arr = JSONArray()
            servers.forEach { s ->
                arr.put(
                    JSONObject().apply {
                        put("name", s.name)
                        put("transport", s.transport.name)
                        put("url", s.url)
                        put("bearerToken", s.bearerToken)
                        put("commandArgs", JSONArray(s.commandArgs))
                        put("env", JSONObject(s.env))
                        put("enabled", s.enabled)
                    }
                )
            }
            return arr.toString()
        }

        fun decodeList(json: String): List<McpServerConfig> {
            if (json.isBlank() || json == "[]") return emptyList()
            return runCatching {
                val arr = JSONArray(json)
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val transportStr = o.optString("transport")
                    val cmdArr = o.optJSONArray("commandArgs")
                    val cmdList = if (cmdArr != null) {
                        (0 until cmdArr.length()).mapNotNull { idx -> cmdArr.optString(idx).takeIf { it.isNotBlank() } }
                    } else emptyList()
                    val transport = runCatching { McpTransport.valueOf(transportStr) }
                        .getOrElse { if (cmdList.isNotEmpty()) McpTransport.LOCAL_STDIO else McpTransport.REMOTE_HTTP }

                    val envMap = linkedMapOf<String, String>()
                    o.optJSONObject("env")?.let { envObj ->
                        val keys = envObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            envMap[k] = envObj.optString(k)
                        }
                    }

                    McpServerConfig(
                        name = o.optString("name"),
                        transport = transport,
                        url = o.optString("url"),
                        bearerToken = o.optString("bearerToken"),
                        commandArgs = cmdList,
                        env = envMap,
                        enabled = o.optBoolean("enabled", true)
                    )
                }
            }.getOrDefault(emptyList())
        }
    }
}
