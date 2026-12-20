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
import java.nio.charset.StandardCharsets

class AnthropicClient(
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
        maxOutputTokens: Int = 16_384,
        customSubagents: List<CustomAgentSpec> = emptyList(),
        allowTools: Boolean = true
    ): Flow<AiStreamEvent> = flow {
        if (apiKey.isNullOrBlank()) {
            emit(AiStreamEvent.Error("Anthropic requiere una API key. Configúrala en Modelos."))
            return@flow
        }

        val baseUrl = (customBaseUrl?.takeIf { it.isNotBlank() } ?: provider.defaultBaseUrl).trimEnd('/')
        val systemText = messages.filter { it.role == "system" }.joinToString("\n") { it.content }

        val anthropicMessages = JSONArray()
        for (msg in messages) {
            if (msg.role == "system") continue
            val role = if (msg.role == "tool") "user" else msg.role
            val contentArray = JSONArray()
            when {
                msg.role == "tool" && msg.toolCallId != null -> {
                    contentArray.put(
                        JSONObject().apply {
                            put("type", "tool_result")
                            put("tool_use_id", msg.toolCallId)
                            put("content", msg.content)
                        }
                    )
                }
                msg.role == "assistant" && msg.toolCalls.isNotEmpty() -> {
                    if (msg.content.isNotBlank()) {
                        contentArray.put(
                            JSONObject().apply {
                                put("type", "text")
                                put("text", msg.content)
                            }
                        )
                    }
                    msg.toolCalls.forEach { tc ->
                        contentArray.put(
                            JSONObject().apply {
                                put("type", "tool_use")
                                put("id", tc.id)
                                put("name", tc.name)
                                put("input", runCatching { JSONObject(tc.argumentsJson) }.getOrDefault(JSONObject()))
                            }
                        )
                    }
                }
                else -> {
                    contentArray.put(
                        JSONObject().apply {
                            put("type", "text")
                            put("text", msg.content)
                        }
                    )
                    if (msg.role == "user") {
                        msg.imageBase64List.forEach { b64 ->
                            contentArray.put(
                                JSONObject().apply {
                                    put("type", "image")
                                    put(
                                        "source",
                                        JSONObject().apply {
                                            put("type", "base64")
                                            put("media_type", "image/jpeg")
                                            put("data", b64)
                                        }
                                    )
                                }
                            )
                        }
                    }
                }
            }
            anthropicMessages.put(
                JSONObject().apply {
                    put("role", role)
                    put("content", contentArray)
                }
            )
        }

        val openAiTools = OpenCodeToolSchemas.openAiToolsJson(
            mode = mode,
            mcpTools = mcpTools,
            pluginTools = pluginTools,
            allowSubagents = allowSubagents,
            disabledTools = disabledTools,
            customSubagents = customSubagents,
            allowTools = allowTools
        )
        val anthropicTools = JSONArray()
        for (i in 0 until openAiTools.length()) {
            val fn = openAiTools.getJSONObject(i).getJSONObject("function")
            val toolObj = JSONObject().apply {
                put("name", fn.getString("name"))
                put("description", fn.getString("description"))
                put("input_schema", fn.getJSONObject("parameters"))
            }
            if (i == openAiTools.length() - 1) {
                toolObj.put("cache_control", JSONObject().put("type", "ephemeral"))
            }
            anthropicTools.put(toolObj)
        }

        val systemBlocks = JSONArray()
        if (systemText.isNotBlank()) {
            systemBlocks.put(
                JSONObject().apply {
                    put("type", "text")
                    put("text", systemText)
                    put("cache_control", JSONObject().put("type", "ephemeral"))
                }
            )
        }

        val payload = JSONObject().apply {
            put("model", modelId)
            put("max_tokens", maxOutputTokens.coerceIn(4_096, 64_000))
            put("stream", true)
            if (systemBlocks.length() > 0) put("system", systemBlocks)
            put("messages", anthropicMessages)
            if (anthropicTools.length() > 0) put("tools", anthropicTools)
        }

        val request = Request.Builder()
            .url("$baseUrl/messages")
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .header("x-api-key", apiKey.trim())
            .header("anthropic-version", "2023-06-01")
            .header("anthropic-beta", "prompt-caching-2024-07-31")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        try {
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val raw = resp.body?.string().orEmpty()
                    emit(AiStreamEvent.Error("HTTP ${resp.code} desde Anthropic: ${raw.take(220)}"))
                    return@flow
                }
                val body = resp.body
                if (body == null) {
                    emit(AiStreamEvent.Error("Anthropic devolvió un stream vacío"))
                    return@flow
                }

                val textBuilder = StringBuilder()
                val toolBlocks = sortedMapOf<Int, AnthropicToolAccumulator>()
                var inputTokens = 0
                var outputTokens = 0
                var completed = false
                var streamFailure: String? = null

                BufferedReader(InputStreamReader(body.byteStream(), StandardCharsets.UTF_8)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val trimmed = line?.trim().orEmpty()
                        if (!trimmed.startsWith("data:")) continue
                        val data = trimmed.removePrefix("data:").trim()
                        if (data.isEmpty() || data == "[DONE]") continue
                        val event = runCatching { JSONObject(data) }.getOrNull() ?: continue

                        when (event.optString("type")) {
                            "message_start" -> {
                                inputTokens = event.optJSONObject("message")
                                    ?.optJSONObject("usage")?.optInt("input_tokens", 0) ?: 0
                            }
                            "content_block_start" -> {
                                val block = event.optJSONObject("content_block") ?: continue
                                if (block.optString("type") == "tool_use") {
                                    val index = event.optInt("index", toolBlocks.size)
                                    val accumulator = toolBlocks.getOrPut(index) { AnthropicToolAccumulator() }
                                    accumulator.id = block.optString("id")
                                    accumulator.name = block.optString("name")
                                    block.optJSONObject("input")?.takeIf { it.length() > 0 }?.let {
                                        accumulator.initialInput = it.toString()
                                    }
                                }
                            }
                            "content_block_delta" -> {
                                val delta = event.optJSONObject("delta") ?: continue
                                when (delta.optString("type")) {
                                    "text_delta" -> {
                                        val text = delta.optString("text")
                                        if (text.isNotEmpty()) {
                                            textBuilder.append(text)
                                            emit(AiStreamEvent.TextDelta(text))
                                        }
                                    }
                                    "input_json_delta" -> {
                                        val index = event.optInt("index", 0)
                                        val accumulator = toolBlocks.getOrPut(index) { AnthropicToolAccumulator() }
                                        accumulator.arguments.append(delta.optString("partial_json"))
                                    }
                                }
                            }
                            "message_delta" -> {
                                outputTokens = event.optJSONObject("usage")?.optInt("output_tokens", outputTokens)
                                    ?: outputTokens
                            }
                            "error" -> {
                                val error = event.optJSONObject("error")
                                streamFailure = "Anthropic stream error: ${error?.optString("message").orEmpty().ifBlank { data.take(220) }}"
                                break
                            }
                            "message_stop" -> {
                                val calls = toolBlocks.mapNotNull { (_, block) ->
                                    if (block.id.isBlank() || block.name.isBlank()) return@mapNotNull null
                                    ToolCallRequest(
                                        id = block.id,
                                        name = block.name,
                                        argumentsJson = block.arguments.toString().ifBlank { block.initialInput }
                                    )
                                }
                                emit(
                                    AiStreamEvent.Completed(
                                        fullText = textBuilder.toString(),
                                        toolCalls = calls,
                                        estimatedTokens = inputTokens + outputTokens,
                                        reportedTokens = (inputTokens + outputTokens).takeIf { it > 0 },
                                        reportedInputTokens = inputTokens.takeIf { it > 0 },
                                        reportedOutputTokens = outputTokens.takeIf { it > 0 }
                                    )
                                )
                                completed = true
                                break
                            }
                        }
                    }
                }

                val failureMsg = streamFailure
                if (failureMsg != null) {
                    emit(AiStreamEvent.Error(failureMsg))
                } else if (!completed) {
                    emit(AiStreamEvent.Error("Anthropic stream terminó antes del evento message_stop (unexpected end of stream)"))
                }
            }
        } catch (ioe: IOException) {
            emit(AiStreamEvent.Error("${ioe.javaClass.simpleName}: ${ioe.message ?: ioe.localizedMessage ?: "error de red/TLS"}"))
        }
    }.flowOn(Dispatchers.IO)
}

private class AnthropicToolAccumulator {
    var id: String = ""
    var name: String = ""
    var initialInput: String = "{}"
    val arguments = StringBuilder()
}
