package dev.jin.coder.agent

import dev.jin.coder.ai.McpClientManager
import dev.jin.coder.ai.McpDiscoveredTool
import dev.jin.coder.ai.McpServerConfig
import dev.jin.coder.ai.ToolCallRequest
import dev.jin.coder.data.AgentDao
import dev.jin.coder.data.DiffRecordEntity
import dev.jin.coder.proot.DebianRootfsInstaller
import dev.jin.coder.proot.ProotProcessManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.TimeUnit

data class WorkspaceFileEntry(
    val relativePath: String,
    val debianPath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long
)

data class ToolExecutionOutcome(
    val output: String,
    val isError: Boolean = false,
    val diffRecord: DiffRecordEntity? = null,
    val summaryLabel: String
)

class DebianToolExecutor(
    private val installer: DebianRootfsInstaller,
    private val prootManager: ProotProcessManager,
    private val dao: AgentDao,
    private val mcpClient: McpClientManager = McpClientManager(prootManager),
    private val lspClient: LspClientManager = LspClientManager(prootManager),
    private val pluginHost: PluginHostManager? = null,
    private val webClient: OkHttpClient = dev.jin.coder.egress.ProxyRouterHolder.buildDynamicClient(
        connectTimeoutSec = 15L,
        readTimeoutSec = 20L
    ),
    private val snapshotManager: WorkspaceSnapshotManager = WorkspaceSnapshotManager(installer, dao),
    private val appContext: android.content.Context? = null,
    private val onAttachImageBase64: ((String) -> Unit)? = null,
    private val onOpenUiTarget: ((target: String, path: String?) -> Unit)? = null,
    private val onNotifyFallback: ((String) -> Unit)? = null
) {
    private val worktreeManager by lazy { GitWorktreeManager(installer, prootManager) }
    internal val extendedTools by lazy {
        ExtendedWorkspaceTools(
            installer = installer,
            prootManager = prootManager,
            dao = dao,
            snapshotManager = snapshotManager,
            worktreeManager = worktreeManager,
            resolveFile = ::resolveWorkspaceOrDebianFile,
            resolveWorkspaceDir = ::resolveWorkspaceDirHost,
            truncateOutput = { text -> truncateTextHeadTail(text) },
            appContext = appContext
        )
    }
    internal val qualityTools by lazy {
        DeveloperQualityTools(
            prootManager = prootManager,
            dao = dao,
            webClient = webClient,
            resolveFile = ::resolveWorkspaceOrDebianFile,
            resolveWorkspaceDir = ::resolveWorkspaceDirHost,
            truncateOutput = { text -> truncateTextHeadTail(text) }
        )
    }
    internal val mobileAndGitTools by lazy {
        MobileAndAdvancedGitTools(
            prootManager = prootManager,
            resolveFile = ::resolveWorkspaceOrDebianFile,
            resolveWorkspaceDir = ::resolveWorkspaceDirHost,
            truncateOutput = { text -> truncateTextHeadTail(text) },
            appContext = appContext,
            onAttachImageBase64 = onAttachImageBase64,
            onOpenUiTarget = onOpenUiTarget,
            onNotifyFallback = onNotifyFallback
        )
    }

    companion object {
        private val JOB_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")
        private val DIGITS_ONLY_REGEX = Regex("^[0-9]+$")
        val PLAN_BLOCKED_BUILTIN_TOOLS = setOf(
            "write_file",
            "edit_file",
            "patch_file",
            "delete_file",
            "bash",
            "batch_replace",
            "restore_checkpoint",
            "git_commit",
            "move_or_copy_file",
            "run_tests",
            "apply_unified_diff",
            "git_undo_or_restore"
        )

        internal fun shellQuote(value: String): String =
            "'" + value.replace("'", "'\"'\"'") + "'"
    }

    fun evaluateToolPermission(
        toolCall: ToolCallRequest,
        projectConfig: OpencodeProjectConfigData,
        autoApproveSafeTools: Boolean,
        autoApproveBash: Boolean,
        trustedReadOnlyToolNames: Set<String> = emptySet()
    ): ToolPermissionAction {
        val args = runCatching { JSONObject(toolCall.argumentsJson) }.getOrDefault(JSONObject())
        val target = when (toolCall.name) {
            "bash" -> args.optString("command")
            "webfetch" -> args.optString("url")
            "websearch" -> args.optString("query")
            else -> args.optString("path")
        }
        val permToolKey = when (toolCall.name) {
            "write_file", "edit_file", "patch_file", "delete_file", "batch_replace", "restore_checkpoint", "git_commit", "move_or_copy_file", "apply_unified_diff" -> "edit"
            else -> toolCall.name
        }
        OpencodeProjectConfigLoader.evaluatePermission(projectConfig, permToolKey, target)?.let {
            return it
        }
        return when (toolCall.name) {
            "read_file", "list_files", "glob", "grep_search", "find_symbol", "todoread", "todowrite",
            "lsp_diagnostics", "lsp_query", "webfetch", "websearch", "skill", "app_docs", "question", "task",
            "job_manager", "list_ports", "git_status", "git_diff", "file_tree", "create_checkpoint", "archive_tool",
            "enable_toolset", "code_outline", "session_search", "device_and_env_info", "git_log",
            "find_references", "structured_data_query", "secret_scan",
            "read_image", "notify_user", "open_in_ui", "git_blame", "diff_files" ->
                if (autoApproveSafeTools) ToolPermissionAction.ALLOW else ToolPermissionAction.ASK
            "clipboard_tool" -> {
                val action = args.optString("action", "copy").lowercase()
                if (action == "read") ToolPermissionAction.ASK
                else if (autoApproveSafeTools) ToolPermissionAction.ALLOW else ToolPermissionAction.ASK
            }
            "manage_checkpoints", "git_branch", "git_worktree", "project_memory",
            "format_and_lint", "http_request", "sqlite_query", "package_manager", "git_stash" ->
                if (AgentToolsets.isBlockedInPlanMode(toolCall.name, toolCall.argumentsJson)) ToolPermissionAction.ALLOW
                else if (autoApproveSafeTools) ToolPermissionAction.ALLOW else ToolPermissionAction.ASK
            "write_file", "edit_file", "patch_file", "delete_file", "batch_replace", "restore_checkpoint", "git_commit", "move_or_copy_file", "apply_unified_diff", "git_undo_or_restore" -> ToolPermissionAction.ALLOW
            "run_tests" -> if (autoApproveBash) ToolPermissionAction.ALLOW else ToolPermissionAction.ASK
            "bash" -> if (autoApproveBash) ToolPermissionAction.ALLOW else ToolPermissionAction.ASK
            else -> when {
                trustedReadOnlyToolNames.any { it.equals(toolCall.name, ignoreCase = true) } ->
                    if (autoApproveSafeTools) ToolPermissionAction.ALLOW else ToolPermissionAction.ASK
                autoApproveBash -> ToolPermissionAction.ALLOW
                else -> ToolPermissionAction.ASK
            }
        }
    }

    fun requiresPermissionApproval(
        toolCall: ToolCallRequest,
        autoApproveSafeTools: Boolean,
        autoApproveBash: Boolean
    ): Boolean = evaluateToolPermission(
        toolCall = toolCall,
        projectConfig = OpencodeProjectConfigData(),
        autoApproveSafeTools = autoApproveSafeTools,
        autoApproveBash = autoApproveBash
    ) != ToolPermissionAction.ALLOW

    suspend fun executeTool(
        sessionId: String,
        toolCall: ToolCallRequest,
        mcpServers: List<McpServerConfig> = emptyList(),
        mcpTools: List<McpDiscoveredTool> = emptyList(),
        pluginTools: List<PluginDiscoveredTool> = emptyList(),
        projectConfig: OpencodeProjectConfigData = loadProjectConfig(),
        projectPathDebian: String = "/root/workspace"
    ): ToolExecutionOutcome = withContext(Dispatchers.IO) {
        val args = runCatching { JSONObject(toolCall.argumentsJson) }.getOrDefault(JSONObject())
        when (toolCall.name) {
            "read_file" -> executeReadFile(args, projectPathDebian)
            "list_files" -> executeListFiles(args, projectPathDebian)
            "glob" -> executeGlob(args, projectPathDebian)
            "grep_search" -> executeGrepSearch(args, projectPathDebian)
            "find_symbol" -> executeFindSymbol(args, projectPathDebian)
            "webfetch" -> executeWebFetch(args)
            "websearch" -> executeWebSearch(args)
            "skill" -> executeSkill(args, projectConfig)
            "app_docs" -> executeAppDocs(args)
            "todoread" -> executeTodoRead(sessionId)
            "todowrite" -> executeTodoWrite(sessionId, args)
            "lsp_diagnostics" -> executeLspDiagnostics(args, projectPathDebian)
            "lsp_query" -> executeLspQuery(args, projectPathDebian)
            "write_file" -> executeWriteFile(sessionId, args, projectPathDebian)
            "edit_file" -> executeEditFile(sessionId, args, projectPathDebian)
            "patch_file" -> executePatchFile(sessionId, args, projectPathDebian)
            "delete_file" -> executeDeleteFile(sessionId, args, projectPathDebian)
            "batch_replace" -> executeBatchReplace(sessionId, args, projectPathDebian)
            "bash" -> executeBash(args, projectPathDebian)
            "job_manager" -> executeJobManager(args, projectPathDebian)
            "list_ports" -> executeListPorts()
            "git_status" -> executeGitStatus(args, projectPathDebian)
            "git_diff" -> executeGitDiff(args, projectPathDebian)
            "git_commit" -> executeGitCommit(args, projectPathDebian)
            "file_tree" -> executeFileTree(args, projectPathDebian)
            "create_checkpoint" -> executeCreateCheckpoint(sessionId, args, projectPathDebian)
            "restore_checkpoint" -> executeRestoreCheckpoint(sessionId, args)
            "archive_tool" -> if (args.optString("action", "list").trim().lowercase() == "create") {
                qualityTools.executeCreateArchive(args, projectPathDebian)
            } else {
                executeArchiveTool(args, projectPathDebian)
            }
            "enable_toolset" -> AgentToolsets.executeEnableToolset(args)
            "manage_checkpoints" -> extendedTools.executeManageCheckpoints(sessionId, args, projectPathDebian)
            "move_or_copy_file" -> extendedTools.executeMoveOrCopyFile(sessionId, args, projectPathDebian)
            "code_outline" -> extendedTools.executeCodeOutline(args, projectPathDebian)
            "project_memory" -> extendedTools.executeProjectMemory(args, projectPathDebian)
            "session_search" -> extendedTools.executeSessionSearch(args)
            "device_and_env_info" -> extendedTools.executeDeviceAndEnvInfo(projectPathDebian)
            "git_log" -> extendedTools.executeGitLog(args, projectPathDebian)
            "git_branch" -> extendedTools.executeGitBranch(args, projectPathDebian)
            "git_worktree" -> extendedTools.executeGitWorktree(args, projectPathDebian)
            "run_tests" -> qualityTools.executeRunTests(args, projectPathDebian)
            "find_references" -> qualityTools.executeFindReferences(args, projectPathDebian)
            "apply_unified_diff" -> qualityTools.executeApplyUnifiedDiff(sessionId, args, projectPathDebian)
            "format_and_lint" -> qualityTools.executeFormatAndLint(args, projectPathDebian)
            "http_request" -> qualityTools.executeHttpRequest(args)
            "sqlite_query" -> qualityTools.executeSqliteQuery(args, projectPathDebian)
            "structured_data_query" -> qualityTools.executeStructuredDataQuery(args, projectPathDebian)
            "secret_scan" -> qualityTools.executeSecretScan(args, projectPathDebian)
            "read_image" -> mobileAndGitTools.executeReadImage(args, projectPathDebian)
            "notify_user" -> mobileAndGitTools.executeNotifyUser(args)
            "open_in_ui" -> mobileAndGitTools.executeOpenInUi(args, projectPathDebian)
            "clipboard_tool" -> mobileAndGitTools.executeClipboardTool(args)
            "package_manager" -> mobileAndGitTools.executePackageManager(args, projectPathDebian)
            "git_blame" -> mobileAndGitTools.executeGitBlame(args, projectPathDebian)
            "git_stash" -> mobileAndGitTools.executeGitStash(args, projectPathDebian)
            "git_undo_or_restore" -> mobileAndGitTools.executeGitUndoOrRestore(args, projectPathDebian)
            "diff_files" -> mobileAndGitTools.executeDiffFiles(args, projectPathDebian)
            else -> {
                val matchedPlugin = pluginTools.firstOrNull { it.toolName == toolCall.name }
                if (matchedPlugin != null && pluginHost != null) {
                    pluginHost.executePluginTool(sessionId, matchedPlugin.toolName, args)
                } else {
                    val matchedMcp = mcpTools.firstOrNull { it.qualifiedName == toolCall.name }
                    if (matchedMcp != null) {
                        executeMcpTool(matchedMcp, args, mcpServers)
                    } else {
                        ToolExecutionOutcome(
                            output = "Herramienta desconocida: ${toolCall.name}",
                            isError = true,
                            summaryLabel = "Error ${toolCall.name}"
                        )
                    }
                }
            }
        }
    }

    suspend fun revertDiff(diff: DiffRecordEntity): Boolean = withContext(Dispatchers.IO) {
        val targetFile = resolveWorkspaceOrDebianFile(diff.filePath)
        runCatching {
            targetFile.parentFile?.mkdirs()
            targetFile.writeText(diff.beforeContent)
            dao.updateDiff(diff.copy(reverted = true))
            true
        }.getOrDefault(false)
    }

    fun listWorkspaceTree(projectPathDebian: String = "/root/workspace"): List<WorkspaceFileEntry> {
        val workspace = resolveWorkspaceDirHost(projectPathDebian)
        if (!workspace.exists()) return emptyList()
        val cleanBase = projectPathDebian.trimEnd('/')
        val entries = mutableListOf<WorkspaceFileEntry>()
        workspace.walkTopDown()
            .onEnter { dir -> dir.name != ".git" && dir.name != "node_modules" }
            .maxDepth(4)
            .filter { it != workspace }
            .take(150)
            .forEach { file ->
                val rel = file.relativeTo(workspace).path
                entries.add(
                    WorkspaceFileEntry(
                        relativePath = rel,
                        debianPath = "$cleanBase/$rel",
                        isDirectory = file.isDirectory,
                        sizeBytes = if (file.isFile) file.length() else 0L
                    )
                )
            }
        return entries.sortedWith(compareBy<WorkspaceFileEntry> { !it.isDirectory }.thenBy { it.relativePath })
    }

    fun loadProjectConfig(projectPathDebian: String = "/root/workspace"): OpencodeProjectConfigData {
        return OpencodeProjectConfigLoader.load(installer.rootfsBaseDir, resolveWorkspaceDirHost(projectPathDebian))
    }

    fun loadProjectAgentsMd(): String? = loadProjectConfig().agentsInstructions

    fun loadOpencodeJsonMcpServers(): List<McpServerConfig> = loadProjectConfig().mcpServers

    private fun executeReadFile(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val pathsArr = args.optJSONArray("paths")
        if (pathsArr != null && pathsArr.length() > 1) {
            val list = (0 until pathsArr.length()).mapNotNull { i ->
                pathsArr.optString(i).trim().takeIf { it.isNotBlank() }
            }
            if (list.isNotEmpty()) {
                return executeReadMultipleFiles(list, projectPathDebian)
            }
        }
        val pathRaw = args.optString("path").trim()
        if (pathRaw.contains(",") && !pathRaw.contains("\n")) {
            val split = pathRaw.split(",").map { it.trim() }.filter { it.isNotBlank() }
            if (split.size > 1) {
                return executeReadMultipleFiles(split, projectPathDebian)
            }
        }

        val path = pathRaw.ifBlank {
            pathsArr?.optString(0)?.trim()?.takeIf { it.isNotBlank() }
                ?: return ToolExecutionOutcome("Falta parámetro path o paths", true, null, "read_file error")
        }
        val file = resolveWorkspaceOrDebianFile(path, projectPathDebian)
        if (!file.exists()) {
            return ToolExecutionOutcome("Archivo no encontrado: $path", true, null, "read $path (404)")
        }
        if (file.isDirectory) {
            return executeListFiles(JSONObject().put("path", path), projectPathDebian)
        }
        val offset = args.optInt("offset", 1).coerceAtLeast(1)
        val limit = args.optInt("limit", 200).coerceIn(1, 500)
        val allLines = file.readLines()
        if (allLines.isEmpty()) {
            return ToolExecutionOutcome(
                output = "(archivo vacío, 0 líneas)",
                isError = false,
                summaryLabel = "read $path (vacío)"
            )
        }
        if (offset > allLines.size) {
            return ToolExecutionOutcome(
                output = "[Offset $offset fuera de rango: el archivo $path solo tiene ${allLines.size} líneas]",
                isError = true,
                summaryLabel = "read $path (offset fuera de rango)"
            )
        }
        val slice = allLines.drop(offset - 1).take(limit)
        val endLine = (offset + slice.size - 1).coerceAtMost(allLines.size)
        val remaining = (allLines.size - endLine).coerceAtLeast(0)
        val formatted = slice.mapIndexed { idx, line -> "${offset + idx}| $line" }.joinToString("\n")
        val header = if (remaining > 0 || offset > 1) {
            "[Líneas $offset..$endLine de ${allLines.size} totales · Quedan $remaining líneas pendientes (usa offset=${endLine + 1} para continuar)]\n"
        } else {
            "[Archivo completo: ${allLines.size} líneas]\n"
        }
        return ToolExecutionOutcome(
            output = header + formatted,
            isError = false,
            summaryLabel = "read $path ($offset..$endLine de ${allLines.size})"
        )
    }

    private fun executeReadMultipleFiles(paths: List<String>, projectPathDebian: String): ToolExecutionOutcome {
        val maxFiles = paths.take(10)
        val sb = StringBuilder()
        var filesFound = 0
        maxFiles.forEachIndexed { idx, p ->
            val file = resolveWorkspaceOrDebianFile(p, projectPathDebian)
            val debPath = toDebianDisplayPath(file)
            sb.appendLine("=== Archivo ${idx + 1}/${maxFiles.size}: $debPath ===")
            if (!file.exists()) {
                sb.appendLine("(no encontrado: $p)\n")
            } else if (file.isDirectory) {
                val items = file.listFiles()?.take(40)?.joinToString("\n") { if (it.isDirectory) "[DIR] ${it.name}/" else "[FILE] ${it.name}" }.orEmpty()
                sb.appendLine(items.ifEmpty { "(directorio vacío)" }).appendLine()
                filesFound++
            } else {
                val allLines = file.readLines()
                val limit = 200
                val slice = allLines.take(limit)
                val remaining = (allLines.size - slice.size).coerceAtLeast(0)
                if (remaining > 0) {
                    sb.appendLine("[Primeras ${slice.size} de ${allLines.size} líneas · Quedan $remaining líneas pendientes]")
                } else {
                    sb.appendLine("[Archivo completo: ${allLines.size} líneas]")
                }
                slice.forEachIndexed { lineIdx, lineText ->
                    sb.appendLine("${lineIdx + 1}| $lineText")
                }
                sb.appendLine()
                filesFound++
            }
        }
        return ToolExecutionOutcome(
            output = sb.toString().trimEnd(),
            isError = filesFound == 0,
            summaryLabel = "read_files (${maxFiles.size} archivos)"
        )
    }

    private fun executeListFiles(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val path = args.optString("path", projectPathDebian).ifBlank { projectPathDebian }
        val dir = resolveWorkspaceOrDebianFile(path, projectPathDebian)
        if (!dir.exists() || !dir.isDirectory) {
            return ToolExecutionOutcome("Directorio no encontrado: $path", true, null, "list $path (404)")
        }
        val items = dir.listFiles()
            ?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name })
            ?.take(120)
            ?.joinToString("\n") { f ->
                if (f.isDirectory) "[DIR]  ${f.name}/" else "[FILE] ${f.name} (${f.length()} B)"
            }
            .orEmpty()
        return ToolExecutionOutcome(
            output = items.ifEmpty { "(directorio vacío)" },
            isError = false,
            summaryLabel = "list $path"
        )
    }

    private fun executeGlob(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val pattern = args.optString("pattern")
        if (pattern.isBlank()) {
            return ToolExecutionOutcome("Falta parámetro pattern", true, null, "glob error")
        }
        val basePath = args.optString("path", projectPathDebian).ifBlank { projectPathDebian }
        val baseDir = resolveWorkspaceOrDebianFile(basePath, projectPathDebian)
        if (!baseDir.exists()) {
            return ToolExecutionOutcome("Ruta no encontrada: $basePath", true, null, "glob 404")
        }
        val regex = globToRegex(pattern)
        val matches = baseDir.walkTopDown()
            .onEnter { it.name != ".git" && it.name != "node_modules" }
            .maxDepth(7)
            .filter { it.isFile }
            .mapNotNull { file ->
                val rel = file.relativeTo(baseDir).path.replace("\\", "/")
                if (regex.matches(rel) || regex.matches(file.name)) "/${file.relativeTo(installer.rootfsBaseDir).path}" else null
            }
            .take(100)
            .toList()
        return ToolExecutionOutcome(
            output = if (matches.isEmpty()) "Sin archivos para '$pattern'" else matches.joinToString("\n"),
            isError = false,
            summaryLabel = "glob '$pattern' (${matches.size})"
        )
    }

    private fun globToRegex(glob: String): Regex {
        val sb = StringBuilder("^")
        var i = 0
        while (i < glob.length) {
            when {
                glob.startsWith("**/", i) -> {
                    sb.append("(?:.*/)?")
                    i += 3
                }
                glob.startsWith("**", i) -> {
                    sb.append(".*")
                    i += 2
                }
                glob[i] == '*' -> {
                    sb.append("[^/]*")
                    i++
                }
                glob[i] == '?' -> {
                    sb.append("[^/]")
                    i++
                }
                glob[i] in ".^$+{}[]()|\\" -> {
                    sb.append("\\").append(glob[i])
                    i++
                }
                else -> {
                    sb.append(glob[i])
                    i++
                }
            }
        }
        sb.append("$")
        return Regex(sb.toString())
    }

    private fun executeGrepSearch(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val patternStr = args.optString("pattern")
        if (patternStr.isBlank()) {
            return ToolExecutionOutcome("Falta parámetro pattern", true, null, "grep error")
        }
        val basePath = args.optString("path", projectPathDebian).ifBlank { projectPathDebian }
        val includePattern = args.optString("include").trim()
        val includeRegex = includePattern.takeIf { it.isNotBlank() }?.let { globToRegex(it) }
        val baseDir = resolveWorkspaceOrDebianFile(basePath, projectPathDebian)
        if (!baseDir.exists()) {
            return ToolExecutionOutcome("Ruta no encontrada: $basePath", true, null, "grep 404")
        }
        val regex = runCatching { Regex(patternStr, RegexOption.IGNORE_CASE) }.getOrNull()
        val matches = mutableListOf<String>()
        baseDir.walkTopDown()
            .onEnter { it.name != ".git" && it.name != "node_modules" }
            .maxDepth(6)
            .filter { it.isFile && it.length() < 512_000 }
            .filter { file ->
                if (includeRegex == null) true
                else {
                    val rel = file.relativeTo(baseDir).path.replace("\\", "/")
                    includeRegex.matches(rel) || includeRegex.matches(file.name)
                }
            }
            .forEach { file ->
                if (matches.size >= 60) return@forEach
                runCatching {
                    file.readLines().forEachIndexed { idx, line ->
                        if (matches.size >= 60) return@forEachIndexed
                        val hit = if (regex != null) regex.containsMatchIn(line) else line.contains(patternStr, ignoreCase = true)
                        if (hit) {
                            val rel = file.relativeTo(installer.rootfsBaseDir).path
                            matches.add("/$rel:${idx + 1}: ${line.trim().take(140)}")
                        }
                    }
                }
            }
        return ToolExecutionOutcome(
            output = if (matches.isEmpty()) "Sin coincidencias para '$patternStr'" else matches.joinToString("\n"),
            isError = false,
            summaryLabel = "grep '$patternStr' (${matches.size})"
        )
    }

    private fun executeFindSymbol(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val name = args.optString("name").trim()
        if (name.isBlank()) {
            return ToolExecutionOutcome("Falta parámetro name", true, null, "find_symbol error")
        }
        val basePath = args.optString("path", projectPathDebian).ifBlank { projectPathDebian }
        val includePattern = args.optString("include").trim()
        val includeRegex = includePattern.takeIf { it.isNotBlank() }?.let { globToRegex(it) }
        val baseDir = resolveWorkspaceOrDebianFile(basePath, projectPathDebian)
        if (!baseDir.exists()) {
            return ToolExecutionOutcome("Ruta no encontrada: $basePath", true, null, "find_symbol 404")
        }

        val escaped = Regex.escape(name)
        val symbolPatterns = listOf(
            // Kotlin / Java / Scala
            Regex("""^\s*(?:override\s+|open\s+|private\s+|protected\s+|internal\s+|public\s+|suspend\s+|inline\s+)*(?:fun|class|interface|object|enum\s+class|typealias|val|var)\s+($escaped)\b"""),
            // Python
            Regex("""^\s*(?:async\s+)?(?:def|class)\s+($escaped)\b"""),
            // JS / TS
            Regex("""^\s*(?:export\s+)?(?:async\s+)?(?:function|class|interface|type|enum|const|let|var)\s+($escaped)\b"""),
            // Rust
            Regex("""^\s*(?:pub\s+)?(?:async\s+)?(?:fn|struct|enum|trait|type|const)\s+($escaped)\b"""),
            // Go
            Regex("""^\s*(?:func(?:\s*\([^)]*\))?\s+($escaped)\b|type\s+($escaped)\b)"""),
            // C / C++ / Java methods
            Regex("""^\s*(?:[A-Za-z0-9_<>,~:*&]+\s+)+($escaped)\s*\(""")
        )

        val matches = mutableListOf<String>()
        baseDir.walkTopDown()
            .onEnter { it.name != ".git" && it.name != "node_modules" && it.name != "build" && it.name != ".gradle" }
            .maxDepth(6)
            .filter { it.isFile && it.length() < 512_000 }
            .filter { file ->
                if (includeRegex == null) true
                else {
                    val rel = file.relativeTo(baseDir).path.replace("\\", "/")
                    includeRegex.matches(rel) || includeRegex.matches(file.name)
                }
            }
            .forEach { file ->
                if (matches.size >= 40) return@forEach
                runCatching {
                    file.readLines().forEachIndexed { idx, line ->
                        if (matches.size >= 40) return@forEachIndexed
                        val isDef = symbolPatterns.any { it.containsMatchIn(line) }
                        if (isDef) {
                            val debPath = toDebianDisplayPath(file)
                            matches.add("$debPath:${idx + 1}: ${line.trim().take(130)}")
                        }
                    }
                }
            }

        val output = if (matches.isEmpty()) {
            "No se encontraron definiciones exactas para '$name'. Prueba con grep_search(pattern=\"$name\")."
        } else {
            "[Definiciones de '$name' (${matches.size})]\n" + matches.joinToString("\n")
        }
        return ToolExecutionOutcome(
            output = output,
            isError = false,
            summaryLabel = "find_symbol '$name' (${matches.size})"
        )
    }

    private fun executeWebFetch(args: JSONObject): ToolExecutionOutcome {
        val url = args.optString("url").trim()
        val format = args.optString("format", "markdown").lowercase()
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return ToolExecutionOutcome("URL inválida (debe iniciar con http:// o https://)", true, null, "webfetch error")
        }
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "OpenCode-Android/1.0")
                .build()
            webClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return ToolExecutionOutcome("HTTP ${resp.code} al consultar $url", true, null, "webfetch HTTP ${resp.code}")
                }
                val raw = resp.body?.string().orEmpty()
                val cleaned = when (format) {
                    "html" -> raw.take(16_000)
                    "markdown" -> htmlToLightMarkdown(raw).take(14_000)
                    else -> raw
                        .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
                        .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
                        .replace(Regex("<[^>]+>"), " ")
                        .replace(Regex("[ \\t]+"), " ")
                        .replace(Regex("\\n{3,}"), "\n\n")
                        .trim()
                        .take(12_000)
                }
                ToolExecutionOutcome(
                    output = cleaned.ifBlank { "(contenido vacío)" },
                    isError = false,
                    summaryLabel = "webfetch ${url.take(32)}"
                )
            }
        }.getOrElse { err ->
            ToolExecutionOutcome("Error webfetch: ${err.localizedMessage}", true, null, "webfetch error")
        }
    }

    private fun htmlToLightMarkdown(raw: String): String {
        return raw
            .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
            .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
            .replace(Regex("(?is)<pre[^>]*><code[^>]*>(.*?)</code></pre>")) { "\n```\n${it.groupValues[1].trim()}\n```\n" }
            .replace(Regex("(?is)<code[^>]*>(.*?)</code>")) { "`${it.groupValues[1].trim()}`" }
            .replace(Regex("(?is)<h1[^>]*>(.*?)</h1>")) { "\n# ${it.groupValues[1].trim()}\n" }
            .replace(Regex("(?is)<h2[^>]*>(.*?)</h2>")) { "\n## ${it.groupValues[1].trim()}\n" }
            .replace(Regex("(?is)<h3[^>]*>(.*?)</h3>")) { "\n### ${it.groupValues[1].trim()}\n" }
            .replace(Regex("(?is)<li[^>]*>(.*?)</li>")) { "\n- ${it.groupValues[1].trim()}" }
            .replace(Regex("(?is)<a[^>]+href=['\"]([^'\"]+)['\"][^>]*>(.*?)</a>")) { "[${it.groupValues[2].trim()}](${it.groupValues[1]})" }
            .replace(Regex("(?i)<br\\s*/?>|</p>|</div>"), "\n")
            .replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    private fun executeWebSearch(args: JSONObject): ToolExecutionOutcome {
        val query = args.optString("query").trim()
        if (query.isBlank()) {
            return ToolExecutionOutcome("Falta parámetro query", true, null, "websearch error")
        }
        return runCatching {
            val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
            val req = Request.Builder()
                .url("https://lite.duckduckgo.com/lite/?q=$encoded")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 15) OpenCode-Android/1.0")
                .build()
            webClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return ToolExecutionOutcome("HTTP ${resp.code} en websearch", true, null, "websearch HTTP ${resp.code}")
                }
                val html = resp.body?.string().orEmpty()
                val linkMatches = Regex("""<a[^>]+class=['"]result-link['"][^>]*href=['"]([^'"]+)['"][^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                    .findAll(html)
                    .take(8)
                    .toList()
                val snippetMatches = Regex("""<td[^>]+class=['"]result-snippet['"][^>]*>(.*?)</td>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                    .findAll(html)
                    .take(8)
                    .toList()

                if (linkMatches.isEmpty()) {
                    val plainFallback = html
                        .replace(Regex("<[^>]+>"), " ")
                        .replace(Regex("\\s+"), " ")
                        .trim()
                        .take(4_000)
                    return ToolExecutionOutcome(
                        output = plainFallback.ifBlank { "Sin resultados para '$query'." },
                        isError = false,
                        summaryLabel = "websearch '${query.take(28)}'"
                    )
                }

                val formatted = buildString {
                    linkMatches.forEachIndexed { idx, match ->
                        val href = match.groupValues[1]
                        val title = match.groupValues[2].replace(Regex("<[^>]+>"), "").trim()
                        val snippet = snippetMatches.getOrNull(idx)?.groupValues?.get(1)
                            ?.replace(Regex("<[^>]+>"), "")
                            ?.replace(Regex("\\s+"), " ")
                            ?.trim()
                            .orEmpty()
                        appendLine("${idx + 1}. $title")
                        appendLine("   URL: $href")
                        if (snippet.isNotBlank()) appendLine("   $snippet")
                        appendLine()
                    }
                }.trim()
                ToolExecutionOutcome(
                    output = formatted,
                    isError = false,
                    summaryLabel = "websearch '${query.take(28)}' (${linkMatches.size})"
                )
            }
        }.getOrElse { err ->
            ToolExecutionOutcome("Error websearch: ${err.localizedMessage}", true, null, "websearch error")
        }
    }

    private fun executeSkill(args: JSONObject, projectConfig: OpencodeProjectConfigData): ToolExecutionOutcome {
        val name = args.optString("name").trim()
        if (name.isBlank()) {
            return ToolExecutionOutcome("Falta parámetro name", true, null, "skill error")
        }
        val matched = projectConfig.skills.firstOrNull { it.name.equals(name, ignoreCase = true) }
            ?: return ToolExecutionOutcome(
                output = "Skill '$name' no encontrado. Disponibles: ${projectConfig.skills.joinToString { it.name }.ifBlank { "ninguno" }}",
                isError = true,
                summaryLabel = "skill $name (404)"
            )
        return ToolExecutionOutcome(
            output = "# Skill: ${matched.name}\n${matched.description}\n\n${matched.content}",
            isError = false,
            summaryLabel = "skill ${matched.name}"
        )
    }

    private fun executeAppDocs(args: JSONObject): ToolExecutionOutcome {
        val topic = args.optString("topic").trim().lowercase()
        if (topic.isBlank()) {
            return ToolExecutionOutcome(
                output = "Indica un topic. Disponibles: ${installer.availableAgentDocumentation().sorted().joinToString()}",
                isError = true,
                summaryLabel = "app_docs error"
            )
        }
        val content = installer.readAgentDocumentation(topic)
            ?: return ToolExecutionOutcome(
                output = "Topic de documentación desconocido: '$topic'. Disponibles: ${installer.availableAgentDocumentation().sorted().joinToString()}",
                isError = true,
                summaryLabel = "app_docs $topic (404)"
            )
        return ToolExecutionOutcome(
            output = content,
            isError = false,
            summaryLabel = "app_docs $topic"
        )
    }

    private suspend fun executeTodoRead(sessionId: String): ToolExecutionOutcome {
        val session = dao.getSessionById(sessionId)
        val todos = ToolCallSerialization.decodeTodos(session?.todosJson.orEmpty())
        val text = if (todos.isEmpty()) {
            "Sin tareas registradas en la sesión."
        } else {
            todos.joinToString("\n") { "[${it.status}] (${it.id}) ${it.content}" }
        }
        return ToolExecutionOutcome(text, false, null, "todoread (${todos.size})")
    }

    private suspend fun executeTodoWrite(sessionId: String, args: JSONObject): ToolExecutionOutcome {
        val todosArr = args.optJSONArray("todos") ?: JSONArray()
        val parsed = (0 until todosArr.length()).mapNotNull { i ->
            val o = todosArr.optJSONObject(i) ?: return@mapNotNull null
            val content = o.optString("content")
            if (content.isBlank()) return@mapNotNull null
            AgentTodoItem(
                id = o.optString("id").ifBlank { "task_${i + 1}" },
                content = content,
                status = o.optString("status", "pending")
            )
        }
        dao.getSessionById(sessionId)?.let { session ->
            dao.updateSession(
                session.copy(
                    todosJson = ToolCallSerialization.encodeTodos(parsed),
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        return ToolExecutionOutcome(
            output = "Lista de tareas actualizada (${parsed.size} elementos):\n" +
                parsed.joinToString("\n") { "- [${it.status}] ${it.content}" },
            isError = false,
            summaryLabel = "todowrite (${parsed.size} tareas)"
        )
    }

    private suspend fun executeLspDiagnostics(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val path = args.optString("path").ifBlank {
            return ToolExecutionOutcome("Falta parámetro path", true, null, "lsp error")
        }
        val file = resolveWorkspaceOrDebianFile(path, projectPathDebian)
        if (!file.exists()) {
            return ToolExecutionOutcome("Archivo no encontrado: $path", true, null, "lsp 404")
        }
        val debPath = toDebianDisplayPath(file)
        val (hasErrors, report) = lspClient.diagnoseFile(file, debPath)
        return ToolExecutionOutcome(
            output = report,
            isError = hasErrors,
            summaryLabel = "lsp $debPath (${if (!hasErrors) "OK" else "issues"})"
        )
    }

    private suspend fun executeLspQuery(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val path = args.optString("path").ifBlank {
            return ToolExecutionOutcome("Falta parámetro path", true, null, "lsp_query error")
        }
        val operation = args.optString("operation", "documentSymbol").ifBlank { "documentSymbol" }
        val line = args.optInt("line", 1).coerceAtLeast(1)
        val character = args.optInt("character", 1).coerceAtLeast(1)
        val file = resolveWorkspaceOrDebianFile(path, projectPathDebian)
        if (!file.exists()) {
            return ToolExecutionOutcome("Archivo no encontrado: $path", true, null, "lsp_query 404")
        }
        val debPath = toDebianDisplayPath(file)
        val (hasErrors, report) = lspClient.querySymbolOrNavigation(file, debPath, operation, line, character)
        return ToolExecutionOutcome(
            output = report,
            isError = hasErrors,
            summaryLabel = "lsp:$operation $debPath"
        )
    }

    private suspend fun checkSyntaxAfterEdit(file: File, displayPath: String): String? {
        val ext = file.extension.lowercase()
        val codeExtensions = setOf("py", "js", "mjs", "ts", "tsx", "sh", "bash", "json", "c", "cpp", "cc", "java")
        if (ext !in codeExtensions) return null
        return runCatching {
            val (hasErrors, report) = lspClient.diagnoseFile(file, displayPath)
            if (hasErrors) {
                "\n\n[ADVERTENCIA DE SINTAXIS TRAS EDITAR]\n${report.take(1000)}"
            } else null
        }.getOrNull()
    }

    private suspend fun executeWriteFile(sessionId: String, args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val path = args.optString("path")
        if (path.isBlank()) {
            return ToolExecutionOutcome("Falta parámetro path", true, null, "write error")
        }
        val content = args.optString("content", "")
        val file = resolveWorkspaceOrDebianFile(path, projectPathDebian)
        val before = if (file.exists() && file.isFile) file.readText() else ""
        file.parentFile?.mkdirs()
        file.writeText(content)

        val displayPath = toDebianDisplayPath(file)
        val diffComp = UnifiedDiffGenerator.compute(displayPath, before, content)
        val diffEntity = DiffRecordEntity(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            filePath = displayPath,
            beforeContent = before,
            afterContent = content,
            unifiedDiff = diffComp.unifiedDiff,
            additions = diffComp.additions,
            deletions = diffComp.deletions
        )
        dao.insertDiff(diffEntity)
        val syntaxWarn = checkSyntaxAfterEdit(file, displayPath).orEmpty()
        return ToolExecutionOutcome(
            output = "Archivo guardado en $displayPath (+${diffComp.additions} / -${diffComp.deletions} líneas)$syntaxWarn",
            isError = false,
            diffRecord = diffEntity,
            summaryLabel = "write $displayPath (+${diffComp.additions}/-${diffComp.deletions})"
        )
    }

    private suspend fun executeEditFile(sessionId: String, args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val path = args.optString("path")
        val oldText = args.optString("old_text")
        val newText = args.optString("new_text")
        val replaceAll = args.optBoolean("replace_all", false)
        if (path.isBlank() || oldText.isEmpty()) {
            return ToolExecutionOutcome("Se requieren path y old_text", true, null, "edit error")
        }
        val file = resolveWorkspaceOrDebianFile(path, projectPathDebian)
        if (!file.exists() || !file.isFile) {
            return ToolExecutionOutcome("Archivo no encontrado: $path", true, null, "edit 404")
        }
        val before = file.readText()
        val after = replaceSmartBlock(before, oldText, newText, replaceAll)
        if (after == null) {
            val firstLineToFind = oldText.replace("\r\n", "\n").trim().lines().firstOrNull()?.trim().orEmpty()
            val candidateLineIdx = if (firstLineToFind.length > 4) {
                before.replace("\r\n", "\n").lines().indexOfFirst { it.trim().contains(firstLineToFind) }
            } else -1

            val hint = if (candidateLineIdx >= 0) {
                " La primera línea de old_text coincide aproximadamente cerca de la línea ${candidateLineIdx + 1}, pero las líneas siguientes difieren."
            } else ""

            return ToolExecutionOutcome(
                output = "No se encontró el bloque old_text en $path.$hint Usa read_file(path=\"$path\", offset=${(candidateLineIdx + 1).coerceAtLeast(1)}, limit=35) para verificar el contenido exacto antes de reintentar.",
                isError = true,
                summaryLabel = "edit $path (no match)"
            )
        }
        file.writeText(after)

        val displayPath = toDebianDisplayPath(file)
        val diffComp = UnifiedDiffGenerator.compute(displayPath, before, after)
        val diffEntity = DiffRecordEntity(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            filePath = displayPath,
            beforeContent = before,
            afterContent = after,
            unifiedDiff = diffComp.unifiedDiff,
            additions = diffComp.additions,
            deletions = diffComp.deletions
        )
        dao.insertDiff(diffEntity)
        val syntaxWarn = checkSyntaxAfterEdit(file, displayPath).orEmpty()
        return ToolExecutionOutcome(
            output = "Archivo editado en $displayPath (+${diffComp.additions} / -${diffComp.deletions} líneas)$syntaxWarn",
            isError = false,
            diffRecord = diffEntity,
            summaryLabel = "edit $displayPath (+${diffComp.additions}/-${diffComp.deletions})"
        )
    }

    internal fun replaceSmartBlock(contentRaw: String, oldTextRaw: String, newTextRaw: String, replaceAll: Boolean): String? {
        val content = contentRaw.replace("\r\n", "\n")
        val oldText = oldTextRaw.replace("\r\n", "\n")
        val newText = newTextRaw.replace("\r\n", "\n")

        // 1. Coincidencia exacta
        if (content.contains(oldText)) {
            return if (replaceAll) content.replace(oldText, newText) else content.replaceFirst(oldText, newText)
        }

        // 2. Coincidencia de líneas recortando espacios en extremos (ignora pequeñas discrepancias de sangría)
        val contentLines = content.split("\n")
        val searchLines = oldText.trimEnd('\n').split("\n")
        if (searchLines.isEmpty()) return null

        val matchStartIndices = mutableListOf<Int>()
        for (i in 0..(contentLines.size - searchLines.size)) {
            var allMatch = true
            for (j in searchLines.indices) {
                if (contentLines[i + j].trim() != searchLines[j].trim()) {
                    allMatch = false
                    break
                }
            }
            if (allMatch) {
                matchStartIndices.add(i)
                if (!replaceAll) break
            }
        }

        if (matchStartIndices.isNotEmpty()) {
            val updated = contentLines.toMutableList()
            val replacementLines = newText.trimEnd('\n').split("\n")
            for (idx in matchStartIndices.reversed()) {
                val originalIndent = contentLines[idx].takeWhile { it.isWhitespace() }
                val alignedReplacement = if (originalIndent.isNotEmpty() && replacementLines.firstOrNull()?.startsWith(originalIndent) == false) {
                    replacementLines.map { if (it.isNotBlank()) originalIndent + it.trimStart() else it }
                } else {
                    replacementLines
                }
                repeat(searchLines.size) { updated.removeAt(idx) }
                updated.addAll(idx, alignedReplacement)
            }
            return updated.joinToString("\n")
        }

        // 3. Coincidencia difusa (LCS + Dice sobre líneas recortadas; tolera comentarios/líneas extra o ausentes)
        if (searchLines.size >= 3 && contentLines.size >= 3) {
            val searchTrimmed = searchLines.map { it.trim() }
            fun fuzzyLineEqual(a: String, b: String): Boolean {
                if (a == b) return true
                return a.isNotEmpty() && b.isNotEmpty() && (a.contains(b) || b.contains(a))
            }
            fun lcsCount(sliceTrimmed: List<String>): Int {
                val k = searchTrimmed.size
                val dp = IntArray(k + 1)
                for (cLine in sliceTrimmed) {
                    var prev = 0
                    for (j in 0 until k) {
                        val tmp = dp[j + 1]
                        if (fuzzyLineEqual(cLine, searchTrimmed[j])) {
                            dp[j + 1] = prev + 1
                        } else if (dp[j] > dp[j + 1]) {
                            dp[j + 1] = dp[j]
                        }
                        prev = tmp
                    }
                }
                return dp[k]
            }

            var bestStart = -1
            var bestLen = 0
            var bestDice = 0.0
            var bestSearchRatio = 0.0
            val minLen = maxOf(3, searchLines.size - 2)
            val maxLen = minOf(contentLines.size, searchLines.size + 2)
            val firstAnchor = searchTrimmed.first()

            for (start in contentLines.indices) {
                for (len in minLen..maxLen) {
                    if (start + len > contentLines.size) break
                    val c0 = contentLines[start].trim()
                    val c1 = if (len > 1) contentLines[start + 1].trim() else ""
                    if (!fuzzyLineEqual(c0, firstAnchor) && !fuzzyLineEqual(c1, firstAnchor)) {
                        continue
                    }
                    val sliceTrimmed = (start until start + len).map { contentLines[it].trim() }
                    val matches = lcsCount(sliceTrimmed)
                    val searchRatio = matches.toDouble() / searchLines.size
                    val dice = (2.0 * matches) / (len + searchLines.size)
                    if (searchRatio >= 0.80 && dice >= 0.80) {
                        val isBetter = dice > bestDice + 1e-9 ||
                            (kotlin.math.abs(dice - bestDice) <= 1e-9 && (
                                searchRatio > bestSearchRatio + 1e-9 ||
                                    (kotlin.math.abs(searchRatio - bestSearchRatio) <= 1e-9 && (bestLen == 0 || len < bestLen))
                                ))
                        if (isBetter) {
                            bestStart = start
                            bestLen = len
                            bestDice = dice
                            bestSearchRatio = searchRatio
                        }
                    }
                }
            }

            if (bestStart >= 0 && bestLen > 0) {
                val updated = contentLines.toMutableList()
                val replacementLines = newText.trimEnd('\n').split("\n")
                val originalIndent = contentLines[bestStart].takeWhile { it.isWhitespace() }
                val alignedReplacement = if (originalIndent.isNotEmpty() && replacementLines.firstOrNull()?.startsWith(originalIndent) == false) {
                    replacementLines.map { if (it.isNotBlank()) originalIndent + it.trimStart() else it }
                } else {
                    replacementLines
                }
                repeat(bestLen) { updated.removeAt(bestStart) }
                updated.addAll(bestStart, alignedReplacement)
                return updated.joinToString("\n")
            }
        }

        return null
    }

    private suspend fun executePatchFile(sessionId: String, args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val path = args.optString("path")
        val edits = args.optJSONArray("edits")
        if (path.isBlank() || edits == null || edits.length() == 0) {
            return ToolExecutionOutcome("Se requieren path y edits[]", true, null, "patch error")
        }
        val file = resolveWorkspaceOrDebianFile(path, projectPathDebian)
        if (!file.exists() || !file.isFile) {
            return ToolExecutionOutcome("Archivo no encontrado: $path", true, null, "patch 404")
        }
        val before = file.readText()
        var current = before
        for (i in 0 until edits.length()) {
            val edit = edits.optJSONObject(i) ?: continue
            val oldText = edit.optString("old_text")
            val newText = edit.optString("new_text")
            val replaced = if (oldText.isNotEmpty()) replaceSmartBlock(current, oldText, newText, false) else null
            if (replaced != null) {
                current = replaced
            } else {
                return ToolExecutionOutcome(
                    output = "El bloque #${i + 1} no coincide en $path.",
                    isError = true,
                    summaryLabel = "patch $path (no match)"
                )
            }
        }
        file.writeText(current)
        val displayPath = toDebianDisplayPath(file)
        val diffComp = UnifiedDiffGenerator.compute(displayPath, before, current)
        val diffEntity = DiffRecordEntity(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            filePath = displayPath,
            beforeContent = before,
            afterContent = current,
            unifiedDiff = diffComp.unifiedDiff,
            additions = diffComp.additions,
            deletions = diffComp.deletions
        )
        dao.insertDiff(diffEntity)
        val syntaxWarn = checkSyntaxAfterEdit(file, displayPath).orEmpty()
        return ToolExecutionOutcome(
            output = "Parche aplicado en $displayPath (+${diffComp.additions}/-${diffComp.deletions})$syntaxWarn",
            isError = false,
            diffRecord = diffEntity,
            summaryLabel = "patch $displayPath (${edits.length()} cambios)"
        )
    }

    private suspend fun executeDeleteFile(sessionId: String, args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val path = args.optString("path").ifBlank {
            return ToolExecutionOutcome("Falta parámetro path", true, null, "delete_file error")
        }
        val file = resolveWorkspaceOrDebianFile(path, projectPathDebian)
        if (!file.exists() || !file.isFile) {
            return ToolExecutionOutcome("Archivo no encontrado: $path", true, null, "delete 404")
        }
        val before = runCatching { file.readText() }.getOrDefault("")
        val displayPath = toDebianDisplayPath(file)
        if (!file.delete()) {
            return ToolExecutionOutcome("No se pudo eliminar $displayPath", true, null, "delete error")
        }
        val diffComp = UnifiedDiffGenerator.compute(displayPath, before, "")
        val diffEntity = DiffRecordEntity(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            filePath = displayPath,
            beforeContent = before,
            afterContent = "",
            unifiedDiff = diffComp.unifiedDiff,
            additions = diffComp.additions,
            deletions = diffComp.deletions
        )
        dao.insertDiff(diffEntity)
        return ToolExecutionOutcome(
            output = "Archivo eliminado: $displayPath (-${diffComp.deletions} líneas)",
            isError = false,
            diffRecord = diffEntity,
            summaryLabel = "delete $displayPath"
        )
    }

    private suspend fun executeBash(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val command = args.optString("command")
        if (command.isBlank()) {
            return ToolExecutionOutcome("Falta parámetro command", true, null, "bash error")
        }
        val workdirArg = args.optString("workdir").trim()
        val effectiveWorkdir = if (workdirArg.isNotBlank()) {
            toDebianDisplayPath(resolveWorkspaceOrDebianFile(workdirArg, projectPathDebian))
        } else {
            projectPathDebian
        }

        val isBackground = args.optBoolean("background", false)
        if (isBackground) {
            val jobId = "job_${System.currentTimeMillis() % 100_000}"
            val logDebianPath = "/tmp/opencode/jobs/$jobId.log"
            val pidDebianPath = "/tmp/opencode/jobs/$jobId.pid"
            val bgScript = "mkdir -p /tmp/opencode/jobs && nohup sh -c ${shellQuote(command)} > ${shellQuote(logDebianPath)} 2>&1 & echo \$! > ${shellQuote(pidDebianPath)} && cat ${shellQuote(pidDebianPath)}"
            val bgRes = prootManager.executeCommand(bgScript, workingDirDebian = effectiveWorkdir, timeoutMs = 15_000L)
            val pid = bgRes.stdout.trim().lines().lastOrNull()?.trim().orEmpty()
            return ToolExecutionOutcome(
                output = "Proceso iniciado en segundo plano (job_id=$jobId, pid=$pid).\nLog en: $logDebianPath\nPuedes consultar la salida con: bash(command=\"tail -n 50 $logDebianPath\")",
                isError = bgRes.exitCode != 0,
                summaryLabel = "bash (bg): ${command.take(28)} [pid=$pid]"
            )
        }

        val timeoutMs = args.optLong("timeout", 45_000L).coerceIn(2_000L, 180_000L)
        val result = prootManager.executeCommand(command, workingDirDebian = effectiveWorkdir, timeoutMs = timeoutMs)

        val cleanStdout = truncateTextHeadTail(result.stdout)
        val cleanStderr = truncateTextHeadTail(result.stderr, maxHeadLines = 20, maxTailLines = 60, maxChars = 8_000)

        val combined = buildString {
            if (cleanStdout.isNotBlank()) appendLine(cleanStdout)
            if (cleanStderr.isNotBlank()) appendLine("[stderr]\n$cleanStderr")
            if (isEmpty()) appendLine("(sin salida, exit code ${result.exitCode})")
            append("[exit=${result.exitCode} · ${if (result.executedWithProot) "PRoot Debian" else "Host Shell"} · ${result.durationMs}ms]")
        }
        return ToolExecutionOutcome(
            output = combined,
            isError = result.exitCode != 0,
            summaryLabel = args.optString("description").takeIf { it.isNotBlank() } ?: "bash: ${command.take(36)}"
        )
    }

    internal fun truncateTextHeadTail(
        text: String,
        maxHeadLines: Int = 30,
        maxTailLines: Int = 100,
        maxChars: Int = 14_000
    ): String {
        if (text.length <= maxChars) {
            val lineCount = text.count { it == '\n' }
            if (lineCount <= (maxHeadLines + maxTailLines)) return text
        }
        val lines = text.split("\n")
        if (lines.size <= (maxHeadLines + maxTailLines)) {
            return if (text.length > maxChars) {
                val half = maxChars / 2
                text.take(half) + "\n... [salida truncada] ...\n" + text.takeLast(half)
            } else text
        }
        val head = lines.take(maxHeadLines).joinToString("\n")
        val tail = lines.takeLast(maxTailLines).joinToString("\n")
        val omitted = lines.size - (maxHeadLines + maxTailLines)
        return "$head\n\n... [Salida truncada: omitidas $omitted líneas en el medio] ...\n\n$tail"
    }

    private suspend fun executeBatchReplace(sessionId: String, args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val findText = args.optString("find")
        val replaceText = args.optString("replace")
        if (findText.isEmpty()) {
            return ToolExecutionOutcome("Falta parámetro find", true, null, "batch_replace error")
        }
        val basePath = args.optString("path", projectPathDebian).ifBlank { projectPathDebian }
        val includePattern = args.optString("include").trim()
        val includeRegex = includePattern.takeIf { it.isNotBlank() }?.let { globToRegex(it) }
        val baseDir = resolveWorkspaceOrDebianFile(basePath, projectPathDebian)
        if (!baseDir.exists() || !baseDir.isDirectory) {
            return ToolExecutionOutcome("Directorio no encontrado: $basePath", true, null, "batch_replace 404")
        }

        val modifiedEntries = mutableListOf<String>()
        var lastDiffEntity: DiffRecordEntity? = null
        baseDir.walkTopDown()
            .onEnter { it.name != ".git" && it.name != "node_modules" && it.name != "build" && it.name != ".gradle" }
            .maxDepth(6)
            .filter { it.isFile && it.length() < 384_000 }
            .filter { file ->
                if (includeRegex == null) true
                else {
                    val rel = file.relativeTo(baseDir).path.replace("\\", "/")
                    includeRegex.matches(rel) || includeRegex.matches(file.name)
                }
            }
            .forEach { file ->
                if (modifiedEntries.size >= 25) return@forEach
                runCatching {
                    val before = file.readText()
                    if (before.contains(findText)) {
                        val after = before.replace(findText, replaceText)
                        file.writeText(after)
                        val displayPath = toDebianDisplayPath(file)
                        val diffComp = UnifiedDiffGenerator.compute(displayPath, before, after)
                        val diffEntity = DiffRecordEntity(
                            id = UUID.randomUUID().toString(),
                            sessionId = sessionId,
                            filePath = displayPath,
                            beforeContent = before,
                            afterContent = after,
                            unifiedDiff = diffComp.unifiedDiff,
                            additions = diffComp.additions,
                            deletions = diffComp.deletions
                        )
                        runCatching { dao.insertDiff(diffEntity) }
                        lastDiffEntity = diffEntity
                        modifiedEntries.add("- $displayPath (+${diffComp.additions} / -${diffComp.deletions})")
                    }
                }
            }

        val output = if (modifiedEntries.isEmpty()) {
            "No se encontró el texto '$findText' en ningún archivo coincidente dentro de $basePath."
        } else {
            "[Batch Replace: ${modifiedEntries.size} archivos modificados]\n" + modifiedEntries.joinToString("\n")
        }
        return ToolExecutionOutcome(
            output = output,
            isError = false,
            diffRecord = lastDiffEntity,
            summaryLabel = "batch_replace '${findText.take(18)}' (${modifiedEntries.size} archivos)"
        )
    }

    private suspend fun executeJobManager(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val action = args.optString("action", "list").lowercase().trim()
        val jobsHostDir = File(installer.rootfsBaseDir, "tmp/opencode/jobs")

        return when (action) {
            "list" -> {
                if (!jobsHostDir.exists() || jobsHostDir.listFiles()?.isEmpty() != false) {
                    return ToolExecutionOutcome("No hay procesos en segundo plano registrados en /tmp/opencode/jobs/.", false, null, "job_manager list (0)")
                }
                val pidFiles = jobsHostDir.listFiles { f -> f.name.endsWith(".pid") } ?: emptyArray()
                if (pidFiles.isEmpty()) {
                    return ToolExecutionOutcome("No hay procesos en segundo plano activos en /tmp/opencode/jobs/.", false, null, "job_manager list (0)")
                }
                val lines = pidFiles.map { pidFile ->
                    val jobId = pidFile.nameWithoutExtension
                    val pid = pidFile.readText().trim()
                    val logFile = File(jobsHostDir, "$jobId.log")
                    val isAlive = DIGITS_ONLY_REGEX.matches(pid) && runCatching {
                        val check = prootManager.executeCommand("kill -0 $pid 2>/dev/null")
                        check.exitCode == 0
                    }.getOrDefault(false)
                    val status = if (isAlive) "EN EJECUCIÓN (PID $pid)" else "FINALIZADO"
                    val logSize = if (logFile.exists()) "${logFile.length()} bytes" else "sin log"
                    "- [$jobId] Estado: $status | Log: $logSize (/tmp/opencode/jobs/$jobId.log)"
                }
                ToolExecutionOutcome(
                    output = "[Procesos en segundo plano (${pidFiles.size})]\n" + lines.joinToString("\n"),
                    isError = false,
                    summaryLabel = "job_manager list (${pidFiles.size})"
                )
            }
            "logs" -> {
                val jobId = args.optString("job_id").trim()
                if (jobId.isBlank() || !JOB_ID_REGEX.matches(jobId)) {
                    return ToolExecutionOutcome("Parámetro job_id inválido.", true, null, "job_manager logs error")
                }
                val logFile = File(jobsHostDir, "$jobId.log")
                if (!logFile.exists()) {
                    return ToolExecutionOutcome("No se encontró el archivo de log para $jobId (/tmp/opencode/jobs/$jobId.log)", true, null, "job_manager logs 404")
                }
                val lineLimit = args.optInt("lines", 50).coerceIn(5, 500)
                val allLines = logFile.readLines()
                val tail = allLines.takeLast(lineLimit).joinToString("\n")
                ToolExecutionOutcome(
                    output = "[Logs de $jobId (últimas ${lineLimit.coerceAtMost(allLines.size)} de ${allLines.size} líneas)]\n" + tail.ifBlank { "(log vacío)" },
                    isError = false,
                    summaryLabel = "job_manager logs $jobId"
                )
            }
            "kill" -> {
                val jobId = args.optString("job_id").trim()
                if (jobId.isBlank() || !JOB_ID_REGEX.matches(jobId)) {
                    return ToolExecutionOutcome("Parámetro job_id inválido.", true, null, "job_manager kill error")
                }
                val pidFile = File(jobsHostDir, "$jobId.pid")
                if (!pidFile.exists()) {
                    return ToolExecutionOutcome("No se encontró el job $jobId en /tmp/opencode/jobs/", true, null, "job_manager kill 404")
                }
                val pid = pidFile.readText().trim()
                if (!DIGITS_ONLY_REGEX.matches(pid)) {
                    return ToolExecutionOutcome("PID corrupto en $jobId.pid; abortado por seguridad.", true, null, "job_manager kill error")
                }
                val killRes = prootManager.executeCommand("kill -15 $pid 2>/dev/null || kill -9 $pid 2>/dev/null")
                ToolExecutionOutcome(
                    output = "Proceso $jobId (PID $pid) terminado (código=${killRes.exitCode}).",
                    isError = false,
                    summaryLabel = "job_manager kill $jobId"
                )
            }
            else -> ToolExecutionOutcome("Acción desconocida '$action'. Usa list, logs o kill.", true, null, "job_manager error")
        }
    }

    private suspend fun executeListPorts(): ToolExecutionOutcome {
        val checkCmd = "ss -tlpn 2>/dev/null || netstat -tlpn 2>/dev/null"
        val res = prootManager.executeCommand(checkCmd)
        if (res.exitCode == 0 && res.stdout.isNotBlank()) {
            val lines = res.stdout.lines().filter { it.contains("LISTEN") || it.contains("State") || it.contains("Proto") }
            if (lines.isNotEmpty()) {
                return ToolExecutionOutcome(
                    output = "[Puertos TCP en escucha en Debian PRoot]\n" + lines.take(30).joinToString("\n"),
                    isError = false,
                    summaryLabel = "list_ports"
                )
            }
        }

        val tcpFile = File(installer.rootfsBaseDir, "proc/net/tcp")
        val tcpHostFile = if (tcpFile.exists()) tcpFile else File("/proc/net/tcp")
        val parsedPorts = mutableListOf<String>()
        if (tcpHostFile.exists()) {
            runCatching {
                tcpHostFile.readLines().drop(1).forEach { line ->
                    val parts = line.trim().split(Regex("\\s+"))
                    if (parts.size >= 4) {
                        val state = parts[3]
                        if (state == "0A") { // 0A = TCP_LISTEN
                            val localAddr = parts[1]
                            val portHex = localAddr.substringAfter(":")
                            val portDec = portHex.toIntOrNull(16)
                            if (portDec != null && portDec > 0) {
                                parsedPorts.add("- Puerto $portDec (TCP_LISTEN, hex=$portHex)")
                            }
                        }
                    }
                }
            }
        }

        val out = if (parsedPorts.isNotEmpty()) {
            "[Puertos TCP en escucha detectados en /proc/net/tcp]\n" + parsedPorts.distinct().joinToString("\n")
        } else {
            "No se detectaron puertos TCP en escucha actualmente en el entorno Debian."
        }
        return ToolExecutionOutcome(output = out, isError = false, summaryLabel = "list_ports (${parsedPorts.distinct().size})")
    }

    private suspend fun executeGitStatus(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val path = args.optString("path", projectPathDebian).ifBlank { projectPathDebian }
        val effectiveWorkdir = toDebianDisplayPath(resolveWorkspaceOrDebianFile(path, projectPathDebian))
        val res = prootManager.executeCommand("git status --porcelain=v1 -b", workingDirDebian = effectiveWorkdir)
        if (res.exitCode != 0) {
            return ToolExecutionOutcome(
                output = "El directorio $effectiveWorkdir no es un repositorio Git (o git no está disponible en Debian).\nError: ${res.stderr.ifBlank { res.stdout }}",
                isError = true,
                summaryLabel = "git_status error"
            )
        }

        val lines = res.stdout.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) {
            return ToolExecutionOutcome(
                output = "[Git Status: $effectiveWorkdir]\nÁrbol de trabajo limpio (sin cambios pendientes).",
                isError = false,
                summaryLabel = "git_status (limpio)"
            )
        }

        val branchHeader = lines.firstOrNull { it.startsWith("##") }?.removePrefix("##")?.trim() ?: "rama desconocida"
        val staged = mutableListOf<String>()
        val unstaged = mutableListOf<String>()
        val untracked = mutableListOf<String>()

        lines.filter { !it.startsWith("##") }.forEach { line ->
            if (line.length >= 3) {
                val x = line[0]
                val y = line[1]
                val file = line.substring(3).trim()
                if (x == '?' && y == '?') {
                    untracked.add(file)
                } else {
                    if (x != ' ' && x != '?') staged.add("$x: $file")
                    if (y != ' ' && y != '?') unstaged.add("$y: $file")
                }
            }
        }

        val sb = StringBuilder("[Git Status: $effectiveWorkdir]\n")
        sb.appendLine("Rama: $branchHeader")
        if (staged.isNotEmpty()) {
            sb.appendLine("\nArchivos preparados (Staged, ${staged.size}):")
            staged.forEach { sb.appendLine("  + $it") }
        }
        if (unstaged.isNotEmpty()) {
            sb.appendLine("\nArchivos con cambios sin preparar (Unstaged, ${unstaged.size}):")
            unstaged.forEach { sb.appendLine("  * $it") }
        }
        if (untracked.isNotEmpty()) {
            sb.appendLine("\nArchivos no rastreados (Untracked, ${untracked.size}):")
            untracked.take(20).forEach { sb.appendLine("  ? $it") }
            if (untracked.size > 20) sb.appendLine("  ... (${untracked.size - 20} archivos más)")
        }
        if (staged.isEmpty() && unstaged.isEmpty() && untracked.isEmpty()) {
            sb.appendLine("\nÁrbol de trabajo limpio.")
        }

        return ToolExecutionOutcome(
            output = sb.toString().trim(),
            isError = false,
            summaryLabel = "git_status (${staged.size} staged, ${unstaged.size} unstaged)"
        )
    }

    private suspend fun executeGitDiff(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val path = args.optString("path", projectPathDebian).ifBlank { projectPathDebian }
        val staged = args.optBoolean("staged", false)
        val effectiveWorkdir = toDebianDisplayPath(resolveWorkspaceOrDebianFile(path, projectPathDebian))
        val cmd = if (staged) "git diff --cached --stat && git diff --cached" else "git diff --stat && git diff"
        val res = prootManager.executeCommand(cmd, workingDirDebian = effectiveWorkdir)
        if (res.exitCode != 0) {
            return ToolExecutionOutcome(
                output = "Error ejecutando git diff en $effectiveWorkdir: ${res.stderr.ifBlank { res.stdout }}",
                isError = true,
                summaryLabel = "git_diff error"
            )
        }
        val out = res.stdout.ifBlank { "(sin diferencias ${if (staged) "preparadas (staged)" else "locales"})" }
        return ToolExecutionOutcome(
            output = truncateTextHeadTail(out, maxHeadLines = 25, maxTailLines = 80, maxChars = 12_000),
            isError = false,
            summaryLabel = "git_diff ${if (staged) "(staged)" else "(unstaged)"}"
        )
    }

    private suspend fun executeGitCommit(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val message = args.optString("message").trim()
        if (message.isBlank()) {
            return ToolExecutionOutcome("Falta el mensaje de commit.", true, null, "git_commit error")
        }
        val all = args.optBoolean("all", true)
        val effectiveWorkdir = projectPathDebian
        val addCmd = if (all) "git add -A && " else ""
        val commitCmd = "${addCmd}git commit -m ${shellQuote(message)}"
        val res = prootManager.executeCommand(commitCmd, workingDirDebian = effectiveWorkdir)
        return ToolExecutionOutcome(
            output = if (res.exitCode == 0) "[Git Commit Exitoso]\n${res.stdout}" else "[Error Git Commit]\n${res.stderr}\n${res.stdout}",
            isError = res.exitCode != 0,
            summaryLabel = "git_commit: ${message.take(24)}"
        )
    }

    private fun executeFileTree(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val path = args.optString("path", projectPathDebian).ifBlank { projectPathDebian }
        val maxDepth = args.optInt("max_depth", 3).coerceIn(1, 5)
        val rootDir = resolveWorkspaceOrDebianFile(path, projectPathDebian)
        if (!rootDir.exists() || !rootDir.isDirectory) {
            return ToolExecutionOutcome("Directorio no encontrado: $path", true, null, "file_tree 404")
        }

        val sb = StringBuilder("${toDebianDisplayPath(rootDir)}/\n")
        var dirCount = 0
        var fileCount = 0

        fun buildSubTree(dir: File, prefix: String, depth: Int) {
            if (depth > maxDepth) return
            val children = dir.listFiles { f ->
                f.name != ".git" && f.name != "node_modules" && f.name != "build" && f.name != ".gradle" && f.name != ".idea"
            }?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name }) ?: return

            children.forEachIndexed { idx, child ->
                val isLast = idx == children.lastIndex
                val connector = if (isLast) "└── " else "├── "
                val childPrefix = if (isLast) "$prefix    " else "$prefix│   "
                if (child.isDirectory) {
                    dirCount++
                    sb.appendLine("$prefix$connector${child.name}/")
                    buildSubTree(child, childPrefix, depth + 1)
                } else {
                    fileCount++
                    val sizeKb = String.format(java.util.Locale.US, "%.1f KB", child.length() / 1024.0)
                    sb.appendLine("$prefix$connector${child.name} ($sizeKb)")
                }
            }
        }

        buildSubTree(rootDir, "", 1)
        sb.appendLine("\n[Resumen: $dirCount directorios, $fileCount archivos]")

        return ToolExecutionOutcome(
            output = sb.toString().trimEnd(),
            isError = false,
            summaryLabel = "file_tree $path ($fileCount archivos)"
        )
    }

    private suspend fun executeCreateCheckpoint(sessionId: String, args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val label = args.optString("label").trim().ifBlank { "checkpoint_${System.currentTimeMillis() % 10000}" }
        val snapshot = snapshotManager.createNamedCheckpoint(sessionId, projectPathDebian, label)
        return ToolExecutionOutcome(
            output = "Punto de restauración creado: '${snapshot.label}' (ID: ${snapshot.id}). Puedes restaurarlo en cualquier momento con restore_checkpoint(label=\"$label\").",
            isError = false,
            summaryLabel = "checkpoint: $label"
        )
    }

    private suspend fun executeRestoreCheckpoint(sessionId: String, args: JSONObject): ToolExecutionOutcome {
        val label = args.optString("label").trim()
        if (label.isBlank()) {
            val available = snapshotManager.listNamedCheckpoints(sessionId)
            val hint = if (available.isEmpty()) "No hay checkpoints creados en esta sesión." else "Checkpoints disponibles: " + available.joinToString(", ")
            return ToolExecutionOutcome("Falta parámetro label. $hint", true, null, "restore_checkpoint error")
        }
        val res = snapshotManager.restoreNamedCheckpoint(sessionId, label)
        return if (res != null && res.success) {
            ToolExecutionOutcome(
                output = "Punto de restauración '${res.label}' restaurado correctamente (${res.restoredCount} archivos reestablecidos).",
                isError = false,
                summaryLabel = "restore_checkpoint: $label"
            )
        } else {
            val available = snapshotManager.listNamedCheckpoints(sessionId)
            val hint = if (available.isEmpty()) "No hay checkpoints creados." else "Disponibles: " + available.joinToString(", ")
            ToolExecutionOutcome("No se encontró ningún checkpoint que coincida con '$label'. $hint", true, null, "restore_checkpoint 404")
        }
    }

    private suspend fun executeArchiveTool(args: JSONObject, projectPathDebian: String): ToolExecutionOutcome {
        val path = args.optString("path").trim()
        if (path.isBlank()) {
            return ToolExecutionOutcome("Falta parámetro path", true, null, "archive_tool error")
        }
        val action = args.optString("action", "list").lowercase().trim()
        val targetDirDebian = args.optString("target_dir", projectPathDebian).ifBlank { projectPathDebian }
        val archiveFile = resolveWorkspaceOrDebianFile(path, projectPathDebian)
        if (!archiveFile.exists() || !archiveFile.isFile) {
            return ToolExecutionOutcome("Archivo comprimido no encontrado: $path", true, null, "archive_tool 404")
        }
        val targetDir = resolveWorkspaceOrDebianFile(targetDirDebian, projectPathDebian)

        return when {
            archiveFile.name.endsWith(".zip", ignoreCase = true) -> {
                runCatching {
                    java.util.zip.ZipFile(archiveFile).use { zip ->
                        if (action == "extract") {
                            targetDir.mkdirs()
                            var extractedCount = 0
                            val entries = zip.entries()
                            while (entries.hasMoreElements()) {
                                val entry = entries.nextElement()
                                val destFile = File(targetDir, entry.name).canonicalFile
                                if (!destFile.path.startsWith(targetDir.canonicalPath)) {
                                    throw SecurityException("Zip Slip detectado en entrada: ${entry.name}")
                                }
                                if (entry.isDirectory) {
                                    destFile.mkdirs()
                                } else {
                                    destFile.parentFile?.mkdirs()
                                    zip.getInputStream(entry).use { inStream ->
                                        destFile.outputStream().use { outStream ->
                                            inStream.copyTo(outStream)
                                        }
                                    }
                                    extractedCount++
                                }
                            }
                            ToolExecutionOutcome(
                                output = "[ZIP Extraído]\nSe extrajeron $extractedCount archivos en ${toDebianDisplayPath(targetDir)}.",
                                isError = false,
                                summaryLabel = "archive_tool extract ($extractedCount archivos)"
                            )
                        } else {
                            val list = zip.entries().asSequence().take(60).map {
                                val type = if (it.isDirectory) "[DIR] " else "[FILE]"
                                "$type ${it.name} (${it.size} B)"
                            }.toList()
                            ToolExecutionOutcome(
                                output = "[Contenido ZIP: ${archiveFile.name} (${zip.size()} elementos)]\n" + list.joinToString("\n"),
                                isError = false,
                                summaryLabel = "archive_tool list (${zip.size()} elem.)"
                            )
                        }
                    }
                }.getOrElse { err ->
                    ToolExecutionOutcome("Error procesando ZIP: ${err.localizedMessage}", true, null, "archive_tool error")
                }
            }
            archiveFile.name.endsWith(".tar.gz", ignoreCase = true) || archiveFile.name.endsWith(".tgz", ignoreCase = true) || archiveFile.name.endsWith(".tar", ignoreCase = true) -> {
                val isGz = !archiveFile.name.endsWith(".tar", ignoreCase = true)
                val zFlag = if (isGz) "z" else ""
                val debArchivePath = toDebianDisplayPath(archiveFile)
                val debDestPath = toDebianDisplayPath(targetDir)
                val cmd = if (action == "extract") {
                    "mkdir -p ${shellQuote(debDestPath)} && tar -${zFlag}xvf ${shellQuote(debArchivePath)} -C ${shellQuote(debDestPath)}"
                } else {
                    "tar -${zFlag}tvf ${shellQuote(debArchivePath)} | head -n 60"
                }
                val res = try {
                    prootManager.executeCommand(cmd)
                } catch (err: Exception) {
                    return ToolExecutionOutcome(
                        output = "Error ejecutando tar en $debArchivePath: ${err.localizedMessage ?: "error desconocido"}",
                        isError = true,
                        summaryLabel = "archive_tool error"
                    )
                }
                if (res.exitCode == 0) {
                    ToolExecutionOutcome(
                        output = "[TAR ${if (action == "extract") "Extraído" else "Listado"}]\n${res.stdout.take(12_000)}",
                        isError = false,
                        summaryLabel = "archive_tool $action ${archiveFile.name}"
                    )
                } else {
                    ToolExecutionOutcome(
                        output = "Error ejecutando tar en $debArchivePath: ${res.stderr.ifBlank { res.stdout.ifBlank { "error desconocido" } }}",
                        isError = true,
                        summaryLabel = "archive_tool error"
                    )
                }
            }
            else -> ToolExecutionOutcome("Formato no soportado para ${archiveFile.name}. Formatos soportados: .zip, .tar.gz, .tgz, .tar", true, null, "archive_tool error")
        }
    }

    private suspend fun executeMcpTool(
        tool: McpDiscoveredTool,
        args: JSONObject,
        mcpServers: List<McpServerConfig>
    ): ToolExecutionOutcome {
        val server = mcpServers.firstOrNull { it.name == tool.serverName }
            ?: return ToolExecutionOutcome("Servidor MCP no encontrado: ${tool.serverName}", true, null, "mcp error")
        val res = mcpClient.callTool(server, tool.originalName, args)
        return res.fold(
            onSuccess = { out ->
                ToolExecutionOutcome(out, false, null, "mcp:${tool.serverName}/${tool.originalName}")
            },
            onFailure = { err ->
                ToolExecutionOutcome("Error MCP: ${err.localizedMessage}", true, null, "mcp error")
            }
        )
    }

    fun resolveWorkspaceDirHost(projectPathDebian: String = "/root/workspace"): File {
        val clean = projectPathDebian.trim().ifBlank { "/root/workspace" }
        val rel = if (clean.startsWith("/")) clean.drop(1) else "root/workspace/$clean"
        val dir = File(installer.rootfsBaseDir, rel).canonicalFile
        val rootCanonical = installer.rootfsBaseDir.canonicalFile
        return if (dir.path.startsWith(rootCanonical.path)) dir.apply { mkdirs() } else installer.workspaceDir.apply { mkdirs() }
    }

    fun resolveWorkspaceOrDebianFile(path: String, projectPathDebian: String = "/root/workspace"): File {
        installer.workspaceDir.mkdirs()
        val trimmed = path.trim()
        val candidate = if (trimmed.startsWith("/")) {
            File(installer.rootfsBaseDir, trimmed.drop(1))
        } else {
            File(resolveWorkspaceDirHost(projectPathDebian), trimmed)
        }.canonicalFile
        val rootCanonical = installer.rootfsBaseDir.canonicalFile
        return if (candidate.path.startsWith(rootCanonical.path)) candidate else resolveWorkspaceDirHost(projectPathDebian)
    }

    private fun toDebianDisplayPath(file: File): String {
        val rel = runCatching { file.canonicalFile.relativeTo(installer.rootfsBaseDir.canonicalFile).path }.getOrNull()
        return if (!rel.isNullOrBlank()) "/$rel" else file.name
    }
}
