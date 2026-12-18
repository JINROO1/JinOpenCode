package com.example.agent

import com.example.proot.DebianRootfsInstaller
import com.example.proot.ProotProcessManager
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
    val inputSchema: JSONObject
)

data class LoadedPluginInfo(
    val name: String,
    val source: String,
    val runtimeType: String,
    val hooks: List<String>,
    val toolCount: Int,
    val error: String? = null
)

data class PluginHostState(
    val runtimeAvailable: Boolean = false,
    val runtimeLabel: String = "No detectado",
    val plugins: List<LoadedPluginInfo> = emptyList(),
    val tools: List<PluginDiscoveredTool> = emptyList(),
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
                        }
                    )
                )
            }

            val allInfos = declarativeResult.infos + jsInfos
            val allTools = declarativeResult.tools + jsTools
            cachedState = PluginHostState(
                runtimeAvailable = true,
                runtimeLabel = runtimeCmd,
                plugins = allInfos,
                tools = allTools,
                statusMessage = "$runtimeCmd activo · ${allInfos.size} plugin(s) · ${allTools.size} tool(s)"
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
        val rules: List<DeclarativeToolRule>
    )

    private val declarativeShellTools = mutableMapOf<String, String>()

    private fun findDeclarativeCommandTool(name: String): String? = declarativeShellTools[name]

    private fun interpolateDeclarativeShell(template: String, args: JSONObject): String {
        var cmd = template
        val keys = args.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = args.optString(k).replace("\"", "\\\"")
            cmd = cmd.replace("{{$k}}", v)
        }
        return cmd
    }

    private fun loadDeclarativeJsonPlugins(jsonFiles: List<PluginFileSpec>): DeclarativeLoadResult {
        val infos = mutableListOf<LoadedPluginInfo>()
        val tools = mutableListOf<PluginDiscoveredTool>()
        val rules = mutableListOf<DeclarativeToolRule>()
        declarativeShellTools.clear()

        jsonFiles.forEach { pf ->
            runCatching {
                val root = JSONObject(File(pf.filePath).readText())
                val pName = root.optString("name").ifBlank { pf.name }
                val hookNames = mutableListOf<String>()
                var toolCount = 0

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
                                }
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
        return DeclarativeLoadResult(infos, tools, rules)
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
                  const hookKeys = Object.keys(hooks).filter(k => k !== 'tool');
                  let toolCount = 0;
                  if (hooks.tool && typeof hooks.tool === 'object') {
                    for (const [toolName, toolDef] of Object.entries(hooks.tool)) {
                      if (!toolDef || typeof toolDef.execute !== 'function') continue;
                      registeredTools.set(toolName, { pluginName: name, def: toolDef });
                      toolReports.push({
                        pluginName: name,
                        name: toolName,
                        description: toolDef.description || ('Plugin tool ' + toolName),
                        inputSchema: normalizeSchema(toolDef.args || toolDef.parameters)
                      });
                      toolCount++;
                    }
                  }
                  pluginReports.push({ name, source: target.source, hooks: hookKeys, toolCount });
                } catch (err) {
                  pluginReports.push({ name, source: target.source, hooks: [], toolCount: 0, error: String(err?.message || err) });
                }
              }
              return { plugins: pluginReports, tools: toolReports };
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
                process.stdout.write(JSON.stringify({ id, result }) + '\n');
              } catch (err) {
                process.stdout.write(JSON.stringify({ id, error: { message: String(err?.message || err) } }) + '\n');
              }
            });
        """.trimIndent()
    }
}
