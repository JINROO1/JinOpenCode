package com.example.ai

import com.example.agent.CustomAgentSpec
import com.example.agent.PluginDiscoveredTool
import com.example.data.AgentMode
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
import com.example.egress.ProxyRouterHolder
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader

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
        customSubagents: List<CustomAgentSpec> = emptyList()
    ): Flow<AiStreamEvent> = flow {
        if (provider.requiresApiKey && apiKey.isNullOrBlank()) {
            emit(
                AiStreamEvent.Error(
                    "${provider.name} requiere una API key. Configúrala en Modelos o elige un modelo gratuito de OpenCode Zen / Ollama."
                )
            )
            return@flow
        }

        val baseUrl = (customBaseUrl?.takeIf { it.isNotBlank() } ?: provider.defaultBaseUrl).trimEnd('/')
        val endpoint = "$baseUrl/chat/completions"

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

        val payload = JSONObject().apply {
            put("model", modelId)
            put("messages", messagesJson)
            put("stream", true)
            put(
                "tools",
                OpenCodeToolSchemas.openAiToolsJson(
                    mode = mode,
                    mcpTools = mcpTools,
                    pluginTools = pluginTools,
                    allowSubagents = allowSubagents,
                    disabledTools = disabledTools,
                    customSubagents = customSubagents
                )
            )
            put("tool_choice", "auto")
            if (provider.id == "ollama") {
                put("options", JSONObject().put("num_ctx", contextTokens.coerceIn(4_096, 262_144)))
            }
        }

        val resolvedAuthToken = if (provider.protocol == ProviderProtocol.GITHUB_COPILOT && !apiKey.isNullOrBlank()) {
            exchangeGithubCopilotToken(apiKey.trim()) ?: apiKey.trim()
        } else {
            apiKey?.trim()
        }

        val reqBuilder = Request.Builder()
            .url(endpoint)
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .header("User-Agent", "OpenCode-Android/1.0")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))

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
        val toolAccumulators = sortedMapOf<Int, MutableToolCall>()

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
                    val choice = json.optJSONArray("choices")?.optJSONObject(0)
                    val msgObj = choice?.optJSONObject("message")
                    val text = msgObj?.optString("content").orEmpty()
                    if (text.isNotEmpty()) {
                        fullText.append(text)
                        emit(AiStreamEvent.TextDelta(text))
                    }
                    val parsedCalls = parseNonStreamingToolCalls(msgObj?.optJSONArray("tool_calls"))
                    val tokens = json.optJSONObject("usage")?.optInt("total_tokens", 0) ?: 0
                    emit(AiStreamEvent.Completed(fullText.toString(), parsedCalls, tokens))
                    return@flow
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
                        val errObj = parsedChunk.optJSONObject("error")
                        if (errObj != null) {
                            val codePart = errObj.opt("code")?.toString()?.takeIf { it.isNotBlank() }?.let { "HTTP $it: " } ?: ""
                            val msg = errObj.optString("message").ifBlank { data.take(220) }
                            sseStreamError = "${codePart}${msg}"
                            break
                        }

                        val choices = parsedChunk.optJSONArray("choices") ?: continue
                        if (choices.length() == 0) continue
                        val delta = choices.getJSONObject(0).optJSONObject("delta") ?: continue

                        val contentDelta = delta.optString("content", "")
                        if (contentDelta.isNotEmpty() && contentDelta != "null") {
                            fullText.append(contentDelta)
                            emit(AiStreamEvent.TextDelta(contentDelta))
                        }

                        val tcDeltas = delta.optJSONArray("tool_calls")
                        if (tcDeltas != null) {
                            for (i in 0 until tcDeltas.length()) {
                                val tc = tcDeltas.optJSONObject(i) ?: continue
                                val index = tc.optInt("index", i)
                                val acc = toolAccumulators.getOrPut(index) { MutableToolCall() }
                                tc.optString("id", "").takeIf { it.isNotEmpty() }?.let { acc.id = it }
                                val fn = tc.optJSONObject("function")
                                if (fn != null) {
                                    fn.optString("name", "").takeIf { it.isNotEmpty() }?.let { acc.name += it }
                                    fn.optString("arguments", "").takeIf { it.isNotEmpty() }?.let { acc.arguments += it }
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

            val toolCalls = toolAccumulators.values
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
                    estimatedTokens = (fullText.length / 4)
                )
            )
        } catch (ioe: IOException) {
            emit(AiStreamEvent.Error("${ioe.javaClass.simpleName}: ${ioe.message ?: ioe.localizedMessage ?: "error de red/TLS"}"))
        }
    }.flowOn(Dispatchers.IO)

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
