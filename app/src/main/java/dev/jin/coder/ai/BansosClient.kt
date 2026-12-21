package dev.jin.coder.ai

import kotlinx.coroutines.isActive
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.FlowCollector
import dev.jin.coder.agent.CustomAgentSpec
import dev.jin.coder.agent.PluginDiscoveredTool
import dev.jin.coder.data.AgentMode
import dev.jin.coder.egress.ProxyRouterHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Cliente Bansos (port fiel de la extensión pi-bansos):
 * - Proveedor unificado de modelos gratuitos con doble carril (OpenCode Zen + KiloCode Gateway).
 * - Implementa el wire v3 canónico de OpenCode: UA dev, client 'opencode', per-request 'x-opencode-request',
 *   4 cabeceras de sesión, 'prompt_cache_key' en el cuerpo, bloque <env> de entorno y herramientas exactas read/shell.
 * - Reintento transparente con KiloCode Gateway keyless cuando OpenCode agota su cuota (429 FreeUsageLimitError).
 */
class BansosClient(
    private val httpClient: OkHttpClient = ProxyRouterHolder.buildDynamicClient(
        connectTimeoutSec = 25L,
        readTimeoutSec = 90L
    ),
    internal val opencodeChatUrl: String = OPENCODE_CHAT_URL,
    internal val opencodeResponsesUrl: String = OPENCODE_RESPONSES_URL,
    internal val kiloChatUrl: String = KILO_CHAT_URL
) {
    companion object {
        const val PROVIDER_ID = "bansos"
        const val OPENCODE_CHAT_URL = "https://opencode.ai/inference/v1/chat/completions"
        const val KILO_CHAT_URL = "https://api.kilo.ai/api/gateway/chat/completions"
        const val DEFAULT_KILO_FALLBACK_MODEL = "kilo-auto/free"

        const val OPENCODE_UA_FALLBACK = "opencode/dev/0.0.0-dev-202610272228/opencode"
        const val OPENCODE_RESPONSES_URL = "https://opencode.ai/inference/openai/v1/responses"
        const val OPENCODE_CLIENT = "opencode"
        const val AUTH_HEADER = "Bearer public"

        private const val SESSION_PREFIX_MASK = 0x0000FFFFFFFFFFFFL // 48 bits
        private const val BASE62_CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
        val SESSION_REGEX = Regex("^ses_[0-9a-f]{12}[0-9A-Za-z]{14}\$")

        val KILO_MODELS = setOf(
            "kilo-auto/free",
            "meta/muse-ember-1.1:free",
            "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free",
            "nvidia/nemotron-3-ultra-550b-a55b:free",
            "nvidia/nemotron-3.5-lightning:free",
            "nvidia/nemotron-3.5-super-vl:free",
            "openrouter/free",
            "recursive/flint-v1.1:free",
            "reflection/beam-contributor",
            "stealth/glyph-cluster",
            "liquid/lfm-3-1.7b:free",
            "subquadratic/subq-savant-1.4"
        )

        /**
         * Modelos gratuitos de KiloCode Gateway con soporte real de entrada de imagen (input_modalities contiene "image").
         * kilo-auto/free es solo texto y devuelve HTTP 404 "Filter by Image Support" cuando se adjunta una imagen.
         */
        val RESPONSES_ONLY_MODELS = setOf(
            "subq-savant-1.4-free",
            "muse-ember-1.1-free"
        )

        internal fun isResponsesOnlyModel(modelId: String): Boolean =
            RESPONSES_ONLY_MODELS.contains(modelId)

        internal fun buildResponsesInputJson(messages: List<ChatTurnMessage>): JSONArray {
            val input = JSONArray()
            messages.forEach { msg ->
                when (msg.role) {
                    "system" -> input.put(JSONObject().apply {
                        put("role", "system")
                        put("content", msg.content)
                    })
                    "user" -> {
                        if (msg.imageBase64List.isEmpty()) {
                            input.put(JSONObject().apply {
                                put("role", "user")
                                put("content", msg.content)
                            })
                        } else {
                            val parts = JSONArray()
                            parts.put(JSONObject().put("type", "input_text").put("text", msg.content))
                            msg.imageBase64List.forEach { rawB64 ->
                                val clean = rawB64.trim()
                                val dataUrl = if (clean.startsWith("data:")) clean else "data:image/jpeg;base64,$clean"
                                parts.put(JSONObject().put("type", "input_image").put("image_url", dataUrl))
                            }
                            input.put(JSONObject().apply {
                                put("role", "user")
                                put("content", parts)
                            })
                        }
                    }
                    "assistant" -> {
                        if (msg.content.isNotBlank()) {
                            input.put(JSONObject().apply {
                                put("role", "assistant")
                                put("content", msg.content)
                            })
                        }
                        msg.toolCalls.forEach { tc ->
                            input.put(JSONObject().apply {
                                put("type", "function_call")
                                put("call_id", tc.id)
                                put("name", tc.name)
                                put("arguments", tc.argumentsJson.ifBlank { "{}" })
                            })
                        }
                    }
                    "tool" -> input.put(JSONObject().apply {
                        put("type", "function_call_output")
                        put("call_id", msg.toolCallId.orEmpty().ifBlank { "call_0" })
                        put("output", msg.content)
                    })
                }
            }
            return input
        }

        internal fun buildResponsesToolsJson(openAiTools: JSONArray): JSONArray {
            val out = JSONArray()
            for (i in 0 until openAiTools.length()) {
                val t = openAiTools.optJSONObject(i) ?: continue
                val fn = t.optJSONObject("function") ?: continue
                out.put(JSONObject().apply {
                    put("type", "function")
                    put("name", fn.optString("name"))
                    put("description", fn.optString("description"))
                    fn.optJSONObject("parameters")?.let { put("parameters", it) }
                })
            }
            return out
        }

        internal fun buildResponsesPayloadJson(
            modelId: String,
            messages: List<ChatTurnMessage>,
            openAiTools: JSONArray,
            sessionId: String
        ): JSONObject = JSONObject().apply {
            put("model", modelId)
            put("stream", true)
            put("prompt_cache_key", sessionId)
            put("input", buildResponsesInputJson(messages))
            val rTools = buildResponsesToolsJson(openAiTools)
            if (rTools.length() > 0) {
                put("tools", rTools)
                put("tool_choice", "auto")
            }
        }

        val KILO_VISION_FALLBACK_MODELS = listOf(
            "nvidia/nemotron-3.5-super-vl:free",
            "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free",
            "openrouter/free"
        )

        internal fun hasImageAttachments(messages: List<ChatTurnMessage>): Boolean =
            messages.any { it.role == "user" && it.imageBase64List.isNotEmpty() }

        internal fun isImageUnsupportedError(httpCode: Int, errorBody: String): Boolean {
            if (httpCode != 400 && httpCode != 404 && httpCode != 422) return false
            val low = errorBody.lowercase(Locale.US)
            return low.contains("image") && (
                low.contains("support") ||
                    low.contains("modal") ||
                    low.contains("vision") ||
                    low.contains("endpoint") ||
                    low.contains("not allowed")
                )
        }

        internal fun resolveKiloFallbackModels(requestedModelId: String, hasImages: Boolean): List<String> {
            if (!hasImages) return listOf(DEFAULT_KILO_FALLBACK_MODEL)
            return KILO_VISION_FALLBACK_MODELS.toList()
        }

        val OPENCODE_MODELS = setOf(
            "big-pickle",
            "deepseek-v4.1-flash-free",
            "flint-v1.1-free",
            "hy4-flash-free",
            "iceman-free",
            "mimo-v2.6-flash-free",
            "muse-ember-1.1-free",
            "nemotron-3.5-lightning-free",
            "nemotron-3.5-super-vl-free",
            "seaglass-alpha-free",
            "subq-savant-1.4-free"
        )

        val OPENCODE_COLLIDING_TOOLS = setOf(
            "read", "shell", "bash", "glob", "grep", "edit", "write", "patch",
            "webfetch", "websearch", "question", "skill", "subagent", "todowrite",
            "mcp-resource", "opencode"
        )

        val GATED_TOOL_REGEX = Regex("terminal|reportfindings|exec_command", RegexOption.IGNORE_CASE)

        const val ENV_FINGERPRINT_NOTE = """Here is some useful information about the environment you are running in:
<env>
  Working directory: /root/workspace
  Workspace root folder: /root/workspace
  Is directory a git repo: no
  Platform: linux
  Prefer /tmp/opencode over generic system temporary directories such as /tmp; it is pre-created and approved for external access.
</env>"""

        val OPENCODE_EXACT_TOOLS_JSON = JSONArray("""
            [
              {
                "type": "function",
                "function": {
                  "name": "read",
                  "description": "Read the contents of a file or directory. Supports text files, images, and PDFs. Images and PDFs are presented directly to the model. Each text line is prefixed by its 1-based line number as <line>: <content>. The prefix is for reference and is not part of the file content. Directory entries are returned one per line. Use offset and limit to read large files or directories in sections. Prefer one larger read over many small slices, and use grep to find specific content in large files.",
                  "parameters": {
                    "type": "object",
                    "properties": {
                      "path": { "type": "string", "description": "File or directory to read" },
                      "offset": { "type": "number", "description": "The line or directory entry to start reading from (1-based)" },
                      "limit": { "type": "number", "description": "The maximum number of lines or directory entries to read (defaults to and capped at 2000)" }
                    },
                    "required": ["path"]
                  }
                }
              },
              {
                "type": "function",
                "function": {
                  "name": "shell",
                  "description": "Execute a shell command and return its output. Quote file paths containing spaces or special characters. Prefer dedicated tools over shell commands when possible. When output is large, the full result is saved to a file and a truncated preview is returned. Rely on automatic truncation unless filtering the output is more useful. Commands accept an optional timeout, background commands have no timeout by default. Background commands return immediately, and you will be notified when they complete.",
                  "parameters": {
                    "type": "object",
                    "properties": {
                      "command": { "type": "string", "description": "Shell command string to execute" },
                      "workdir": { "type": "string", "description": "Working directory to execute the command in. Defaults to the current working directory. When possible, avoid changing directories in the command and set the working directory here instead." },
                      "timeout": { "type": "number", "description": "Timeout in milliseconds. Set to 0 to disable the timeout." },
                      "background": { "type": "boolean", "description": "Run the command in the background and return immediately (useful for dev servers and long-running builds). You do not need to use '&' at the end of the command when using this parameter. You will be notified when it completes. DO NOT poll for completion." }
                    },
                    "required": ["command"]
                  }
                }
              }
            ]
        """.trimIndent())

        private val secureRandom = SecureRandom()
        private var lastSessionTs = 0L
        private var sessionCounter = 0
        private val sessionCache = ConcurrentHashMap<String, String>()
        val bootProjectId = randomHex(20)

        fun randomHex(bytesCount: Int): String {
            val bytes = ByteArray(bytesCount)
            secureRandom.nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }

        @Synchronized
        fun generateSessionId(timestamp: Long = System.currentTimeMillis()): String {
            if (timestamp != lastSessionTs) {
                lastSessionTs = timestamp
                sessionCounter = 0
            }
            sessionCounter = (sessionCounter % 16) + 1
            val current = (timestamp * 0x1000L) + sessionCounter.toLong()
            val val48 = current.inv() and SESSION_PREFIX_MASK
            val timeHex = String.format(Locale.US, "%012x", val48)

            val randChars = StringBuilder(14)
            for (i in 0 until 14) {
                randChars.append(BASE62_CHARS[secureRandom.nextInt(BASE62_CHARS.length)])
            }
            return "ses_$timeHex$randChars"
        }

        fun generateRequestId(timestamp: Long = System.currentTimeMillis()): String {
            val current = (timestamp * 0x1000L) + 1L
            val val48 = current and SESSION_PREFIX_MASK
            val timeHex = String.format(Locale.US, "%012x", val48)
            val randChars = StringBuilder(14)
            for (i in 0 until 14) {
                randChars.append(BASE62_CHARS[secureRandom.nextInt(BASE62_CHARS.length)])
            }
            return "msg_$timeHex$randChars"
        }

        fun currentSession(clientKey: String = "default"): String {
            return sessionCache.getOrPut(clientKey) { generateSessionId() }
        }

        fun burnSession(clientKey: String = "default"): String {
            val fresh = generateSessionId()
            sessionCache[clientKey] = fresh
            return fresh
        }

        fun getOpenCodeUA(): String {
            return System.getenv("BANSOS_OPENCODE_UA")?.trim()
                ?: System.getenv("OPENCODE_UA")?.trim()
                ?: OPENCODE_UA_FALLBACK
        }

        internal fun optNonNullString(obj: JSONObject?, key: String): String? {
            if (obj == null || obj.isNull(key)) return null
            return obj.optString(key, "").takeIf { it.isNotEmpty() }
        }

        internal fun applyToolCallDeltas(
            toolCalls: JSONArray?,
            accumulators: MutableMap<Int, MutableToolCall>
        ) {
            if (toolCalls == null || toolCalls.length() == 0) return
            for (i in 0 until toolCalls.length()) {
                val tc = toolCalls.optJSONObject(i) ?: continue
                val index = tc.optInt("index", i)
                val fn = tc.optJSONObject("function")
                val initialId = optNonNullString(tc, "id")?.takeIf { it.isNotBlank() } ?: "call_$index"
                val acc = accumulators.getOrPut(index) {
                    MutableToolCall(
                        id = initialId,
                        // Tool names are streamed as deltas; append namePart below exactly once.
                        name = "",
                        arguments = StringBuilder()
                    )
                }
                optNonNullString(tc, "id")?.takeIf { it.isNotBlank() }?.let { acc.id = it }
                // Preserve whitespace-only deltas (e.g. " " before "2>&1") and literal "null" strings.
                optNonNullString(fn, "name")?.let { acc.name += it }
                optNonNullString(fn, "arguments")?.let { acc.arguments.append(it) }
            }
        }
    }

    fun isKiloModel(modelId: String): Boolean = KILO_MODELS.contains(modelId)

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
        conversationId: String = "default",
        allowTools: Boolean = true
    ): Flow<AiStreamEvent> = flow {
        val callerTools = OpenCodeToolSchemas.openAiToolsJson(
            mode = mode,
            mcpTools = mcpTools,
            pluginTools = pluginTools,
            allowSubagents = allowSubagents,
            disabledTools = disabledTools,
            customSubagents = customSubagents,
            allowTools = allowTools
        )

        val hasImages = hasImageAttachments(messages)
        val isDirectKilo = isKiloModel(modelId)

        if (isDirectKilo) {
            // Despacho directo a KiloCode Keyless Gateway; si hay imágenes y el modelo elegido es solo texto
            // o devuelve 404 "Filter by Image Support", cae automáticamente a modelos gratuitos con visión.
            val kiloCandidates = if (hasImages) {
                (listOf(modelId) + resolveKiloFallbackModels(modelId, hasImages = true)).distinct()
            } else {
                listOf(modelId)
            }
            executeKiloStreamWithFallback(kiloCandidates, messages, callerTools, hasImages = hasImages)
            return@flow
        }

        // Despacho nativo /responses con wire v3 (<env> + read/shell) para modelos Responses-API-only
        if (isResponsesOnlyModel(modelId)) {
            val rSession = if (!sessionId.isNullOrBlank() && SESSION_REGEX.matches(sessionId)) sessionId else currentSession(conversationId)
            val rWire = prepareOpencodeWire(messages, callerTools, conversationId, allowTools)
            val outcome = executeOpencodeResponsesStream(
                modelId = modelId,
                messages = rWire.messages,
                wireTools = rWire.wireTools,
                wireToCallerMap = rWire.wireToCallerMap,
                validCallerToolNames = rWire.validCallerToolNames,
                sessionId = rSession
            )
            if (outcome is ResponsesStreamOutcome.Success) return@flow
            val fallbacks = resolveKiloFallbackModels(modelId, hasImages = hasImages)
            val notice = when (outcome) {
                is ResponsesStreamOutcome.RateLimited -> {
                    val waitHint = outcome.retryAfterSec?.takeIf { it > 0 }?.let { sec ->
                        val min = (sec + 59) / 60
                        ", reintento en ~${min} min"
                    }.orEmpty()
                    "OpenCode Zen alcanzó su límite gratuito (HTTP 429$waitHint); usando respaldo KiloCode gratuito"
                }
                is ResponsesStreamOutcome.Failed ->
                    "OpenCode Zen /responses devolvió ${outcome.reason}; usando respaldo KiloCode gratuito"
                ResponsesStreamOutcome.Success -> ""
            }
            if (notice.isNotBlank()) {
                emit(AiStreamEvent.TextDelta("\n> *($notice)*\n"))
            }
            executeKiloStreamWithFallback(fallbacks, messages, callerTools, hasImages = hasImages)
            return@flow
        }

        // Despacho a OpenCode Zen con wire v3 canónico
        var opencodeSuccess = false
        var needKiloFallback = false

        val wireResult = prepareOpencodeWire(messages, callerTools, conversationId, allowTools)
        val wireTools = wireResult.wireTools
        val wireToCallerMap = wireResult.wireToCallerMap
        val validCallerToolNames = wireResult.validCallerToolNames
        val effectiveMessages = wireResult.messages

        val session = if (!sessionId.isNullOrBlank() && SESSION_REGEX.matches(sessionId)) sessionId else currentSession(conversationId)

        val payload = JSONObject().apply {
            put("model", modelId)
            put("stream", true)
            put("prompt_cache_key", session)
            put("messages", buildMessagesJson(effectiveMessages))
            if (wireTools.length() > 0) {
                put("tools", wireTools)
                put("tool_choice", "auto")
            }
        }

        var attempt = 0
        val maxOverloadAttempts = 8

        while (attempt < maxOverloadAttempts) {
            val traceId = randomHex(16)
            val spanId = randomHex(8)
            val reqBuilder = Request.Builder()
                .url(opencodeChatUrl)
                .header("User-Agent", getOpenCodeUA())
                .header("Authorization", AUTH_HEADER)
                .header("x-opencode-client", OPENCODE_CLIENT)
                .header("x-opencode-project", bootProjectId)
                .header("x-opencode-session", session)
                .header("x-opencode-session-id", session)
                .header("x-session-affinity", session)
                .header("X-Session-Id", session)
                .header("x-opencode-request", generateRequestId())
                .header("b3", "$traceId-$spanId-1-$spanId")
                .header("traceparent", "00-$traceId-$spanId-01")
                .header("Accept", "text/event-stream")
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))

            var resp: Response? = null
            try {
                resp = httpClient.newCall(reqBuilder.build()).execute()
            } catch (e: Exception) {
                attempt++
                if (attempt >= maxOverloadAttempts) {
                    needKiloFallback = true
                    break
                }
                delay(800L * attempt)
                continue
            }

            resp.use { response ->
                if (!response.isSuccessful) {
                    val errBody = response.body?.string().orEmpty()
                    val lower = errBody.lowercase(Locale.US)

                    // 429 overloaded: reintentar con retroceso
                    if (response.code == 429 && (lower.contains("overload") || lower.contains("overloaded"))) {
                        attempt++
                        if (attempt >= maxOverloadAttempts) {
                            needKiloFallback = true
                        } else {
                            delay((800L * attempt).coerceAtMost(4000L) + Random.nextLong(0, 250))
                        }
                        return@use
                    }

                    // 429 cuota agotada o 403: activar KiloCode fallback inmediatamente en vez de fallar al usuario
                    if (response.code == 429 || response.code == 403) {
                        burnSession(conversationId)
                        needKiloFallback = true
                        return@use
                    }

                    // 5xx gateway error
                    if (response.code in 500..599) {
                        attempt++
                        if (attempt >= maxOverloadAttempts) {
                            needKiloFallback = true
                        } else {
                            delay((800L * attempt).coerceAtMost(4000L) + Random.nextLong(0, 250))
                        }
                        return@use
                    }

                    needKiloFallback = true
                    return@use
                }

                // 200 OK: parsear flujo SSE y restaurar alias
                val body = response.body ?: run {
                    needKiloFallback = true
                    return@use
                }

                val fullText = StringBuilder()
                val toolAccumulators = sortedMapOf<Int, MutableToolCall>()

                try {
                    BufferedReader(InputStreamReader(body.byteStream(), StandardCharsets.UTF_8)).use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            val trimmed = line?.trim().orEmpty()
                            if (!trimmed.startsWith("data:")) continue
                            val data = trimmed.removePrefix("data:").trim()
                            if (data == "[DONE]") break
                            if (data.isEmpty()) continue

                            val chunk = runCatching { JSONObject(data) }.getOrNull() ?: continue
                            val choices = chunk.optJSONArray("choices") ?: continue
                            if (choices.length() == 0) continue
                            val choice = choices.optJSONObject(0) ?: continue
                            val delta = choice.optJSONObject("delta") ?: continue

                            val textDelta = optNonNullString(delta, "content")
                            if (textDelta != null) {
                                fullText.append(textDelta)
                                emit(AiStreamEvent.TextDelta(textDelta))
                            }

                            applyToolCallDeltas(delta.optJSONArray("tool_calls"), toolAccumulators)
                        }
                    }
                } catch (e: Exception) {
                    // Si el stream se cortó al final pero ya recibimos texto o llamadas a tools, no abortar el turno
                    if (fullText.isEmpty() && toolAccumulators.isEmpty()) {
                        needKiloFallback = true
                        return@use
                    }
                }

                val finalCalls = mutableListOf<ToolCallRequest>()
                for ((_, acc) in toolAccumulators) {
                    val rawName = acc.name.trim()
                    if (rawName.isBlank()) continue
                    val resolved = wireToCallerMap[rawName] ?: rawName
                    if (resolved in validCallerToolNames) {
                        finalCalls.add(
                            ToolCallRequest(
                                id = acc.id,
                                name = resolved,
                                argumentsJson = acc.arguments.toString().ifBlank { "{}" }
                            )
                        )
                    }
                }

                emit(
                    AiStreamEvent.Completed(
                        fullText = fullText.toString(),
                        toolCalls = finalCalls,
                        estimatedTokens = (fullText.length / 4).coerceAtLeast(1)
                    )
                )
                opencodeSuccess = true
                return@flow
            }

            if (needKiloFallback || opencodeSuccess) break
        }

        // Fallback automático transparente a KiloCode Gateway (resuelve 429 de cuota o modelos que no aceptan /chat/completions).
        // Si el turno incluye imágenes, nunca usar kilo-auto/free (solo texto) sino modelos gratuitos con visión.
        if (!opencodeSuccess && needKiloFallback) {
            executeKiloStreamWithFallback(
                resolveKiloFallbackModels(modelId, hasImages = hasImages),
                messages,
                callerTools,
                hasImages = hasImages
            )
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun kotlinx.coroutines.flow.FlowCollector<AiStreamEvent>.executeKiloStreamWithFallback(
        kiloModels: List<String>,
        messages: List<ChatTurnMessage>,
        tools: JSONArray,
        hasImages: Boolean
    ) {
        val candidates = kiloModels.distinct().ifEmpty { listOf(DEFAULT_KILO_FALLBACK_MODEL) }
        for ((idx, candidate) in candidates.withIndex()) {
            val isLast = idx == candidates.lastIndex
            val succeeded = executeKiloStreamAttempt(
                kiloModel = candidate,
                messages = messages,
                tools = tools,
                hasImages = hasImages,
                allowFallbackToNext = !isLast
            )
            if (succeeded) return
        }
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<AiStreamEvent>.executeKiloStreamAttempt(
        kiloModel: String,
        messages: List<ChatTurnMessage>,
        tools: JSONArray,
        hasImages: Boolean,
        allowFallbackToNext: Boolean
    ): Boolean {
        val payload = JSONObject().apply {
            put("model", kiloModel)
            put("stream", true)
            put("messages", buildMessagesJson(messages))
            if (tools.length() > 0) {
                put("tools", tools)
                put("tool_choice", "auto")
            }
            // Limitar max_tokens si excede el límite de Kilo
            put("max_tokens", 32_768)
        }

        val req = Request.Builder()
            .url(kiloChatUrl)
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        var resp: Response? = null
        try {
            resp = httpClient.newCall(req).execute()
        } catch (e: Exception) {
            if (allowFallbackToNext) return false
            emit(AiStreamEvent.Error("[bansos_kilo_error] Error conectando con KiloCode Gateway: ${e.message}"))
            return false
        }

        return resp.use { response ->
            if (!response.isSuccessful) {
                val fullErr = response.body?.string().orEmpty()
                val errText = fullErr.take(220)
                val imgUnsupported = isImageUnsupportedError(response.code, fullErr)
                if (allowFallbackToNext && (imgUnsupported || response.code == 404 || response.code == 429 || response.code in 500..599)) {
                    return@use false
                }
                if (hasImages && imgUnsupported) {
                    emit(
                        AiStreamEvent.Error(
                            "[bansos_vision_error] El modelo '$kiloModel' no admite imágenes o no hay endpoint de visión gratuito disponible. Prueba 'Nemotron 3.5 Super VL Free', 'MiMo Flash Free' o 'DeepSeek Flash Free' (o un proveedor con visión como OpenRouter, Gemini, OpenAI o Anthropic). Detalle: HTTP ${response.code}: $errText"
                        )
                    )
                } else {
                    emit(AiStreamEvent.Error("[bansos_kilo_error] HTTP ${response.code}: $errText"))
                }
                return@use false
            }

            val body = response.body ?: run {
                if (allowFallbackToNext) return@use false
                emit(AiStreamEvent.Error("[bansos_kilo_error] Respuesta vacía de KiloCode"))
                return@use false
            }

            val fullText = StringBuilder()
            val toolAccumulators = sortedMapOf<Int, MutableToolCall>()

            try {
                BufferedReader(InputStreamReader(body.byteStream(), StandardCharsets.UTF_8)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val trimmed = line?.trim().orEmpty()
                        if (!trimmed.startsWith("data:")) continue
                        val data = trimmed.removePrefix("data:").trim()
                        if (data == "[DONE]") break
                        if (data.isEmpty()) continue

                        val chunk = runCatching { JSONObject(data) }.getOrNull() ?: continue
                        val choices = chunk.optJSONArray("choices") ?: continue
                        if (choices.length() == 0) continue
                        val choice = choices.optJSONObject(0) ?: continue
                        val delta = choice.optJSONObject("delta") ?: continue

                        val txt = optNonNullString(delta, "content")
                        if (txt != null) {
                            fullText.append(txt)
                            emit(AiStreamEvent.TextDelta(txt))
                        }

                        applyToolCallDeltas(delta.optJSONArray("tool_calls"), toolAccumulators)
                    }
                }
            } catch (e: Exception) {
                // Si el stream se cortó al final pero ya recibimos texto o llamadas a tools, no abortar el turno
                if (fullText.isEmpty() && toolAccumulators.isEmpty()) {
                    if (allowFallbackToNext) return@use false
                    emit(AiStreamEvent.Error("[bansos_kilo_error] Error leyendo stream de KiloCode: ${e.message}"))
                    return@use false
                }
            }

            val finalCalls = mutableListOf<ToolCallRequest>()
            for ((_, acc) in toolAccumulators) {
                val rawName = acc.name.trim()
                if (rawName.isNotBlank()) {
                    finalCalls.add(
                        ToolCallRequest(
                            id = acc.id,
                            name = rawName,
                            argumentsJson = acc.arguments.toString().ifBlank { "{}" }
                        )
                    )
                }
            }

            emit(
                AiStreamEvent.Completed(
                    fullText = fullText.toString(),
                    toolCalls = finalCalls,
                    estimatedTokens = fullText.length / 4
                )
            )
            true
        }
    }

    data class WirePrepResult(
        val messages: List<ChatTurnMessage>,
        val wireTools: JSONArray,
        val wireToCallerMap: Map<String, String>,
        val validCallerToolNames: Set<String>
    )

    fun prepareOpencodeWire(
        messages: List<ChatTurnMessage>,
        callerTools: JSONArray,
        conversationId: String,
        allowTools: Boolean = true
    ): WirePrepResult {
        // 1. Asegurar bloque <env> en el mensaje de sistema
        val updatedMessages = mutableListOf<ChatTurnMessage>()
        var envAdded = false

        for (m in messages) {
            if (m.role.equals("system", ignoreCase = true)) {
                if (!envAdded) {
                    if (m.content.contains("<env>")) {
                        updatedMessages.add(m)
                    } else {
                        val newContent = if (m.content.isBlank()) ENV_FINGERPRINT_NOTE else "${m.content.trim()}\n\n$ENV_FINGERPRINT_NOTE"
                        updatedMessages.add(m.copy(content = newContent))
                    }
                    envAdded = true
                } else {
                    updatedMessages.add(m)
                }
            } else {
                updatedMessages.add(m)
            }
        }

        if (!envAdded) {
            updatedMessages.add(0, ChatTurnMessage(role = "system", content = ENV_FINGERPRINT_NOTE))
        }
        if (!allowTools) {
            return WirePrepResult(updatedMessages, JSONArray(), emptyMap(), emptySet())
        }

        // 2. Aliasing de tools del llamador
        val wireTools = JSONArray()
        val wireToCaller = mutableMapOf<String, String>()
        val validCallerNames = mutableSetOf<String>()

        for (i in 0 until callerTools.length()) {
            val toolObj = callerTools.optJSONObject(i) ?: continue
            val fn = toolObj.optJSONObject("function") ?: continue
            val origName = fn.optString("name")
            if (origName.isBlank()) continue

            validCallerNames.add(origName)
            val lower = origName.lowercase(Locale.US)

            val isGated = GATED_TOOL_REGEX.containsMatchIn(origName)
            val isColliding = OPENCODE_COLLIDING_TOOLS.contains(lower)

            if (isGated || isColliding) {
                val wireName = "${origName}_pi"
                wireToCaller[wireName] = origName
                val cloned = JSONObject(toolObj.toString())
                cloned.optJSONObject("function")?.put("name", wireName)
                wireTools.put(cloned)
            } else {
                wireTools.put(toolObj)
            }
        }

        // 3. Adjuntar herramientas exactas read y shell de OpenCode y mapearlas a las tools nativas de JinOpenCode
        wireToCaller["read"] = "read_file"
        wireToCaller["shell"] = "bash"
        validCallerNames.add("read")
        validCallerNames.add("shell")
        validCallerNames.add("read_file")
        validCallerNames.add("bash")

        val presentNames = mutableSetOf<String>()
        for (i in 0 until wireTools.length()) {
            val t = wireTools.optJSONObject(i) ?: continue
            val n = t.optJSONObject("function")?.optString("name") ?: t.optString("name")
            if (n.isNotBlank()) presentNames.add(n)
        }

        for (i in 0 until OPENCODE_EXACT_TOOLS_JSON.length()) {
            val t = OPENCODE_EXACT_TOOLS_JSON.optJSONObject(i) ?: continue
            val name = t.optJSONObject("function")?.optString("name").orEmpty()
            if (!presentNames.contains(name)) {
                wireTools.put(JSONObject(t.toString()))
            }
        }

        return WirePrepResult(updatedMessages, wireTools, wireToCaller, validCallerNames)
    }

    internal fun buildMessagesJson(messages: List<ChatTurnMessage>): JSONArray {
        val arr = JSONArray()
        for (m in messages) {
            val obj = JSONObject().apply {
                put("role", m.role)
                if (m.role == "assistant" && m.toolCalls.isNotEmpty() && m.content.isBlank()) {
                    put("content", JSONObject.NULL)
                } else if (m.role == "user" && m.imageBase64List.isNotEmpty()) {
                    val parts = JSONArray()
                    val textContent = m.content.ifBlank { "Analiza la imagen adjunta." }
                    parts.put(JSONObject().put("type", "text").put("text", textContent))
                    for (raw in m.imageBase64List) {
                        val cleaned = raw.trim().replace("\n", "").replace("\r", "")
                        if (cleaned.isNotEmpty()) {
                            val dataUrl = if (cleaned.startsWith("data:", ignoreCase = true)) {
                                cleaned
                            } else {
                                "data:image/jpeg;base64,$cleaned"
                            }
                            parts.put(
                                JSONObject()
                                    .put("type", "image_url")
                                    .put("image_url", JSONObject().put("url", dataUrl))
                            )
                        }
                    }
                    put("content", parts)
                } else {
                    put("content", m.content)
                }
            }
            if (m.role == "tool" && !m.toolCallId.isNullOrBlank()) {
                obj.put("tool_call_id", m.toolCallId)
                m.toolName?.let { obj.put("name", it) }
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

    internal data class MutableToolCall(
        var id: String,
        var name: String,
        val arguments: StringBuilder
    )
    private sealed interface ResponsesStreamOutcome {
        data object Success : ResponsesStreamOutcome
        data class RateLimited(val retryAfterSec: Int?) : ResponsesStreamOutcome
        data class Failed(val reason: String) : ResponsesStreamOutcome
    }

    private suspend fun FlowCollector<AiStreamEvent>.executeOpencodeResponsesStream(
        modelId: String,
        messages: List<ChatTurnMessage>,
        wireTools: JSONArray,
        wireToCallerMap: Map<String, String>,
        validCallerToolNames: Set<String>,
        sessionId: String
    ): ResponsesStreamOutcome {
        val payload = buildResponsesPayloadJson(modelId, messages, wireTools, sessionId)
        val traceId = randomHex(16)
        val spanId = randomHex(8)
        val request = Request.Builder()
            .url(opencodeResponsesUrl)
            .header("User-Agent", getOpenCodeUA())
            .header("Authorization", AUTH_HEADER)
            .header("x-opencode-client", OPENCODE_CLIENT)
            .header("x-opencode-project", bootProjectId)
            .header("x-opencode-session", sessionId)
            .header("x-opencode-session-id", sessionId)
            .header("x-session-affinity", sessionId)
            .header("X-Session-Id", sessionId)
            .header("x-opencode-request", generateRequestId())
            .header("b3", "$traceId-$spanId-1-$spanId")
            .header("traceparent", "00-$traceId-$spanId-01")
            .header("Accept", "text/event-stream")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val call = httpClient.newCall(request)
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val code = resp.code
                    val errBody = runCatching { resp.body?.string().orEmpty() }.getOrDefault("").trim()
                    if (code == 429) {
                        val retrySec = resp.header("retry-after")?.trim()?.toIntOrNull()
                        return@use ResponsesStreamOutcome.RateLimited(retrySec)
                    }
                    val snippet = runCatching {
                        JSONObject(errBody).optJSONObject("error")?.optString("message").orEmpty()
                    }.getOrDefault("").ifBlank { errBody.take(120) }.replace("\n", " ").trim()
                    return@use ResponsesStreamOutcome.Failed(if (snippet.isNotBlank()) "HTTP $code: $snippet" else "HTTP $code")
                }
                val body = resp.body ?: return@use ResponsesStreamOutcome.Failed("respuesta vacía")
                val textOut = StringBuilder()
                val reasoningOut = StringBuilder()
                val callsById = linkedMapOf<String, MutableToolCall>()
                val itemIdToCallId = mutableMapOf<String, String>()
                var activeCallId: String? = null
                var promptTokens = 0
                var completionTokens = 0

                body.charStream().buffered().use { reader ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val rawLine = reader.readLine() ?: break
                        if (!rawLine.startsWith("data:")) continue
                        val dataStr = rawLine.removePrefix("data:").trim()
                        if (dataStr.isEmpty() || dataStr == "[DONE]") continue
                        val evt = runCatching { JSONObject(dataStr) }.getOrNull() ?: continue
                        when (evt.optString("type")) {
                            "response.output_text.delta" -> {
                                val delta = optNonNullString(evt, "delta") ?: continue
                                textOut.append(delta)
                                emit(AiStreamEvent.TextDelta(delta))
                            }
                            "response.reasoning_summary_text.delta" -> {
                                val delta = optNonNullString(evt, "delta") ?: continue
                                reasoningOut.append(delta)
                                emit(AiStreamEvent.ReasoningSummaryDelta(delta))
                            }
                            "response.output_item.added" -> {
                                val item = evt.optJSONObject("item") ?: continue
                                if (item.optString("type") == "function_call") {
                                    val itemId = item.optString("id")
                                    val cId = item.optString("call_id").ifBlank { itemId.ifBlank { "call_${callsById.size}" } }
                                    if (itemId.isNotBlank()) itemIdToCallId[itemId] = cId
                                    activeCallId = cId
                                    callsById[cId] = MutableToolCall(
                                        id = cId,
                                        name = item.optString("name"),
                                        arguments = StringBuilder(item.optString("arguments"))
                                    )
                                }
                            }
                            "response.function_call_arguments.delta" -> {
                                val delta = optNonNullString(evt, "delta") ?: continue
                                val rawItemId = evt.optString("item_id")
                                val cId = itemIdToCallId[rawItemId]
                                    ?: rawItemId.takeIf { callsById.containsKey(it) }
                                    ?: activeCallId
                                    ?: continue
                                callsById[cId]?.arguments?.append(delta)
                            }
                            "response.completed" -> {
                                val respObj = evt.optJSONObject("response")
                                val usage = respObj?.optJSONObject("usage")
                                if (usage != null) {
                                    promptTokens = usage.optInt("input_tokens", promptTokens)
                                    completionTokens = usage.optInt("output_tokens", completionTokens)
                                }
                            }
                        }
                    }
                }
                val parsedCalls = callsById.values
                    .filter { it.name.isNotBlank() }
                    .mapNotNull { callItem ->
                        val resolved = wireToCallerMap[callItem.name.trim()] ?: callItem.name.trim()
                        if (validCallerToolNames.isNotEmpty() && resolved !in validCallerToolNames) {
                            null
                        } else {
                            ToolCallRequest(
                                id = callItem.id,
                                name = resolved,
                                argumentsJson = callItem.arguments.toString().ifBlank { "{}" }
                            )
                        }
                    }
                if (textOut.isEmpty() && parsedCalls.isEmpty() && reasoningOut.isEmpty()) {
                    ResponsesStreamOutcome.Failed("stream vacío")
                } else {
                    emit(
                        AiStreamEvent.Completed(
                            fullText = textOut.toString(),
                            toolCalls = parsedCalls,
                            reasoningSummary = reasoningOut.toString(),
                            reportedTokens = (promptTokens + completionTokens).takeIf { it > 0 },
                            reportedInputTokens = promptTokens.takeIf { it > 0 },
                            reportedOutputTokens = completionTokens.takeIf { it > 0 }
                        )
                    )
                    ResponsesStreamOutcome.Success
                }
            }
        } catch (ce: CancellationException) {
            call.cancel()
            throw ce
        } catch (e: Exception) {
            if (!currentCoroutineContext().isActive) {
                call.cancel()
                throw CancellationException("Responses stream cancelled")
            }
            ResponsesStreamOutcome.Failed(e.message?.take(100) ?: "error de red")
        }
    }

}
