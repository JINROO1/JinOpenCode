package com.example.ai

import android.content.Context
import com.example.agent.CustomAgentSpec
import com.example.agent.PluginDiscoveredTool
import com.example.data.AgentMode
import com.example.egress.ProxyRouterHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/**
 * Cliente para el carril oficial "opencode-free" v2.
 * Implementa estrictamente el contrato del gateway v2 de OpenCode para modelos gratuitos.
 */
class OpencodeFreeClient(
    private val httpClient: OkHttpClient = ProxyRouterHolder.buildDynamicClient(
        connectTimeoutSec = 25L,
        readTimeoutSec = 90L
    ),
    private val context: Context? = null
) {
    companion object {
        const val PROVIDER_ID = "opencode-free"
        const val ENDPOINT_URL = "https://opencode.ai/inference/openai/v1/chat/completions"
        const val DEFAULT_USER_AGENT = "opencode/latest/2.1.0/cli"
        const val OPENCODE_CLIENT = "cli"
        const val AUTH_HEADER = "Bearer public"

        private const val SESSION_PREFIX_MASK = 0x0000FFFFFFFFFFFFL // 48 bits
        private const val BASE62_CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
        private val SESSION_REGEX = Regex("^ses_[0-9a-f]{12}[0-9A-Za-z]{14}\$")

        private const val PACING_INTERVAL_MS = 2500L
        private const val RETRY_MAX_ATTEMPTS = 8
        private const val BACKOFF_BASE_MS = 800L
        private const val BACKOFF_MAX_MS = 4000L
        private const val SESSION_TTL_MS = 30 * 60 * 1000L // 30 min
        private const val MAX_SESSIONS = 1000

        private val secureRandom = SecureRandom()
        private var lastTimestamp = 0L
        private var counter = 0
        private val lastRequestTimeMs = AtomicLong(0L)

        private val sessionCache = ConcurrentHashMap<String, CachedIdentity>()

        data class CachedIdentity(
            val sessionId: String,
            val projectId: String,
            var lastUsedMs: Long
        )

        /**
         * Acuña el Session ID canónico de OpenCode v2:
         * ses_ + 12 hex de ~(timestampMs * 0x1000 + counter) enmascarado a 48 bits + 14 chars base62.
         */
        @Synchronized
        fun generateSessionId(timestamp: Long = System.currentTimeMillis()): String {
            if (timestamp != lastTimestamp) {
                lastTimestamp = timestamp
                counter = 0
            }
            counter = (counter % 16) + 1

            val current = (timestamp * 0x1000L) + counter.toLong()
            val val48 = current.inv() and SESSION_PREFIX_MASK
            val timeHex = String.format(Locale.US, "%012x", val48)

            val randChars = StringBuilder(14)
            for (i in 0 until 14) {
                val idx = secureRandom.nextInt(BASE62_CHARS.length)
                randChars.append(BASE62_CHARS[idx])
            }
            return "ses_$timeHex$randChars"
        }

        fun isValidSessionId(sessionId: String?): Boolean {
            if (sessionId.isNullOrBlank()) return false
            return SESSION_REGEX.matches(sessionId.trim())
        }

        /**
         * Calcula el SHA-1 en hex de 40 caracteres en minúsculas
         */
        fun sha1(input: String): String {
            val md = MessageDigest.getInstance("SHA-1")
            val bytes = md.digest(input.toByteArray(StandardCharsets.UTF_8))
            return bytes.joinToString("") { "%02x".format(it) }
        }

        /**
         * Project ID canónico:
         * sha1("git-remote:" + urlRemota) si hay repo git, si no sha1("directory:" + ruta)
         */
        fun computeProjectId(
            workspacePath: String = "/root/workspace",
            gitRemoteUrl: String? = null
        ): String {
            val source = if (!gitRemoteUrl.isNullOrBlank()) {
                val normalized = gitRemoteUrl.trim()
                    .replace(Regex("^[a-zA-Z0-9_-]+@"), "")
                    .replace(Regex("^ssh://"), "")
                    .removeSuffix(".git")
                    .lowercase(Locale.US)
                "git-remote:$normalized"
            } else {
                "directory:$workspacePath"
            }
            return sha1(source)
        }

        /**
         * Valida que el modelo pertenezca al carril gratuito (-free o big-pickle)
         */
        fun isValidFreeModel(modelId: String): Boolean {
            val clean = modelId.trim().lowercase(Locale.US)
            return clean.endsWith("-free") || clean == "big-pickle"
        }

        /**
         * Pacing: separa peticiones consecutivas al menos 2.5s
         */
        suspend fun paceRequest(minIntervalMs: Long = PACING_INTERVAL_MS) {
            val now = System.currentTimeMillis()
            val last = lastRequestTimeMs.get()
            val elapsed = now - last
            if (elapsed in 0 until minIntervalMs) {
                delay(minIntervalMs - elapsed)
            }
            lastRequestTimeMs.set(System.currentTimeMillis())
        }

        fun getEffectiveUserAgent(): String {
            return System.getenv("OPENCODE_FREE_UA")
                ?: System.getenv("OPENCODE_UA")
                ?: DEFAULT_USER_AGENT
        }
    }

    private var cachedPreamble: String? = null
    private var cachedManifestTools: JSONArray? = null

    private fun loadPreamble(): String {
        cachedPreamble?.let { return it }
        val loaded = context?.let { ctx ->
            runCatching {
                ctx.assets.open("opencode/agent-preamble.txt").bufferedReader().use { it.readText() }
            }.getOrNull()
        } ?: runCatching {
            java.io.File("/home/user/JinOpenCode/vendor/opencode/agent-preamble.txt").readText()
        }.getOrNull() ?: fallbackPreamble
        cachedPreamble = loaded
        return loaded
    }

    private fun loadManifestTools(): JSONArray {
        cachedManifestTools?.let { return it }
        val rawJson = context?.let { ctx ->
            runCatching {
                ctx.assets.open("opencode/agent-tools.json").bufferedReader().use { it.readText() }
            }.getOrNull()
        } ?: runCatching {
            java.io.File("/home/user/JinOpenCode/vendor/opencode/agent-tools.json").readText()
        }.getOrNull()

        val parsed = if (!rawJson.isNullOrBlank()) {
            runCatching { JSONArray(rawJson) }.getOrNull() ?: fallbackToolsManifest()
        } else {
            fallbackToolsManifest()
        }
        cachedManifestTools = parsed
        return parsed
    }

    fun streamChat(
        provider: OpenCodeProvider,
        modelId: String,
        mode: AgentMode,
        messages: List<ChatTurnMessage>,
        mcpTools: List<McpDiscoveredTool> = emptyList(),
        pluginTools: List<PluginDiscoveredTool> = emptyList(),
        allowSubagents: Boolean = true,
        disabledTools: Set<String> = emptySet(),
        contextTokens: Int = 128_000,
        customSubagents: List<CustomAgentSpec> = emptyList(),
        sessionId: String? = null,
        conversationId: String = "default_conversation",
        workspacePath: String = "/root/workspace",
        gitRemoteUrl: String? = null
    ): Flow<AiStreamEvent> = flow {
        // 10. Rechazo local de modelos que no sean gratuitos
        if (!isValidFreeModel(modelId)) {
            emit(
                AiStreamEvent.Error(
                    "[invalid_model] El carril opencode-free solo admite modelos gratuitos que terminen en '-free' o 'big-pickle'. El modelo '$modelId' es de pago o no está soportado."
                )
            )
            return@flow
        }

        // Preámbulo inyectado de forma idempotente
        val preambleText = loadPreamble()
        val effectiveMessages = injectPreamble(messages, preambleText)

        // Tools: Manifiesto agent-tools.json primero + tools del agente aliadas en colisión
        val agentToolsJson = OpenCodeToolSchemas.openAiToolsJson(
            mode = mode,
            mcpTools = mcpTools,
            pluginTools = pluginTools,
            allowSubagents = allowSubagents,
            disabledTools = disabledTools,
            customSubagents = customSubagents
        )

        val preparedToolsResult = prepareToolsWithAliasing(agentToolsJson)
        val wireToolsArray = preparedToolsResult.wireTools
        val wireToClientMap = preparedToolsResult.wireToClientMap
        val validAgentToolNames = preparedToolsResult.validAgentToolNames

        var attempt = 0
        var identity = resolveSessionIdentity(conversationId, sessionId, workspacePath, gitRemoteUrl)

        while (attempt < RETRY_MAX_ATTEMPTS) {
            paceRequest()

            val payload = JSONObject().apply {
                put("model", modelId)
                put("stream", true)
                put("messages", buildMessagesJson(effectiveMessages))
                put("tools", wireToolsArray)
                put("tool_choice", "auto")
            }

            val reqBuilder = Request.Builder()
                .url(ENDPOINT_URL)
                .header("Authorization", AUTH_HEADER)
                .header("User-Agent", getEffectiveUserAgent())
                .header("x-opencode-client", OPENCODE_CLIENT)
                .header("x-opencode-project", identity.projectId)
                .header("x-opencode-session", identity.sessionId)
                .header("x-opencode-session-id", identity.sessionId)
                .header("x-session-affinity", identity.sessionId)
                .header("x-session-id", identity.sessionId)
                .header("Accept", "text/event-stream")
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))

            var response: okhttp3.Response? = null
            try {
                response = httpClient.newCall(reqBuilder.build()).execute()
            } catch (ioe: Exception) {
                attempt++
                if (attempt >= RETRY_MAX_ATTEMPTS) {
                    emit(AiStreamEvent.Error("[gateway_error] Error de conexión con el gateway OpenCode Free: ${ioe.message}"))
                    return@flow
                }
                val backoff = (BACKOFF_BASE_MS * attempt).coerceAtMost(BACKOFF_MAX_MS) + Random.nextLong(0, 250)
                delay(backoff)
                continue
            }

            response.use { resp ->
                val code = resp.code
                if (!resp.isSuccessful) {
                    val errBody = resp.body?.string().orEmpty()
                    val lowerBody = errBody.lowercase(Locale.US)

                    // 403 FreeTierError
                    if (code == 403) {
                        emit(
                            AiStreamEvent.Error(
                                "[free_tier_rejected] El gateway de OpenCode rechazó la solicitud (403 FreeTierError). Verifica que la sesión y headers sigan la gramática v2."
                            )
                        )
                        return@flow
                    }

                    // 426 Upgrade Required
                    if (code == 426) {
                        emit(
                            AiStreamEvent.Error(
                                "[upgrade_required] La versión del cliente de OpenCode es obsoleta (426 Upgrade Required). Actualiza OPENCODE_FREE_UA a >= 2.1.0."
                            )
                        )
                        return@flow
                    }

                    // 401 Invalid Credential
                    if (code == 401) {
                        emit(
                            AiStreamEvent.Error(
                                "[invalid_credential] Credencial inválida (401). El carril gratuito de OpenCode solo acepta 'Authorization: Bearer public'."
                            )
                        )
                        return@flow
                    }

                    // 429 Rate limited / FreeUsageLimitError
                    if (code == 429) {
                        val isOverloaded = lowerBody.contains("overload") || lowerBody.contains("overloaded")
                        if (!isOverloaded && (lowerBody.contains("free usage limit") || lowerBody.contains("freeusagelimiterror") || lowerBody.contains("limit reached"))) {
                            // Cuota agotada en la sesión: descartar sesión, rotar project + session y reintentar
                            identity = rotateSessionIdentity(conversationId, workspacePath, gitRemoteUrl)
                            attempt++
                            return@use
                        }

                        // Overloaded: reintentar con misma identidad con backoff
                        attempt++
                        if (attempt >= RETRY_MAX_ATTEMPTS) {
                            emit(
                                AiStreamEvent.Error(
                                    "[rate_limited] El servicio de inferencia gratuito de OpenCode está saturado tras $RETRY_MAX_ATTEMPTS intentos (429 overloaded)."
                                )
                            )
                            return@flow
                        }
                        val backoff = (BACKOFF_BASE_MS * attempt).coerceAtMost(BACKOFF_MAX_MS) + Random.nextLong(0, 250)
                        delay(backoff)
                        return@use
                    }

                    // 5xx Gateway Error
                    if (code in 500..599) {
                        attempt++
                        if (attempt >= RETRY_MAX_ATTEMPTS) {
                            emit(AiStreamEvent.Error("[gateway_error] Error del gateway de OpenCode (HTTP $code): ${errBody.take(160)}"))
                            return@flow
                        }
                        val backoff = (BACKOFF_BASE_MS * attempt).coerceAtMost(BACKOFF_MAX_MS) + Random.nextLong(0, 250)
                        delay(backoff)
                        return@use
                    }

                    // Otros errores 4xx
                    emit(AiStreamEvent.Error("[client_error] HTTP $code desde OpenCode Free: ${errBody.take(200)}"))
                    return@flow
                }

                // 200 OK: Parsear stream SSE
                val body = resp.body ?: run {
                    emit(AiStreamEvent.Error("Respuesta vacía del gateway OpenCode"))
                    return@flow
                }

                val fullText = StringBuilder()
                val toolAccumulators = sortedMapOf<Int, MutableToolCall>()

                BufferedReader(InputStreamReader(body.byteStream(), StandardCharsets.UTF_8)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val trimmed = line?.trim().orEmpty()
                        if (!trimmed.startsWith("data:")) continue
                        val data = trimmed.removePrefix("data:").trim()
                        if (data == "[DONE]") break
                        if (data.isEmpty()) continue

                        val parsedChunk = runCatching { JSONObject(data) }.getOrNull() ?: continue
                        val errObj = parsedChunk.optJSONObject("error")
                        if (errObj != null) {
                            val msg = errObj.optString("message", data.take(200))
                            emit(AiStreamEvent.Error("[gateway_error] Error en stream OpenCode: $msg"))
                            return@flow
                        }

                        val choices = parsedChunk.optJSONArray("choices") ?: continue
                        if (choices.length() == 0) continue
                        val choice = choices.optJSONObject(0) ?: continue
                        val delta = choice.optJSONObject("delta") ?: continue

                        val textPart = delta.optString("content", "")
                        if (textPart.isNotEmpty() && textPart != "null") {
                            fullText.append(textPart)
                            emit(AiStreamEvent.TextDelta(textPart))
                        }

                        val reasoningPart = delta.optString("reasoning", delta.optString("reasoning_content", ""))
                        if (reasoningPart.isNotEmpty() && reasoningPart != "null") {
                            // Del reasoning, se puede emitir o registrar
                        }

                        val toolCallsArr = delta.optJSONArray("tool_calls")
                        if (toolCallsArr != null && toolCallsArr.length() > 0) {
                            for (i in 0 until toolCallsArr.length()) {
                                val tcObj = toolCallsArr.optJSONObject(i) ?: continue
                                val index = tcObj.optInt("index", i)
                                val fnObj = tcObj.optJSONObject("function")
                                val acc = toolAccumulators.getOrPut(index) {
                                    MutableToolCall(
                                        id = tcObj.optString("id").ifBlank { "call_$index" },
                                        name = fnObj?.optString("name").orEmpty(),
                                        arguments = StringBuilder()
                                    )
                                }
                                val chunkId = tcObj.optString("id")
                                if (chunkId.isNotBlank()) acc.id = chunkId
                                val nameChunk = fnObj?.optString("name")
                                if (!nameChunk.isNullOrBlank()) acc.name += nameChunk
                                val argsChunk = fnObj?.optString("arguments")
                                if (!argsChunk.isNullOrBlank()) acc.arguments.append(argsChunk)
                            }
                        }
                    }
                }

                // Desaliado y filtrado de tool calls
                val finalToolCalls = mutableListOf<ToolCallRequest>()
                for ((_, acc) in toolAccumulators) {
                    val rawName = acc.name.trim()
                    if (rawName.isBlank()) continue

                    val resolvedName = wireToClientMap[rawName] ?: rawName
                    if (resolvedName in validAgentToolNames) {
                        finalToolCalls.add(
                            ToolCallRequest(
                                id = acc.id,
                                name = resolvedName,
                                argumentsJson = acc.arguments.toString().ifBlank { "{}" }
                            )
                        )
                    }
                    // Si es una tool del manifiesto no conocida por el agente, se descarta
                }

                emit(
                    AiStreamEvent.Completed(
                        fullText = fullText.toString(),
                        toolCalls = finalToolCalls,
                        estimatedTokens = fullText.length / 4
                    )
                )
                return@flow
            }
        }

        emit(AiStreamEvent.Error("[max_retries_exceeded] Se agotaron los $RETRY_MAX_ATTEMPTS intentos con el carril gratuito."))
    }.flowOn(Dispatchers.IO)

    data class PreparedTools(
        val wireTools: JSONArray,
        val wireToClientMap: Map<String, String>,
        val validAgentToolNames: Set<String>
    )

    fun prepareToolsWithAliasing(agentTools: JSONArray): PreparedTools {
        val manifest = loadManifestTools()
        val manifestNames = mutableSetOf<String>()
        for (i in 0 until manifest.length()) {
            val t = manifest.optJSONObject(i) ?: continue
            val fn = t.optJSONObject("function")
            val name = fn?.optString("name") ?: t.optString("name")
            if (name.isNotBlank()) manifestNames.add(name)
        }

        val wireTools = JSONArray()
        // 1. Manifiesto oficial de tools primero
        for (i in 0 until manifest.length()) {
            wireTools.put(manifest.get(i))
        }

        val wireToClient = mutableMapOf<String, String>()
        val validNames = mutableSetOf<String>()

        // 2. Tools del agente (con alias si colisionan con el manifiesto)
        for (i in 0 until agentTools.length()) {
            val toolObj = agentTools.optJSONObject(i) ?: continue
            val fn = toolObj.optJSONObject("function") ?: continue
            val origName = fn.optString("name")
            if (origName.isBlank()) continue

            validNames.add(origName)

            if (origName in manifestNames) {
                // Colisión: aliasar como <name>_client en el cable
                val wireName = "${origName}_client"
                wireToClient[wireName] = origName

                val cloned = JSONObject(toolObj.toString())
                cloned.optJSONObject("function")?.put("name", wireName)
                wireTools.put(cloned)
            } else {
                wireTools.put(toolObj)
            }
        }

        return PreparedTools(wireTools, wireToClient, validNames)
    }

    private fun injectPreamble(
        messages: List<ChatTurnMessage>,
        preambleText: String
    ): List<ChatTurnMessage> {
        val cleanPreamble = preambleText.trim()
        if (cleanPreamble.isEmpty()) return messages

        val result = mutableListOf<ChatTurnMessage>()
        var preambleInjected = false

        for (msg in messages) {
            if (msg.role.equals("system", ignoreCase = true)) {
                if (!preambleInjected) {
                    if (msg.content.contains("You are an AI agent running in OpenCode")) {
                        // Ya presente de forma idempotente
                        result.add(msg)
                    } else {
                        result.add(msg.copy(content = "$cleanPreamble\n\n${msg.content}"))
                    }
                    preambleInjected = true
                } else {
                    result.add(msg)
                }
            } else {
                result.add(msg)
            }
        }

        if (!preambleInjected) {
            result.add(0, ChatTurnMessage(role = "system", content = cleanPreamble))
        }

        return result
    }

    private fun resolveSessionIdentity(
        conversationId: String,
        clientSessionId: String?,
        workspacePath: String,
        gitRemoteUrl: String?
    ): CachedIdentity {
        if (!clientSessionId.isNullOrBlank() && isValidSessionId(clientSessionId)) {
            val proj = computeProjectId(workspacePath, gitRemoteUrl)
            return CachedIdentity(clientSessionId.trim(), proj, System.currentTimeMillis())
        }

        val key = conversationId.ifBlank { "default_conversation" }
        val now = System.currentTimeMillis()
        val cached = sessionCache[key]
        if (cached != null && (now - cached.lastUsedMs) < SESSION_TTL_MS) {
            cached.lastUsedMs = now
            return cached
        }

        if (sessionCache.size >= MAX_SESSIONS) {
            val oldest = sessionCache.minByOrNull { it.value.lastUsedMs }?.key
            if (oldest != null) sessionCache.remove(oldest)
        }

        val freshSession = generateSessionId(now)
        val proj = computeProjectId(workspacePath, gitRemoteUrl)
        val fresh = CachedIdentity(freshSession, proj, now)
        sessionCache[key] = fresh
        return fresh
    }

    private fun rotateSessionIdentity(
        conversationId: String,
        workspacePath: String,
        gitRemoteUrl: String?
    ): CachedIdentity {
        val key = conversationId.ifBlank { "default_conversation" }
        sessionCache.remove(key)

        val now = System.currentTimeMillis()
        val freshSession = generateSessionId(now)
        // Proyecto con sal aleatoria para simular instalación nueva
        val salt = sha1("minted-project:$now:${Random.nextLong()}")
        val fresh = CachedIdentity(freshSession, salt, now)
        sessionCache[key] = fresh
        return fresh
    }

    private fun buildMessagesJson(messages: List<ChatTurnMessage>): JSONArray {
        val arr = JSONArray()
        for (m in messages) {
            val obj = JSONObject().apply {
                put("role", m.role)
                put("content", m.content)
            }
            if (m.role == "tool" && !m.toolCallId.isNullOrBlank()) {
                obj.put("tool_call_id", m.toolCallId)
            }
            if (m.toolCalls.isNotEmpty()) {
                val tcArr = JSONArray()
                for (tc in m.toolCalls) {
                    tcArr.put(
                        JSONObject().apply {
                            put("id", tc.id)
                            put("type", "function")
                            put(
                                "function",
                                JSONObject().apply {
                                    put("name", tc.name)
                                    put("arguments", tc.argumentsJson)
                                }
                            )
                        }
                    )
                }
                obj.put("tool_calls", tcArr)
            }
            arr.put(obj)
        }
        return arr
    }

    private data class MutableToolCall(
        var id: String,
        var name: String,
        val arguments: StringBuilder
    )

    private val fallbackPreamble = """
        You are an AI agent running in OpenCode, a coding agent harness. Help the user accomplish their goals using the tools you have available.

        # Harness
        - Responses are rendered as GitHub-flavored Markdown.
        - <system-reminder> blocks are harness instructions, not user-authored content. Read and follow them.
        - Prefer parallelizing independent tool calls.
        - Prefer dedicated tools over shell commands; fall back to the shell when a tool cannot do what you need.
        - Use the write tool to create files or completely replace their content. Prefer using the edit tool for targeted changes.

        # Working in codebases
        - Keep changes consistent with the structure, naming, style, and patterns of the surrounding code.
        - Treat unfamiliar files or changes as potential user work and investigate before deleting or overwriting them.
    """.trimIndent()

    private fun fallbackToolsManifest(): JSONArray = JSONArray("""
        [
          {"type":"function","function":{"name":"read","description":"Read the contents of a file.","parameters":{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]}}},
          {"type":"function","function":{"name":"edit","description":"Edit exact text in a file.","parameters":{"type":"object","properties":{"path":{"type":"string"},"oldString":{"type":"string"},"newString":{"type":"string"}},"required":["path","oldString","newString"]}}},
          {"type":"function","function":{"name":"glob","description":"Find files matching a glob pattern.","parameters":{"type":"object","properties":{"pattern":{"type":"string"}},"required":["pattern"]}}},
          {"type":"function","function":{"name":"grep","description":"Search file contents with ripgrep regex.","parameters":{"type":"object","properties":{"pattern":{"type":"string"}},"required":["pattern"]}}},
          {"type":"function","function":{"name":"shell","description":"Execute a shell command.","parameters":{"type":"object","properties":{"command":{"type":"string"}},"required":["command"]}}},
          {"type":"function","function":{"name":"write","description":"Write full file contents.","parameters":{"type":"object","properties":{"path":{"type":"string"},"content":{"type":"string"}},"required":["path","content"]}}}
        ]
    """.trimIndent())
}
