package dev.jin.coder.agent

import dev.jin.coder.proot.ProotProcessManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Connects to real Language Server Protocol (LSP) binaries installed inside Debian PRoot
 * (e.g., pyright-langserver, typescript-language-server, rust-analyzer, gopls, clangd) using
 * Content-Length framed JSON-RPC 2.0, with compiler/syntax fallback when no LSP is installed.
 */
class LspClientManager(
    private val prootManager: ProotProcessManager
) {
    suspend fun diagnoseFile(hostFile: File, debianPath: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val ext = hostFile.extension.lowercase()
        val serverCmd = selectLspServerForExtension(ext)
        if (serverCmd != null) {
            val checkWhich = runCatching {
                prootManager.executeCommand("command -v ${serverCmd.first()}", timeoutMs = 8_000L)
            }.getOrNull()
            if (checkWhich != null && checkWhich.exitCode == 0 && checkWhich.stdout.isNotBlank()) {
                val lspReport = runCatching {
                    queryLspServer(serverCmd, hostFile, debianPath, languageIdForExt(ext))
                }.getOrNull()
                if (lspReport != null) {
                    return@withContext lspReport
                }
            }
        }
        // Fallback to compiler / syntax diagnostics inside Debian
        runSyntaxFallback(ext, hostFile, debianPath)
    }

    private fun selectLspServerForExtension(ext: String): List<String>? = when (ext) {
        "py" -> listOf("pyright-langserver", "--stdio")
        "ts", "tsx", "js", "jsx", "mjs" -> listOf("typescript-language-server", "--stdio")
        "rs" -> listOf("rust-analyzer")
        "go" -> listOf("gopls", "serve")
        "c", "cpp", "cc", "h", "hpp" -> listOf("clangd")
        else -> null
    }

    private fun languageIdForExt(ext: String): String = when (ext) {
        "py" -> "python"
        "ts", "tsx" -> "typescript"
        "js", "jsx", "mjs" -> "javascript"
        "rs" -> "rust"
        "go" -> "go"
        "c" -> "c"
        "cpp", "cc", "hpp" -> "cpp"
        else -> ext
    }

    private fun queryLspServer(
        cmd: List<String>,
        hostFile: File,
        debianPath: String,
        languageId: String
    ): Pair<Boolean, String>? {
        val process = prootManager.startStdioProcessInDebian(cmd)
        return try {
            val out = BufferedOutputStream(process.outputStream)
            val input = BufferedInputStream(process.inputStream)

            val initReq = JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", 1)
                put("method", "initialize")
                put("params", JSONObject().apply {
                    put("processId", JSONObject.NULL)
                    put("rootUri", "file:///root/workspace")
                    put("capabilities", JSONObject().apply {
                        put("textDocument", JSONObject().apply {
                            put("publishDiagnostics", JSONObject())
                        })
                    })
                })
            }
            writeLspFrame(out, initReq)
            readLspUntil(input, 12_000L) { it.optInt("id", -1) == 1 } ?: return null

            writeLspFrame(out, JSONObject().apply {
                put("jsonrpc", "2.0")
                put("method", "initialized")
                put("params", JSONObject())
            })

            val fileText = hostFile.readText()
            val fileUri = "file://$debianPath"
            writeLspFrame(out, JSONObject().apply {
                put("jsonrpc", "2.0")
                put("method", "textDocument/didOpen")
                put("params", JSONObject().apply {
                    put("textDocument", JSONObject().apply {
                        put("uri", fileUri)
                        put("languageId", languageId)
                        put("version", 1)
                        put("text", fileText)
                    })
                })
            })

            val diagNotification = readLspUntil(input, 8_000L) {
                it.optString("method") == "textDocument/publishDiagnostics" &&
                    it.optJSONObject("params")?.optString("uri") == fileUri
            }

            val diags = diagNotification?.optJSONObject("params")?.optJSONArray("diagnostics") ?: JSONArray()
            if (diags.length() == 0) {
                false to "[LSP ${cmd.first()}] Sin diagnósticos en $debianPath."
            } else {
                var hasErrors = false
                val summary = buildString {
                    appendLine("[LSP ${cmd.first()}] ${diags.length()} diagnósticos en $debianPath:")
                    for (i in 0 until minOf(diags.length(), 20)) {
                        val d = diags.optJSONObject(i) ?: continue
                        val severity = d.optInt("severity", 1)
                        if (severity == 1) hasErrors = true
                        val sevLabel = when (severity) {
                            1 -> "ERROR"
                            2 -> "WARN"
                            else -> "INFO"
                        }
                        val line = (d.optJSONObject("range")?.optJSONObject("start")?.optInt("line", 0) ?: 0) + 1
                        val msg = d.optString("message")
                        appendLine("- Línea $line [$sevLabel]: $msg")
                    }
                }.trim()
                hasErrors to summary
            }
        } finally {
            runCatching { process.destroyForcibly() }
        }
    }

    private fun writeLspFrame(out: BufferedOutputStream, payload: JSONObject) {
        val bodyBytes = payload.toString().toByteArray(StandardCharsets.UTF_8)
        val header = "Content-Length: ${bodyBytes.size}\r\n\r\n".toByteArray(StandardCharsets.US_ASCII)
        out.write(header)
        out.write(bodyBytes)
        out.flush()
    }

    private fun readLspUntil(
        input: BufferedInputStream,
        timeoutMs: Long,
        predicate: (JSONObject) -> Boolean
    ): JSONObject? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val msg = readNextLspMessage(input) ?: return null
            if (predicate(msg)) return msg
        }
        return null
    }

    private fun readNextLspMessage(input: BufferedInputStream): JSONObject? {
        var contentLength = -1
        while (true) {
            val line = readHeaderLine(input) ?: return null
            if (line.isEmpty()) break
            if (line.startsWith("Content-Length:", ignoreCase = true)) {
                contentLength = line.substringAfter(":").trim().toIntOrNull() ?: -1
            }
        }
        if (contentLength <= 0 || contentLength > 4_000_000) return null
        val buf = ByteArray(contentLength)
        var offset = 0
        while (offset < contentLength) {
            val n = input.read(buf, offset, contentLength - offset)
            if (n <= 0) return null
            offset += n
        }
        val text = String(buf, StandardCharsets.UTF_8)
        return runCatching { JSONObject(text) }.getOrNull()
    }

    private fun readHeaderLine(input: BufferedInputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return null
            if (b == '\n'.code) {
                return sb.toString().trimEnd('\r')
            }
            sb.append(b.toChar())
        }
    }

    private suspend fun runSyntaxFallback(ext: String, file: File, debianPath: String): Pair<Boolean, String> {
        val cmd = when (ext) {
            "py" -> "python3 -m py_compile \"$debianPath\""
            "js", "mjs" -> "node --check \"$debianPath\""
            "ts", "tsx" -> "if command -v tsc >/dev/null; then tsc --noEmit \"$debianPath\"; else node --check \"$debianPath\"; fi"
            "sh", "bash" -> "bash -n \"$debianPath\""
            "c" -> "gcc -fsyntax-only \"$debianPath\""
            "cpp", "cc" -> "g++ -fsyntax-only \"$debianPath\""
            "java" -> "javac -Xlint:all -d /tmp \"$debianPath\""
            "json" -> "python3 -m json.tool \"$debianPath\" > /dev/null"
            else -> "head -n 1 \"$debianPath\" >/dev/null && echo 'Archivo legible (${file.length()} B)'"
        }
        val res = prootManager.executeCommand(cmd)
        val report = if (res.exitCode == 0) {
            "[Sintaxis] Sin errores detectados en $debianPath.\n${res.stdout}".trim()
        } else {
            "[Sintaxis] Errores detectados en $debianPath (exit=${res.exitCode}):\n${res.stderr}\n${res.stdout}".trim()
        }
        return (res.exitCode != 0) to report
    }

    suspend fun querySymbolOrNavigation(
        hostFile: File,
        debianPath: String,
        operation: String, // "documentSymbol" | "hover" | "definition"
        line: Int = 1,
        character: Int = 1
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val ext = hostFile.extension.lowercase()
        val serverCmd = selectLspServerForExtension(ext)
        if (serverCmd != null) {
            val checkWhich = runCatching {
                prootManager.executeCommand("command -v ${serverCmd.first()}", timeoutMs = 6_000L)
            }.getOrNull()
            if (checkWhich != null && checkWhich.exitCode == 0 && checkWhich.stdout.isNotBlank()) {
                val lspOut = runCatching {
                    queryLspNavigation(serverCmd, hostFile, debianPath, languageIdForExt(ext), operation, line, character)
                }.getOrNull()
                if (lspOut != null) return@withContext false to lspOut
            }
        }
        // Regex/AST-lite fallback for documentSymbol / hover / definition
        val lines = runCatching { hostFile.readLines() }.getOrDefault(emptyList())
        if (operation == "documentSymbol") {
            val symRegex = Regex("""^\s*(?:export\s+)?(?:async\s+)?(?:fun|suspend\s+fun|def|class|interface|object|struct|enum|fn|function|const|type)\s+([A-Za-z_][A-Za-z0-9_]*)""")
            val found = lines.mapIndexedNotNull { idx, text ->
                symRegex.find(text)?.let { m -> "Línea ${idx + 1}: ${m.groupValues[1]} (${text.trim().take(80)})" }
            }.take(60)
            val msg = if (found.isEmpty()) {
                "[Símbolos] No se detectaron símbolos de alto nivel en $debianPath."
            } else {
                "[Símbolos en $debianPath]\n" + found.joinToString("\n")
            }
            return@withContext false to msg
        }

        val targetLine = lines.getOrNull((line - 1).coerceIn(0, (lines.size - 1).coerceAtLeast(0))).orEmpty()
        val ident = extractIdentifierAt(targetLine, character - 1)
        if (ident.isBlank()) {
            return@withContext false to "Sin identificador en $debianPath:$line:$character"
        }
        val hits = lines.mapIndexedNotNull { idx, l ->
            if (Regex("""\b${Regex.escape(ident)}\b""").containsMatchIn(l)) {
                "$debianPath:${idx + 1}: ${l.trim().take(110)}"
            } else null
        }.take(25)
        false to "[Fallback $operation '$ident']\n${hits.joinToString("\n").ifBlank { "Sin referencias en el archivo." }}"
    }

    private fun extractIdentifierAt(lineText: String, col: Int): String {
        if (lineText.isEmpty()) return ""
        val idx = col.coerceIn(0, lineText.length - 1)
        if (!lineText[idx].isLetterOrDigit() && lineText[idx] != '_') {
            val m = Regex("""[A-Za-z_][A-Za-z0-9_]*""").find(lineText)
            return m?.value.orEmpty()
        }
        var start = idx
        while (start > 0 && (lineText[start - 1].isLetterOrDigit() || lineText[start - 1] == '_')) start--
        var end = idx
        while (end < lineText.length && (lineText[end].isLetterOrDigit() || lineText[end] == '_')) end++
        return lineText.substring(start, end)
    }

    private fun queryLspNavigation(
        cmd: List<String>,
        hostFile: File,
        debianPath: String,
        languageId: String,
        operation: String,
        line: Int,
        character: Int
    ): String? {
        val process = prootManager.startStdioProcessInDebian(cmd)
        return try {
            val out = BufferedOutputStream(process.outputStream)
            val input = BufferedInputStream(process.inputStream)
            writeLspFrame(out, JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", 1)
                put("method", "initialize")
                put("params", JSONObject().apply {
                    put("processId", JSONObject.NULL)
                    put("rootUri", "file:///root/workspace")
                    put("capabilities", JSONObject())
                })
            })
            readLspUntil(input, 10_000L) { it.optInt("id", -1) == 1 } ?: return null
            writeLspFrame(out, JSONObject().put("jsonrpc", "2.0").put("method", "initialized").put("params", JSONObject()))

            val fileUri = "file://$debianPath"
            writeLspFrame(out, JSONObject().apply {
                put("jsonrpc", "2.0")
                put("method", "textDocument/didOpen")
                put("params", JSONObject().apply {
                    put("textDocument", JSONObject().apply {
                        put("uri", fileUri)
                        put("languageId", languageId)
                        put("version", 1)
                        put("text", hostFile.readText())
                    })
                })
            })

            val method = when (operation) {
                "documentSymbol" -> "textDocument/documentSymbol"
                "hover" -> "textDocument/hover"
                else -> "textDocument/definition"
            }
            val reqParams = JSONObject().apply {
                put("textDocument", JSONObject().put("uri", fileUri))
                if (operation != "documentSymbol") {
                    put("position", JSONObject().put("line", (line - 1).coerceAtLeast(0)).put("character", (character - 1).coerceAtLeast(0)))
                }
            }
            writeLspFrame(out, JSONObject().apply {
                put("jsonrpc", "2.0")
                put("id", 2)
                put("method", method)
                put("params", reqParams)
            })
            val resp = readLspUntil(input, 8_000L) { it.optInt("id", -1) == 2 } ?: return null
            val resVal = resp.opt("result")
            "[LSP ${cmd.first()} · $operation]\n${resVal?.toString()?.take(6000) ?: "(sin resultados)"}"
        } finally {
            runCatching { process.destroyForcibly() }
        }
    }
}
