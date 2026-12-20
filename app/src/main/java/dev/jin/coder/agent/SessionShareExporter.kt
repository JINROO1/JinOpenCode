package dev.jin.coder.agent

import dev.jin.coder.data.DiffRecordEntity
import dev.jin.coder.data.MessageEntity
import dev.jin.coder.data.SessionEntity
import dev.jin.coder.proot.DebianRootfsInstaller
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SharedSessionBundle(
    val markdownSummary: String,
    val htmlFile: File,
    val jsonFile: File
)

/**
 * Implements OpenCode `/share` by exporting a standalone HTML + JSON transcript
 * (including tool calls, unified diffs, and todos) to `.opencode/shares/` and
 * preparing clean shareable Markdown for Android's Share Sheet.
 */
object SessionShareExporter {

    fun exportSession(
        installer: DebianRootfsInstaller,
        session: SessionEntity,
        messages: List<MessageEntity>,
        diffs: List<DiffRecordEntity>
    ): SharedSessionBundle {
        val sharesDir = File(installer.workspaceDir, ".opencode/shares").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val baseName = "share_${session.id.take(8)}_$stamp"

        val md = buildString {
            appendLine("# OpenCode Share · ${session.title}")
            appendLine("- **Modo:** ${session.mode} | **Modelo:** ${session.modelId} (${session.providerId})")
            appendLine("- **Workspace:** ${session.projectPath}")
            if (!session.branchName.isNullOrBlank()) {
                appendLine("- **Worktree:** ${session.branchName}")
            }
            appendLine()
            messages.forEach { m ->
                appendLine("### ${m.role}")
                if (m.content.isNotBlank()) appendLine(m.content)
                val tools = ToolCallSerialization.decode(m.toolCallsJson)
                tools.forEach { t ->
                    appendLine("> Tool `${t.name}`: ${t.summary}")
                }
                appendLine()
            }
            if (diffs.isNotEmpty()) {
                appendLine("## Diffs (${diffs.size})")
                diffs.take(10).forEach { d ->
                    appendLine("### ${d.filePath} (+${d.additions}/-${d.deletions})")
                    appendLine("```diff")
                    appendLine(d.unifiedDiff.take(2500))
                    appendLine("```")
                }
            }
        }

        val jsonBundle = JSONObject().apply {
            put("session", JSONObject().apply {
                put("id", session.id)
                put("title", session.title)
                put("mode", session.mode)
                put("providerId", session.providerId)
                put("modelId", session.modelId)
                put("projectPath", session.projectPath)
                put("branchName", session.branchName)
            })
            put("messages", JSONArray().apply {
                messages.forEach { m ->
                    put(JSONObject().apply {
                        put("id", m.id)
                        put("role", m.role)
                        put("content", m.content)
                        put("toolCallsJson", m.toolCallsJson)
                    })
                }
            })
            put("diffs", JSONArray().apply {
                diffs.forEach { d ->
                    put(JSONObject().apply {
                        put("filePath", d.filePath)
                        put("additions", d.additions)
                        put("deletions", d.deletions)
                        put("unifiedDiff", d.unifiedDiff)
                    })
                }
            })
        }

        val html = """
            <!doctype html>
            <html>
            <head><meta charset="utf-8"/><title>${escapeHtml(session.title)}</title>
            <style>body{font-family:system-ui,sans-serif;background:#0b0d10;color:#f3f4f6;max-width:880px;margin:32px auto;padding:0 16px;}
            .msg{background:#151921;border:1px solid #272e3c;border-radius:10px;padding:14px;margin:12px 0;}
            pre{background:#0b0d10;padding:10px;border-radius:6px;overflow-x:auto;font-size:12px;}</style></head>
            <body>
            <h1>${escapeHtml(session.title)}</h1>
            <p>${escapeHtml(session.mode)} · ${escapeHtml(session.modelId)} · ${escapeHtml(session.projectPath)}</p>
            ${messages.joinToString("\n") { m -> "<div class='msg'><strong>${escapeHtml(m.role)}</strong><pre>${escapeHtml(m.content)}</pre></div>" }}
            </body></html>
        """.trimIndent()

        val htmlFile = File(sharesDir, "$baseName.html").apply { writeText(html) }
        val jsonFile = File(sharesDir, "$baseName.json").apply { writeText(jsonBundle.toString(2)) }
        return SharedSessionBundle(md, htmlFile, jsonFile)
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
}
