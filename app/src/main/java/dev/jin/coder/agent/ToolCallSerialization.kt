package dev.jin.coder.agent

import org.json.JSONArray
import org.json.JSONObject

data class ToolCallUiRecord(
    val id: String,
    val name: String,
    val summary: String,
    val arguments: String,
    val output: String,
    val isError: Boolean = false,
    val durationMillis: Long = 0L,
    val finishedAtMillis: Long = 0L,
    val exitCode: Int? = null
)

data class AgentTodoItem(
    val id: String,
    val content: String,
    val status: String // "pending", "in_progress", "completed", "cancelled"
)

object ToolCallSerialization {
    fun outputForContext(output: String): String = if (output.length > 3_000) {
        output.take(2_800) + "\n... [salida truncada en historial previo]"
    } else {
        output.ifBlank { "(sin salida)" }
    }

    fun estimateOutputContextTokens(output: String): Int = (outputForContext(output).length / 4) + 16

    fun encode(records: List<ToolCallUiRecord>): String {
        val arr = JSONArray()
        records.forEach { rec ->
            arr.put(
                JSONObject().apply {
                    put("id", rec.id)
                    put("name", rec.name)
                    put("summary", rec.summary)
                    put("arguments", rec.arguments)
                    put("output", rec.output)
                    put("isError", rec.isError)
                    put("durationMillis", rec.durationMillis)
                    put("finishedAtMillis", rec.finishedAtMillis)
                    rec.exitCode?.let { put("exitCode", it) }
                }
            )
        }
        return arr.toString()
    }

    fun decode(jsonStr: String): List<ToolCallUiRecord> {
        if (jsonStr.isBlank() || jsonStr == "[]") return emptyList()
        return runCatching {
            val arr = JSONArray(jsonStr)
            (0 until arr.length()).mapNotNull { idx ->
                val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                ToolCallUiRecord(
                    id = obj.optString("id"),
                    name = obj.optString("name"),
                    summary = obj.optString("summary"),
                    arguments = obj.optString("arguments"),
                    output = obj.optString("output"),
                    isError = obj.optBoolean("isError", false),
                    durationMillis = obj.optLong("durationMillis", 0L),
                    finishedAtMillis = obj.optLong("finishedAtMillis", 0L),
                    exitCode = if (obj.has("exitCode")) obj.optInt("exitCode") else null
                )
            }
        }.getOrDefault(emptyList())
    }

    fun encodeTodos(todos: List<AgentTodoItem>): String {
        val arr = JSONArray()
        todos.forEach { t ->
            arr.put(
                JSONObject().apply {
                    put("id", t.id)
                    put("content", t.content)
                    put("status", t.status)
                }
            )
        }
        return arr.toString()
    }

    fun decodeTodos(jsonStr: String): List<AgentTodoItem> {
        if (jsonStr.isBlank() || jsonStr == "[]") return emptyList()
        return runCatching {
            val arr = JSONArray(jsonStr)
            (0 until arr.length()).mapNotNull { idx ->
                val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                val content = obj.optString("content")
                if (content.isBlank()) return@mapNotNull null
                AgentTodoItem(
                    id = obj.optString("id").ifBlank { "todo_$idx" },
                    content = content,
                    status = obj.optString("status", "pending")
                )
            }
        }.getOrDefault(emptyList())
    }

    fun encodeAttachments(base64Images: List<String>): String {
        if (base64Images.isEmpty()) return "[]"
        return JSONArray(base64Images).toString()
    }

    fun decodeAttachments(jsonStr: String): List<String> {
        if (jsonStr.isBlank() || jsonStr == "[]") return emptyList()
        return runCatching {
            val arr = JSONArray(jsonStr)
            (0 until arr.length()).mapNotNull { idx ->
                arr.optString(idx).takeIf { it.isNotBlank() }
            }
        }.getOrDefault(emptyList())
    }
}
