package dev.jin.coder.ai

import dev.jin.coder.agent.CustomAgentSpec
import dev.jin.coder.agent.PluginDiscoveredTool
import dev.jin.coder.data.AgentMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import dev.jin.coder.egress.ProxyRouterHolder
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.util.UUID

class OpenAiCompatibleClient(
    private val httpClient: OkHttpClient = ProxyRouterHolder.buildDynamicClient(
        connectTimeoutSec = 25L,
        readTimeoutSec = 90L
    )
) {
    fun streamChat(
        provider: OpenCodeProvider,
        modelId: String,
        apiKey: String?,
        customBaseUrl: String?,
        mode: AgentMode,
        messages: List<ChatTurnMessage>,
        mcpTools: List<McpDiscoveredTool> = emptyList(),
        pluginTools: List<PluginDiscoveredTool> = emptyList(),
        allowSubagents: Boolean = true,
        disabledTools: Set<String> = emptySet(),
        contextTokens: Int = 128_000,
        customSubagents: List<CustomAgentSpec> = emptyList(),
        sessionId: String? = null,
        usesResponsesApi: Boolean = false,
        modelApiBaseUrl: String? = null,
        reasoningEffort: String = ModelReasoningEffort.AUTO,
        allowTools: Boolean = true,
        temperatureOverride: Float? = null,
        maxTokensOverride: Int? = null
    ): Flow<AiStreamEvent> = flow {
        if (provider.requiresApiKey && apiKey.isNullOrBlank()) {
            emit(
                AiStreamEvent.Error(
                    "${provider.name} requiere una API key. Configúrala en Modelos o elige un modelo gratuito de OpenCode Zen / Ollama."
                )
            )
            return@flow
        }

        val baseUrl = (
            customBaseUrl?.takeIf { it.isNotBlank() }
                ?: modelApiBaseUrl?.takeIf { it.isNotBlank() }
                ?: provider.defaultBaseUrl
            ).trimEnd('/')
        val isOpenCodeGateway = provider.id == "opencode_zen" || baseUrl.contains("opencode.ai", ignoreCase = true)
        val effectiveUsesResponses = usesResponsesApi ||
            (isOpenCodeGateway && (modelId.startsWith("muse-ember", ignoreCase = true) || modelId.startsWith("subq-savant", ignoreCase = true)))
        val endpoint = if (effectiveUsesResponses) "$baseUrl/responses" else "$baseUrl/chat/completions"

        val openAiTools = OpenCodeToolSchemas.openAiToolsJson(
            mode = mode,
            mcpTools = mcpTools,
            pluginTools = pluginTools,
            allowSubagents = allowSubagents,
            disabledTools = disabledTools,
            customSubagents = customSubagents,
            allowTools = allowTools
        )

        val normalizedEffort = ModelReasoningEffort.normalize(reasoningEffort)
        val payload = if (effectiveUsesResponses) {
            buildResponsesPayload(modelId, messages, openAiTools, normalizedEffort, temperatureOverride, maxTokensOverride)
        } else {
            buildChatCompletionsPayload(provider, modelId, messages, openAiTools, contextTokens, normalizedEffort, temperatureOverride, maxTokensOverride)
        }

        val resolvedAuthToken = when {
            provider.protocol == ProviderProtocol.GITHUB_COPILOT && !apiKey.isNullOrBlank() ->
                exchangeGithubCopilotToken(apiKey.trim()) ?: apiKey.trim()
            !apiKey.isNullOrBlank() -> apiKey.trim()
            isOpenCodeGateway -> "public"
            else -> null
        }

        val reqBuilder = Request.Builder()
            .url(endpoint)
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .header("User-Agent", if (isOpenCodeGateway) "opencode/2.6.3" else "OpenCode-Android/1.0")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))

        if (isOpenCodeGateway) {
            val cleanSession = sessionId?.takeIf { it.isNotBlank() } ?: "ses_android_default"
            reqBuilder.header("x-opencode-client", "cli")
            reqBuilder.header("x-opencode-session", cleanSession)
            reqBuilder.header("x-opencode-request", "req_${UUID.randomUUID().toString().replace("-", "").take(16)}")
        }
        if (!resolvedAuthToken.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $resolvedAuthToken")
        }
        if (provider.protocol == ProviderProtocol.GITHUB_COPILOT) {
            reqBuilder.header("Editor-Version", "vscode/1.99.0")
            reqBuilder.header("Editor-Plugin-Version", "copilot-chat/0.26.0")
            reqBuilder.header("Copilot-Integration-Id", "vscode-chat")
        }
        if (provider.id == "openrouter") {
            reqBuilder.header("HTTP-Referer", "https://opencode.ai")
            reqBuilder.header("X-Title", "OpenCode Android")
        }

        val fullText = StringBuilder()
        val reasoningSummary = StringBuilder()
        var reportedTokens: Int? = null
                var reportedInputTokens: Int? = null
                var reportedOutputTokens: Int? = null
        val toolAccumulators = sortedMapOf<Int, MutableToolCall>()
        val responsesToolCallsById = linkedMapOf<String, MutableToolCall>()

        try {
            httpClient.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    val errBody = response.body?.string().orEmpty()
                    val detail = extractErrorMessage(errBody)
                    val errMsg = if (detail != null) {
                        "HTTP ${response.code} (${provider.name}): $detail"
                    } else {
                        "HTTP ${response.code} desde ${provider.name}"
                    }
                    emit(AiStreamEvent.Error(errMsg))
                    return@flow
                }

                val body = response.body ?: run {
                    emit(AiStreamEvent.Error("Respuesta vacía del servidor"))
                    return@flow
                }

                val contentType = response.header("Content-Type").orEmpty()
                if (!contentType.contains("text/event-stream", ignoreCase = true)) {
                    val rawJson = body.string()
                    val json = JSONObject(rawJson)
                    val jsonError = json.optJSONObject("error")
                    if (jsonError != null) {
                        val codePart = jsonError.opt("code")?.toString()?.takeIf { it.isNotBlank() }?.let { "HTTP $it: " } ?: ""
                        val msg = jsonError.optString("message").ifBlank { rawJson.take(240) }
                        emit(AiStreamEvent.Error("${codePart}${msg}"))
                        return@flow
                    }
                    if (effectiveUsesResponses) {
                        val outputArr = json.optJSONArray("output") ?: JSONArray()
                        val parsedCalls = mutableListOf<ToolCallRequest>()
                        for (i in 0 until outputArr.length()) {
                            val item = outputArr.optJSONObject(i) ?: continue
                            when (item.optString("type")) {
                                "reasoning" -> {
                                    appendReasoningSummary(reasoningSummary, item.optJSONArray("summary"))
                                }
                                "message" -> {
                                    val contents = item.optJSONArray("content") ?: continue
                                    for (j in 0 until contents.length()) {
                                        val part = contents.optJSONObject(j) ?: continue
                                        val txt = part.optString("text")
                                        if (txt.isNotEmpty()) {
                                            fullText.append(txt)
                                            emit(AiStreamEvent.TextDelta(txt))
                                        }
                                    }
                                }
                                "function_call" -> {
                                    val name = item.optString("name")
                                    if (name.isNotBlank()) {
                                        parsedCalls.add(
                                            ToolCallRequest(
                                                id = item.optString("call_id").ifBlank { item.optString("id").ifBlank { "call_$i" } },
                                                name = name,
                                                argumentsJson = item.optString("arguments", "{}").ifBlank { "{}" }
                                            )
                                        )
                                    }
                                }
                            }
                        }
                        val uObj = json.optJSONObject("usage")
                        val tokens = uObj?.optInt("total_tokens", 0) ?: 0
                        val inTok = uObj?.optInt("prompt_tokens", 0)?.takeIf { it > 0 } ?: uObj?.optInt("input_tokens", 0)?.takeIf { it > 0 }
                        val outTok = uObj?.optInt("completion_tokens", 0)?.takeIf { it > 0 } ?: uObj?.optInt("output_tokens", 0)?.takeIf { it > 0 }
                        emit(AiStreamEvent.Completed(fullText.toString(), parsedCalls, tokens, reasoningSummary = reasoningSummary.toString(), reportedTokens = tokens.takeIf { it > 0 }, reportedInputTokens = inTok, reportedOutputTokens = outTok))
                        return@flow
                    } else {
                        val choice = json.optJSONArray("choices")?.optJSONObject(0)
                        val msgObj = choice?.optJSONObject("message")
                        val text = msgObj?.optString("content").orEmpty()
                        if (text.isNotEmpty()) {
                            fullText.append(text)
                            emit(AiStreamEvent.TextDelta(text))
                        }
                        val parsedCalls = parseNonStreamingToolCalls(msgObj?.optJSONArray("tool_calls"))
                        val summary = msgObj?.optString("reasoning_summary").orEmpty()
                        val uObj = json.optJSONObject("usage")
                        val tokens = uObj?.optInt("total_tokens", 0) ?: 0
                        val inTok = uObj?.optInt("prompt_tokens", 0)?.takeIf { it > 0 } ?: uObj?.optInt("input_tokens", 0)?.takeIf { it > 0 }
                        val outTok = uObj?.optInt("completion_tokens", 0)?.takeIf { it > 0 } ?: uObj?.optInt("output_tokens", 0)?.takeIf { it > 0 }
                        emit(AiStreamEvent.Completed(fullText.toString(), parsedCalls, tokens, reasoningSummary = summary, reportedTokens = tokens.takeIf { it > 0 }, reportedInputTokens = inTok, reportedOutputTokens = outTok))
                        return@flow
                    }
                }

                BufferedReader(InputStreamReader(body.byteStream())).use { reader ->
                    var line: String?
                    var sseStreamError: String? = null
                    while (reader.readLine().also { line = it } != null) {
                        val trimmed = line?.trim().orEmpty()
                        if (!trimmed.startsWith("data:")) continue
                        val data = trimmed.removePrefix("data:").trim()
                        if (data == "[DONE]") break
                        if (data.isEmpty()) continue

                        val parsedChunk = runCatching { JSONObject(data) }.getOrNull() ?: continue
                        val usageObj = parsedChunk.optJSONObject("usage")
                            ?: parsedChunk.optJSONObject("response")?.optJSONObject("usage")
                        usageObj?.let { u ->
                            u.optInt("total_tokens", 0).takeIf { it > 0 }?.let { reportedTokens = it }
                            val inTok = u.optInt("prompt_tokens", 0).takeIf { it > 0 }
                                ?: u.optInt("input_tokens", 0).takeIf { it > 0 }
                            val outTok = u.optInt("completion_tokens", 0).takeIf { it > 0 }
                                ?: u.optInt("output_tokens", 0).takeIf { it > 0 }
                            if (inTok != null) reportedInputTokens = inTok
                            if (outTok != null) reportedOutputTokens = outTok
                        }
                        val errObj = parsedChunk.optJSONObject("error")
                        if (errObj != null) {
                            val codePart = errObj.opt("code")?.toString()?.takeIf { it.isNotBlank() }?.let { "HTTP $it: " } ?: ""
                            val msg = errObj.optString("message").ifBlank { data.take(220) }
                            sseStreamError = "${codePart}${msg}"
                            break
                        }

                        if (effectiveUsesResponses) {
                            when (parsedChunk.optString("type")) {
                                "response.reasoning_summary_text.delta" -> {
                                    val delta = if (!parsedChunk.isNull("delta")) parsedChunk.optString("delta", "") else ""
                                    if (delta.isNotEmpty()) {
                                        reasoningSummary.append(delta)
                                        emit(AiStreamEvent.ReasoningSummaryDelta(delta))
                                    }
                                }
                                "response.output_text.delta" -> {
                                    val delta = if (!parsedChunk.isNull("delta")) parsedChunk.optString("delta", "") else ""
                                    if (delta.isNotEmpty()) {
                                        fullText.append(delta)
                                        emit(AiStreamEvent.TextDelta(delta))
                                    }
                                }
                                "response.output_item.added" -> {
                                    val item = parsedChunk.optJSONObject("item")
                                    if (item?.optString("type") == "function_call") {
                                        val itemKey = item.optString("id").ifBlank {
                                            "idx_${parsedChunk.optInt("output_index", responsesToolCallsById.size)}"
                                        }
                                        val acc = responsesToolCallsById.getOrPut(itemKey) { MutableToolCall() }
                                        item.optString("call_id").takeIf { it.isNotBlank() }?.let { acc.id = it }
                                        item.optString("name").takeIf { it.isNotBlank() }?.let { acc.name = it }
                                        item.optString("arguments").takeIf { it.isNotBlank() }?.let { acc.arguments = it }
                                    }
                                }
                                "response.function_call_arguments.delta" -> {
                                    val itemKey = parsedChunk.optString("item_id").ifBlank {
                                        "idx_${parsedChunk.optInt("output_index", 0)}"
                                    }
                                    val delta = if (!parsedChunk.isNull("delta")) parsedChunk.optString("delta", "") else ""
                                    if (delta.isNotEmpty()) {
                                        val acc = responsesToolCallsById.getOrPut(itemKey) { MutableToolCall() }
                                        acc.arguments += delta
                                    }
                                }
                                "response.output_item.done" -> {
                                    val item = parsedChunk.optJSONObject("item")
                                    if (item?.optString("type") == "reasoning" && reasoningSummary.isEmpty()) {
                                        appendReasoningSummary(reasoningSummary, item.optJSONArray("summary"))
                                        if (reasoningSummary.isNotEmpty()) {
                                            emit(AiStreamEvent.ReasoningSummaryDelta(reasoningSummary.toString()))
                                        }
                                    }
                                    if (item?.optString("type") == "function_call") {
                                        val itemKey = item.optString("id").ifBlank {
                                            "idx_${parsedChunk.optInt("output_index", responsesToolCallsById.size)}"
                                        }
                                        val acc = responsesToolCallsById.getOrPut(itemKey) { MutableToolCall() }
                                        item.optString("call_id").takeIf { it.isNotBlank() }?.let { acc.id = it }
                                        item.optString("name").takeIf { it.isNotBlank() }?.let { acc.name = it }
                                        item.optString("arguments").takeIf { it.isNotBlank() }?.let { acc.arguments = it }
                                    }
                                }
                                "response.failed" -> {
                                    val respErr = parsedChunk.optJSONObject("response")?.optJSONObject("error")
                                    val msg = respErr?.optString("message")?.takeIf { it.isNotBlank() }
                                        ?: "Error en respuesta streaming"
                                    sseStreamError = msg
                                    break
                                }
                                "error" -> {
                                    val msg = parsedChunk.optString("message").ifBlank { data.take(220) }
                                    sseStreamError = msg
                                    break
                                }
                            }
                        } else {
                            val choices = parsedChunk.optJSONArray("choices") ?: continue
                            if (choices.length() == 0) continue
                            val delta = choices.getJSONObject(0).optJSONObject("delta") ?: continue

                            val contentDelta = if (!delta.isNull("content")) delta.optString("content", "") else ""
                            if (contentDelta.isNotEmpty()) {
                                fullText.append(contentDelta)
                                emit(AiStreamEvent.TextDelta(contentDelta))
                            }
                            val summaryDelta = if (!delta.isNull("reasoning_summary")) delta.optString("reasoning_summary", "") else ""
                            if (summaryDelta.isNotEmpty()) {
                                reasoningSummary.append(summaryDelta)
                                emit(AiStreamEvent.ReasoningSummaryDelta(summaryDelta))
                            }

                            val tcDeltas = delta.optJSONArray("tool_calls")
                            if (tcDeltas != null) {
                                for (i in 0 until tcDeltas.length()) {
                                    val tc = tcDeltas.optJSONObject(i) ?: continue
                                    val index = tc.optInt("index", i)
                                    val acc = toolAccumulators.getOrPut(index) { MutableToolCall() }
                                    if (!tc.isNull("id")) {
                                        tc.optString("id", "").takeIf { it.isNotBlank() }?.let { acc.id = it }
                                    }
                                    val fn = tc.optJSONObject("function")
                                    if (fn != null) {
                                        if (!fn.isNull("name")) {
                                            fn.optString("name", "").takeIf { it.isNotEmpty() }?.let { acc.name += it }
                                        }
                                        if (!fn.isNull("arguments")) {
                                            fn.optString("arguments", "").takeIf { it.isNotEmpty() }?.let { acc.arguments += it }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (sseStreamError != null) {
                        emit(AiStreamEvent.Error(sseStreamError))
                        return@flow
                    }
                }
            }

            val rawCallList = if (effectiveUsesResponses) {
                responsesToolCallsById.values.toList()
            } else {
                toolAccumulators.values.toList()
            }
            val toolCalls = rawCallList
                .filter { it.name.isNotBlank() }
                .mapIndexed { idx, acc ->
                    ToolCallRequest(
                        id = acc.id.ifBlank { "call_${System.currentTimeMillis()}_$idx" },
                        name = acc.name,
                        argumentsJson = acc.arguments.ifBlank { "{}" }
                    )
                }

            emit(
                AiStreamEvent.Completed(
                    fullText = fullText.toString(),
                    toolCalls = toolCalls,
                    estimatedTokens = (fullText.length / 4),
                    reasoningSummary = reasoningSummary.toString(),
                    reportedTokens = reportedTokens,
                    reportedInputTokens = reportedInputTokens,
                    reportedOutputTokens = reportedOutputTokens
                )
            )
        } catch (ioe: IOException) {
            emit(AiStreamEvent.Error("${ioe.javaClass.simpleName}: ${ioe.message ?: ioe.localizedMessage ?: "error de red/TLS"}"))
        }
    }.flowOn(Dispatchers.IO)

    internal fun buildChatCompletionsPayload(
        provider: OpenCodeProvider,
        modelId: String,
        messages: List<ChatTurnMessage>,
        openAiTools: JSONArray,
        contextTokens: Int,
        reasoningEffort: String,
        temperatureOverride: Float? = null,
        maxTokensOverride: Int? = null
    ): JSONObject {
        val messagesJson = JSONArray()
        for (msg in messages) {
            val obj = JSONObject().apply {
                put("role", msg.role)
                if (msg.role == "user" && msg.imageBase64List.isNotEmpty()) {
                    val parts = JSONArray()
                    parts.put(JSONObject().put("type", "text").put("text", msg.content))
                    msg.imageBase64List.forEach { b64 ->
                        parts.put(
                            JSONObject().apply {
                                put("type", "image_url")
                                put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                            }
                        )
                    }
                    put("content", parts)
                } else {
                    put("content", msg.content)
                }
                if (msg.role == "tool" && msg.toolCallId != null) {
                    put("tool_call_id", msg.toolCallId)
                    msg.toolName?.let { put("name", it) }
                }
                if (msg.role == "assistant" && msg.toolCalls.isNotEmpty()) {
                    val tcArray = JSONArray()
                    msg.toolCalls.forEach { tc ->
                        tcArray.put(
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
                    put("tool_calls", tcArray)
                }
            }
            messagesJson.put(obj)
        }

        return JSONObject().apply {
            put("model", modelId)
            put("messages", messagesJson)
            put("stream", true)
            if (openAiTools.length() > 0) {
                put("tools", openAiTools)
                put("tool_choice", "auto")
            }
            if (reasoningEffort != ModelReasoningEffort.AUTO && provider.id != "ollama") {
                put("reasoning_effort", reasoningEffort)
            }
            if (temperatureOverride != null) {
                put("temperature", temperatureOverride.coerceIn(0f, 2f).toDouble())
            }
            if (maxTokensOverride != null && maxTokensOverride >= 256) {
                put("max_tokens", maxTokensOverride.coerceIn(256, 131_072))
            }
            if (provider.id == "ollama") {
                put("options", JSONObject().put("num_ctx", contextTokens.coerceIn(4_096, 262_144)))
            }
        }
    }

    internal fun buildResponsesPayload(
        modelId: String,
        messages: List<ChatTurnMessage>,
        openAiTools: JSONArray,
        reasoningEffort: String,
        temperatureOverride: Float? = null,
        maxTokensOverride: Int? = null
    ): JSONObject {
        val systemInstructions = messages.filter { it.role == "system" }.joinToString("\n") { it.content }
        val inputItems = JSONArray()
        for (msg in messages) {
            when (msg.role) {
                "system" -> continue
                "tool" -> {
                    if (!msg.toolCallId.isNullOrBlank()) {
                        inputItems.put(
                            JSONObject().apply {
                                put("type", "function_call_output")
                                put("call_id", msg.toolCallId)
                                put("output", msg.content)
                            }
                        )
                    }
                }
                "assistant" -> {
                    if (msg.content.isNotBlank()) {
                        inputItems.put(
                            JSONObject().apply {
                                put("role", "assistant")
                                put("content", JSONArray().put(JSONObject().put("type", "output_text").put("text", msg.content)))
                            }
                        )
                    }
                    msg.toolCalls.forEach { tc ->
                        inputItems.put(
                            JSONObject().apply {
                                put("type", "function_call")
                                put("call_id", tc.id)
                                put("name", tc.name)
                                put("arguments", tc.argumentsJson)
                            }
                        )
                    }
                }
                else -> {
                    val parts = JSONArray()
                    parts.put(JSONObject().put("type", "input_text").put("text", msg.content))
                    msg.imageBase64List.forEach { b64 ->
                        parts.put(
                            JSONObject().apply {
                                put("type", "input_image")
                                put("image_url", "data:image/jpeg;base64,$b64")
                            }
                        )
                    }
                    inputItems.put(
                        JSONObject().apply {
                            put("role", "user")
                            put("content", parts)
                        }
                    )
                }
            }
        }

        val responseTools = JSONArray()
        for (i in 0 until openAiTools.length()) {
            val fn = openAiTools.optJSONObject(i)?.optJSONObject("function") ?: continue
            responseTools.put(
                JSONObject().apply {
                    put("type", "function")
                    put("name", fn.getString("name"))
                    put("description", fn.optString("description"))
                    put("parameters", fn.getJSONObject("parameters"))
                }
            )
        }

        return JSONObject().apply {
            put("model", modelId)
            if (systemInstructions.isNotBlank()) {
                put("instructions", systemInstructions)
            }
            put("input", inputItems)
            if (responseTools.length() > 0) {
                put("tools", responseTools)
                put("tool_choice", "auto")
            }
            if (reasoningEffort != ModelReasoningEffort.AUTO) {
                put("reasoning", JSONObject().put("effort", reasoningEffort).put("summary", "auto"))
            }
            if (temperatureOverride != null) {
                put("temperature", temperatureOverride.coerceIn(0f, 2f).toDouble())
            }
            if (maxTokensOverride != null && maxTokensOverride >= 256) {
                put("max_output_tokens", maxTokensOverride.coerceIn(256, 131_072))
            }
            put("stream", true)
        }
    }

    private fun appendReasoningSummary(target: StringBuilder, summaryParts: JSONArray?) {
        val summary = parseReasoningSummary(summaryParts)
        if (summary.isNotBlank()) {
            if (target.isNotEmpty()) target.append('\n')
            target.append(summary)
        }
    }

    internal fun parseReasoningSummary(summaryParts: JSONArray?): String {
        if (summaryParts == null) return ""
        return (0 until summaryParts.length()).mapNotNull { index ->
            val part = summaryParts.optJSONObject(index) ?: return@mapNotNull null
            if (part.optString("type") != "summary_text") return@mapNotNull null
            part.optString("text").takeIf { it.isNotBlank() }
        }.joinToString("\n")
    }

    private fun parseNonStreamingToolCalls(array: JSONArray?): List<ToolCallRequest> {
        if (array == null) return emptyList()
        val list = mutableListOf<ToolCallRequest>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val fn = obj.optJSONObject("function") ?: continue
            val name = fn.optString("name")
            if (name.isBlank()) continue
            list.add(
                ToolCallRequest(
                    id = obj.optString("id").ifBlank { "call_$i" },
                    name = name,
                    argumentsJson = fn.optString("arguments", "{}")
                )
            )
        }
        return list
    }

    private fun extractErrorMessage(raw: String): String? {
        if (raw.isBlank()) return null
        return runCatching {
            val obj = JSONObject(raw)
            obj.optJSONObject("error")?.optString("message")
                ?.takeIf { it.isNotBlank() }
                ?: obj.optString("message").takeIf { it.isNotBlank() }
        }.getOrNull() ?: raw.take(220)
    }

    private fun exchangeGithubCopilotToken(oauthToken: String): String? {
        return runCatching {
            val req = Request.Builder()
                .url("https://api.github.com/copilot_internal/v2/token")
                .header("Authorization", "token $oauthToken")
                .header("Accept", "application/json")
                .header("Editor-Version", "vscode/1.99.0")
                .header("User-Agent", "OpenCode-Android/1.0")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body?.string().orEmpty())
                json.optString("token").takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    private class MutableToolCall(
        var id: String = "",
        var name: String = "",
        var arguments: String = ""
    )
}
