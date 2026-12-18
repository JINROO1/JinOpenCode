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
import java.io.IOException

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
        customSubagents: List<CustomAgentSpec> = emptyList()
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
            customSubagents = customSubagents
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
            if (systemBlocks.length() > 0) put("system", systemBlocks)
            put("messages", anthropicMessages)
            put("tools", anthropicTools)
        }

        val request = Request.Builder()
            .url("$baseUrl/messages")
            .header("Content-Type", "application/json")
            .header("x-api-key", apiKey.trim())
            .header("anthropic-version", "2023-06-01")
            .header("anthropic-beta", "prompt-caching-2024-07-31")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        try {
            httpClient.newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    emit(AiStreamEvent.Error("HTTP ${resp.code} desde Anthropic: ${raw.take(220)}"))
                    return@flow
                }
                val json = JSONObject(raw)
                val content = json.optJSONArray("content") ?: JSONArray()
                val textBuilder = StringBuilder()
                val toolCalls = mutableListOf<ToolCallRequest>()

                for (i in 0 until content.length()) {
                    val block = content.optJSONObject(i) ?: continue
                    when (block.optString("type")) {
                        "text" -> {
                            val t = block.optString("text")
                            if (t.isNotEmpty()) {
                                textBuilder.append(t)
                                emit(AiStreamEvent.TextDelta(t))
                            }
                        }
                        "tool_use" -> {
                            toolCalls.add(
                                ToolCallRequest(
                                    id = block.optString("id"),
                                    name = block.optString("name"),
                                    argumentsJson = block.optJSONObject("input")?.toString() ?: "{}"
                                )
                            )
                        }
                    }
                }

                val usage = json.optJSONObject("usage")
                val totalTokens = (usage?.optInt("input_tokens", 0) ?: 0) +
                    (usage?.optInt("output_tokens", 0) ?: 0)
                emit(AiStreamEvent.Completed(textBuilder.toString(), toolCalls, totalTokens))
            }
        } catch (ioe: IOException) {
            emit(AiStreamEvent.Error("${ioe.javaClass.simpleName}: ${ioe.message ?: ioe.localizedMessage ?: "error de red/TLS"}"))
        }
    }.flowOn(Dispatchers.IO)
}
