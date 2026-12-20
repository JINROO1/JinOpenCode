package dev.jin.coder.agent

import android.content.Context
import dev.jin.coder.data.AgentDao
import dev.jin.coder.data.DiffRecordEntity
import dev.jin.coder.proot.DebianRootfsInstaller
import dev.jin.coder.proot.DeviceCompatibilityInspector
import dev.jin.coder.proot.ProotProcessManager
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Wave 1 extended agent tools: checkpoint management, move/copy with diffs,
 * code outline, persistent project memory, cross-session search, environment report,
 * and advanced Git (log, branch, worktree).
 */
class ExtendedWorkspaceTools(
    private val installer: DebianRootfsInstaller,
    private val prootManager: ProotProcessManager,
    private val dao: AgentDao,
    private val snapshotManager: WorkspaceSnapshotManager,
    private val worktreeManager: GitWorktreeManager,
    private val resolveFile: (path: String, projectPathDebian: String) -> File,
    private val resolveWorkspaceDir: (projectPathDebian: String) -> File,
    private val truncateOutput: (String) -> String,
    private val appContext: Context? = null
) {
    companion object {
        private val BRANCH_NAME_REGEX = Regex("^[A-Za-z0-9._/-]{1,80}$")
        private val SKIP_DIRS = setOf(
            ".git", "node_modules", "build", ".gradle", "__pycache__", ".venv", "dist", "out", "target"
        )
        private val OUTLINE_PATTERNS = listOf(
            Regex("^\\s*(?:export\\s+)?(?:default\\s+)?(?:abstract\\s+|open\\s+|data\\s+|sealed\\s+|private\\s+|internal\\s+|protected\\s+|public\\s+|suspend\\s+|inline\\s+|async\\s+)*(?:class|interface|object|enum\\s+class|enum|struct|trait|type)\\s+([A-Za-z_][A-Za-z0-9_]*)"),
            Regex("^\\s*(?:export\\s+)?(?:default\\s+)?(?:private\\s+|internal\\s+|protected\\s+|public\\s+|override\\s+|suspend\\s+|inline\\s+|static\\s+|async\\s+)*(?:fun|function|def|fn|func)\\s+(?:<[^>]+>\\s*)?([A-Za-z_][A-Za-z0-9_.]*\\s*\\([^)]*\\))"),
            Regex("^\\s*(?:export\\s+)?(?:const|let|var)\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*(?:async\\s*)?(?:\\([^)]*\\)|[A-Za-z_][A-Za-z0-9_]*)\\s*=>")
        )
    }

    suspend fun executeManageCheckpoints(
        sessionId: String,
        args: JSONObject,
        projectPathDebian: String
    ): ToolExecutionOutcome {
        val action = args.optString("action", "list").trim().lowercase()
        val labelFilter = args.optString("label").trim()
        val idFilter = args.optString("checkpoint_id").trim()
        val allSnapshots = dao.getSnapshotsForSession(sessionId)

        return when (action) {
            "list" -> {
                if (allSnapshots.isEmpty()) {
                    return ToolExecutionOutcome(
                        output = "No hay checkpoints o instantáneas guardadas en esta sesión.",
                        summaryLabel = "manage_checkpoints list (0)"
                    )
                }
                val fmt = SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault())
                val lines = allSnapshots.map { snap ->
                    val count = runCatching { JSONObject(snap.beforeFilesJson).length() }.getOrDefault(0)
                    val tag = if (snap.undone) "[deshecho]" else "[activo]"
                    "- id=${snap.id} | ${snap.label} | $tag | $count arch. | ${fmt.format(Date(snap.createdAt))}"
                }
                ToolExecutionOutcome(
                    output = "Checkpoints de la sesión (${allSnapshots.size}):\n${lines.joinToString("\n")}",
                    summaryLabel = "manage_checkpoints list (${allSnapshots.size})"
                )
            }
            "diff" -> {
                val target = allSnapshots.firstOrNull { snap ->
                    (idFilter.isNotBlank() && snap.id == idFilter) ||
                        (labelFilter.isNotBlank() && snap.label.contains(labelFilter, ignoreCase = true))
                } ?: return ToolExecutionOutcome(
                    output = "No se encontró un checkpoint que coincida con '${idFilter.ifBlank { labelFilter }}'.",
                    isError = true,
                    summaryLabel = "manage_checkpoints diff 404"
                )
                val snapJson = runCatching { JSONObject(target.beforeFilesJson) }.getOrNull()
                    ?: return ToolExecutionOutcome("Datos de checkpoint corruptos.", true, summaryLabel = "manage_checkpoints error")
                val currentTree = snapshotManager.captureTreeMap(projectPathDebian)
                val snapKeys = buildSet {
                    val it = snapJson.keys()
                    while (it.hasNext()) add(it.next())
                }
                val allKeys = (snapKeys + currentTree.keys).sorted()
                val added = mutableListOf<String>()
                val deleted = mutableListOf<String>()
                val modified = mutableListOf<String>()
                for (rel in allKeys) {
                    val oldVal = if (snapJson.has(rel) && !snapJson.isNull(rel)) snapJson.optString(rel) else null
                    val curVal = currentTree[rel]
                    when {
                        oldVal == null && curVal != null -> added.add(rel)
                        oldVal != null && curVal == null -> deleted.add(rel)
                        oldVal != null && curVal != null && oldVal != curVal -> modified.add(rel)
                    }
                }
                val summary = buildString {
                    appendLine("Comparación actual vs '${target.label}' (id=${target.id}):")
                    appendLine("- Modificados: ${modified.size}" + if (modified.isNotEmpty()) " (${modified.take(20).joinToString(", ")})" else "")
                    appendLine("- Añadidos: ${added.size}" + if (added.isNotEmpty()) " (${added.take(20).joinToString(", ")})" else "")
                    appendLine("- Eliminados: ${deleted.size}" + if (deleted.isNotEmpty()) " (${deleted.take(20).joinToString(", ")})" else "")
                }.trim()
                ToolExecutionOutcome(summary, summaryLabel = "manage_checkpoints diff")
            }
            "delete" -> {
                val target = allSnapshots.firstOrNull { snap ->
                    (idFilter.isNotBlank() && snap.id == idFilter) ||
                        (labelFilter.isNotBlank() && snap.label.contains(labelFilter, ignoreCase = true))
                } ?: return ToolExecutionOutcome(
                    output = "No se encontró el checkpoint a eliminar.",
                    isError = true,
                    summaryLabel = "manage_checkpoints delete 404"
                )
                dao.deleteSnapshotById(target.id)
                ToolExecutionOutcome(
                    output = "Checkpoint eliminado: '${target.label}' (id=${target.id}).",
                    summaryLabel = "manage_checkpoints delete"
                )
            }
            else -> ToolExecutionOutcome(
                output = "Acción inválida '$action'. Usa: list | diff | delete.",
                isError = true,
                summaryLabel = "manage_checkpoints error"
            )
        }
    }

    suspend fun executeMoveOrCopyFile(
        sessionId: String,
        args: JSONObject,
        projectPathDebian: String
    ): ToolExecutionOutcome {
        val action = args.optString("action", "move").trim().lowercase()
        val sourceRaw = args.optString("source").trim()
        val destRaw = args.optString("destination").trim()
        val overwrite = args.optBoolean("overwrite", false)
        if (sourceRaw.isBlank() || destRaw.isBlank()) {
            return ToolExecutionOutcome(
                output = "Faltan parámetros 'source' y/o 'destination'.",
                isError = true,
                summaryLabel = "move_or_copy_file error"
            )
        }
        val workspaceHost = resolveWorkspaceDir(projectPathDebian).canonicalFile
        val srcFile = resolveFile(sourceRaw, projectPathDebian).canonicalFile
        val dstFile = resolveFile(destRaw, projectPathDebian).canonicalFile
        if (!srcFile.path.startsWith(workspaceHost.path) || !dstFile.path.startsWith(workspaceHost.path)) {
            return ToolExecutionOutcome(
                output = "Acceso denegado: origen y destino deben estar dentro del workspace ($projectPathDebian).",
                isError = true,
                summaryLabel = "move_or_copy_file denied"
            )
        }
        if (!srcFile.exists()) {
            return ToolExecutionOutcome("No existe el origen: $sourceRaw", true, summaryLabel = "move_or_copy_file 404")
        }
        if (dstFile.exists() && !overwrite) {
            return ToolExecutionOutcome(
                output = "El destino ya existe: $destRaw (pasa overwrite=true para sobrescribir).",
                isError = true,
                summaryLabel = "move_or_copy_file exists"
            )
        }
        if (srcFile == dstFile) {
            return ToolExecutionOutcome("Origen y destino son idénticos.", true, summaryLabel = "move_or_copy_file noop")
        }

        dstFile.parentFile?.mkdirs()
        val prevDestText = if (dstFile.exists() && dstFile.isFile && dstFile.length() <= 256_000L) {
            runCatching { dstFile.readText() }.getOrNull()
        } else null

        var recordedDiff: DiffRecordEntity? = null
        val ok = runCatching {
            when (action) {
                "copy" -> {
                    if (srcFile.isDirectory) {
                        srcFile.copyRecursively(dstFile, overwrite = overwrite)
                    } else {
                        srcFile.copyTo(dstFile, overwrite = overwrite)
                    }
                }
                "move" -> {
                    if (dstFile.exists() && overwrite) {
                        if (dstFile.isDirectory) dstFile.deleteRecursively() else dstFile.delete()
                    }
                    if (!srcFile.renameTo(dstFile)) {
                        if (srcFile.isDirectory) {
                            srcFile.copyRecursively(dstFile, overwrite = true)
                            srcFile.deleteRecursively()
                        } else {
                            srcFile.copyTo(dstFile, overwrite = true)
                            srcFile.delete()
                        }
                    }
                }
                else -> throw IllegalArgumentException("Acción inválida '$action'. Usa 'move' o 'copy'.")
            }

            if (dstFile.isFile && dstFile.length() <= 256_000L) {
                val afterText = dstFile.readText()
                val relDest = dstFile.relativeTo(workspaceHost).path.replace("\\", "/")
                val comp = UnifiedDiffGenerator.compute(relDest, prevDestText.orEmpty(), afterText)
                val diff = DiffRecordEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    filePath = "$projectPathDebian/$relDest",
                    beforeContent = prevDestText.orEmpty(),
                    afterContent = afterText,
                    unifiedDiff = comp.unifiedDiff,
                    additions = comp.additions,
                    deletions = comp.deletions
                )
                runCatching { dao.insertDiff(diff) }
                recordedDiff = diff
            }
        }

        return ok.fold(
            onSuccess = {
                ToolExecutionOutcome(
                    output = "${if (action == "copy") "Copiado" else "Movido"}: $sourceRaw -> $destRaw",
                    diffRecord = recordedDiff,
                    summaryLabel = "$action $sourceRaw -> $destRaw"
                )
            },
            onFailure = { err ->
                ToolExecutionOutcome(
                    output = "Error al ejecutar $action: ${err.localizedMessage}",
                    isError = true,
                    summaryLabel = "move_or_copy_file error"
                )
            }
        )
    }

    fun executeCodeOutline(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val pathRaw = args.optString("path").trim().ifBlank { "." }
        val maxDepth = args.optInt("max_depth", 2).coerceIn(1, 5)
        val includeFilter = args.optString("include").trim()
        val workspaceHost = resolveWorkspaceDir(projectPathDebian).canonicalFile
        val target = resolveFile(pathRaw, projectPathDebian).canonicalFile
        if (!target.exists()) {
            return ToolExecutionOutcome("Ruta no encontrada: $pathRaw", true, summaryLabel = "code_outline 404")
        }

        val includeRegex = if (includeFilter.isNotBlank()) {
            Regex(
                "^" + includeFilter.replace(".", "\\.").replace("*", ".*") + "$",
                RegexOption.IGNORE_CASE
            )
        } else null

        val files = if (target.isFile) {
            listOf(target)
        } else {
            target.walkTopDown()
                .onEnter { dir -> dir == target || (dir.name !in SKIP_DIRS && !dir.name.startsWith(".")) }
                .maxDepth(maxDepth)
                .filter { f ->
                    f.isFile && f.length() <= 256_000L &&
                        (includeRegex == null || includeRegex.matches(f.name)) &&
                        isSourceCodeFile(f.name)
                }
                .take(40)
                .toList()
        }

        if (files.isEmpty()) {
            return ToolExecutionOutcome(
                output = "No se encontraron archivos de código en '$pathRaw'.",
                summaryLabel = "code_outline (0)"
            )
        }

        val out = buildString {
            for (file in files) {
                val rel = if (file.path.startsWith(workspaceHost.path)) {
                    file.relativeTo(workspaceHost).path.replace("\\", "/")
                } else file.name
                val lines = runCatching { file.readLines() }.getOrDefault(emptyList())
                val hits = mutableListOf<String>()
                for ((idx, line) in lines.withIndex()) {
                    val trimmed = line.trim()
                    if (trimmed.startsWith("//") || trimmed.startsWith("#") || trimmed.startsWith("*")) continue
                    if (OUTLINE_PATTERNS.any { it.containsMatchIn(line) }) {
                        hits.add("  L${idx + 1}: ${trimmed.take(110)}")
                        if (hits.size >= 80) break
                    }
                }
                appendLine("$rel (${lines.size} líneas, ${hits.size} símbolos)")
                hits.forEach { appendLine(it) }
                if (hits.isEmpty()) appendLine("  (sin declaraciones detectadas)")
            }
        }
        return ToolExecutionOutcome(
            output = truncateOutput(out.trim()),
            summaryLabel = "code_outline (${files.size} arch.)"
        )
    }

    fun executeProjectMemory(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val action = args.optString("action", "read").trim().lowercase()
        val content = args.optString("content")
        val section = args.optString("section").trim()
        val workspaceHost = resolveWorkspaceDir(projectPathDebian)
        val memoryFile = File(workspaceHost, ".opencode/memory.md")

        return when (action) {
            "read", "list" -> {
                if (!memoryFile.exists()) {
                    ToolExecutionOutcome(
                        output = "No existe .opencode/memory.md en $projectPathDebian. Usa action='write' o 'append' para crear notas persistentes.",
                        summaryLabel = "project_memory read (vacía)"
                    )
                } else {
                    ToolExecutionOutcome(
                        output = truncateOutput(memoryFile.readText()),
                        summaryLabel = "project_memory read"
                    )
                }
            }
            "write" -> {
                if (content.isBlank()) {
                    return ToolExecutionOutcome("Falta parámetro 'content'.", true, summaryLabel = "project_memory error")
                }
                memoryFile.parentFile?.mkdirs()
                memoryFile.writeText(content.trimEnd() + "\n")
                ToolExecutionOutcome(
                    output = "Memoria del proyecto actualizada (.opencode/memory.md, ${content.length} caracteres).",
                    summaryLabel = "project_memory write"
                )
            }
            "append" -> {
                if (content.isBlank()) {
                    return ToolExecutionOutcome("Falta parámetro 'content'.", true, summaryLabel = "project_memory error")
                }
                memoryFile.parentFile?.mkdirs()
                val header = if (section.isNotBlank()) "\n## $section\n" else "\n"
                val entry = "$header${content.trim()}\n"
                if (memoryFile.exists()) memoryFile.appendText(entry) else memoryFile.writeText("# Memoria del proyecto\n$entry")
                ToolExecutionOutcome(
                    output = "Nota añadida a .opencode/memory.md.",
                    summaryLabel = "project_memory append"
                )
            }
            "delete" -> {
                if (memoryFile.exists()) memoryFile.delete()
                ToolExecutionOutcome("Memoria del proyecto eliminada (.opencode/memory.md).", summaryLabel = "project_memory delete")
            }
            else -> ToolExecutionOutcome(
                output = "Acción inválida '$action'. Usa: read | list | write | append | delete.",
                isError = true,
                summaryLabel = "project_memory error"
            )
        }
    }

    suspend fun executeSessionSearch(args: JSONObject): ToolExecutionOutcome {
        val query = args.optString("query").trim()
        val limit = args.optInt("limit", 10).coerceIn(1, 30)
        if (query.isBlank()) {
            return ToolExecutionOutcome("Falta parámetro 'query'.", true, summaryLabel = "session_search error")
        }
        val hits = dao.searchMessages(query, limit)
        if (hits.isEmpty()) {
            return ToolExecutionOutcome(
                output = "No se encontraron mensajes previos que contengan '$query'.",
                summaryLabel = "session_search (0)"
            )
        }
        val sessionsMap = dao.getSessionsOnce().associateBy { it.id }
        val fmt = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
        val body = hits.joinToString("\n\n") { msg ->
            val sessionTitle = sessionsMap[msg.sessionId]?.title ?: msg.sessionId.take(8)
            val idx = msg.content.indexOf(query, ignoreCase = true).coerceAtLeast(0)
            val start = (idx - 80).coerceAtLeast(0)
            val end = (idx + query.length + 140).coerceAtMost(msg.content.length)
            val snippet = msg.content.substring(start, end).replace('\n', ' ')
            "[$sessionTitle · ${msg.role} · ${fmt.format(Date(msg.createdAt))}]\n...$snippet..."
        }
        return ToolExecutionOutcome(
            output = truncateOutput("Resultados en sesiones (${hits.size}):\n\n$body"),
            summaryLabel = "session_search (${hits.size})"
        )
    }

    suspend fun executeDeviceAndEnvInfo(projectPathDebian: String): ToolExecutionOutcome {
        val workspaceHost = resolveWorkspaceDir(projectPathDebian)
        val totalMb = workspaceHost.totalSpace / (1024 * 1024)
        val freeMb = workspaceHost.usableSpace / (1024 * 1024)
        val rt = Runtime.getRuntime()
        val heapUsedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
        val heapMaxMb = rt.maxMemory() / (1024 * 1024)

        val sb = StringBuilder()
        sb.appendLine("=== Entorno de ejecución ===")
        sb.appendLine("Workspace activo: $projectPathDebian")
        sb.appendLine("Disco libre/total: ${freeMb} MB / ${totalMb} MB")
        sb.appendLine("Heap JVM usado/máx: ${heapUsedMb} MB / ${heapMaxMb} MB")

        appContext?.let { ctx ->
            val report = runCatching { DeviceCompatibilityInspector.inspect(ctx) }.getOrNull()
            if (report != null) {
                sb.appendLine("Android: ${report.androidVersion} (API ${report.apiLevel})")
                sb.appendLine("ABI: ${report.primaryAbi} (Debian ${report.debianArch})")
                sb.appendLine("Tamaño de página: ${report.pageSizeBytes} bytes (16KB=${report.is16KbPageSize})")
                sb.appendLine("Modo ejecución: ${report.executionModeLabel}")
                sb.appendLine("PRoot nativo: ${report.hasProotBinary} | PTY bridge: ${report.ptyBridgeLoaded}")
            }
        }

        val toolCheckCmd = "for t in git node npm python3 pip3 go cargo gcc g++ rustc sqlite3 jq rg curl tar unzip; do command -v \$t >/dev/null 2>&1 && echo \"+\$t\" || echo \"-\$t\"; done"
        val check = runCatching {
            prootManager.executeCommand(toolCheckCmd, workingDirDebian = projectPathDebian, timeoutMs = 10_000L)
        }.getOrNull()
        if (check != null && check.stdout.isNotBlank()) {
            val present = mutableListOf<String>()
            val missing = mutableListOf<String>()
            check.stdout.lines().forEach { line ->
                val t = line.trim()
                when {
                    t.startsWith("+") -> present.add(t.drop(1))
                    t.startsWith("-") -> missing.add(t.drop(1))
                }
            }
            sb.appendLine("CLI disponibles: ${present.joinToString(", ").ifBlank { "(ninguna)" }}")
            sb.appendLine("CLI ausentes: ${missing.joinToString(", ").ifBlank { "(ninguna)" }}")
        }
        return ToolExecutionOutcome(output = sb.toString().trim(), summaryLabel = "device_and_env_info")
    }

    suspend fun executeGitLog(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val limit = args.optInt("limit", 15).coerceIn(1, 50)
        val pathFilter = args.optString("path").trim()
        val since = args.optString("since").trim()
        val sb = StringBuilder("git log -n $limit --stat --pretty=format:'%h | %ad | %an | %s' --date=short")
        if (since.isNotBlank()) {
            sb.append(" --since=").append(DebianToolExecutor.shellQuote(since))
        }
        if (pathFilter.isNotBlank()) {
            sb.append(" -- ").append(DebianToolExecutor.shellQuote(pathFilter))
        }
        val res = prootManager.executeCommand(sb.toString(), workingDirDebian = projectPathDebian, timeoutMs = 15_000L)
        return ToolExecutionOutcome(
            output = truncateOutput(
                if (res.exitCode == 0) res.stdout.ifBlank { "(sin commits)" }
                else "[Error git_log]\n${res.stderr}\n${res.stdout}".trim()
            ),
            isError = res.exitCode != 0,
            summaryLabel = "git_log (-n $limit)"
        )
    }

    suspend fun executeGitBranch(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val action = args.optString("action", "list").trim().lowercase()
        val branchName = args.optString("name").trim()
        if (action != "list" && (branchName.isBlank() || !BRANCH_NAME_REGEX.matches(branchName) || branchName.contains(".."))) {
            return ToolExecutionOutcome(
                output = "Nombre de rama inválido: '$branchName'.",
                isError = true,
                summaryLabel = "git_branch error"
            )
        }
        val cmd = when (action) {
            "list" -> "git branch -vv --all"
            "create" -> "git checkout -b ${DebianToolExecutor.shellQuote(branchName)}"
            "switch" -> "git checkout ${DebianToolExecutor.shellQuote(branchName)}"
            "delete" -> "git branch -d ${DebianToolExecutor.shellQuote(branchName)}"
            else -> return ToolExecutionOutcome(
                output = "Acción inválida '$action'. Usa: list | create | switch | delete.",
                isError = true,
                summaryLabel = "git_branch error"
            )
        }
        val res = prootManager.executeCommand(cmd, workingDirDebian = projectPathDebian, timeoutMs = 15_000L)
        return ToolExecutionOutcome(
            output = truncateOutput(
                if (res.exitCode == 0) res.stdout.ifBlank { "Operación git branch '$action' completada." }
                else "[Error git_branch]\n${res.stderr}\n${res.stdout}".trim()
            ),
            isError = res.exitCode != 0,
            summaryLabel = "git_branch ($action)"
        )
    }

    suspend fun executeGitWorktree(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val action = args.optString("action", "list").trim().lowercase()
        return when (action) {
            "list" -> {
                val res = prootManager.executeCommand("git worktree list", workingDirDebian = projectPathDebian, timeoutMs = 15_000L)
                ToolExecutionOutcome(
                    output = if (res.exitCode == 0) res.stdout.ifBlank { "(sin worktrees adicionales)" }
                    else "[Error git_worktree list]\n${res.stderr}\n${res.stdout}".trim(),
                    isError = res.exitCode != 0,
                    summaryLabel = "git_worktree list"
                )
            }
            "create" -> {
                val slug = args.optString("slug").trim().ifBlank { args.optString("name").trim() }
                val res = worktreeManager.createWorktree(slug)
                ToolExecutionOutcome(
                    output = res.message,
                    isError = !res.success,
                    summaryLabel = "git_worktree create"
                )
            }
            "remove" -> {
                val path = args.optString("path").trim()
                val msg = worktreeManager.removeWorktree(path)
                val failed = msg.startsWith("Solo se eliminan")
                ToolExecutionOutcome(
                    output = msg,
                    isError = failed,
                    summaryLabel = "git_worktree remove"
                )
            }
            else -> ToolExecutionOutcome(
                output = "Acción inválida '$action'. Usa: list | create | remove.",
                isError = true,
                summaryLabel = "git_worktree error"
            )
        }
    }

    private fun isSourceCodeFile(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in setOf(
            "kt", "kts", "java", "js", "jsx", "ts", "tsx", "mjs", "cjs",
            "py", "go", "rs", "c", "h", "cpp", "hpp", "cc", "cs", "php", "rb", "swift", "sh"
        )
    }
}
