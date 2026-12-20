package dev.jin.coder.agent

import dev.jin.coder.data.AgentMode
import dev.jin.coder.proot.DebianRootfsInstaller
import dev.jin.coder.proot.ProotProcessManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicLong

data class PluginDiscoveredTool(
    val pluginName: String,
    val toolName: String,
    val description: String,
    val inputSchema: JSONObject,
    val readOnly: Boolean = false
)

data class LoadedPluginInfo(
    val name: String,
    val source: String,
    val runtimeType: String,
    val hooks: List<String>,
    val toolCount: Int,
    val error: String? = null
)

data class PluginUiAction(
    val pluginName: String,
    val id: String,
    val label: String,
    val description: String
)

data class PluginUiElement(
    val type: String,
    val text: String = "",
    val label: String = "",
    val targetId: String? = null
)

data class PluginUiSection(
    val pluginName: String,
    val id: String,
    val title: String,
    val description: String,
    val icon: String = "extension",
    val elements: List<PluginUiElement> = emptyList()
)

data class PluginWorkflow(
    val pluginName: String,
    val id: String,
    val label: String,
    val description: String,
    val prompt: String? = null
)

data class PluginPrompt(
    val pluginName: String,
    val id: String,
    val label: String,
    val description: String,
    val content: String
)

data class PluginHostState(
    val runtimeAvailable: Boolean = false,
    val runtimeLabel: String = "No detectado",
    val plugins: List<LoadedPluginInfo> = emptyList(),
    val tools: List<PluginDiscoveredTool> = emptyList(),
    val modes: List<AgentModeDefinition> = emptyList(),
    val uiActions: List<PluginUiAction> = emptyList(),
    val uiSections: List<PluginUiSection> = emptyList(),
    val workflows: List<PluginWorkflow> = emptyList(),
    val prompts: List<PluginPrompt> = emptyList(),
    val agents: List<CustomAgentSpec> = emptyList(),
    val statusMessage: String = "Sin plugins cargados"
)

data class BeforeToolHookResult(
    val blockedReason: String? = null,
    val updatedArgsJson: String? = null
)

/**
 * Executes real OpenCode JS/TS plugins inside Debian PRoot using Node.js or Bun
 * over a persistent JSON-RPC stdio bridge, plus zero-dependency declarative `.plugin.json` plugins.
 *
 * Supports OpenCode-style plugin factories and the hooks currently wired by this app:
 * - tool.execute.before / tool.execute.after
 * - chat.message
 * - experimental.chat.system.transform
 * - event
 * - tool (custom tool definitions)
 * - modes (registered against BUILD/PLAN host policies)
 * - ui.actions (user-triggered command-palette actions rendered by Compose)
 * - ui.sections (declarative, schema-limited Compose-hosted sections)
 * - workflows (named plugin callbacks exposed as user-triggered command-palette flows)
 * - prompts (named user prompts offered as command-palette starters)
 * - agents (primary/subagent profiles mapped to the host's existing agent contract)
 *
 * This is a compatibility layer, not a complete upstream OpenCode runtime: hooks such as
 * permission.ask and APIs beyond the context documented here are not currently connected.
 */
class PluginHostManager(
    private val installer: DebianRootfsInstaller,
    private val prootManager: ProotProcessManager
) {
    private val mutex = Mutex()
    private val reqIdGen = AtomicLong(1L)

    private var workerProcess: Process? = null
    private var workerWriter: BufferedWriter? = null
    private var workerReader: BufferedReader? = null
    private var workerWorkspace: String = "/root/workspace"

    private var cachedState: PluginHostState = PluginHostState()
    private var declarativeBeforeHooks: List<DeclarativeToolRule> = emptyList()

    private data class DeclarativeToolRule(
        val pluginName: String,
        val toolPattern: String,
        val argRegex: String?,
        val action: String, // "deny" | "append_note"
        val message: String
    )

    suspend fun reloadPlugins(
        projectConfig: OpencodeProjectConfigData,
        workspaceDebianPath: String = "/root/workspace"
    ): PluginHostState = withContext(Dispatchers.IO) {
        mutex.withLock {
            stopWorkerLocked()
            val runtimeCmd = detectJsRuntimeCommand()
            val declarativeResult = loadDeclarativeJsonPlugins(projectConfig.pluginFiles.filter { it.extension == "json" })
            declarativeBeforeHooks = declarativeResult.rules

            val jsPlugins = projectConfig.pluginFiles.filter { it.extension != "json" }
            val hasJsPlugins = jsPlugins.isNotEmpty() || projectConfig.pluginSpecs.isNotEmpty()

            if (runtimeCmd == null) {
                val infos = declarativeResult.infos + jsPlugins.map { pf ->
                    LoadedPluginInfo(
                        name = pf.name,
                        source = pf.debianPath,
                        runtimeType = pf.extension.uppercase(),
                        hooks = emptyList(),
                        toolCount = 0,
                        error = "Requiere Node.js o Bun en Debian (pulsa 'Instalar Node.js para Plugins')"
                    )
                } + projectConfig.pluginSpecs.map { spec ->
                    LoadedPluginInfo(
                        name = spec,
                        source = "opencode.json",
                        runtimeType = "NPM",
                        hooks = emptyList(),
                        toolCount = 0,
                        error = "Requiere Node.js o Bun en Debian"
                    )
                }
                val msg = when {
                    declarativeResult.tools.isNotEmpty() || declarativeResult.infos.isNotEmpty() ->
                        "${declarativeResult.infos.size} plugin(s) JSON activos · Instala Node.js para JS/TS"
                    hasJsPlugins ->
                        "Detectados ${jsPlugins.size + projectConfig.pluginSpecs.size} plugins JS/TS. Instala Node.js/Bun en Debian."
                    else -> "Runtime Node/Bun no instalado (opcional para plugins .js/.ts)"
                }
                cachedState = PluginHostState(
                    runtimeAvailable = false,
                    runtimeLabel = "No instalado",
                    plugins = infos,
                    tools = declarativeResult.tools,
                    modes = declarativeResult.modes,
                    uiActions = declarativeResult.uiActions,
                    uiSections = declarativeResult.uiSections,
                    workflows = declarativeResult.workflows,
                    prompts = declarativeResult.prompts,
                    agents = declarativeResult.agents,
                    statusMessage = msg
                )
                return@withContext cachedState
            }

            if (!hasJsPlugins) {
                cachedState = PluginHostState(
                    runtimeAvailable = true,
                    runtimeLabel = runtimeCmd,
                    plugins = declarativeResult.infos,
                    tools = declarativeResult.tools,
                    modes = declarativeResult.modes,
                    uiActions = declarativeResult.uiActions,
                    uiSections = declarativeResult.uiSections,
                    workflows = declarativeResult.workflows,
                    prompts = declarativeResult.prompts,
                    agents = declarativeResult.agents,
                    statusMessage = "$runtimeCmd listo · ${declarativeResult.infos.size} plugins activos"
                )
                return@withContext cachedState
            }

            val hostScriptDebianPath = ensureHostScriptOnDisk()
            val proc = prootManager.startStdioProcessInDebian(
                commandArgs = listOf(runtimeCmd, hostScriptDebianPath),
                workingDirDebian = workspaceDebianPath
            )
            workerProcess = proc
            workerWriter = BufferedWriter(OutputStreamWriter(proc.outputStream, StandardCharsets.UTF_8))
            workerReader = BufferedReader(InputStreamReader(proc.inputStream, StandardCharsets.UTF_8))
            workerWorkspace = workspaceDebianPath

            val loadParams = JSONObject().apply {
                put("directory", workspaceDebianPath)
                put("worktree", workspaceDebianPath)
                put("files", JSONArray(jsPlugins.map { it.debianPath }))
                put("specs", JSONArray(projectConfig.pluginSpecs))
            }
            val resp = sendRpcLocked("load", loadParams)
            val resultObj = resp?.optJSONObject("result")
            if (resultObj == null) {
                val err = resp?.optJSONObject("error")?.optString("message")
                    ?: "No se pudo inicializar el host de plugins ($runtimeCmd)"
                cachedState = PluginHostState(
                    runtimeAvailable = true,
                    runtimeLabel = runtimeCmd,
                    plugins = declarativeResult.infos,
                    tools = declarativeResult.tools,
                    modes = declarativeResult.modes,
                    uiActions = declarativeResult.uiActions,
                    uiSections = declarativeResult.uiSections,
                    workflows = declarativeResult.workflows,
                    prompts = declarativeResult.prompts,
                    agents = declarativeResult.agents,
                    statusMessage = err
                )
                return@withContext cachedState
            }

            val jsInfos = mutableListOf<LoadedPluginInfo>()
            val pluginsArr = resultObj.optJSONArray("plugins") ?: JSONArray()
            for (i in 0 until pluginsArr.length()) {
                val p = pluginsArr.optJSONObject(i) ?: continue
                val hooksArr = p.optJSONArray("hooks") ?: JSONArray()
                val hooks = (0 until hooksArr.length()).mapNotNull { hooksArr.optString(it).takeIf { s -> s.isNotBlank() } }
                jsInfos.add(
                    LoadedPluginInfo(
                        name = p.optString("name", "plugin_$i"),
                        source = p.optString("source"),
                        runtimeType = runtimeCmd.uppercase(),
                        hooks = hooks,
                        toolCount = p.optInt("toolCount", 0),
                        error = p.optString("error").takeIf { it.isNotBlank() }
                    )
                )
            }

            val jsTools = mutableListOf<PluginDiscoveredTool>()
            val toolsArr = resultObj.optJSONArray("tools") ?: JSONArray()
            for (i in 0 until toolsArr.length()) {
                val t = toolsArr.optJSONObject(i) ?: continue
                val toolName = t.optString("name").trim()
                if (toolName.isBlank()) continue
                jsTools.add(
                    PluginDiscoveredTool(
                        pluginName = t.optString("pluginName", "plugin"),
                        toolName = toolName,
                        description = "[Plugin:${t.optString("pluginName", "js")}] ${t.optString("description")}",
                        inputSchema = t.optJSONObject("inputSchema") ?: JSONObject().apply {
                            put("type", "object")
                            put("properties", JSONObject())
                        },
                        readOnly = t.optBoolean("readOnly", false)
                    )
                )
            }

            val jsModes = parsePluginModes(resultObj.optJSONArray("modes") ?: JSONArray())
            val jsUiActions = parsePluginUiActions(resultObj.optJSONArray("uiActions") ?: JSONArray())
            val jsUiSections = parsePluginUiSections(resultObj.optJSONArray("uiSections") ?: JSONArray())
            val jsWorkflows = parsePluginWorkflows(resultObj.optJSONArray("workflows") ?: JSONArray())
            val jsPrompts = parsePluginPrompts(resultObj.optJSONArray("prompts") ?: JSONArray())
            val jsAgents = parsePluginAgents(resultObj.optJSONArray("agents") ?: JSONArray())
            val allInfos = declarativeResult.infos + jsInfos
            val allTools = declarativeResult.tools + jsTools
            val allModes = (declarativeResult.modes + jsModes)
                .distinctBy { it.id.lowercase() }
                .filterNot { mode -> AgentExtensionRegistry.builtInModes.any { it.id.equals(mode.id, true) } }
            val allUiActions = (declarativeResult.uiActions + jsUiActions)
                .distinctBy { "${it.pluginName}:${it.id}" }
            val allUiSections = (declarativeResult.uiSections + jsUiSections)
                .distinctBy { "${it.pluginName}:${it.id}" }
            val allWorkflows = (declarativeResult.workflows + jsWorkflows).distinctBy { "${it.pluginName}:${it.id}" }
            val allPrompts = (declarativeResult.prompts + jsPrompts).distinctBy { "${it.pluginName}:${it.id}" }
            val allAgents = (declarativeResult.agents + jsAgents).distinctBy { it.name.lowercase() }
            cachedState = PluginHostState(
                runtimeAvailable = true,
                runtimeLabel = runtimeCmd,
                plugins = allInfos,
                tools = allTools,
                modes = allModes,
                uiActions = allUiActions,
                uiSections = allUiSections,
                workflows = allWorkflows,
                prompts = allPrompts,
                agents = allAgents,
                statusMessage = "$runtimeCmd activo · ${allInfos.size} plugin(s) · ${allTools.size} tool(s) · ${allModes.size} modo(s) · ${allAgents.size} agente(s) plugin · ${allUiSections.size} sección(es) UI · ${allWorkflows.size} flujo(s) · ${allPrompts.size} prompt(s)"
            )
            cachedState
        }
    }

    fun currentState(): PluginHostState = cachedState

    suspend fun runBeforeToolHooks(
        sessionId: String,
        toolName: String,
        argumentsJson: String
    ): BeforeToolHookResult = withContext(Dispatchers.IO) {
        // Check declarative rules first
        for (rule in declarativeBeforeHooks) {
            val matchesTool = rule.toolPattern == "*" || rule.toolPattern.equals(toolName, ignoreCase = true)
            val matchesArg = rule.argRegex.isNullOrBlank() ||
                runCatching { Regex(rule.argRegex, RegexOption.IGNORE_CASE).containsMatchIn(argumentsJson) }.getOrDefault(false)
            if (matchesTool && matchesArg && rule.action == "deny") {
                return@withContext BeforeToolHookResult(
                    blockedReason = "[Plugin ${rule.pluginName}] ${rule.message}"
                )
            }
        }

        mutex.withLock {
            if (workerProcess?.isAlive != true) return@withContext BeforeToolHookResult()
            val argsObj = runCatching { JSONObject(argumentsJson) }.getOrDefault(JSONObject())
            val params = JSONObject().apply {
                put("hook", "tool.execute.before")
                put("input", JSONObject().apply {
                    put("tool", toolName)
                    put("sessionID", sessionId)
                })
                put("output", JSONObject().apply {
                    put("args", argsObj)
                })
            }
            val resp = sendRpcLocked("hook", params) ?: return@withContext BeforeToolHookResult()
            val errObj = resp.optJSONObject("error")
            if (errObj != null) {
                return@withContext BeforeToolHookResult(
                    blockedReason = errObj.optString("message", "Bloqueado por plugin")
                )
            }
            val updatedArgs = resp.optJSONObject("result")?.optJSONObject("output")?.optJSONObject("args")
            BeforeToolHookResult(updatedArgsJson = updatedArgs?.toString())
        }
    }

    suspend fun runAfterToolHooks(
        sessionId: String,
        toolName: String,
        outputText: String
    ): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (workerProcess?.isAlive != true) return@withContext outputText
            val params = JSONObject().apply {
                put("hook", "tool.execute.after")
                put("input", JSONObject().apply {
                    put("tool", toolName)
                    put("sessionID", sessionId)
                })
                put("output", JSONObject().apply {
                    put("title", toolName)
                    put("output", outputText)
                })
            }
            val resp = sendRpcLocked("hook", params) ?: return@withContext outputText
            val modified = resp.optJSONObject("result")?.optJSONObject("output")?.optString("output")
            if (!modified.isNullOrBlank()) modified else outputText
        }
    }

    suspend fun transformSystemPrompt(baseSystemPrompt: String): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (workerProcess?.isAlive != true) return@withContext baseSystemPrompt
            val params = JSONObject().apply {
                put("hook", "experimental.chat.system.transform")
                put("input", JSONObject())
                put("output", JSONObject().apply {
                    put("system", JSONArray().put(baseSystemPrompt))
                })
            }
            val resp = sendRpcLocked("hook", params) ?: return@withContext baseSystemPrompt
            val arr = resp.optJSONObject("result")?.optJSONObject("output")?.optJSONArray("system")
                ?: return@withContext baseSystemPrompt
            val joined = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
                .joinToString("\n")
            joined.ifBlank { baseSystemPrompt }
        }
    }

    suspend fun transformUserChatMessage(sessionId: String, prompt: String): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (workerProcess?.isAlive != true) return@withContext prompt
            val params = JSONObject().apply {
                put("hook", "chat.message")
                put("input", JSONObject().put("sessionID", sessionId))
                put("output", JSONObject().put("text", prompt))
            }
            val resp = sendRpcLocked("hook", params) ?: return@withContext prompt
            val updated = resp.optJSONObject("result")?.optJSONObject("output")?.optString("text")
            updated?.takeIf { it.isNotBlank() } ?: prompt
        }
    }

    suspend fun emitEvent(eventType: String, properties: JSONObject = JSONObject()) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (workerProcess?.isAlive != true) return@withContext
            val params = JSONObject().apply {
                put("hook", "event")
                put("input", JSONObject().apply {
                    put("event", JSONObject().apply {
                        put("type", eventType)
                        put("properties", properties)
                    })
                })
                put("output", JSONObject())
            }
            sendRpcLocked("hook", params)
        }
    }

    suspend fun executePluginTool(
        sessionId: String,
        toolName: String,
        args: JSONObject
    ): ToolExecutionOutcome = withContext(Dispatchers.IO) {
        // Check declarative echo/shell tools first
        val jsonPluginTool = findDeclarativeCommandTool(toolName)
        if (jsonPluginTool != null) {
            val cmd = interpolateDeclarativeShell(jsonPluginTool, args)
            val res = prootManager.executeCommand(cmd, workerWorkspace)
            val out = (res.stdout + if (res.stderr.isNotBlank()) "\n${res.stderr}" else "").trim()
            return@withContext ToolExecutionOutcome(
                output = out.ifBlank { "(exit=${res.exitCode})" },
                isError = res.exitCode != 0,
                summaryLabel = "plugin:$toolName"
            )
        }

        mutex.withLock {
            if (workerProcess?.isAlive != true) {
                return@withContext ToolExecutionOutcome(
                    output = "El host de plugins JS/TS no está activo. Recarga los plugins o instala Node.js en Debian.",
                    isError = true,
                    summaryLabel = "plugin:$toolName (offline)"
                )
            }
            val params = JSONObject().apply {
                put("name", toolName)
                put("args", args)
                put("context", JSONObject().apply {
                    put("sessionID", sessionId)
                    put("directory", workerWorkspace)
                    put("worktree", workerWorkspace)
                })
            }
            val resp = sendRpcLocked("execTool", params)
            val errObj = resp?.optJSONObject("error")
            if (errObj != null) {
                return@withContext ToolExecutionOutcome(
                    output = "Error en tool de plugin '$toolName': ${errObj.optString("message")}",
                    isError = true,
                    summaryLabel = "plugin:$toolName error"
                )
            }
            val resultText = resp?.optJSONObject("result")?.optString("output").orEmpty()
            ToolExecutionOutcome(
                output = resultText.ifBlank { "(sin salida)" },
                isError = false,
                summaryLabel = "plugin:$toolName"
            )
        }
    }

    suspend fun executeUiAction(actionId: String): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            check(workerProcess?.isAlive == true) { "El host de plugins JS/TS no está activo." }
            val params = JSONObject().apply {
                put("id", actionId)
                put("context", JSONObject().apply {
                    put("directory", workerWorkspace)
                    put("worktree", workerWorkspace)
                })
            }
            val response = sendRpcLocked("execUiAction", params)
                ?: error("No hubo respuesta del plugin para la acción '$actionId'.")
            response.optJSONObject("error")?.let { error(it.optString("message", "Error de acción plugin")) }
            response.optJSONObject("result")?.optString("output").orEmpty()
        }
    }

    suspend fun executeWorkflow(workflowId: String): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            check(workerProcess?.isAlive == true) { "El host JS/TS de plugins no está activo." }
            val params = JSONObject().apply {
                put("id", workflowId)
                put("context", JSONObject().apply {
                    put("directory", workerWorkspace)
                    put("worktree", workerWorkspace)
                })
            }
            val response = sendRpcLocked("execWorkflow", params)
                ?: error("No hubo respuesta del plugin para el flujo '$workflowId'.")
            response.optJSONObject("error")?.let { error(it.optString("message", "Error de flujo plugin")) }
            response.optJSONObject("result")?.optString("output").orEmpty()
        }
    }

    suspend fun installNodeRuntimeInDebian(): Pair<Boolean, String> {
        val aptConfDir = File(installer.rootfsBaseDir, "etc/apt/apt.conf.d")
        runCatching {
            aptConfDir.mkdirs()
            File(aptConfDir, "99no-check-valid-until").writeText("Acquire::Check-Valid-Until \"false\";\n")
        }

        val res = prootManager.executeCommand(
            "mkdir -p /etc/apt/apt.conf.d && echo 'Acquire::Check-Valid-Until \"false\";' > /etc/apt/apt.conf.d/99no-check-valid-until && apt-get -o Acquire::Check-Valid-Until=false update && DEBIAN_FRONTEND=noninteractive apt-get -o Acquire::Check-Valid-Until=false install -y --no-install-recommends nodejs npm",
            timeoutMs = 180_000L
        )
        return if (res.exitCode == 0) {
            true to "Node.js y npm instalados correctamente en Debian."
        } else {
            false to "No se pudo instalar Node.js (exit=${res.exitCode}): ${(res.stderr + "\n" + res.stdout).takeLast(300)}"
        }
    }

    private fun detectJsRuntimeCommand(): String? {
        val rootfs = installer.rootfsBaseDir
        val bunCandidates = listOf(
            File(rootfs, "root/.bun/bin/bun") to "/root/.bun/bin/bun",
            File(rootfs, "usr/local/bin/bun") to "/usr/local/bin/bun",
            File(rootfs, "usr/bin/bun") to "/usr/bin/bun"
        )
        bunCandidates.firstOrNull { it.first.exists() }?.let { return it.second }

        val nodeCandidates = listOf(
            File(rootfs, "usr/local/bin/node") to "/usr/local/bin/node",
            File(rootfs, "usr/bin/node") to "/usr/bin/node"
        )
        nodeCandidates.firstOrNull { it.first.exists() }?.let { return it.second }

        return null
    }

    private fun sendRpcLocked(method: String, params: JSONObject): JSONObject? {
        val writer = workerWriter ?: return null
        val reader = workerReader ?: return null
        val id = reqIdGen.incrementAndGet()
        return runCatching {
            val payload = JSONObject().apply {
                put("id", id)
                put("method", method)
                put("params", params)
            }
            writer.write(payload.toString())
            writer.newLine()
            writer.flush()

            val deadline = System.currentTimeMillis() + 15_000L
            while (System.currentTimeMillis() < deadline) {
                val line = reader.readLine() ?: return@runCatching null
                val trimmed = line.trim()
                if (!trimmed.startsWith("{")) continue
                val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: continue
                if (obj.optLong("id", -1L) == id) return@runCatching obj
            }
            null
        }.getOrNull()
    }

    private fun stopWorkerLocked() {
        runCatching { workerWriter?.close() }
        runCatching { workerReader?.close() }
        runCatching { workerProcess?.destroyForcibly() }
        workerWriter = null
        workerReader = null
        workerProcess = null
    }

    private fun ensureHostScriptOnDisk(): String {
        val hostDir = File(installer.rootfsBaseDir, "root/.config/opencode/.host").apply { mkdirs() }
        val scriptFile = File(hostDir, "opencode_plugin_host.mjs")
        scriptFile.writeText(NODE_PLUGIN_HOST_SCRIPT)
        return "/root/.config/opencode/.host/opencode_plugin_host.mjs"
    }

    private data class DeclarativeLoadResult(
        val infos: List<LoadedPluginInfo>,
        val tools: List<PluginDiscoveredTool>,
        val modes: List<AgentModeDefinition>,
        val uiActions: List<PluginUiAction>,
        val uiSections: List<PluginUiSection>,
        val workflows: List<PluginWorkflow>,
        val prompts: List<PluginPrompt>,
        val agents: List<CustomAgentSpec>,
        val rules: List<DeclarativeToolRule>
    )

    private val declarativeShellTools = mutableMapOf<String, String>()

    private fun findDeclarativeCommandTool(name: String): String? = declarativeShellTools[name]

    private fun parsePluginModes(array: JSONArray): List<AgentModeDefinition> = buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim().lowercase()
            if (!id.matches(Regex("[a-z][a-z0-9_-]{1,39}"))) continue
            val baseMode = runCatching { AgentMode.valueOf(obj.optString("baseMode", "PLAN").uppercase()) }.getOrNull()
                ?: continue
            add(
                AgentModeDefinition(
                    id = id,
                    label = obj.optString("label").trim().ifBlank { id },
                    description = obj.optString("description").take(240),
                    baseMode = baseMode,
                    prompt = obj.optString("prompt").take(8_000),
                    disabledTools = obj.optJSONArray("disabledTools")?.let { arr ->
                        (0 until arr.length()).mapNotNull { idx -> arr.optString(idx).trim().lowercase().takeIf { it.isNotBlank() } }.toSet()
                    }.orEmpty(),
                    pluginName = obj.optString("pluginName").ifBlank { "plugin" }
                )
            )
        }
    }

    private fun parsePluginUiActions(array: JSONArray): List<PluginUiAction> = buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            val pluginName = obj.optString("pluginName").trim().ifBlank { "plugin" }
            if (id.isBlank() || id.length > 97) continue
            add(
                PluginUiAction(
                    pluginName = pluginName,
                    id = id,
                    label = obj.optString("label").trim().ifBlank { id.substringAfter(':') }.take(48),
                    description = obj.optString("description").take(240)
                )
            )
        }
    }

    private fun parsePluginUiSections(array: JSONArray): List<PluginUiSection> = buildList {
        for (i in 0 until minOf(array.length(), 12)) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            val pluginName = obj.optString("pluginName").trim().ifBlank { "plugin" }
            if (id.isBlank() || id.length > 89) continue
            val elementsArray = obj.optJSONArray("elements") ?: JSONArray()
            val elements = buildList {
                for (index in 0 until minOf(elementsArray.length(), 40)) {
                    val element = elementsArray.optJSONObject(index) ?: continue
                    val type = element.optString("type").trim().lowercase()
                    when (type) {
                        "divider" -> add(PluginUiElement(type = type))
                        "heading", "text" -> element.optString("text").take(1_200).takeIf { it.isNotBlank() }?.let {
                            add(PluginUiElement(type = type, text = it))
                        }
                        "prompt" -> element.optString("text").take(8_000).takeIf { it.isNotBlank() }?.let {
                            add(PluginUiElement(type = type, text = it, label = element.optString("label").take(48)))
                        }
                        "action", "workflow" -> element.optString("targetId").take(97).takeIf { it.isNotBlank() }?.let {
                            add(PluginUiElement(type = type, label = element.optString("label").take(48), targetId = it))
                        }
                    }
                }
            }
            add(
                PluginUiSection(
                    pluginName = pluginName,
                    id = id,
                    title = obj.optString("title").trim().ifBlank { id.substringAfter(':') }.take(48),
                    description = obj.optString("description").take(240),
                    icon = obj.optString("icon", "extension").take(24),
                    elements = elements
                )
            )
        }
    }

    private fun parsePluginWorkflows(array: JSONArray): List<PluginWorkflow> = buildList {
        for (i in 0 until minOf(array.length(), 80)) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            val pluginName = obj.optString("pluginName").trim().ifBlank { "plugin" }
            if (id.isBlank() || id.length > 97) continue
            add(
                PluginWorkflow(
                    pluginName = pluginName,
                    id = id,
                    label = obj.optString("label").trim().ifBlank { id.substringAfter(':') }.take(48),
                    description = obj.optString("description").take(240),
                    prompt = obj.optString("prompt").take(8_000).takeIf { it.isNotBlank() }
                )
            )
        }
    }

    private fun parsePluginPrompts(array: JSONArray): List<PluginPrompt> = buildList {
        for (i in 0 until minOf(array.length(), 80)) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            val pluginName = obj.optString("pluginName").trim().ifBlank { "plugin" }
            val content = obj.optString("prompt").take(8_000)
            if (id.isBlank() || id.length > 97 || content.isBlank()) continue
            add(
                PluginPrompt(
                    pluginName = pluginName,
                    id = id,
                    label = obj.optString("label").trim().ifBlank { id.substringAfter(':') }.take(48),
                    description = obj.optString("description").take(240),
                    content = content
                )
            )
        }
    }

    private fun parsePluginAgents(array: JSONArray): List<CustomAgentSpec> = buildList {
        for (i in 0 until minOf(array.length(), 80)) {
            val obj = array.optJSONObject(i) ?: continue
            val name = obj.optString("name").trim()
            if (name.isBlank() || name.length > 97) continue
            val mode = obj.optString("mode", "all").trim().lowercase()
            if (mode !in setOf("primary", "subagent", "all")) continue
            add(
                CustomAgentSpec(
                    name = name,
                    description = obj.optString("description").take(240),
                    mode = mode,
                    model = obj.optString("model").trim().takeIf { it.isNotBlank() }?.take(200),
                    prompt = obj.optString("prompt").take(8_000),
                    maxSteps = obj.optInt("maxSteps", 8).coerceIn(1, 20),
                    disabledTools = obj.optJSONArray("disabledTools")?.let { tools ->
                        (0 until minOf(tools.length(), 80)).mapNotNull { idx ->
                            tools.optString(idx).trim().lowercase().takeIf { it.isNotBlank() }
                        }.toSet()
                    }.orEmpty(),
                    agentModeHint = obj.optString("baseMode").trim().uppercase().takeIf { it in setOf("BUILD", "PLAN") }
                )
            )
        }
    }

    private fun interpolateDeclarativeShell(template: String, args: JSONObject): String {
        var cmd = template
        val keys = args.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val quoted = DebianToolExecutor.shellQuote(args.optString(k))
            cmd = cmd
                .replace("\"{{$k}}\"", quoted)
                .replace("'{{$k}}'", quoted)
                .replace("{{$k}}", quoted)
        }
        return cmd
    }

    private fun loadDeclarativeJsonPlugins(jsonFiles: List<PluginFileSpec>): DeclarativeLoadResult {
        val infos = mutableListOf<LoadedPluginInfo>()
        val tools = mutableListOf<PluginDiscoveredTool>()
        val modes = mutableListOf<AgentModeDefinition>()
        val uiActions = mutableListOf<PluginUiAction>()
        val uiSections = mutableListOf<PluginUiSection>()
        val workflows = mutableListOf<PluginWorkflow>()
        val prompts = mutableListOf<PluginPrompt>()
        val agents = mutableListOf<CustomAgentSpec>()
        val rules = mutableListOf<DeclarativeToolRule>()
        declarativeShellTools.clear()

        jsonFiles.forEach { pf ->
            runCatching {
                val root = JSONObject(File(pf.filePath).readText())
                val pName = root.optString("name").ifBlank { pf.name }
                val pluginNamespace = pName.take(48)
                val hookNames = mutableListOf<String>()
                var toolCount = 0

                root.optJSONObject("ui")?.let { uiObj ->
                    var sectionCount = 0
                    val addSection: (String, JSONObject) -> Unit = { sectionId, sectionDef ->
                        if (sectionCount < 12 && sectionId.matches(Regex("[a-zA-Z0-9_-]{1,40}"))) {
                            val elements = JSONArray()
                            val rawElements = sectionDef.optJSONArray("elements") ?: JSONArray()
                            for (index in 0 until minOf(rawElements.length(), 40)) {
                                val element = rawElements.optJSONObject(index) ?: continue
                                val type = element.optString("type").trim().lowercase()
                                when (type) {
                                    "prompt" -> elements.put(JSONObject(element.toString()).put("text", element.optString("prompt").take(8_000)))
                                    "workflow" -> {
                                        val target = element.optString("workflow").trim()
                                        if (target.matches(Regex("[a-zA-Z0-9_-]{1,48}"))) {
                                            elements.put(JSONObject(element.toString()).put("targetId", "$pluginNamespace:$target"))
                                        }
                                    }
                                    "heading", "text", "divider" -> elements.put(JSONObject(element.toString()))
                                }
                            }
                            val normalized = JSONObject(sectionDef.toString())
                                .put("id", "$pluginNamespace:$sectionId")
                                .put("pluginName", pName)
                                .put("elements", elements)
                            uiSections += parsePluginUiSections(JSONArray().put(normalized))
                            sectionCount++
                        }
                    }
                    uiObj.optJSONObject("sections")?.let { sectionObj ->
                        val keys = sectionObj.keys()
                        while (keys.hasNext() && sectionCount < 12) {
                            val sectionId = keys.next()
                            val sectionDef = sectionObj.optJSONObject(sectionId) ?: continue
                            addSection(sectionId, sectionDef)
                        }
                    }
                    uiObj.optJSONArray("sections")?.let { sectionArray ->
                        for (index in 0 until minOf(sectionArray.length(), 12)) {
                            val sectionDef = sectionArray.optJSONObject(index) ?: continue
                            addSection(sectionDef.optString("id").trim(), sectionDef)
                        }
                    }
                }

                root.optJSONObject("workflows")?.let { workflowObj ->
                    val workflowEntries = JSONArray()
                    val keys = workflowObj.keys()
                    var added = 0
                    while (keys.hasNext() && added < 80) {
                        val id = keys.next()
                        if (!id.matches(Regex("[a-zA-Z0-9_-]{1,48}"))) continue
                        val workflowDef = workflowObj.optJSONObject(id) ?: continue
                        if (workflowDef.optString("prompt").isBlank()) continue
                        workflowEntries.put(
                            JSONObject(workflowDef.toString())
                                .put("id", "$pluginNamespace:$id")
                                .put("pluginName", pName)
                        )
                        added++
                    }
                    workflows += parsePluginWorkflows(workflowEntries)
                }
                root.optJSONArray("workflows")?.let { workflowArray ->
                    val workflowEntries = JSONArray()
                    for (i in 0 until minOf(workflowArray.length(), 80)) {
                        val workflowDef = workflowArray.optJSONObject(i) ?: continue
                        val id = workflowDef.optString("id").trim()
                        if (!id.matches(Regex("[a-zA-Z0-9_-]{1,48}")) || workflowDef.optString("prompt").isBlank()) continue
                        workflowEntries.put(
                            JSONObject(workflowDef.toString())
                                .put("id", "$pluginNamespace:$id")
                                .put("pluginName", pName)
                        )
                    }
                    workflows += parsePluginWorkflows(workflowEntries)
                }

                root.optJSONObject("prompts")?.let { promptObj ->
                    val promptEntries = JSONArray()
                    val keys = promptObj.keys()
                    var added = 0
                    while (keys.hasNext() && added < 80) {
                        val id = keys.next()
                        if (!id.matches(Regex("[a-zA-Z0-9_-]{1,48}"))) continue
                        val promptDef = promptObj.optJSONObject(id) ?: continue
                        promptEntries.put(JSONObject(promptDef.toString()).put("id", "$pluginNamespace:$id").put("pluginName", pName))
                        added++
                    }
                    prompts += parsePluginPrompts(promptEntries)
                }
                root.optJSONArray("prompts")?.let { promptArray ->
                    val promptEntries = JSONArray()
                    for (i in 0 until minOf(promptArray.length(), 80)) {
                        val promptDef = promptArray.optJSONObject(i) ?: continue
                        val id = promptDef.optString("id").trim()
                        if (!id.matches(Regex("[a-zA-Z0-9_-]{1,48}"))) continue
                        promptEntries.put(JSONObject(promptDef.toString()).put("id", "$pluginNamespace:$id").put("pluginName", pName))
                    }
                    prompts += parsePluginPrompts(promptEntries)
                }

                root.optJSONObject("agents")?.let { agentObj ->
                    val agentEntries = JSONArray()
                    val keys = agentObj.keys()
                    var added = 0
                    while (keys.hasNext() && added < 80) {
                        val id = keys.next()
                        if (!id.matches(Regex("[a-zA-Z0-9_-]{1,48}"))) continue
                        val agentDef = agentObj.optJSONObject(id) ?: continue
                        agentEntries.put(JSONObject(agentDef.toString()).put("name", "$pluginNamespace:$id"))
                        added++
                    }
                    agents += parsePluginAgents(agentEntries)
                }
                root.optJSONArray("agents")?.let { agentArray ->
                    val agentEntries = JSONArray()
                    for (i in 0 until minOf(agentArray.length(), 80)) {
                        val agentDef = agentArray.optJSONObject(i) ?: continue
                        val id = agentDef.optString("id").trim()
                        if (!id.matches(Regex("[a-zA-Z0-9_-]{1,48}"))) continue
                        agentEntries.put(JSONObject(agentDef.toString()).put("name", "$pluginNamespace:$id"))
                    }
                    agents += parsePluginAgents(agentEntries)
                }

                root.optJSONObject("modes")?.let { modeObj ->
                    val keys = modeObj.keys()
                    while (keys.hasNext()) {
                        val modeId = keys.next()
                        val modeDef = modeObj.optJSONObject(modeId) ?: continue
                        val normalized = JSONObject(modeDef.toString()).put("id", modeId).put("pluginName", pName)
                        modes += parsePluginModes(JSONArray().put(normalized))
                    }
                }

                root.optJSONArray("beforeToolRules")?.let { arr ->
                    hookNames.add("tool.execute.before")
                    for (i in 0 until arr.length()) {
                        val r = arr.optJSONObject(i) ?: continue
                        rules.add(
                            DeclarativeToolRule(
                                pluginName = pName,
                                toolPattern = r.optString("tool", "*"),
                                argRegex = r.optString("argRegex").takeIf { it.isNotBlank() },
                                action = r.optString("action", "deny"),
                                message = r.optString("message", "Bloqueado por plugin $pName")
                            )
                        )
                    }
                }

                val addDeclarativeTool: (String, JSONObject) -> Unit = { tName, tDef ->
                    val cmd = tDef.optString("command")
                    if (tName.isNotBlank() && cmd.isNotBlank()) {
                        declarativeShellTools[tName] = cmd
                        tools.add(
                            PluginDiscoveredTool(
                                pluginName = pName,
                                toolName = tName,
                                description = "[Plugin:$pName] ${tDef.optString("description")}",
                                inputSchema = tDef.optJSONObject("inputSchema") ?: JSONObject().apply {
                                    put("type", "object")
                                    put("properties", JSONObject())
                                },
                                readOnly = tDef.optBoolean("readOnly", false) || tDef.optString("permission").equals("read", ignoreCase = true)
                            )
                        )
                        toolCount++
                    }
                }

                root.optJSONObject("tools")?.let { toolsObj ->
                    val tKeys = toolsObj.keys()
                    while (tKeys.hasNext()) {
                        val tName = tKeys.next()
                        val tDef = toolsObj.optJSONObject(tName) ?: continue
                        addDeclarativeTool(tName, tDef)
                    }
                }

                root.optJSONArray("tools")?.let { toolsArr ->
                    for (i in 0 until toolsArr.length()) {
                        val tDef = toolsArr.optJSONObject(i) ?: continue
                        addDeclarativeTool(tDef.optString("name"), tDef)
                    }
                }

                infos.add(
                    LoadedPluginInfo(
                        name = pName,
                        source = pf.debianPath,
                        runtimeType = "JSON",
                        hooks = hookNames.distinct(),
                        toolCount = toolCount
                    )
                )
            }.onFailure { err ->
                infos.add(
                    LoadedPluginInfo(
                        name = pf.name,
                        source = pf.debianPath,
                        runtimeType = "JSON",
                        hooks = emptyList(),
                        toolCount = 0,
                        error = err.localizedMessage
                    )
                )
            }
        }
        return DeclarativeLoadResult(infos, tools, modes, uiActions, uiSections, workflows, prompts, agents, rules)
    }

    companion object {
        private val NODE_PLUGIN_HOST_SCRIPT = """
            import fs from 'node:fs';
            import path from 'node:path';
            import readline from 'node:readline';
            import { execSync } from 'node:child_process';
            import { fileURLToPath, pathToFileURL } from 'node:url';
            import { createRequire } from 'node:module';

            const loadedHooks = [];
            const registeredTools = new Map();
            const registeredUiActions = new Map();
            const registeredWorkflows = new Map();

            function stripBasicTs(code) {
              return code
                .replace(/import\s+type\s+[^;]+;\n?/g, '')
                .replace(/export\s+(interface|type)\s+\w+[\s\S]*?(?:\n\}|\n|;)/g, '')
                .replace(/:\s*(?:Promise<[^>]+>|Record<[^>]+>|Array<[^>]+>|string|number|boolean|any|unknown|void)(?=[,\)\s=\{])/g, '')
                .replace(/\s+as\s+(?:const|any|unknown|string|number|boolean|[A-Z]\w*)/g, '');
            }

            async function importPluginModule(filePath) {
              const isBun = typeof process.versions?.bun !== 'undefined';
              if (filePath.endsWith('.ts') && !isBun) {
                const cacheDir = '/tmp/opencode_plugins_cache';
                fs.mkdirSync(cacheDir, { recursive: true });
                const raw = fs.readFileSync(filePath, 'utf8');
                const jsCode = stripBasicTs(raw);
                const cachedPath = path.join(cacheDir, path.basename(filePath, '.ts') + '.mjs');
                fs.writeFileSync(cachedPath, jsCode, 'utf8');
                return await import(pathToFileURL(cachedPath).href + '?t=' + Date.now());
              }
              return await import(pathToFileURL(filePath).href + '?t=' + Date.now());
            }

            async function importPluginSpec(spec, directory) {
              let resolved;
              if (spec.startsWith('file:')) {
                resolved = fileURLToPath(spec);
              } else if (path.isAbsolute(spec) || spec.startsWith('./') || spec.startsWith('../')) {
                resolved = path.resolve(directory, spec);
              } else {
                // Resolve npm package specs from the active project, matching normal Node project installs.
                const requireFromProject = createRequire(path.join(directory, 'package.json'));
                resolved = requireFromProject.resolve(spec);
              }
              return await import(pathToFileURL(resolved).href + '?t=' + Date.now());
            }

            function buildShellHelper(cwd) {
              return function $(strings, ...values) {
                let cmd = '';
                strings.forEach((s, i) => {
                  cmd += s + (i < values.length ? String(values[i]) : '');
                });
                const execPromise = (async () => {
                  try {
                    const stdout = execSync(cmd, { cwd, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] });
                    return { stdout, stderr: '', exitCode: 0, text: () => stdout.trim() };
                  } catch (e) {
                    const stdout = String(e.stdout || '');
                    const stderr = String(e.stderr || e.message || '');
                    return { stdout, stderr, exitCode: e.status || 1, text: () => stdout.trim() };
                  }
                })();
                return execPromise;
              };
            }

            function normalizeSchema(argsObj) {
              if (!argsObj || typeof argsObj !== 'object') {
                return { type: 'object', properties: {} };
              }
              if (argsObj.type === 'object' && argsObj.properties) return argsObj;
              const properties = {};
              const required = [];
              for (const [k, v] of Object.entries(argsObj)) {
                const desc = v?.description || v?._def?.description || '';
                const typeGuess = v?.type || 'string';
                properties[k] = { type: typeGuess, description: desc };
                if (!v?.isOptional) required.push(k);
              }
              return { type: 'object', properties, required };
            }

            async function handleLoad(params) {
              loadedHooks.length = 0;
              registeredTools.clear();
              registeredUiActions.clear();
              registeredWorkflows.clear();
              const directory = params.directory || '/root/workspace';
              const worktree = params.worktree || directory;
              const ctx = {
                project: { worktree, name: path.basename(directory) },
                directory,
                worktree,
                $: buildShellHelper(directory),
                client: { app: { log: () => {} } }
              };

              const pluginReports = [];
              const toolReports = [];
              const modeReports = [];
              const uiActionReports = [];
              const uiSectionReports = [];
              const workflowReports = [];
              const promptReports = [];
              const promptIds = new Set();
              const agentReports = [];
              const agentIds = new Set();
              const targets = [
                ...(params.files || []).map(f => ({ source: f, isFile: true })),
                ...(params.specs || []).map(s => ({ source: s, isFile: false }))
              ];

              for (const target of targets) {
                const name = path.basename(target.source).replace(/\.(js|mjs|cjs|ts)$/, '');
                try {
                  const mod = target.isFile
                    ? await importPluginModule(target.source)
                    : await importPluginSpec(target.source, directory);
                  const fn = typeof mod.default === 'function'
                    ? mod.default
                    : Object.values(mod).find(v => typeof v === 'function');
                  if (!fn) {
                    pluginReports.push({ name, source: target.source, hooks: [], toolCount: 0, error: 'No exporta función plugin' });
                    continue;
                  }
                  const hooks = (await fn(ctx)) || {};
                  loadedHooks.push({ name, hooks });
                  const hookKeys = Object.keys(hooks).filter(k => !['tool', 'modes', 'ui', 'workflows', 'prompts', 'agents'].includes(k));
                  let toolCount = 0;
                  const rawModes = Array.isArray(hooks.modes)
                    ? hooks.modes.map(m => [m?.id, m])
                    : Object.entries(hooks.modes || {});
                  for (const [modeId, modeDef] of rawModes) {
                    if (!modeDef || !/^[a-z][a-z0-9_-]{1,39}$/i.test(String(modeId || ''))) continue;
                    const baseMode = String(modeDef.baseMode || 'PLAN').toUpperCase();
                    if (!['BUILD', 'PLAN'].includes(baseMode)) continue;
                    modeReports.push({
                      pluginName: name,
                      id: String(modeId),
                      label: String(modeDef.label || modeId).slice(0, 48),
                      description: String(modeDef.description || '').slice(0, 240),
                      prompt: String(modeDef.prompt || '').slice(0, 8000),
                      baseMode,
                      disabledTools: Array.isArray(modeDef.disabledTools) ? modeDef.disabledTools.map(String).slice(0, 80) : []
                    });
                  }
                  const uiActions = Array.isArray(hooks.ui?.actions) ? hooks.ui.actions.slice(0, 80) : [];
                  for (const action of uiActions) {
                    if (!action || typeof action.execute !== 'function' || !/^[a-z0-9_-]{1,48}$/i.test(String(action.id || ''))) continue;
                    const actionId = name.slice(0, 48) + ':' + action.id;
                    if (registeredUiActions.has(actionId)) continue;
                    registeredUiActions.set(actionId, { pluginName: name, def: action });
                    uiActionReports.push({
                      pluginName: name,
                      id: actionId,
                      label: String(action.label || action.id).slice(0, 48),
                      description: String(action.description || '').slice(0, 240)
                    });
                  }
                  const rawSections = Array.isArray(hooks.ui?.sections)
                    ? hooks.ui.sections.map(section => [section?.id, section])
                    : Object.entries(hooks.ui?.sections || {});
                  for (const [sectionId, section] of rawSections.slice(0, 12)) {
                    if (!section || !/^[a-z0-9_-]{1,40}$/i.test(String(sectionId || ''))) continue;
                    const pluginPrefix = name.slice(0, 48);
                    const elements = [];
                    for (const element of (Array.isArray(section.elements) ? section.elements.slice(0, 40) : [])) {
                      if (!element || typeof element !== 'object') continue;
                      const type = String(element.type || '').toLowerCase();
                      if (type === 'divider') {
                        elements.push({ type });
                      } else if (type === 'heading' || type === 'text') {
                        const text = String(element.text || '').slice(0, 1200);
                        if (text) elements.push({ type, text });
                      } else if (type === 'prompt') {
                        const prompt = String(element.prompt || '').slice(0, 8000);
                        if (prompt.trim()) elements.push({ type, label: String(element.label || 'Enviar prompt').slice(0, 48), text: prompt });
                      } else if (type === 'action' || type === 'workflow') {
                        const ref = String(element[type] || '');
                        if (!/^[a-z0-9_:-]{1,97}$/i.test(ref)) continue;
                        elements.push({
                          type,
                          label: String(element.label || ref).slice(0, 48),
                          targetId: ref.includes(':') ? ref : pluginPrefix + ':' + ref
                        });
                      }
                    }
                    uiSectionReports.push({
                      pluginName: name,
                      id: pluginPrefix + ':' + sectionId,
                      title: String(section.title || sectionId).slice(0, 48),
                      description: String(section.description || '').slice(0, 240),
                      icon: String(section.icon || 'extension').slice(0, 24),
                      elements
                    });
                  }
                  const rawWorkflows = Array.isArray(hooks.workflows)
                    ? hooks.workflows.map(w => [w?.id, w])
                    : Object.entries(hooks.workflows || {});
                  for (const [workflowId, workflowDef] of rawWorkflows.slice(0, 80)) {
                    if (!workflowDef || typeof workflowDef.execute !== 'function' || !/^[a-z0-9_-]{1,48}$/i.test(String(workflowId || ''))) continue;
                    const id = name.slice(0, 48) + ':' + workflowId;
                    if (registeredWorkflows.has(id)) continue;
                    registeredWorkflows.set(id, { pluginName: name, def: workflowDef });
                    workflowReports.push({
                      pluginName: name,
                      id,
                      label: String(workflowDef.label || workflowId).slice(0, 48),
                      description: String(workflowDef.description || '').slice(0, 240)
                    });
                  }
                  const rawPrompts = Array.isArray(hooks.prompts)
                    ? hooks.prompts.map(p => [p?.id, p])
                    : Object.entries(hooks.prompts || {});
                  for (const [promptId, promptDef] of rawPrompts.slice(0, 80)) {
                    if (!promptDef || typeof promptDef.prompt !== 'string' || !promptDef.prompt.trim() || !/^[a-z0-9_-]{1,48}$/i.test(String(promptId || ''))) continue;
                    const id = name.slice(0, 48) + ':' + promptId;
                    if (promptIds.has(id)) continue;
                    promptIds.add(id);
                    promptReports.push({
                      pluginName: name,
                      id,
                      label: String(promptDef.label || promptId).slice(0, 48),
                      description: String(promptDef.description || '').slice(0, 240),
                      prompt: promptDef.prompt.slice(0, 8000)
                    });
                  }
                  const rawAgents = Array.isArray(hooks.agents)
                    ? hooks.agents.map(a => [a?.id, a])
                    : Object.entries(hooks.agents || {});
                  for (const [agentId, agentDef] of rawAgents.slice(0, 80)) {
                    if (!agentDef || !/^[a-z0-9_-]{1,48}$/i.test(String(agentId || ''))) continue;
                    const mode = String(agentDef.mode || 'all').toLowerCase();
                    if (!['primary', 'subagent', 'all'].includes(mode)) continue;
                    const baseMode = String(agentDef.baseMode || '').toUpperCase();
                    if (baseMode && !['BUILD', 'PLAN'].includes(baseMode)) continue;
                    const nameId = name.slice(0, 48) + ':' + agentId;
                    if (agentIds.has(nameId)) continue;
                    agentIds.add(nameId);
                    agentReports.push({
                      name: nameId,
                      description: String(agentDef.description || '').slice(0, 240),
                      mode,
                      baseMode,
                      model: String(agentDef.model || '').slice(0, 200),
                      prompt: String(agentDef.prompt || '').slice(0, 8000),
                      maxSteps: Number.isFinite(Number(agentDef.maxSteps)) ? Math.max(1, Math.min(20, Number(agentDef.maxSteps))) : 8,
                      disabledTools: Array.isArray(agentDef.disabledTools) ? agentDef.disabledTools.map(String).slice(0, 80) : []
                    });
                  }
                  if (hooks.tool && typeof hooks.tool === 'object') {
                    for (const [toolName, toolDef] of Object.entries(hooks.tool)) {
                      if (!toolDef || typeof toolDef.execute !== 'function') continue;
                      registeredTools.set(toolName, { pluginName: name, def: toolDef });
                      toolReports.push({
                        pluginName: name,
                        name: toolName,
                        description: toolDef.description || ('Plugin tool ' + toolName),
                        inputSchema: normalizeSchema(toolDef.args || toolDef.parameters),
                        readOnly: toolDef.readOnly === true || toolDef.permission === 'read'
                      });
                      toolCount++;
                    }
                  }
                  pluginReports.push({ name, source: target.source, hooks: hookKeys, toolCount });
                } catch (err) {
                  pluginReports.push({ name, source: target.source, hooks: [], toolCount: 0, error: String(err?.message || err) });
                }
              }
              for (const section of uiSectionReports) {
                section.elements = section.elements.filter(element => {
                  if (element.type === 'action') return registeredUiActions.has(element.targetId);
                  if (element.type === 'workflow') return registeredWorkflows.has(element.targetId);
                  return true;
                });
              }
              return { plugins: pluginReports, tools: toolReports, modes: modeReports, uiActions: uiActionReports, uiSections: uiSectionReports, workflows: workflowReports, prompts: promptReports, agents: agentReports };
            }

            async function handleHook(params) {
              const hookName = params.hook;
              const input = params.input || {};
              const output = params.output || {};
              for (const entry of loadedHooks) {
                const handler = entry.hooks?.[hookName];
                if (typeof handler === 'function') {
                  if (hookName === 'event') {
                    await handler({ event: input.event });
                  } else {
                    await handler(input, output);
                  }
                }
              }
              return { output };
            }

            async function handleExecTool(params) {
              const entry = registeredTools.get(params.name);
              if (!entry) throw new Error('Herramienta de plugin no encontrada: ' + params.name);
              const res = await entry.def.execute(params.args || {}, params.context || {});
              const output = typeof res === 'string' ? res : JSON.stringify(res, null, 2);
              return { output };
            }

            async function handleUiAction(params) {
              const entry = registeredUiActions.get(params.id);
              if (!entry) throw new Error('Acción de plugin no encontrada: ' + params.id);
              const res = await entry.def.execute(params.context || {});
              const output = typeof res === 'string' ? res : JSON.stringify(res ?? '', null, 2);
              return { output: String(output).slice(0, 4000) };
            }

            async function handleWorkflow(params) {
              const entry = registeredWorkflows.get(params.id);
              if (!entry) throw new Error('Flujo de plugin no encontrado: ' + params.id);
              const res = await entry.def.execute(params.context || {});
              const output = typeof res === 'string' ? res : JSON.stringify(res ?? '', null, 2);
              return { output: String(output).slice(0, 4000) };
            }

            const rl = readline.createInterface({ input: process.stdin, crlfDelay: Infinity });
            rl.on('line', async (line) => {
              const trimmed = line.trim();
              if (!trimmed) return;
              let req;
              try { req = JSON.parse(trimmed); } catch { return; }
              const id = req.id;
              try {
                let result = {};
                if (req.method === 'load') result = await handleLoad(req.params || {});
                else if (req.method === 'hook') result = await handleHook(req.params || {});
                else if (req.method === 'execTool') result = await handleExecTool(req.params || {});
                else if (req.method === 'execUiAction') result = await handleUiAction(req.params || {});
                else if (req.method === 'execWorkflow') result = await handleWorkflow(req.params || {});
                process.stdout.write(JSON.stringify({ id, result }) + '\n');
              } catch (err) {
                process.stdout.write(JSON.stringify({ id, error: { message: String(err?.message || err) } }) + '\n');
              }
            });
        """.trimIndent()
    }
}
