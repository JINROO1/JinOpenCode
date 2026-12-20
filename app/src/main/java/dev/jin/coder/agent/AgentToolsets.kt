package dev.jin.coder.agent

import org.json.JSONArray
import org.json.JSONObject

data class ToolsetSpec(
    val id: String,
    val label: String,
    val description: String,
    val toolNames: Set<String>
)

/**
 * Organizes extended agent tools into on-demand toolsets so prompts remain compact
 * while still allowing the agent to enable specialized groups via enable_toolset.
 */
object AgentToolsets {
    const val GIT_ADVANCED = "git_advanced"
    const val CODE_QUALITY = "code_quality"
    const val HTTP_DATA = "http_data"
    const val ENV_SYSTEM = "env_system"
    const val MEMORY_UI = "memory_ui"

    val ALL_TOOLSETS: List<ToolsetSpec> = listOf(
        ToolsetSpec(
            id = GIT_ADVANCED,
            label = "Git Avanzado",
            description = "Historial, ramas, worktrees, blame, stash, restore y diff entre archivos.",
            toolNames = setOf("git_log", "git_branch", "git_worktree", "git_blame", "git_stash", "git_undo_or_restore", "diff_files")
        ),
        ToolsetSpec(
            id = CODE_QUALITY,
            label = "Calidad y Refactor",
            description = "Esquema estructural (outline), referencias, mover/copiar, tests, lint, parches y escaneo de secretos.",
            toolNames = setOf("code_outline", "find_references", "move_or_copy_file", "run_tests", "format_and_lint", "apply_unified_diff", "secret_scan")
        ),
        ToolsetSpec(
            id = HTTP_DATA,
            label = "HTTP y Datos",
            description = "Peticiones HTTP, consultas SQLite y análisis de JSON/YAML/CSV.",
            toolNames = setOf("http_request", "sqlite_query", "structured_data_query")
        ),
        ToolsetSpec(
            id = ENV_SYSTEM,
            label = "Entorno y Dispositivo",
            description = "Información del dispositivo Android/Debian, paquetes e imágenes del workspace.",
            toolNames = setOf("device_and_env_info", "package_manager", "read_image")
        ),
        ToolsetSpec(
            id = MEMORY_UI,
            label = "Memoria, Checkpoints y UI",
            description = "Gestión de checkpoints, memoria persistente, búsqueda en sesiones, notificaciones y navegación UI.",
            toolNames = setOf("manage_checkpoints", "project_memory", "session_search", "notify_user", "open_in_ui", "clipboard_tool")
        )
    )

    val ALL_TOOLSET_IDS: Set<String> = ALL_TOOLSETS.map { it.id }.toSet()

    @Volatile
    private var globalEnabledToolsets: Set<String> = emptySet()

    fun getEnabledToolsets(): Set<String> = globalEnabledToolsets

    fun setEnabledToolsets(ids: Set<String>): Set<String> {
        val valid = ids.map { it.trim().lowercase() }.filter { it in ALL_TOOLSET_IDS }.toSet()
        globalEnabledToolsets = valid
        return globalEnabledToolsets
    }

    fun estimatedExtraTokens(activeToolsets: Set<String> = globalEnabledToolsets): Int {
        var toolsCount = 0
        for (spec in ALL_TOOLSETS) {
            if (spec.id in activeToolsets) toolsCount += spec.toolNames.size
        }
        // ~115 tokens average per JSON function schema definition
        return toolsCount * 115
    }

    fun enable(toolsetId: String): Set<String> {
        val clean = toolsetId.trim().lowercase()
        globalEnabledToolsets = if (clean == "all") {
            ALL_TOOLSET_IDS
        } else if (clean in ALL_TOOLSET_IDS) {
            globalEnabledToolsets + clean
        } else {
            globalEnabledToolsets
        }
        return globalEnabledToolsets
    }

    fun disable(toolsetId: String): Set<String> {
        val clean = toolsetId.trim().lowercase()
        globalEnabledToolsets = if (clean == "all") {
            emptySet()
        } else {
            globalEnabledToolsets - clean
        }
        return globalEnabledToolsets
    }

    fun isToolEnabled(toolName: String, activeToolsets: Set<String> = globalEnabledToolsets): Boolean {
        val spec = ALL_TOOLSETS.firstOrNull { toolName in it.toolNames } ?: return true
        return spec.id in activeToolsets
    }

    fun promptHint(activeToolsets: Set<String> = globalEnabledToolsets): String = buildString {
        appendLine("Toolsets extendidos disponibles (actívalos con enable_toolset(action='enable', toolset='<id>')):")
        for (spec in ALL_TOOLSETS) {
            if (spec.toolNames.isEmpty()) continue
            val state = if (spec.id in activeToolsets) "ACTIVO" else "inactivo"
            appendLine("  - ${spec.id} [$state]: ${spec.toolNames.sorted().joinToString(", ")}")
        }
    }

    /**
     * Checks whether a built-in tool invocation mutates state and must therefore be blocked
     * in PLAN (read-only) mode or read-only subagents.
     */
    fun isBlockedInPlanMode(toolName: String, argumentsJson: String): Boolean {
        val name = toolName.lowercase()
        if (name in ALWAYS_BLOCKED_IN_PLAN) return true
        val args = runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
        return when (name) {
            "manage_checkpoints" -> args.optString("action", "list").lowercase() !in setOf("list", "diff")
            "git_branch" -> args.optString("action", "list").lowercase() != "list"
            "git_worktree" -> args.optString("action", "list").lowercase() != "list"
            "project_memory" -> args.optString("action", "read").lowercase() !in setOf("read", "list")
            "archive_tool" -> args.optString("action", "list").lowercase() != "list"
            "format_and_lint" -> args.optBoolean("fix", false)
            "http_request" -> args.optString("method", "GET").uppercase() !in setOf("GET", "HEAD", "OPTIONS")
            "sqlite_query" -> {
                val action = args.optString("action", "tables").lowercase()
                if (action == "tables" || action == "schema") false
                else !DeveloperQualityTools.isReadOnlySql(args.optString("sql"))
            }
            "package_manager" -> args.optString("action", "list").lowercase() !in setOf("list", "search", "outdated", "info")
            "git_stash" -> args.optString("action", "list").lowercase() != "list"
            else -> false
        }
    }

    /**
     * Evaluates whether a specific invocation of a built-in tool is strictly read-only
     * for auto-approval vs edit/confirm permission routing.
     */
    fun isReadOnlyInvocation(toolName: String, argumentsJson: String): Boolean =
        !isBlockedInPlanMode(toolName, argumentsJson) && toolName.lowercase() !in setOf(
            "enable_toolset", "todowrite", "create_checkpoint"
        )

    private val ALWAYS_BLOCKED_IN_PLAN = setOf(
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

    fun toolDef(
        name: String,
        description: String,
        props: JSONObject,
        required: List<String>
    ): JSONObject = JSONObject().apply {
        put("type", "function")
        put(
            "function",
            JSONObject().apply {
                put("name", name)
                put("description", description)
                put(
                    "parameters",
                    JSONObject().apply {
                        put("type", "object")
                        put("properties", props)
                        put("required", JSONArray(required))
                    }
                )
            }
        )
    }

    fun prop(type: String, description: String): JSONObject = JSONObject().apply {
        put("type", type)
        put("description", description)
    }

    fun executeEnableToolset(args: JSONObject): ToolExecutionOutcome {
        val action = args.optString("action", "list").trim().lowercase()
        val toolset = args.optString("toolset").trim().lowercase()
        val updated = when (action) {
            "enable" -> {
                if (toolset != "all" && toolset !in ALL_TOOLSET_IDS) {
                    return ToolExecutionOutcome(
                        output = "Toolset desconocido: '$toolset'. Opciones: ${ALL_TOOLSET_IDS.sorted().joinToString(", ")}, all",
                        isError = true,
                        summaryLabel = "enable_toolset error"
                    )
                }
                enable(toolset)
            }
            "disable" -> {
                if (toolset != "all" && toolset !in ALL_TOOLSET_IDS) {
                    return ToolExecutionOutcome(
                        output = "Toolset desconocido: '$toolset'. Opciones: ${ALL_TOOLSET_IDS.sorted().joinToString(", ")}, all",
                        isError = true,
                        summaryLabel = "enable_toolset error"
                    )
                }
                disable(toolset)
            }
            else -> getEnabledToolsets()
        }
        val text = buildString {
            appendLine("Estado de toolsets extendidos:")
            for (spec in ALL_TOOLSETS) {
                val active = spec.id in updated
                val toolsLabel = if (spec.toolNames.isEmpty()) "(próxima oleada)" else spec.toolNames.sorted().joinToString(", ")
                appendLine("- ${spec.id} [${if (active) "ACTIVO" else "inactivo"}]: ${spec.label} — $toolsLabel")
            }
        }.trim()
        return ToolExecutionOutcome(
            output = text,
            summaryLabel = "enable_toolset ($action)"
        )
    }
}
