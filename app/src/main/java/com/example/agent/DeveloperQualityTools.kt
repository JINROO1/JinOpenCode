package com.example.agent

import android.database.sqlite.SQLiteDatabase
import com.example.data.AgentDao
import com.example.data.DiffRecordEntity
import com.example.proot.ProotProcessManager
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Wave 2 developer quality, HTTP, data, archive-creation, and secret-scanning tools.
 */
class DeveloperQualityTools(
    private val prootManager: ProotProcessManager,
    private val dao: AgentDao,
    private val webClient: OkHttpClient,
    private val resolveFile: (path: String, projectPathDebian: String) -> File,
    private val resolveWorkspaceDir: (projectPathDebian: String) -> File,
    private val truncateOutput: (String) -> String
) {
    companion object {
        private val SKIP_DIRS = setOf(
            ".git", "node_modules", "build", ".gradle", "__pycache__", ".venv", "venv", "dist", "out", "target"
        )
        private val HUNK_HEADER_REGEX = Regex("^@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@")
        private val SECRET_RULES = listOf(
            "GitHub Token" to Regex("\\b(gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})\\b"),
            "OpenAI / Provider Key" to Regex("\\b(sk-[A-Za-z0-9_-]{20,})\\b"),
            "AWS Access Key" to Regex("\\b(AKIA[0-9A-Z]{16})\\b"),
            "Google API Key" to Regex("\\b(AIza[0-9A-Za-z_-]{35})\\b"),
            "Slack Token" to Regex("\\b(xox[baprs]-[0-9A-Za-z-]{10,})\\b"),
            "Private Key Block" to Regex("-----BEGIN (?:RSA |EC |DSA |OPENSSH |PGP )?PRIVATE KEY-----"),
            "Hardcoded Password/Secret" to Regex("(?i)(?:password|passwd|api_secret|client_secret|bearer_token)\\s*[:=]\\s*['\"]([^'\"\\s]{8,})['\"]")
        )
        private val READ_ONLY_SQL_START = setOf("select", "with", "explain", "pragma")
        private val WRITE_SQL_KEYWORDS = Regex("\\b(insert|update|delete|drop|alter|create|replace|attach|detach|vacuum|reindex|begin|commit|rollback)\\b", RegexOption.IGNORE_CASE)
        private val DEFINITION_LINE_REGEX = Regex("^\\s*(?:export\\s+)?(?:private\\s+|public\\s+|internal\\s+|protected\\s+|override\\s+|suspend\\s+|inline\\s+|abstract\\s+|open\\s+|data\\s+|sealed\\s+|static\\s+|async\\s+)*(?:fun|function|def|fn|func|class|interface|object|enum|struct|trait|type|val|var|const|let)\\s+")

        fun isReadOnlySql(sql: String): Boolean {
            val cleaned = sql
                .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), " ")
                .replace(Regex("--[^\\n]*"), " ")
                .trim()
                .trimEnd(';')
                .trim()
            if (cleaned.isEmpty() || cleaned.contains(';')) return false
            val firstWord = cleaned.substringBefore(' ').substringBefore('\n').substringBefore('\t').lowercase()
            if (firstWord !in READ_ONLY_SQL_START) return false
            return !WRITE_SQL_KEYWORDS.containsMatchIn(cleaned)
        }

        private fun redactSecret(raw: String): String =
            if (raw.length <= 8) "***" else "${raw.take(4)}…${raw.takeLast(3)} (len=${raw.length})"
    }

    suspend fun executeRunTests(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val workspaceHost = resolveWorkspaceDir(projectPathDebian)
        val runner = args.optString("runner").trim().lowercase()
        val filter = args.optString("filter").trim()
        val timeoutMs = args.optLong("timeout", 90_000L).coerceIn(5_000L, 180_000L)

        val cmd = when {
            runner == "npm" || runner == "node" || (runner.isBlank() && File(workspaceHost, "package.json").exists()) -> {
                if (filter.isNotBlank()) "npm test -- ${DebianToolExecutor.shellQuote(filter)}" else "npm test"
            }
            runner == "pytest" || (runner.isBlank() && (File(workspaceHost, "pytest.ini").exists() || File(workspaceHost, "pyproject.toml").exists() || File(workspaceHost, "requirements.txt").exists())) -> {
                if (filter.isNotBlank()) "pytest -q -k ${DebianToolExecutor.shellQuote(filter)}" else "pytest -q"
            }
            runner == "cargo" || (runner.isBlank() && File(workspaceHost, "Cargo.toml").exists()) -> {
                if (filter.isNotBlank()) "cargo test -- ${DebianToolExecutor.shellQuote(filter)}" else "cargo test"
            }
            runner == "go" || (runner.isBlank() && File(workspaceHost, "go.mod").exists()) -> {
                if (filter.isNotBlank()) "go test ./... -run ${DebianToolExecutor.shellQuote(filter)}" else "go test ./..."
            }
            runner == "gradle" || (runner.isBlank() && File(workspaceHost, "gradlew").exists()) -> {
                if (filter.isNotBlank()) "./gradlew test --tests ${DebianToolExecutor.shellQuote(filter)} --no-daemon" else "./gradlew test --no-daemon"
            }
            runner == "phpunit" || (runner.isBlank() && File(workspaceHost, "phpunit.xml").exists()) -> {
                if (filter.isNotBlank()) "./vendor/bin/phpunit --filter ${DebianToolExecutor.shellQuote(filter)}" else "./vendor/bin/phpunit"
            }
            else -> return ToolExecutionOutcome(
                output = "No se detectó framework de pruebas en $projectPathDebian. Indica runner='npm|pytest|cargo|go|gradle|phpunit'.",
                isError = true,
                summaryLabel = "run_tests no runner"
            )
        }

        val res = prootManager.executeCommand(cmd, workingDirDebian = projectPathDebian, timeoutMs = timeoutMs)
        val combined = (res.stdout + "\n" + res.stderr).trim()
        val lines = combined.lines()
        val failureHighlights = lines.filter { line ->
            val l = line.lowercase()
            l.contains("fail") || l.contains("error") || l.contains("assert") || l.contains("exception") || l.contains("pass") || l.contains("ok ")
        }.take(60)

        val formatted = buildString {
            appendLine("=== run_tests: $cmd (exit=${res.exitCode}) ===")
            if (failureHighlights.isNotEmpty()) {
                appendLine("Resumen:")
                failureHighlights.forEach { appendLine("  $it") }
            }
            if (res.exitCode != 0 || failureHighlights.isEmpty()) {
                appendLine("\nSalida:")
                appendLine(combined.takeLast(6_000))
            }
        }.trim()

        return ToolExecutionOutcome(
            output = truncateOutput(formatted),
            isError = res.exitCode != 0,
            summaryLabel = "run_tests (exit=${res.exitCode})"
        )
    }

    fun executeFindReferences(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val symbol = args.optString("symbol").trim().ifBlank { args.optString("name").trim() }
        if (symbol.isBlank()) {
            return ToolExecutionOutcome("Falta parámetro 'symbol'.", true, summaryLabel = "find_references error")
        }
        val pathRaw = args.optString("path").trim().ifBlank { "." }
        val includeFilter = args.optString("include").trim()
        val limit = args.optInt("limit", 80).coerceIn(1, 200)

        val workspaceHost = resolveWorkspaceDir(projectPathDebian).canonicalFile
        val baseDir = resolveFile(pathRaw, projectPathDebian).canonicalFile
        if (!baseDir.exists()) {
            return ToolExecutionOutcome("Ruta no encontrada: $pathRaw", true, summaryLabel = "find_references 404")
        }
        val includeRegex = if (includeFilter.isNotBlank()) {
            Regex("^" + includeFilter.replace(".", "\\.").replace("*", ".*") + "$", RegexOption.IGNORE_CASE)
        } else null
        val wordRegex = Regex("\\b${Regex.escape(symbol)}\\b")

        val defs = mutableListOf<String>()
        val refs = mutableListOf<String>()
        var totalHits = 0

        val files = if (baseDir.isFile) listOf(baseDir) else {
            baseDir.walkTopDown()
                .onEnter { d -> d == baseDir || (d.name !in SKIP_DIRS && !d.name.startsWith(".")) }
                .filter { f -> f.isFile && f.length() <= 256_000L && (includeRegex == null || includeRegex.matches(f.name)) }
                .toList()
        }

        for (file in files) {
            if (totalHits >= limit) break
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: continue
            if (bytes.any { it == 0.toByte() }) continue
            val rel = if (file.path.startsWith(workspaceHost.path)) {
                file.relativeTo(workspaceHost).path.replace("\\", "/")
            } else file.name
            val lines = bytes.toString(Charsets.UTF_8).lines()
            for ((idx, line) in lines.withIndex()) {
                if (totalHits >= limit) break
                val trimmed = line.trim()
                if (trimmed.startsWith("//") || trimmed.startsWith("#")) continue
                if (!wordRegex.containsMatchIn(line)) continue
                val entry = "$rel:${idx + 1}: ${trimmed.take(120)}"
                val isDef = DEFINITION_LINE_REGEX.containsMatchIn(line) &&
                    Regex("\\b(?:fun|function|def|fn|func|class|interface|object|enum|struct|trait|type|val|var|const|let)\\s+${Regex.escape(symbol)}\\b").containsMatchIn(line)
                if (isDef) defs.add(entry) else refs.add(entry)
                totalHits++
            }
        }

        if (totalHits == 0) {
            return ToolExecutionOutcome("No se encontraron referencias a '$symbol'.", summaryLabel = "find_references (0)")
        }

        val out = buildString {
            appendLine("Referencias a '$symbol' ($totalHits encontradas):")
            if (defs.isNotEmpty()) {
                appendLine("\nDefiniciones (${defs.size}):")
                defs.forEach { appendLine("  [DEF] $it") }
            }
            if (refs.isNotEmpty()) {
                appendLine("\nUsos (${refs.size}):")
                refs.forEach { appendLine("  [REF] $it") }
            }
        }.trim()
        return ToolExecutionOutcome(truncateOutput(out), summaryLabel = "find_references ($totalHits)")
    }

    suspend fun executeApplyUnifiedDiff(
        sessionId: String,
        args: JSONObject,
        projectPathDebian: String
    ): ToolExecutionOutcome {
        val patchText = args.optString("patch").ifBlank { args.optString("diff") }
        if (patchText.isBlank()) {
            return ToolExecutionOutcome("Falta parámetro 'patch' (formato diff unificado).", true, summaryLabel = "apply_unified_diff error")
        }

        val workspaceHost = resolveWorkspaceDir(projectPathDebian).canonicalFile
        val patchLines = patchText.replace("\r\n", "\n").lines()
        data class FilePatch(val relPath: String, val hunks: MutableList<List<String>>)
        val filePatches = mutableListOf<FilePatch>()
        var currentPatch: FilePatch? = null
        var i = 0
        while (i < patchLines.size) {
            val line = patchLines[i]
            val activePatch = currentPatch
            when {
                line.startsWith("+++ ") -> {
                    val raw = line.removePrefix("+++ ").substringBefore('\t').trim()
                    val clean = raw.removePrefix("b/").trim()
                    if (clean != "/dev/null") {
                        val fp = FilePatch(clean, mutableListOf())
                        currentPatch = fp
                        filePatches.add(fp)
                    } else {
                        currentPatch = null
                    }
                    i++
                }
                line.startsWith("@@ ") && activePatch != null -> {
                    val hunkLines = mutableListOf(line)
                    i++
                    while (i < patchLines.size) {
                        val l = patchLines[i]
                        if (l.startsWith("@@ ") || l.startsWith("--- ") || l.startsWith("+++ ") || l.startsWith("diff --git ")) break
                        hunkLines.add(l)
                        i++
                    }
                    activePatch.hunks.add(hunkLines)
                }
                else -> i++
            }
        }

        if (filePatches.isEmpty()) {
            return ToolExecutionOutcome(
                output = "No se detectaron secciones '+++ b/archivo' con hunks '@@ ... @@'.",
                isError = true,
                summaryLabel = "apply_unified_diff parse error"
            )
        }

        // Compute all patched contents in memory first so we fail atomically without partial writes
        val stagedWrites = mutableListOf<Triple<File, String, String>>() // (file, before, after)
        for (fp in filePatches) {
            val target = resolveFile(fp.relPath, projectPathDebian).canonicalFile
            if (!target.path.startsWith(workspaceHost.path)) {
                return ToolExecutionOutcome(
                    output = "Ruta fuera del workspace rechazada: ${fp.relPath}",
                    isError = true,
                    summaryLabel = "apply_unified_diff denied"
                )
            }
            val before = if (target.exists()) target.readText().replace("\r\n", "\n") else ""
            val contentLines = if (before.isEmpty()) mutableListOf() else before.split("\n").toMutableList()
            var lineOffset = 0
            for (hunk in fp.hunks) {
                val match = HUNK_HEADER_REGEX.find(hunk.first())
                    ?: return ToolExecutionOutcome("Cabecera hunk inválida: ${hunk.first()}", true, summaryLabel = "apply_unified_diff error")
                val oldStart = (match.groupValues[1].toInt() - 1 + lineOffset).coerceAtLeast(0)
                val body = hunk.drop(1).filterNot { it.startsWith("\\ No newline") }
                val expectedOld = body.filter { it.startsWith(" ") || it.startsWith("-") }.map { it.drop(1) }
                val newLines = body.filter { it.startsWith(" ") || it.startsWith("+") }.map { it.drop(1) }

                val foundAt = findHunkPosition(contentLines, expectedOld, oldStart)
                if (foundAt < 0) {
                    return ToolExecutionOutcome(
                        output = "No se pudo aplicar hunk en '${fp.relPath}' (${hunk.first()}). Ningún archivo fue modificado.",
                        isError = true,
                        summaryLabel = "apply_unified_diff mismatch"
                    )
                }
                repeat(expectedOld.size) { if (foundAt < contentLines.size) contentLines.removeAt(foundAt) }
                contentLines.addAll(foundAt, newLines)
                lineOffset += (newLines.size - expectedOld.size)
            }
            val after = contentLines.joinToString("\n")
            stagedWrites.add(Triple(target, before, after))
        }

        // Write and record diffs
        var lastDiff: DiffRecordEntity? = null
        val summaryLines = mutableListOf<String>()
        for ((target, before, after) in stagedWrites) {
            target.parentFile?.mkdirs()
            target.writeText(after)
            val rel = target.relativeTo(workspaceHost).path.replace("\\", "/")
            val comp = UnifiedDiffGenerator.compute(rel, before, after)
            val diff = DiffRecordEntity(
                id = UUID.randomUUID().toString(),
                sessionId = sessionId,
                filePath = "$projectPathDebian/$rel",
                beforeContent = before,
                afterContent = after,
                unifiedDiff = comp.unifiedDiff,
                additions = comp.additions,
                deletions = comp.deletions
            )
            runCatching { dao.insertDiff(diff) }
            lastDiff = diff
            summaryLines.add("- $rel (+${comp.additions} / -${comp.deletions})")
        }
        return ToolExecutionOutcome(
            output = "Parche aplicado atómicamente en ${stagedWrites.size} archivo(s):\n${summaryLines.joinToString("\n")}",
            diffRecord = lastDiff,
            summaryLabel = "apply_unified_diff (${stagedWrites.size})"
        )
    }

    private fun findHunkPosition(lines: List<String>, expected: List<String>, hintIndex: Int): Int {
        if (expected.isEmpty()) return hintIndex.coerceIn(0, lines.size)
        if (hintIndex >= 0 && hintIndex + expected.size <= lines.size &&
            lines.subList(hintIndex, hintIndex + expected.size) == expected
        ) {
            return hintIndex
        }
        // Fallback search within the file
        for (idx in 0..(lines.size - expected.size)) {
            if (lines.subList(idx, idx + expected.size) == expected) return idx
        }
        return -1
    }

    suspend fun executeFormatAndLint(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val tool = args.optString("tool").trim().lowercase()
        val pathRaw = args.optString("path").trim().ifBlank { "." }
        val fix = args.optBoolean("fix", false)
        val quotedPath = DebianToolExecutor.shellQuote(pathRaw)

        val cmd = when (tool) {
            "prettier" -> "npx --no-install prettier ${if (fix) "--write" else "--check"} $quotedPath"
            "eslint" -> "npx --no-install eslint ${if (fix) "--fix" else ""} $quotedPath".trim()
            "ruff" -> "ruff check ${if (fix) "--fix" else ""} $quotedPath".trim()
            "black" -> "black ${if (fix) "" else "--check"} $quotedPath".trim()
            "gofmt" -> "gofmt ${if (fix) "-w" else "-l"} $quotedPath"
            "rustfmt" -> "rustfmt ${if (fix) "" else "--check"} $quotedPath".trim()
            "ktlint" -> "ktlint ${if (fix) "-F" else ""} $quotedPath".trim()
            "" -> {
                val host = resolveWorkspaceDir(projectPathDebian)
                when {
                    File(host, "package.json").exists() -> "npx --no-install eslint ${if (fix) "--fix" else ""} $quotedPath".trim()
                    File(host, "pyproject.toml").exists() || File(host, "requirements.txt").exists() -> "ruff check ${if (fix) "--fix" else ""} $quotedPath".trim()
                    File(host, "go.mod").exists() -> "gofmt ${if (fix) "-w" else "-l"} $quotedPath"
                    File(host, "Cargo.toml").exists() -> "cargo fmt ${if (fix) "" else "-- --check"}".trim()
                    else -> return ToolExecutionOutcome(
                        output = "No se detectó linter/formatter automático. Especifica tool='prettier|eslint|ruff|black|gofmt|rustfmt|ktlint'.",
                        isError = true,
                        summaryLabel = "format_and_lint no tool"
                    )
                }
            }
            else -> return ToolExecutionOutcome("Herramienta no soportada: $tool", true, summaryLabel = "format_and_lint error")
        }

        val res = prootManager.executeCommand(cmd, workingDirDebian = projectPathDebian, timeoutMs = 60_000L)
        val out = (res.stdout + "\n" + res.stderr).trim().ifBlank { "Sin problemas detectados." }
        return ToolExecutionOutcome(
            output = truncateOutput("=== $cmd (exit=${res.exitCode}) ===\n$out"),
            isError = res.exitCode != 0,
            summaryLabel = "format_and_lint (${if (fix) "fix" else "check"})"
        )
    }

    fun executeHttpRequest(args: JSONObject): ToolExecutionOutcome {
        val url = args.optString("url").trim()
        val method = args.optString("method", "GET").trim().uppercase()
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return ToolExecutionOutcome("URL inválida: solo se permiten http:// o https://.", true, summaryLabel = "http_request error")
        }
        if (method !in setOf("GET", "HEAD", "OPTIONS", "POST", "PUT", "PATCH", "DELETE")) {
            return ToolExecutionOutcome("Método HTTP no soportado: $method", true, summaryLabel = "http_request error")
        }

        val headersObj = args.optJSONObject("headers")
        val contentType = headersObj?.optString("Content-Type")?.takeIf { it.isNotBlank() }
            ?: "application/json; charset=utf-8"
        val bodyStr = if (args.has("body") && !args.isNull("body")) {
            val raw = args.opt("body")
            if (raw is JSONObject || raw is JSONArray) raw.toString() else raw.toString()
        } else null

        val requestBuilder = Request.Builder().url(url)
        headersObj?.let { h ->
            val keys = h.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                requestBuilder.header(k, h.optString(k))
            }
        }
        val requestBody = when {
            method in setOf("GET", "HEAD", "OPTIONS") -> null
            bodyStr != null -> bodyStr.toRequestBody(contentType.toMediaTypeOrNull())
            else -> "".toRequestBody(null)
        }
        requestBuilder.method(method, requestBody)

        val startMs = System.currentTimeMillis()
        return runCatching {
            webClient.newCall(requestBuilder.build()).execute().use { resp ->
                val elapsedMs = System.currentTimeMillis() - startMs
                val rawBody = if (method == "HEAD") "" else resp.body?.string().orEmpty()
                val prettyBody = runCatching {
                    val trimmed = rawBody.trim()
                    when {
                        trimmed.startsWith("{") -> JSONObject(trimmed).toString(2)
                        trimmed.startsWith("[") -> JSONArray(trimmed).toString(2)
                        else -> rawBody
                    }
                }.getOrDefault(rawBody)

                val selectedHeaders = listOf("Content-Type", "Content-Length", "Location", "ETag", "Cache-Control")
                    .mapNotNull { hName -> resp.header(hName)?.let { "$hName: $it" } }

                val out = buildString {
                    appendLine("HTTP ${resp.code} ${resp.message} (${elapsedMs} ms)")
                    if (selectedHeaders.isNotEmpty()) {
                        appendLine("Headers: ${selectedHeaders.joinToString(" | ")}")
                    }
                    if (prettyBody.isNotBlank()) {
                        appendLine()
                        appendLine(prettyBody.take(12_000))
                    }
                }.trim()
                ToolExecutionOutcome(
                    output = truncateOutput(out),
                    isError = resp.code >= 400,
                    summaryLabel = "http $method ${resp.code}"
                )
            }
        }.getOrElse { err ->
            ToolExecutionOutcome(
                output = "Error en petición HTTP $method $url: ${err.localizedMessage}",
                isError = true,
                summaryLabel = "http_request error"
            )
        }
    }

    fun executeSqliteQuery(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val dbPathRaw = args.optString("db_path").trim().ifBlank { args.optString("path").trim() }
        val action = args.optString("action", "tables").trim().lowercase()
        val sql = args.optString("sql").trim()
        val limit = args.optInt("limit", 50).coerceIn(1, 200)
        if (dbPathRaw.isBlank()) {
            return ToolExecutionOutcome("Falta parámetro 'db_path'.", true, summaryLabel = "sqlite_query error")
        }
        val dbFile = resolveFile(dbPathRaw, projectPathDebian).canonicalFile
        val workspaceHost = resolveWorkspaceDir(projectPathDebian).canonicalFile
        if (!dbFile.path.startsWith(workspaceHost.path)) {
            return ToolExecutionOutcome("Acceso denegado fuera del workspace.", true, summaryLabel = "sqlite_query denied")
        }
        if (!dbFile.exists() || !dbFile.isFile) {
            return ToolExecutionOutcome("No se encontró la base SQLite: $dbPathRaw", true, summaryLabel = "sqlite_query 404")
        }

        val queryToRun = when (action) {
            "tables" -> "SELECT name, type FROM sqlite_master WHERE type IN ('table','view') AND name NOT LIKE 'sqlite_%' ORDER BY name"
            "schema" -> "SELECT name, sql FROM sqlite_master WHERE sql IS NOT NULL ORDER BY type, name"
            "query" -> {
                if (sql.isBlank()) return ToolExecutionOutcome("Falta parámetro 'sql' para action='query'.", true, summaryLabel = "sqlite_query error")
                sql
            }
            else -> return ToolExecutionOutcome("Acción inválida '$action'. Usa: tables | schema | query.", true, summaryLabel = "sqlite_query error")
        }

        val readOnly = isReadOnlySql(queryToRun)
        return runCatching {
            val flags = if (readOnly) SQLiteDatabase.OPEN_READONLY else SQLiteDatabase.OPEN_READWRITE
            SQLiteDatabase.openDatabase(dbFile.absolutePath, null, flags).use { db ->
                if (readOnly) {
                    db.rawQuery(queryToRun, null).use { cursor ->
                        val cols = cursor.columnNames.toList()
                        val rows = mutableListOf<String>()
                        var count = 0
                        while (cursor.moveToNext() && count < limit) {
                            val vals = cols.indices.map { idx ->
                                if (cursor.isNull(idx)) "NULL" else (cursor.getString(idx) ?: "").take(120)
                            }
                            rows.add(vals.joinToString(" | "))
                            count++
                        }
                        val out = buildString {
                            appendLine("SQLite (${dbFile.name}) — ${rows.size} fila(s):")
                            appendLine(cols.joinToString(" | "))
                            appendLine("-".repeat(minOf(60, cols.joinToString(" | ").length.coerceAtLeast(10))))
                            rows.forEach { appendLine(it) }
                        }.trim()
                        ToolExecutionOutcome(truncateOutput(out), summaryLabel = "sqlite_query ($count filas)")
                    }
                } else {
                    db.execSQL(queryToRun)
                    ToolExecutionOutcome("Consulta ejecutada correctamente en ${dbFile.name}.", summaryLabel = "sqlite_query write")
                }
            }
        }.getOrElse { err ->
            ToolExecutionOutcome("Error SQLite: ${err.localizedMessage}", true, summaryLabel = "sqlite_query error")
        }
    }

    fun executeStructuredDataQuery(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val pathRaw = args.optString("path").trim()
        val queryPath = args.optString("query").trim()
        if (pathRaw.isBlank()) {
            return ToolExecutionOutcome("Falta parámetro 'path'.", true, summaryLabel = "structured_data_query error")
        }
        val file = resolveFile(pathRaw, projectPathDebian).canonicalFile
        if (!file.exists() || !file.isFile) {
            return ToolExecutionOutcome("Archivo no encontrado: $pathRaw", true, summaryLabel = "structured_data_query 404")
        }
        if (file.length() > 1_000_000L) {
            return ToolExecutionOutcome("El archivo supera 1 MB; usa grep_search o bash con jq/python.", true, summaryLabel = "structured_data_query size")
        }
        val ext = file.extension.lowercase()
        val content = runCatching { file.readText() }.getOrElse {
            return ToolExecutionOutcome("No se pudo leer el archivo.", true, summaryLabel = "structured_data_query error")
        }
        return when (ext) {
            "json" -> queryJsonContent(file.name, content, queryPath)
            "csv", "tsv" -> summarizeCsvContent(file.name, content, if (ext == "tsv") '\t' else ',')
            "yaml", "yml", "toml", "xml" -> summarizeStructuredText(file.name, ext, content, queryPath)
            else -> ToolExecutionOutcome(
                output = "Extensión '.$ext' no reconocida como datos estructurados (json, csv, tsv, yaml, toml, xml).",
                isError = true,
                summaryLabel = "structured_data_query unsupported"
            )
        }
    }

    private fun queryJsonContent(name: String, content: String, dotPath: String): ToolExecutionOutcome = runCatching {
        val trimmed = content.trim()
        var current: Any? = when {
            trimmed.startsWith("{") -> JSONObject(trimmed)
            trimmed.startsWith("[") -> JSONArray(trimmed)
            else -> throw IllegalArgumentException("JSON raíz inválido.")
        }
        if (dotPath.isNotBlank()) {
            val segments = dotPath.trim().trimStart('.').split('.').filter { it.isNotBlank() }
            for (seg in segments) {
                val arrMatch = Regex("^([^\\[]*)\\[(\\d+)]$").find(seg)
                if (arrMatch != null) {
                    val key = arrMatch.groupValues[1]
                    val idx = arrMatch.groupValues[2].toInt()
                    if (key.isNotEmpty()) {
                        current = (current as? JSONObject)?.opt(key)
                    }
                    current = (current as? JSONArray)?.opt(idx)
                } else {
                    current = (current as? JSONObject)?.opt(seg)
                }
                if (current == null) break
            }
        }
        val rendered = when (current) {
            null -> "(null / ruta no encontrada)"
            is JSONObject -> {
                if (dotPath.isBlank()) {
                    val keys = current.keys().asSequence().toList()
                    "JSON Object ($name, ${keys.size} claves): ${keys.take(40).joinToString(", ")}\n\n${current.toString(2).take(4_000)}"
                } else {
                    current.toString(2)
                }
            }
            is JSONArray -> "JSON Array (${current.length()} elementos):\n${current.toString(2).take(6_000)}"
            else -> current.toString()
        }
        ToolExecutionOutcome(truncateOutput(rendered), summaryLabel = "structured_data_query json")
    }.getOrElse { err ->
        ToolExecutionOutcome("Error JSON en $name: ${err.localizedMessage}", true, summaryLabel = "structured_data_query error")
    }

    private fun summarizeCsvContent(name: String, content: String, delimiter: Char): ToolExecutionOutcome {
        val lines = content.replace("\r\n", "\n").lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return ToolExecutionOutcome("CSV vacío ($name).", summaryLabel = "structured_data_query csv")
        val headers = lines.first().split(delimiter).map { it.trim().trim('"') }
        val dataRows = lines.drop(1).map { row -> row.split(delimiter).map { it.trim().trim('"') } }
        val sb = StringBuilder()
        sb.appendLine("CSV $name: ${dataRows.size} filas x ${headers.size} columnas")
        sb.appendLine("Columnas y vacíos:")
        headers.forEachIndexed { idx, col ->
            val values = dataRows.map { it.getOrNull(idx).orEmpty() }
            val nulls = values.count { it.isBlank() }
            val sample = values.filter { it.isNotBlank() }.distinct().take(4).joinToString(", ")
            sb.appendLine("  - $col (vacíos=$nulls) ej: $sample")
        }
        sb.appendLine("\nPrimeras filas:")
        lines.take(6).forEach { sb.appendLine("  $it") }
        return ToolExecutionOutcome(truncateOutput(sb.toString().trim()), summaryLabel = "structured_data_query csv")
    }

    private fun summarizeStructuredText(name: String, ext: String, content: String, query: String): ToolExecutionOutcome {
        val lines = content.lines()
        val matching = if (query.isNotBlank()) {
            lines.withIndex().filter { it.value.contains(query, ignoreCase = true) }
                .take(40)
                .map { "L${it.index + 1}: ${it.value.take(120)}" }
        } else {
            lines.withIndex()
                .filter { (_, l) ->
                    val t = l.trim()
                    when (ext) {
                        "toml" -> t.startsWith("[")
                        "xml" -> t.startsWith("<") && !t.startsWith("</") && !t.startsWith("<?")
                        else -> l.isNotBlank() && !l.startsWith(" ") && !t.startsWith("#")
                    }
                }
                .take(50)
                .map { "L${it.index + 1}: ${it.value.trim().take(120)}" }
        }
        val out = "$ext ($name, ${lines.size} líneas):\n" +
            matching.joinToString("\n").ifBlank { "(sin coincidencias)" }
        return ToolExecutionOutcome(truncateOutput(out), summaryLabel = "structured_data_query $ext")
    }

    suspend fun executeCreateArchive(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val archivePathRaw = args.optString("path").trim()
        val sourceRaw = args.optString("source").trim().ifBlank { "." }
        if (archivePathRaw.isBlank()) {
            return ToolExecutionOutcome("Falta parámetro 'path' para el archivo destino (.zip o .tar.gz).", true, summaryLabel = "archive_tool create error")
        }
        val workspaceHost = resolveWorkspaceDir(projectPathDebian).canonicalFile
        val archiveFile = resolveFile(archivePathRaw, projectPathDebian).canonicalFile
        val sourceFile = resolveFile(sourceRaw, projectPathDebian).canonicalFile
        if (!archiveFile.path.startsWith(workspaceHost.path) || !sourceFile.path.startsWith(workspaceHost.path)) {
            return ToolExecutionOutcome("Origen y archivo destino deben estar dentro del workspace.", true, summaryLabel = "archive_tool denied")
        }
        if (!sourceFile.exists()) {
            return ToolExecutionOutcome("No existe la ruta origen: $sourceRaw", true, summaryLabel = "archive_tool 404")
        }
        archiveFile.parentFile?.mkdirs()

        val lower = archiveFile.name.lowercase()
        return when {
            lower.endsWith(".zip") -> runCatching {
                var added = 0
                ZipOutputStream(archiveFile.outputStream()).use { zos ->
                    val filesToZip = if (sourceFile.isFile) listOf(sourceFile) else {
                        sourceFile.walkTopDown()
                            .onEnter { d -> d == sourceFile || d.name !in SKIP_DIRS }
                            .filter { it.isFile && it.canonicalFile != archiveFile }
                            .toList()
                    }
                    for (f in filesToZip) {
                        val entryName = if (sourceFile.isFile) f.name else f.relativeTo(sourceFile).path.replace("\\", "/")
                        zos.putNextEntry(ZipEntry(entryName))
                        f.inputStream().use { it.copyTo(zos) }
                        zos.closeEntry()
                        added++
                    }
                }
                ToolExecutionOutcome(
                    output = "Archivo ZIP creado: ${archiveFile.name} ($added archivo(s), ${archiveFile.length()} bytes).",
                    summaryLabel = "archive_tool create ($added)"
                )
            }.getOrElse { err ->
                ToolExecutionOutcome("Error creando ZIP: ${err.localizedMessage}", true, summaryLabel = "archive_tool error")
            }
            lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> {
                val cmd = "tar --exclude='.git' --exclude='node_modules' --exclude='build' -czf ${DebianToolExecutor.shellQuote(archiveFile.absolutePath)} -C ${DebianToolExecutor.shellQuote(if (sourceFile.isDirectory) sourceFile.absolutePath else sourceFile.parentFile!!.absolutePath)} ${DebianToolExecutor.shellQuote(if (sourceFile.isDirectory) "." else sourceFile.name)}"
                val res = prootManager.executeCommand(cmd, workingDirDebian = projectPathDebian, timeoutMs = 60_000L)
                ToolExecutionOutcome(
                    output = if (res.exitCode == 0) "Archivo tar.gz creado: ${archiveFile.name}" else "Error creando tar.gz: ${res.stderr}",
                    isError = res.exitCode != 0,
                    summaryLabel = "archive_tool create tar.gz"
                )
            }
            else -> ToolExecutionOutcome("Formato no soportado para create. Usa .zip o .tar.gz.", true, summaryLabel = "archive_tool error")
        }
    }

    fun executeSecretScan(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val pathRaw = args.optString("path").trim().ifBlank { "." }
        val workspaceHost = resolveWorkspaceDir(projectPathDebian).canonicalFile
        val baseDir = resolveFile(pathRaw, projectPathDebian).canonicalFile
        if (!baseDir.exists()) {
            return ToolExecutionOutcome("Ruta no encontrada: $pathRaw", true, summaryLabel = "secret_scan 404")
        }

        val findings = mutableListOf<String>()
        val files = if (baseDir.isFile) listOf(baseDir) else {
            baseDir.walkTopDown()
                .onEnter { d -> d == baseDir || d.name !in SKIP_DIRS }
                .filter { it.isFile && it.length() <= 512_000L }
                .toList()
        }

        for (file in files) {
            if (findings.size >= 80) break
            val rel = if (file.path.startsWith(workspaceHost.path)) {
                file.relativeTo(workspaceHost).path.replace("\\", "/")
            } else file.name
            if (file.name == ".env" || (file.name.startsWith(".env.") && !file.name.endsWith(".example") && !file.name.endsWith(".sample"))) {
                findings.add("[ENV] $rel — archivo de entorno potencialmente sensible")
            }
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: continue
            if (bytes.any { it == 0.toByte() }) continue
            val lines = bytes.toString(Charsets.UTF_8).lines()
            for ((idx, line) in lines.withIndex()) {
                if (findings.size >= 80) break
                for ((label, regex) in SECRET_RULES) {
                    val m = regex.find(line) ?: continue
                    val matched = m.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() } ?: m.value
                    findings.add("[$label] $rel:${idx + 1} — ${redactSecret(matched)}")
                }
            }
        }

        return if (findings.isEmpty()) {
            ToolExecutionOutcome(
                output = "Escaneo limpio: no se detectaron secretos ni archivos .env sensibles en '$pathRaw'.",
                summaryLabel = "secret_scan (0)"
            )
        } else {
            ToolExecutionOutcome(
                output = truncateOutput("Hallazgos potenciales (${findings.size}, valores redactados):\n" + findings.joinToString("\n")),
                summaryLabel = "secret_scan (${findings.size})"
            )
        }
    }
}
