package com.example.agent

import com.example.data.AgentDao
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
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

data class OpenCodeServerState(
    val isRunning: Boolean = false,
    val host: String = "127.0.0.1",
    val port: Int = 4096,
    val connectedSseClients: Int = 0,
    val errorMessage: String? = null,
    val isLanExposed: Boolean = false,
    val authToken: String? = null
) {
    val displayUrl: String get() = "http://$host:$port"
}

/**
 * Lightweight native HTTP/SSE headless server (`opencode serve`) allowing local or LAN
 * OpenCode clients, scripts, or browsers to inspect sessions, subscribe to SSE events,
 * create sessions, and dispatch prompts programmatically.
 *
 * When exposed on LAN (`0.0.0.0`), a CSPRNG Bearer token is generated and required for
 * all API endpoints, and wildcard CORS headers are omitted.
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
    @Volatile
    private var currentLanToken: String? = null
    @Volatile
    private var currentExposeLan: Boolean = false

    fun start(
        scope: CoroutineScope,
        port: Int = 4096,
        exposeLan: Boolean = false
    ) {
        if (_state.value.isRunning) return
        val bindHost = if (exposeLan) "0.0.0.0" else "127.0.0.1"
        val generatedToken = if (exposeLan) generateSecureToken() else null
        currentExposeLan = exposeLan
        currentLanToken = generatedToken

        acceptJob = scope.launch(Dispatchers.IO) {
            runCatching {
                val addr = InetAddress.getByName(bindHost)
                val ss = ServerSocket(port, 32, addr)
                serverSocket = ss
                _state.value = OpenCodeServerState(
                    isRunning = true,
                    host = bindHost,
                    port = ss.localPort,
                    isLanExposed = exposeLan,
                    authToken = generatedToken
                )
                while (!ss.isClosed) {
                    val client = ss.accept()
                    launch(Dispatchers.IO) { handleClient(client) }
                }
            }.onFailure { err ->
                if (serverSocket?.isClosed != true) {
                    currentLanToken = null
                    currentExposeLan = false
                    _state.value = OpenCodeServerState(
                        isRunning = false,
                        errorMessage = err.localizedMessage
                    )
                }
            }
        }
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptJob?.cancel()
        acceptJob = null
        currentLanToken = null
        currentExposeLan = false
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
            synchronized(out) {
                runCatching {
                    out.write(frame)
                    out.flush()
                }.onFailure {
                    dead.add(out)
                }
            }
        }
        if (dead.isNotEmpty()) {
            sseClients.removeAll(dead.toSet())
            dead.forEach { runCatching { it.close() } }
            _state.value = _state.value.copy(connectedSseClients = sseClients.size)
        }
    }

    private suspend fun handleClient(socket: Socket) {
        var keepOpenForSse = false
        var sseOut: OutputStream? = null
        try {
            socket.soTimeout = 30_000
            val input = BufferedInputStream(socket.getInputStream(), 8_192)
            val out = socket.getOutputStream()

            val requestLine = readHeaderLine(input, MAX_LINE_BYTES) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawTarget = parts[1]
            val fullPath = rawTarget.substringBefore("?")
            val queryString = rawTarget.substringAfter("?", "")

            var contentLength = 0
            var totalHeaderBytes = requestLine.length
            var authHeader: String? = null
            var headerCount = 0
            while (true) {
                val h = readHeaderLine(input, MAX_LINE_BYTES) ?: break
                if (h.isEmpty()) break
                headerCount++
                totalHeaderBytes += h.length
                if (headerCount > MAX_HEADER_COUNT || totalHeaderBytes > MAX_HEADER_BYTES) {
                    writeJsonError(out, 431, "Headers demasiado grandes")
                    return
                }
                when {
                    h.startsWith("Content-Length:", ignoreCase = true) -> {
                        val parsed = h.substringAfter(":").trim().toIntOrNull()
                        if (parsed == null || parsed < 0) {
                            writeJsonError(out, 400, "Content-Length inválido")
                            return
                        }
                        contentLength = parsed
                    }
                    h.startsWith("Authorization:", ignoreCase = true) -> {
                        authHeader = h.substringAfter(":").trim()
                    }
                }
            }

            if (contentLength > MAX_BODY_BYTES) {
                writeJsonError(out, 413, "Payload demasiado grande (máx. 1 MB)")
                return
            }

            val body = if (contentLength > 0) {
                val rawBytes = readExactBytes(input, contentLength)
                String(rawBytes, StandardCharsets.UTF_8)
            } else {
                ""
            }

            val requiredToken = currentLanToken
            val requiresAuth = requiredToken != null &&
                method != "OPTIONS" &&
                !(method == "GET" && (fullPath == "/global/health" || fullPath == "/"))

            if (requiresAuth && !isBearerAuthorized(authHeader, requiredToken!!)) {
                writeJsonError(out, 401, "Se requiere Authorization: Bearer <token>")
                return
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
                        .put("authRequired", requiredToken != null)
                    writeResponse(out, 200, "application/json", res.toString())
                }
                method == "GET" && fullPath == "/event" -> {
                    keepOpenForSse = true
                    sseOut = out
                    socket.soTimeout = 0
                    val headers = buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Content-Type: text/event-stream; charset=utf-8\r\n")
                        append("Cache-Control: no-cache\r\n")
                        append("Connection: keep-alive\r\n")
                        if (!currentExposeLan) {
                            append("Access-Control-Allow-Origin: *\r\n")
                        }
                        append("\r\n")
                        append("data: {\"type\":\"server.connected\",\"properties\":{}}\n\n")
                    }
                    synchronized(out) {
                        out.write(headers.toByteArray(StandardCharsets.UTF_8))
                        out.flush()
                    }
                    sseClients.add(out)
                    _state.value = _state.value.copy(connectedSseClients = sseClients.size)
                    // Hold socket coroutine while this client stays connected
                    while (_state.value.isRunning && !socket.isClosed && input.read() != -1) {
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
                    val json = if (body.isBlank()) JSONObject() else runCatching { JSONObject(body) }.getOrElse {
                        writeJsonError(out, 400, "JSON inválido")
                        return
                    }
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
                    val json = runCatching { JSONObject(body) }.getOrElse {
                        writeJsonError(out, 400, "JSON inválido")
                        return
                    }
                    val prompt = json.optString("prompt").ifBlank { json.optString("text") }
                    if (prompt.isBlank()) {
                        writeJsonError(out, 400, "Falta prompt")
                    } else {
                        onTriggerPrompt(sessionId, prompt)
                        val res = JSONObject().put("accepted", true).put("sessionId", sessionId)
                        writeResponse(out, 202, "application/json", res.toString())
                    }
                }
                method == "POST" && fullPath.startsWith("/session/") && fullPath.endsWith("/abort") -> {
                    val sessionId = fullPath.removePrefix("/session/").removeSuffix("/abort").trim('/')
                    onAbortSession?.invoke(sessionId)
                    val res = JSONObject().put("aborted", true).put("sessionId", sessionId)
                    writeResponse(out, 200, "application/json", res.toString())
                }
                method == "GET" && fullPath.startsWith("/session/") && !fullPath.removePrefix("/session/").contains("/") -> {
                    val sessionId = fullPath.removePrefix("/session/").trim('/')
                    val s = dao.getSessionById(sessionId)
                    if (s == null) {
                        writeJsonError(out, 404, "Sesión no encontrada")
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
                    val res = JSONObject().put("deleted", true).put("sessionId", sessionId)
                    writeResponse(out, 200, "application/json", res.toString())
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
                        ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
                        .orEmpty()
                    val fileText = if (pathParam.isNotBlank()) onReadFileContent?.invoke(pathParam) else null
                    if (fileText == null) {
                        writeJsonError(out, 404, "Archivo no encontrado")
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
                    writeJsonError(out, 404, "Not Found")
                }
            }
        } catch (_: Exception) {
        } finally {
            if (keepOpenForSse && sseOut != null) {
                sseClients.remove(sseOut)
                runCatching { sseOut.close() }
                _state.value = _state.value.copy(connectedSseClients = sseClients.size)
            }
            runCatching { socket.close() }
        }
    }

    private fun writeJsonError(out: OutputStream, code: Int, message: String) {
        writeResponse(out, code, "application/json", JSONObject().put("error", message).toString())
    }

    private fun writeResponse(out: OutputStream, code: Int, contentType: String, body: String) {
        val statusText = when (code) {
            200 -> "OK"
            201 -> "Created"
            202 -> "Accepted"
            204 -> "No Content"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            413 -> "Payload Too Large"
            431 -> "Request Header Fields Too Large"
            else -> "OK"
        }
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $code $statusText\r\n")
            append("Content-Type: $contentType; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            if (!currentExposeLan) {
                append("Access-Control-Allow-Origin: *\r\n")
            }
            append("Access-Control-Allow-Headers: Content-Type, Authorization\r\n")
            append("Access-Control-Allow-Methods: GET, POST, DELETE, OPTIONS\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(StandardCharsets.UTF_8))
        if (bytes.isNotEmpty()) out.write(bytes)
        out.flush()
    }

    companion object {
        private const val MAX_LINE_BYTES = 8_192
        private const val MAX_HEADER_BYTES = 32_768
        private const val MAX_HEADER_COUNT = 100
        private const val MAX_BODY_BYTES = 1_048_576

        internal fun generateSecureToken(): String {
            val bytes = ByteArray(16)
            SecureRandom().nextBytes(bytes)
            val sb = StringBuilder(bytes.size * 2)
            bytes.forEach { b -> sb.append("%02x".format(b)) }
            return sb.toString()
        }

        internal fun isBearerAuthorized(authHeader: String?, expectedToken: String): Boolean {
            if (authHeader.isNullOrBlank()) return false
            val prefix = "Bearer "
            if (!authHeader.startsWith(prefix, ignoreCase = true)) return false
            val provided = authHeader.substring(prefix.length).trim()
            if (provided.isEmpty()) return false
            return MessageDigest.isEqual(
                provided.toByteArray(StandardCharsets.UTF_8),
                expectedToken.toByteArray(StandardCharsets.UTF_8)
            )
        }

        private fun readHeaderLine(input: InputStream, maxBytes: Int): String? {
            val buf = ByteArrayOutputStream(128)
            while (true) {
                val b = input.read()
                if (b == -1) {
                    return if (buf.size() == 0) null else String(buf.toByteArray(), StandardCharsets.ISO_8859_1)
                }
                if (b == '\n'.code) break
                if (b != '\r'.code) {
                    buf.write(b)
                    if (buf.size() > maxBytes) throw IllegalArgumentException("Header line too long")
                }
            }
            return String(buf.toByteArray(), StandardCharsets.ISO_8859_1)
        }

        private fun readExactBytes(input: InputStream, count: Int): ByteArray {
            val out = ByteArray(count)
            var readTotal = 0
            while (readTotal < count) {
                val r = input.read(out, readTotal, count - readTotal)
                if (r < 0) break
                readTotal += r
            }
            return if (readTotal == count) out else out.copyOf(readTotal)
        }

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
                input { width:65%; background:#0b0d10; color:#f3f4f6; border:1px solid #272e3c; padding:8px; border-radius:6px; }
                pre { white-space:pre-wrap; font-size:12px; color:#9ca3af; }
              </style>
            </head>
            <body>
              <h2>OpenCode Serve (Android Headless API)</h2>
              <div class="card">
                <div>Endpoints: <code>GET /global/health</code>, <code>GET/POST /session</code>, <code>GET/DELETE /session/{id}</code>, <code>GET /session/{id}/message</code>, <code>POST /session/{id}/prompt</code>, <code>POST /session/{id}/abort</code>, <code>GET /config</code>, <code>GET /provider</code>, <code>GET /file</code>, <code>GET /file/content?path=...</code>, <code>GET /event (SSE)</code></div>
              </div>
              <div class="card">
                <div style="margin-bottom:8px;">
                  <input id="tok" type="password" placeholder="Bearer token (solo obligatorio en modo LAN)"/>
                  <button onclick="loadSessions()">Actualizar sesiones</button>
                </div>
                <pre id="sessions">Pulsa Actualizar sesiones...</pre>
              </div>
              <script>
                async function loadSessions() {
                  const tok = document.getElementById('tok').value.trim();
                  const headers = tok ? { 'Authorization': 'Bearer ' + tok } : {};
                  const res = await fetch('/session', { headers });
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
