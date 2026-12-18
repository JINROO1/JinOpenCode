package com.example.agent

import com.example.data.AgentDao
import com.example.data.MessageRole
import com.example.data.SessionEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

data class OpenCodeServerState(
    val isRunning: Boolean = false,
    val host: String = "127.0.0.1",
    val port: Int = 4096,
    val connectedSseClients: Int = 0,
    val errorMessage: String? = null
) {
    val displayUrl: String get() = "http://$host:$port"
}

/**
 * Lightweight native HTTP/SSE headless server (`opencode serve`) allowing local or LAN
 * OpenCode clients, scripts, or browsers to inspect sessions, subscribe to SSE events,
 * create sessions, and dispatch prompts programmatically.
 */
class OpenCodeLocalServer(
    private val dao: AgentDao,
    private val onCreateSession: suspend (String) -> SessionEntity,
    private val onTriggerPrompt: (sessionId: String, prompt: String) -> Unit,
    private val onDeleteSession: (suspend (String) -> Unit)? = null,
    private val onAbortSession: ((String) -> Unit)? = null,
    private val onGetConfigJson: (() -> String)? = null,
    private val onGetProviderJson: (() -> String)? = null,
    private val onGetFilesJson: (() -> String)? = null,
    private val onReadFileContent: ((String) -> String?)? = null
) {
    private val _state = MutableStateFlow(OpenCodeServerState())
    val state: StateFlow<OpenCodeServerState> = _state.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val sseClients = CopyOnWriteArrayList<OutputStream>()

    fun start(
        scope: CoroutineScope,
        port: Int = 4096,
        exposeLan: Boolean = false
    ) {
        if (_state.value.isRunning) return
        val bindHost = if (exposeLan) "0.0.0.0" else "127.0.0.1"
        acceptJob = scope.launch(Dispatchers.IO) {
            runCatching {
                val addr = InetAddress.getByName(bindHost)
                val ss = ServerSocket(port, 32, addr)
                serverSocket = ss
                _state.value = OpenCodeServerState(
                    isRunning = true,
                    host = if (exposeLan) "0.0.0.0" else "127.0.0.1",
                    port = ss.localPort
                )
                while (!ss.isClosed) {
                    val client = ss.accept()
                    launch(Dispatchers.IO) { handleClient(client) }
                }
            }.onFailure { err ->
                if (serverSocket?.isClosed != true) {
                    _state.value = OpenCodeServerState(isRunning = false, errorMessage = err.localizedMessage)
                }
            }
        }
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptJob?.cancel()
        acceptJob = null
        sseClients.forEach { runCatching { it.close() } }
        sseClients.clear()
        _state.value = OpenCodeServerState(isRunning = false)
    }

    fun broadcastEvent(type: String, properties: JSONObject = JSONObject()) {
        if (sseClients.isEmpty()) return
        val payload = JSONObject().apply {
            put("type", type)
            put("properties", properties)
            put("timestamp", System.currentTimeMillis())
        }.toString()
        val frame = "data: $payload\n\n".toByteArray(StandardCharsets.UTF_8)
        val dead = mutableListOf<OutputStream>()
        sseClients.forEach { out ->
            runCatching {
                out.write(frame)
                out.flush()
            }.onFailure {
                dead.add(out)
            }
        }
        if (dead.isNotEmpty()) {
            sseClients.removeAll(dead.toSet())
            _state.value = _state.value.copy(connectedSseClients = sseClients.size)
        }
    }

    private suspend fun handleClient(socket: Socket) {
        var keepOpenForSse = false
        try {
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
            val out = socket.getOutputStream()

            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawTarget = parts[1]
            val fullPath = rawTarget.substringBefore("?")
            val queryString = rawTarget.substringAfter("?", "")

            var contentLength = 0
            while (true) {
                val h = reader.readLine() ?: break
                if (h.isEmpty()) break
                if (h.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = h.substringAfter(":").trim().toIntOrNull() ?: 0
                }
            }

            val body = if (contentLength > 0 && contentLength < 1_048_576) {
                val buf = CharArray(contentLength)
                var readTotal = 0
                while (readTotal < contentLength) {
                    val r = reader.read(buf, readTotal, contentLength - readTotal)
                    if (r < 0) break
                    readTotal += r
                }
                String(buf, 0, readTotal)
            } else {
                ""
            }

            when {
                method == "OPTIONS" -> {
                    writeResponse(out, 204, "text/plain", "")
                }
                method == "GET" && fullPath == "/global/health" -> {
                    val res = JSONObject()
                        .put("healthy", true)
                        .put("version", "opencode-android-1.0")
                        .put("server", _state.value.displayUrl)
                    writeResponse(out, 200, "application/json", res.toString())
                }
                method == "GET" && fullPath == "/event" -> {
                    keepOpenForSse = true
                    val headers = buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Content-Type: text/event-stream; charset=utf-8\r\n")
                        append("Cache-Control: no-cache\r\n")
                        append("Connection: keep-alive\r\n")
                        append("Access-Control-Allow-Origin: *\r\n\r\n")
                        append("data: {\"type\":\"server.connected\",\"properties\":{}}\n\n")
                    }
                    out.write(headers.toByteArray(StandardCharsets.UTF_8))
                    out.flush()
                    sseClients.add(out)
                    _state.value = _state.value.copy(connectedSseClients = sseClients.size)
                    // Hold socket thread while client remains connected
                    while (_state.value.isRunning && !socket.isClosed && reader.read() != -1) {
                        // wait for EOF
                    }
                }
                method == "GET" && fullPath == "/session" -> {
                    val list = dao.getSessionsOnce()
                    val arr = JSONArray()
                    list.forEach { s ->
                        arr.put(
                            JSONObject().apply {
                                put("id", s.id)
                                put("title", s.title)
                                put("mode", s.mode)
                                put("projectPath", s.projectPath)
                                put("branchName", s.branchName)
                                put("providerId", s.providerId)
                                put("modelId", s.modelId)
                                put("updatedAt", s.updatedAt)
                            }
                        )
                    }
                    writeResponse(out, 200, "application/json", arr.toString())
                }
                method == "POST" && fullPath == "/session" -> {
                    val json = runCatching { JSONObject(body) }.getOrDefault(JSONObject())
                    val title = json.optString("title").ifBlank { "Sesión Remota (${UUID.randomUUID().toString().take(6)})" }
                    val created = onCreateSession(title)
                    val res = JSONObject()
                        .put("id", created.id)
                        .put("title", created.title)
                        .put("projectPath", created.projectPath)
                    writeResponse(out, 201, "application/json", res.toString())
                }
                method == "GET" && fullPath.startsWith("/session/") && fullPath.endsWith("/message") -> {
                    val sessionId = fullPath.removePrefix("/session/").removeSuffix("/message").trim('/')
                    val msgs = dao.getMessagesOnce(sessionId)
                    val arr = JSONArray()
                    msgs.forEach { m ->
                        arr.put(
                            JSONObject().apply {
                                put("id", m.id)
                                put("role", m.role)
                                put("content", m.content)
                                put("createdAt", m.createdAt)
                            }
                        )
                    }
                    writeResponse(out, 200, "application/json", arr.toString())
                }
                method == "POST" && fullPath.startsWith("/session/") && fullPath.endsWith("/prompt") -> {
                    val sessionId = fullPath.removePrefix("/session/").removeSuffix("/prompt").trim('/')
                    val json = runCatching { JSONObject(body) }.getOrDefault(JSONObject())
                    val prompt = json.optString("prompt").ifBlank { json.optString("text") }
                    if (prompt.isBlank()) {
                        writeResponse(out, 400, "application/json", """{"error":"Falta prompt"}""")
                    } else {
                        onTriggerPrompt(sessionId, prompt)
                        writeResponse(out, 202, "application/json", """{"accepted":true,"sessionId":"$sessionId"}""")
                    }
                }
                method == "POST" && fullPath.startsWith("/session/") && fullPath.endsWith("/abort") -> {
                    val sessionId = fullPath.removePrefix("/session/").removeSuffix("/abort").trim('/')
                    onAbortSession?.invoke(sessionId)
                    writeResponse(out, 200, "application/json", """{"aborted":true,"sessionId":"$sessionId"}""")
                }
                method == "GET" && fullPath.startsWith("/session/") && !fullPath.removePrefix("/session/").contains("/") -> {
                    val sessionId = fullPath.removePrefix("/session/").trim('/')
                    val s = dao.getSessionById(sessionId)
                    if (s == null) {
                        writeResponse(out, 404, "application/json", """{"error":"Sesión no encontrada"}""")
                    } else {
                        val obj = JSONObject().apply {
                            put("id", s.id)
                            put("title", s.title)
                            put("mode", s.mode)
                            put("projectPath", s.projectPath)
                            put("branchName", s.branchName)
                            put("providerId", s.providerId)
                            put("modelId", s.modelId)
                            put("tokenEstimate", s.tokenEstimate)
                            put("updatedAt", s.updatedAt)
                        }
                        writeResponse(out, 200, "application/json", obj.toString())
                    }
                }
                method == "DELETE" && fullPath.startsWith("/session/") && !fullPath.removePrefix("/session/").contains("/") -> {
                    val sessionId = fullPath.removePrefix("/session/").trim('/')
                    onDeleteSession?.invoke(sessionId) ?: dao.deleteSession(sessionId)
                    writeResponse(out, 200, "application/json", """{"deleted":true,"sessionId":"$sessionId"}""")
                }
                method == "GET" && fullPath == "/config" -> {
                    val payload = onGetConfigJson?.invoke() ?: "{}"
                    writeResponse(out, 200, "application/json", payload)
                }
                method == "GET" && fullPath == "/provider" -> {
                    val payload = onGetProviderJson?.invoke() ?: "{}"
                    writeResponse(out, 200, "application/json", payload)
                }
                method == "GET" && fullPath == "/file" -> {
                    val payload = onGetFilesJson?.invoke() ?: "[]"
                    writeResponse(out, 200, "application/json", payload)
                }
                method == "GET" && fullPath == "/file/content" -> {
                    val pathParam = queryString.split("&")
                        .firstOrNull { it.startsWith("path=") }
                        ?.substringAfter("path=")
                        ?.let { java.net.URLDecoder.decode(it, "UTF-8") }
                        .orEmpty()
                    val fileText = if (pathParam.isNotBlank()) onReadFileContent?.invoke(pathParam) else null
                    if (fileText == null) {
                        writeResponse(out, 404, "application/json", """{"error":"Archivo no encontrado"}""")
                    } else {
                        writeResponse(
                            out,
                            200,
                            "application/json",
                            JSONObject().put("path", pathParam).put("content", fileText).toString()
                        )
                    }
                }
                method == "GET" && fullPath == "/" -> {
                    writeResponse(out, 200, "text/html", DASHBOARD_HTML)
                }
                else -> {
                    writeResponse(out, 404, "application/json", """{"error":"Not Found"}""")
                }
            }
        } catch (_: Exception) {
        } finally {
            if (keepOpenForSse) {
                sseClients.removeAll { runCatching { it.close(); true }.getOrDefault(true) }
                _state.value = _state.value.copy(connectedSseClients = sseClients.size)
            }
            runCatching { socket.close() }
        }
    }

    private fun writeResponse(out: OutputStream, code: Int, contentType: String, body: String) {
        val statusText = when (code) {
            200 -> "OK"
            201 -> "Created"
            202 -> "Accepted"
            204 -> "No Content"
            400 -> "Bad Request"
            404 -> "Not Found"
            else -> "OK"
        }
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $code $statusText\r\n")
            append("Content-Type: $contentType; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Headers: Content-Type, Authorization\r\n")
            append("Access-Control-Allow-Methods: GET, POST, DELETE, OPTIONS\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(StandardCharsets.UTF_8))
        if (bytes.isNotEmpty()) out.write(bytes)
        out.flush()
    }

    companion object {
        private val DASHBOARD_HTML = """
            <!doctype html>
            <html>
            <head>
              <meta charset="utf-8"/>
              <meta name="viewport" content="width=device-width,initial-scale=1"/>
              <title>OpenCode Serve · Android</title>
              <style>
                body { font-family: ui-monospace, monospace; background:#0b0d10; color:#f3f4f6; margin:24px; }
                .card { background:#151921; border:1px solid #272e3c; border-radius:10px; padding:16px; margin-bottom:14px; }
                button { background:#ff8a3d; color:#0b0d10; border:0; padding:8px 14px; border-radius:6px; font-weight:700; cursor:pointer; }
                input { width:70%; background:#0b0d10; color:#f3f4f6; border:1px solid #272e3c; padding:8px; border-radius:6px; }
                pre { white-space:pre-wrap; font-size:12px; color:#9ca3af; }
              </style>
            </head>
            <body>
              <h2>OpenCode Serve (Android Headless API)</h2>
              <div class="card">
                <div>Endpoints: <code>GET /global/health</code>, <code>GET/POST /session</code>, <code>GET/DELETE /session/{id}</code>, <code>GET /session/{id}/message</code>, <code>POST /session/{id}/prompt</code>, <code>POST /session/{id}/abort</code>, <code>GET /config</code>, <code>GET /provider</code>, <code>GET /file</code>, <code>GET /file/content?path=...</code>, <code>GET /event (SSE)</code></div>
              </div>
              <div class="card">
                <button onclick="loadSessions()">Actualizar sesiones</button>
                <pre id="sessions">Cargando...</pre>
              </div>
              <script>
                async function loadSessions() {
                  const res = await fetch('/session');
                  const data = await res.json();
                  document.getElementById('sessions').textContent = JSON.stringify(data, null, 2);
                }
                loadSessions();
              </script>
            </body>
            </html>
        """.trimIndent()
    }
}
