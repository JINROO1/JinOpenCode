package dev.jin.coder.agent

import dev.jin.coder.ai.McpServerConfig
import dev.jin.coder.ai.McpTransport
import dev.jin.coder.ai.ModelLimitOverride
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class ToolPermissionAction {
    ALLOW,
    ASK,
    DENY
}

data class CustomSlashCommand(
    val name: String,
    val description: String,
    val template: String,
    val agentModeHint: String? = null,
    val modelHint: String? = null
)

data class AgentSkillSpec(
    val name: String,
    val description: String,
    val filePath: String,
    val content: String
)

data class PluginFileSpec(
    val name: String,
    val filePath: String,
    val debianPath: String,
    val extension: String
)

data class CustomAgentSpec(
    val name: String,
    val description: String,
    val mode: String = "all", // "primary" | "subagent" | "all"
    val model: String? = null,
    val prompt: String = "",
    val maxSteps: Int = 8,
    val disabledTools: Set<String> = emptySet(),
    val filePath: String? = null,
    val agentModeHint: String? = null
)

data class OpencodeProjectConfigData(
    val agentsInstructions: String? = null,
    val mcpServers: List<McpServerConfig> = emptyList(),
    val customCommands: List<CustomSlashCommand> = emptyList(),
    val customAgents: List<CustomAgentSpec> = emptyList(),
    val skills: List<AgentSkillSpec> = emptyList(),
    val pluginSpecs: List<String> = emptyList(),
    val pluginFiles: List<PluginFileSpec> = emptyList(),
    val permissions: Map<String, Map<String, ToolPermissionAction>> = emptyMap(),
    val defaultToolPermissions: Map<String, ToolPermissionAction> = emptyMap(),
    val disabledTools: Set<String> = emptySet(),
    val modelOverride: String? = null,
    val modelLimitOverrides: Map<String, ModelLimitOverride> = emptyMap()
)

object OpencodeProjectConfigLoader {

    fun load(rootfsBaseDir: File, workspaceDir: File): OpencodeProjectConfigData {
        val agentsParts = mutableListOf<String>()
        listOf(
            File(rootfsBaseDir, "root/.config/opencode/AGENTS.md"),
            File(workspaceDir, "AGENTS.md"),
            File(workspaceDir, "CLAUDE.md")
        ).forEach { file ->
            if (file.exists() && file.isFile) {
                runCatching { file.readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let {
                    agentsParts.add("[${file.name}]\n${it.take(5000)}")
                }
            }
        }

        val configFiles = listOf(
            File(rootfsBaseDir, "root/.config/opencode/opencode.json"),
            File(rootfsBaseDir, "root/.config/opencode/opencode.jsonc"),
            File(workspaceDir, "opencode.json"),
            File(workspaceDir, "opencode.jsonc")
        ).filter { it.exists() && it.isFile }

        val mcpServers = LinkedHashMap<String, McpServerConfig>()
        val permissions = linkedMapOf<String, MutableMap<String, ToolPermissionAction>>()
        val defaultPermissions = linkedMapOf<String, ToolPermissionAction>()
        val disabledTools = mutableSetOf<String>()
        val pluginSpecs = linkedSetOf<String>()
        val modelLimitOverrides = linkedMapOf<String, ModelLimitOverride>()
        val jsonAgents = linkedMapOf<String, CustomAgentSpec>()
        var modelOverride: String? = null

        configFiles.forEach { cfgFile ->
            runCatching {
                val cleanJson = stripJsonComments(cfgFile.readText())
                val root = JSONObject(cleanJson)

                root.optString("model").takeIf { it.isNotBlank() }?.let { modelOverride = it }

                // Plugin npm/file specs
                root.optJSONArray("plugin")?.let { pluginArr ->
                    for (i in 0 until pluginArr.length()) {
                        pluginArr.optString(i).takeIf { it.isNotBlank() }?.let { pluginSpecs.add(it.trim()) }
                    }
                }

                // Extra instruction file paths
                val instructionsArr = root.optJSONArray("instructions")
                if (instructionsArr != null) {
                    for (i in 0 until instructionsArr.length()) {
                        val rel = instructionsArr.optString(i)
                        if (rel.isNotBlank()) {
                            val instrFile = if (rel.startsWith("/")) {
                                File(rootfsBaseDir, rel.drop(1))
                            } else {
                                File(workspaceDir, rel)
                            }
                            if (instrFile.exists() && instrFile.isFile) {
                                agentsParts.add("[$rel]\n${instrFile.readText().take(3000)}")
                            }
                        }
                    }
                }

                // Tools enable/disable flags
                root.optJSONObject("tools")?.let { toolsObj ->
                    val keys = toolsObj.keys()
                    while (keys.hasNext()) {
                        val tName = keys.next()
                        if (!toolsObj.optBoolean(tName, true)) {
                            disabledTools.add(tName)
                        } else {
                            disabledTools.remove(tName)
                        }
                    }
                }

                // Custom agents in opencode.json ("agent": { "reviewer": { ... } })
                root.optJSONObject("agent")?.let { agentObj ->
                    val aKeys = agentObj.keys()
                    while (aKeys.hasNext()) {
                        val aName = aKeys.next()
                        val aDef = agentObj.optJSONObject(aName) ?: continue
                        if (aDef.optBoolean("disable", false)) {
                            jsonAgents.remove(aName.lowercase())
                            continue
                        }
                        val agentDisabled = mutableSetOf<String>()
                        aDef.optJSONObject("tools")?.let { tObj ->
                            val tKeys = tObj.keys()
                            while (tKeys.hasNext()) {
                                val tk = tKeys.next()
                                if (!tObj.optBoolean(tk, true)) agentDisabled.add(tk)
                            }
                        }
                        val promptSpec = aDef.optString("prompt").let { rawPrompt ->
                            if (rawPrompt.startsWith("{file:") && rawPrompt.endsWith("}")) {
                                val ref = rawPrompt.removePrefix("{file:").removeSuffix("}").trim()
                                val refFile = if (ref.startsWith("/")) File(rootfsBaseDir, ref.drop(1)) else File(workspaceDir, ref)
                                if (refFile.exists() && refFile.isFile) refFile.readText().take(12_000) else rawPrompt
                            } else rawPrompt
                        }
                        jsonAgents[aName.lowercase()] = CustomAgentSpec(
                            name = aName,
                            description = aDef.optString("description").ifBlank { "Agente personalizado $aName" },
                            mode = aDef.optString("mode", "all").lowercase(),
                            model = aDef.optString("model").takeIf { it.isNotBlank() },
                            prompt = promptSpec,
                            maxSteps = aDef.optInt("steps", 8).coerceIn(1, 20),
                            disabledTools = agentDisabled,
                            agentModeHint = aDef.optString("baseMode").trim().uppercase().takeIf { it in setOf("BUILD", "PLAN") }
                        )
                    }
                }

                // Granular permissions ("allow" | "ask" | "deny" or nested glob map)
                root.optJSONObject("permission")?.let { permObj ->
                    val toolKeys = permObj.keys()
                    while (toolKeys.hasNext()) {
                        val toolName = toolKeys.next()
                        val rawVal = permObj.opt(toolName)
                        when (rawVal) {
                            is String -> parseAction(rawVal)?.let { defaultPermissions[toolName] = it }
                            is JSONObject -> {
                                val patternMap = permissions.getOrPut(toolName) { linkedMapOf() }
                                val patKeys = rawVal.keys()
                                while (patKeys.hasNext()) {
                                    val pat = patKeys.next()
                                    parseAction(rawVal.optString(pat))?.let { act ->
                                        patternMap[pat] = act
                                    }
                                }
                            }
                        }
                    }
                }

                // MCP servers (remote HTTP/SSE and local stdio)
                root.optJSONObject("mcp")?.let { mcpObj ->
                    val keys = mcpObj.keys()
                    while (keys.hasNext()) {
                        val name = keys.next()
                        val srv = mcpObj.optJSONObject(name) ?: continue
                        val enabled = srv.optBoolean("enabled", true)
                        val typeStr = srv.optString("type").lowercase()
                        val url = srv.optString("url")
                        val commandArr = srv.optJSONArray("command")
                        val headersObj = srv.optJSONObject("headers")
                        val token = srv.optString("token")
                            .ifBlank {
                                headersObj?.optString("Authorization").orEmpty().removePrefix("Bearer ").trim()
                            }
                        val envMap = linkedMapOf<String, String>()
                        srv.optJSONObject("environment")?.let { envObj ->
                            val eKeys = envObj.keys()
                            while (eKeys.hasNext()) {
                                val ek = eKeys.next()
                                envMap[ek] = envObj.optString(ek)
                            }
                        }

                        if (typeStr == "local" || (commandArr != null && commandArr.length() > 0)) {
                            val cmdList = jsonArrayToList(commandArr)
                            if (cmdList.isNotEmpty()) {
                                mcpServers[name] = McpServerConfig(
                                    name = name,
                                    transport = McpTransport.LOCAL_STDIO,
                                    commandArgs = cmdList,
                                    env = envMap,
                                    enabled = enabled
                                )
                            }
                        } else if (url.isNotBlank()) {
                            mcpServers[name] = McpServerConfig(
                                name = name,
                                transport = McpTransport.REMOTE_HTTP,
                                url = url,
                                bearerToken = token,
                                enabled = enabled
                            )
                        }
                    }
                }

                // Per-model context/output limit overrides: provider.<id>.models.<model>.limit.{context,output}
                root.optJSONObject("provider")?.let { provObj ->
                    val pKeys = provObj.keys()
                    while (pKeys.hasNext()) {
                        val pId = pKeys.next()
                        val normalizedProv = when (pId.lowercase()) {
                            "opencode" -> "opencode_zen"
                            "github-copilot" -> "github_copilot"
                            "github-models" -> "github_models"
                            else -> pId
                        }
                        val modelsObj = provObj.optJSONObject(pId)?.optJSONObject("models") ?: continue
                        val mKeys = modelsObj.keys()
                        while (mKeys.hasNext()) {
                            val mId = mKeys.next()
                            val lim = modelsObj.optJSONObject(mId)?.optJSONObject("limit") ?: continue
                            val ctx = lim.optInt("context", 0).takeIf { it > 0 }
                            val out = lim.optInt("output", 0).takeIf { it > 0 }
                            if (ctx != null || out != null) {
                                modelLimitOverrides["$normalizedProv/$mId"] = ModelLimitOverride(ctx, out)
                            }
                        }
                    }
                }
            }
        }

        val commands = loadCustomCommands(rootfsBaseDir, workspaceDir)
        val agents = loadCustomAgents(rootfsBaseDir, workspaceDir, jsonAgents)
        val skills = loadSkills(rootfsBaseDir, workspaceDir)
        val pluginFiles = loadPluginFiles(rootfsBaseDir, workspaceDir)

        return OpencodeProjectConfigData(
            agentsInstructions = agentsParts.joinToString("\n\n").ifBlank { null },
            mcpServers = mcpServers.values.toList(),
            customCommands = commands,
            customAgents = agents,
            skills = skills,
            pluginSpecs = pluginSpecs.toList(),
            pluginFiles = pluginFiles,
            permissions = permissions,
            defaultToolPermissions = defaultPermissions,
            disabledTools = disabledTools,
            modelOverride = modelOverride,
            modelLimitOverrides = modelLimitOverrides
        )
    }

    fun evaluatePermission(
        config: OpencodeProjectConfigData,
        toolName: String,
        targetInput: String
    ): ToolPermissionAction? {
        val patternRules = config.permissions[toolName]
        if (!patternRules.isNullOrEmpty()) {
            // Check exact/glob matches; non-wildcard patterns take precedence over "*"
            val specific = patternRules.entries.firstOrNull { (pat, _) ->
                pat != "*" && globMatch(pat, targetInput)
            }
            if (specific != null) return specific.value
            patternRules["*"]?.let { return it }
        }
        return config.defaultToolPermissions[toolName]
    }

    fun interpolateCommandTemplate(template: String, arguments: String): String {
        val tokens = arguments.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        var out = template.replace("\$ARGUMENTS", arguments.trim())
        for (i in 1..9) {
            val replacement = tokens.getOrElse(i - 1) { "" }
            out = out.replace("\$$i", replacement)
        }
        return out.trim()
    }

    private fun loadCustomCommands(rootfsBaseDir: File, workspaceDir: File): List<CustomSlashCommand> {
        val dirs = listOf(
            File(rootfsBaseDir, "root/.config/opencode/commands"),
            File(rootfsBaseDir, "root/.config/opencode/command"),
            File(workspaceDir, ".opencode/commands"),
            File(workspaceDir, ".opencode/command"),
            File(workspaceDir, ".claude/commands")
        )
        val map = LinkedHashMap<String, CustomSlashCommand>()
        dirs.filter { it.exists() && it.isDirectory }.forEach { dir ->
            dir.listFiles()?.filter { it.isFile && it.extension.lowercase() == "md" }?.forEach { file ->
                val raw = runCatching { file.readText() }.getOrNull() ?: return@forEach
                val (front, body) = parseFrontmatter(raw)
                val cmdName = file.nameWithoutExtension.lowercase()
                map[cmdName] = CustomSlashCommand(
                    name = cmdName,
                    description = front["description"] ?: "Comando personalizado /$cmdName",
                    template = body.trim(),
                    agentModeHint = front["agent"],
                    modelHint = front["model"]
                )
            }
        }
        return map.values.toList()
    }

    private fun loadCustomAgents(
        rootfsBaseDir: File,
        workspaceDir: File,
        jsonAgents: Map<String, CustomAgentSpec>
    ): List<CustomAgentSpec> {
        val dirs = listOf(
            File(rootfsBaseDir, "root/.config/opencode/agents"),
            File(rootfsBaseDir, "root/.config/opencode/agent"),
            File(workspaceDir, ".opencode/agents"),
            File(workspaceDir, ".opencode/agent"),
            File(workspaceDir, ".claude/agents")
        )
        val map = LinkedHashMap<String, CustomAgentSpec>()
        dirs.filter { it.exists() && it.isDirectory }.forEach { dir ->
            dir.listFiles()?.filter { it.isFile && it.extension.lowercase() == "md" }?.forEach { file ->
                val raw = runCatching { file.readText() }.getOrNull() ?: return@forEach
                val (front, body) = parseFrontmatter(raw)
                val agentName = file.nameWithoutExtension.lowercase()
                map[agentName] = CustomAgentSpec(
                    name = agentName,
                    description = front["description"] ?: "Agente personalizado $agentName",
                    mode = front["mode"]?.lowercase() ?: "all",
                    model = front["model"]?.takeIf { it.isNotBlank() },
                    prompt = body.trim().take(12_000),
                    maxSteps = front["steps"]?.toIntOrNull()?.coerceIn(1, 20) ?: 8,
                    filePath = file.absolutePath
                )
            }
        }
        jsonAgents.forEach { (k, v) ->
            val existing = map[k]
            map[k] = if (existing != null) {
                v.copy(
                    prompt = v.prompt.ifBlank { existing.prompt },
                    filePath = existing.filePath
                )
            } else v
        }
        return map.values.toList()
    }

    private fun loadSkills(rootfsBaseDir: File, workspaceDir: File): List<AgentSkillSpec> {
        val skillRoots = listOf(
            File(rootfsBaseDir, "root/.config/opencode/skills"),
            File(rootfsBaseDir, "root/.config/opencode/skill"),
            File(workspaceDir, ".opencode/skills"),
            File(workspaceDir, ".opencode/skill"),
            File(workspaceDir, ".claude/skills")
        )
        val map = LinkedHashMap<String, AgentSkillSpec>()
        skillRoots.filter { it.exists() && it.isDirectory }.forEach { root ->
            root.listFiles()?.filter { it.isDirectory }?.forEach { skillDir ->
                val skillFile = File(skillDir, "SKILL.md")
                if (!skillFile.exists() || !skillFile.isFile) return@forEach
                val raw = runCatching { skillFile.readText() }.getOrNull() ?: return@forEach
                val (front, body) = parseFrontmatter(raw)
                val name = front["name"]?.takeIf { it.isNotBlank() } ?: skillDir.name
                map[name] = AgentSkillSpec(
                    name = name,
                    description = front["description"] ?: "Skill de proyecto $name",
                    filePath = skillFile.absolutePath,
                    content = body.trim().take(12_000)
                )
            }
        }
        return map.values.toList()
    }

    private fun loadPluginFiles(rootfsBaseDir: File, workspaceDir: File): List<PluginFileSpec> {
        val pluginDirs = listOf(
            File(rootfsBaseDir, "root/.config/opencode/plugins"),
            File(workspaceDir, ".opencode/plugins"),
            File(workspaceDir, ".opencode/plugin")
        )
        val allowedExts = setOf("js", "mjs", "cjs", "ts", "json")
        val map = LinkedHashMap<String, PluginFileSpec>()
        pluginDirs.filter { it.exists() && it.isDirectory }.forEach { dir ->
            dir.listFiles()
                ?.filter { it.isFile && it.extension.lowercase() in allowedExts }
                ?.sortedBy { it.name }
                ?.forEach { file ->
                    val rel = runCatching { file.canonicalFile.relativeTo(rootfsBaseDir.canonicalFile).path }.getOrNull()
                    val debianPath = if (!rel.isNullOrBlank()) "/$rel" else file.absolutePath
                    map[file.name] = PluginFileSpec(
                        name = file.nameWithoutExtension.removeSuffix(".plugin"),
                        filePath = file.absolutePath,
                        debianPath = debianPath,
                        extension = file.extension.lowercase()
                    )
                }
        }
        return map.values.toList()
    }

    private fun parseFrontmatter(raw: String): Pair<Map<String, String>, String> {
        val trimmed = raw.trimStart()
        if (!trimmed.startsWith("---")) return emptyMap<String, String>() to raw
        val lines = trimmed.lines()
        val endIdx = lines.drop(1).indexOfFirst { it.trim() == "---" }
        if (endIdx < 0) return emptyMap<String, String>() to raw
        val frontLines = lines.subList(1, 1 + endIdx)
        val body = lines.drop(2 + endIdx).joinToString("\n")
        val map = linkedMapOf<String, String>()
        frontLines.forEach { line ->
            val colon = line.indexOf(':')
            if (colon > 0) {
                val k = line.substring(0, colon).trim()
                val v = line.substring(colon + 1).trim().trim('"', '\'')
                map[k] = v
            }
        }
        return map to body
    }

    private fun parseAction(raw: String): ToolPermissionAction? = when (raw.trim().lowercase()) {
        "allow" -> ToolPermissionAction.ALLOW
        "ask" -> ToolPermissionAction.ASK
        "deny" -> ToolPermissionAction.DENY
        else -> null
    }

    private fun globMatch(pattern: String, text: String): Boolean {
        val regexStr = buildString {
            append("^")
            pattern.forEach { ch ->
                when (ch) {
                    '*' -> append(".*")
                    '?' -> append(".")
                    in ".^$+{}[]()|\\" -> append("\\").append(ch)
                    else -> append(ch)
                }
            }
            append("$")
        }
        return runCatching { Regex(regexStr, RegexOption.IGNORE_CASE).matches(text.trim()) }.getOrDefault(false)
    }

    private fun jsonArrayToList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { idx ->
            arr.optString(idx).takeIf { it.isNotBlank() }
        }
    }

    private fun stripJsonComments(input: String): String {
        val noBlock = input.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        return noBlock.lines().joinToString("\n") { line ->
            var inQuotes = false
            var cutIdx = -1
            var i = 0
            while (i < line.length - 1) {
                val c = line[i]
                if (c == '"' && (i == 0 || line[i - 1] != '\\')) {
                    inQuotes = !inQuotes
                } else if (!inQuotes && c == '/' && line[i + 1] == '/') {
                    cutIdx = i
                    break
                }
                i++
            }
            if (cutIdx >= 0) line.substring(0, cutIdx) else line
        }
    }
}
