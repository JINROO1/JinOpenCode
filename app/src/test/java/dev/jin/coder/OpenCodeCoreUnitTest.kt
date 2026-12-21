package dev.jin.coder

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.jin.coder.agent.AgentExtensionRegistry
import dev.jin.coder.agent.AgentTodoItem
import dev.jin.coder.agent.CustomAgentSpec
import dev.jin.coder.agent.DebianToolExecutor
import dev.jin.coder.agent.DiffLineType
import dev.jin.coder.agent.OpencodeProjectConfigLoader
import dev.jin.coder.agent.PluginDiscoveredTool
import dev.jin.coder.agent.PluginHostManager
import dev.jin.coder.agent.SessionShareExporter
import dev.jin.coder.agent.ToolCallSerialization
import dev.jin.coder.agent.ToolPermissionAction
import dev.jin.coder.agent.UnifiedDiffGenerator
import dev.jin.coder.agent.WorkspaceSnapshotManager
import dev.jin.coder.ai.McpClientManager
import dev.jin.coder.ai.McpDiscoveredTool
import dev.jin.coder.ai.McpServerConfig
import dev.jin.coder.ai.McpTransport
import dev.jin.coder.ai.ModelReasoningEffort
import dev.jin.coder.ai.OpenAiCompatibleClient
import dev.jin.coder.ai.ChatTurnMessage
import dev.jin.coder.ai.OpenCodeToolSchemas
import dev.jin.coder.ai.ProviderCatalog
import dev.jin.coder.ai.ProviderProtocol
import dev.jin.coder.ai.ToolCallRequest
import dev.jin.coder.data.AgentMode
import dev.jin.coder.data.DiffRecordEntity
import dev.jin.coder.data.MessageEntity
import dev.jin.coder.data.MessageRole
import dev.jin.coder.data.OpenCodeDatabase
import dev.jin.coder.data.SessionEntity
import dev.jin.coder.egress.EgressMode
import dev.jin.coder.egress.ErrorCategory
import dev.jin.coder.egress.LimitPatternMatcher
import dev.jin.coder.egress.ProxyRouterHolder
import dev.jin.coder.egress.RotationRateLimiter
import dev.jin.coder.egress.WarpEgressManager
import dev.jin.coder.proot.AnsiTerminalBuffer
import dev.jin.coder.proot.DebianInstallState
import dev.jin.coder.proot.DebianRootfsInstaller
import dev.jin.coder.proot.DeviceCompatibilityInspector
import dev.jin.coder.proot.ProotProcessManager
import dev.jin.coder.ui.theme.OpenCodeThemePreset
import dev.jin.coder.ui.theme.paletteForPreset
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.Proxy
import java.net.URI

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OpenCodeCoreUnitTest {

    @Test
    fun unifiedDiffComputesAdditionsAndDeletions() {
        val before = "line1\nline2\nline3"
        val after = "line1\nline2_modified\nline3\nline4"

        val diff = UnifiedDiffGenerator.compute("/root/workspace/app.py", before, after)

        assertEquals(2, diff.additions)
        assertEquals(1, diff.deletions)
        assertTrue(diff.unifiedDiff.contains("+line2_modified"))
        assertTrue(diff.unifiedDiff.contains("-line2"))
        assertTrue(diff.unifiedDiff.contains("+line4"))

        val parsed = UnifiedDiffGenerator.parseUnifiedDiff(diff.unifiedDiff)
        assertTrue(parsed.any { it.type == DiffLineType.HUNK_HEADER })
        assertTrue(parsed.any { it.type == DiffLineType.ADDED && it.content == "line4" })
    }

    @Test
    fun abiMapsToCorrectDebianArchitecture() {
        assertEquals("arm64", DeviceCompatibilityInspector.mapAbiToDebianArch("arm64-v8a"))
        assertEquals("amd64", DeviceCompatibilityInspector.mapAbiToDebianArch("x86_64"))
        assertEquals("armhf", DeviceCompatibilityInspector.mapAbiToDebianArch("armeabi-v7a"))
        assertEquals("i386", DeviceCompatibilityInspector.mapAbiToDebianArch("x86"))
    }

    @Test
    fun toolSchemasEnforceBuildVsPlanSubagentsDisabledToolsAndMcp() {
        val mcpSample = listOf(
            McpDiscoveredTool(
                serverName = "github",
                originalName = "search_issues",
                qualifiedName = "mcp_github_search_issues",
                description = "Search GitHub issues",
                inputSchema = JSONObject().put("type", "object").put("properties", JSONObject())
            )
        )
        val readOnlyMcpSample = mcpSample.map { it.copy(qualifiedName = "mcp_github_read_info", readOnly = true) }
        val buildTools = OpenCodeToolSchemas.openAiToolsJson(
            mode = AgentMode.BUILD,
            mcpTools = mcpSample,
            allowSubagents = true,
            disabledTools = setOf("websearch")
        )
        val buildNames = (0 until buildTools.length()).map {
            buildTools.getJSONObject(it).getJSONObject("function").getString("name")
        }
        assertTrue("bash" in buildNames)
        assertTrue("write_file" in buildNames)
        assertTrue("edit_file" in buildNames)
        assertTrue("patch_file" in buildNames)
        assertTrue("glob" in buildNames)
        assertTrue("webfetch" in buildNames)
        assertFalse("websearch" in buildNames)
        assertTrue("skill" in buildNames)
        assertTrue("question" in buildNames)
        assertTrue("todoread" in buildNames)
        assertTrue("todowrite" in buildNames)
        assertTrue("lsp_diagnostics" in buildNames)
        assertTrue("task" in buildNames)
        assertTrue("mcp_github_search_issues" in buildNames)

        val pluginSample = listOf(
            PluginDiscoveredTool("audit", "audit_read", "Read-only audit", JSONObject().put("type", "object").put("properties", JSONObject()), readOnly = true),
            PluginDiscoveredTool("unsafe", "unsafe_write", "Mutating tool", JSONObject().put("type", "object").put("properties", JSONObject()))
        )
        val planTools = OpenCodeToolSchemas.openAiToolsJson(
            AgentMode.PLAN,
            mcpTools = mcpSample + readOnlyMcpSample,
            pluginTools = pluginSample,
            allowSubagents = false
        )
        val planNames = (0 until planTools.length()).map {
            planTools.getJSONObject(it).getJSONObject("function").getString("name")
        }
        assertFalse("bash" in planNames)
        assertFalse("write_file" in planNames)
        assertFalse("patch_file" in planNames)
        assertFalse("task" in planNames)
        assertTrue("read_file" in planNames)
        assertTrue("glob" in planNames)
        assertTrue("app_docs" in planNames)
        assertFalse("mcp_github_search_issues" in planNames)
        assertTrue("mcp_github_read_info" in planNames)
        assertTrue("audit_read" in planNames)
        assertFalse("unsafe_write" in planNames)
        assertTrue("websearch" in planNames)
    }

    @Test
    fun mcpStdioHttpAndAttachmentsSerializationRoundTrip() {
        val servers = listOf(
            McpServerConfig(
                name = "docs",
                transport = McpTransport.REMOTE_HTTP,
                url = "https://mcp.example.com/sse",
                bearerToken = "tok_123",
                enabled = true
            ),
            McpServerConfig(
                name = "fs",
                transport = McpTransport.LOCAL_STDIO,
                commandArgs = listOf("npx", "-y", "@modelcontextprotocol/server-filesystem", "/root/workspace"),
                enabled = true
            )
        )
        val decodedServers = McpClientManager.decodeList(McpClientManager.encodeList(servers))
        assertEquals(servers, decodedServers)

        val todos = listOf(
            AgentTodoItem("t1", "Instalar dependencias", "completed"),
            AgentTodoItem("t2", "Ejecutar pruebas", "in_progress")
        )
        val decodedTodos = ToolCallSerialization.decodeTodos(ToolCallSerialization.encodeTodos(todos))
        assertEquals(todos, decodedTodos)

        val imgs = listOf("ZmFrZV9iYXNlNjQ=")
        assertEquals(imgs, ToolCallSerialization.decodeAttachments(ToolCallSerialization.encodeAttachments(imgs)))
    }

    @Test
    fun ansiTerminalBufferHandlesColorsTrueColorCarriageReturnAndAltScreen() {
        val buf = AnsiTerminalBuffer()
        buf.feedOutput("\u001B[32mOK\u001B[0m paso 1\r\u001B[38;2;255;128;64mRGB\u001B[0m paso 2\n")
        val snap = buf.snapshotLines()
        assertEquals(1, snap.size)
        assertTrue(snap.first().plainText.contains("paso 2"))
        assertTrue(snap.first().segments.any { it.fgColorHex == 0xFFFF8040 })

        // Alternate screen switch + restore
        buf.feedOutput("\u001B[?1049hScreenAlt\u001B[?1049l")
        val restored = buf.snapshotLines()
        assertEquals(1, restored.size)
        assertTrue(restored.first().plainText.contains("paso 2"))
    }

    @Test
    fun reasoningEffortIsNormalizedAndSentUsingProtocolSpecificFields() {
        assertEquals(ModelReasoningEffort.AUTO, ModelReasoningEffort.normalize("unsupported"))
        assertEquals(ModelReasoningEffort.HIGH, ModelReasoningEffort.normalize(" HIGH "))
        val customSpec = dev.jin.coder.ai.CustomProviderSpec(
            id = "custom_openai_test",
            name = "OpenAI Test",
            baseUrl = "https://api.openai.com/v1",
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            defaultModelId = "gpt-5",
            supportsReasoningEffort = true
        )
        assertTrue(ProviderCatalog.findModel("custom_openai_test", "gpt-5").id == "gpt-5")
        val client = OpenAiCompatibleClient()
        val provider = customSpec.toOpenCodeProvider()
        val chatPayload = client.buildChatCompletionsPayload(
            provider = provider,
            modelId = "gpt-5",
            messages = listOf(ChatTurnMessage(role = "user", content = "hello")),
            openAiTools = JSONArray(),
            contextTokens = 128_000,
            reasoningEffort = ModelReasoningEffort.HIGH
        )
        assertEquals("high", chatPayload.optString("reasoning_effort"))

        val responsesPayload = client.buildResponsesPayload(
            modelId = "gpt-5",
            messages = listOf(ChatTurnMessage(role = "user", content = "hello")),
            openAiTools = JSONArray(),
            reasoningEffort = ModelReasoningEffort.MEDIUM
        )
        assertEquals("medium", responsesPayload.getJSONObject("reasoning").optString("effort"))
        assertEquals("auto", responsesPayload.getJSONObject("reasoning").optString("summary"))
        val providerSummary = client.parseReasoningSummary(
            JSONArray()
                .put(JSONObject().put("type", "summary_text").put("text", "Resumen conciso para mostrar"))
                .put(JSONObject().put("type", "reasoning_text").put("text", "No mostrar la traza privada"))
        )
        assertEquals("Resumen conciso para mostrar", providerSummary)
    }

    @Test
    fun providerCatalogAndThemesIncludeCopilotAndAllPresets() {
        assertEquals(listOf("bansos"), ProviderCatalog.defaultProviders.map { it.id })
        val bansos = ProviderCatalog.findProvider("bansos")
        assertTrue(bansos.hasFreeModels)
        assertTrue(bansos.models.any { it.isFree })
        assertEquals("bansos", ProviderCatalog.findProvider("opencode_zen").id)
        assertEquals("bansos", ProviderCatalog.findProvider("opencode-free").id)

        val bigPickle = ProviderCatalog.findModel("bansos", "big-pickle")
        assertEquals(200_000, bigPickle.contextTokens)
        assertEquals("200K", bigPickle.contextWindow)
        assertTrue(bigPickle.supportsReasoningEffort)

        val muse = ProviderCatalog.findModel("bansos", "muse-ember-1.1-free")
        assertTrue(muse.usesResponsesApi)
        assertTrue(muse.supportsVision)
        assertEquals("https://opencode.ai/inference/openai/v1", muse.apiBaseUrl)

        val subq = ProviderCatalog.findModel("bansos", "subq-savant-1.4-free")
        assertTrue(subq.usesResponsesApi)
        assertTrue(subq.supportsVision)

        val deepseekFree = ProviderCatalog.findModel("bansos", "deepseek-v4.1-flash-free")
        assertFalse(deepseekFree.usesResponsesApi)
        assertTrue(deepseekFree.supportsVision)

        val custom = dev.jin.coder.ai.CustomProviderSpec(
            id = "custom_openrouter",
            name = "OpenRouter",
            baseUrl = "https://openrouter.ai/api/v1",
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            defaultModelId = "qwen/qwen3-coder:free",
            requiresApiKey = true,
            supportsVision = true,
            supportsReasoningEffort = true
        )
        val encoded = dev.jin.coder.ai.CustomProviderSpec.encodeList(listOf(custom))
        val decoded = dev.jin.coder.ai.CustomProviderSpec.decodeList(encoded)
        assertEquals(1, decoded.size)
        assertEquals("custom_openrouter", decoded.first().id)
        assertTrue(decoded.first().supportsVision)
        val customProvList = listOf(custom.toOpenCodeProvider())
        assertEquals("custom_openrouter", ProviderCatalog.findProvider("custom_openrouter", customProvList).id)
        assertEquals(2, ProviderCatalog.allProviders(customProvList).size)

        val tokyo = paletteForPreset(OpenCodeThemePreset.TOKYO_NIGHT.name)
        val nord = paletteForPreset(OpenCodeThemePreset.NORD.name)
        assertTrue(tokyo.bg != nord.bg)

        val amoledPresets = OpenCodeThemePreset.entries.filter { it.isAmoled }
        assertTrue(amoledPresets.size >= 7)
        amoledPresets.forEach { preset ->
            val p = paletteForPreset(preset.name)
            assertEquals("AMOLED bg must be pure black for ${preset.name}", androidx.compose.ui.graphics.Color.Black, p.bg)
            assertEquals("AMOLED sidebar must be pure black for ${preset.name}", androidx.compose.ui.graphics.Color.Black, p.sidebar)
            assertTrue("AMOLED border must stand out from black for ${preset.name}", p.border != androidx.compose.ui.graphics.Color.Black)
        }
        val distinctAccents = OpenCodeThemePreset.entries.map { paletteForPreset(it.name).primaryAccent }.toSet()
        assertEquals(OpenCodeThemePreset.entries.size, distinctAccents.size)
    }

    @Test
    fun opencodeConfigLoadsPermissionsCommandsSkillsStdioMcpPluginsAndSnapshots() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val installer = DebianRootfsInstaller(context)
        val state = installer.initializeQuickWorkspace()
        assertTrue(state is DebianInstallState.Installed)

        val db = OpenCodeDatabase.getInstance(context)
        val dao = db.agentDao()
        val sessionId = "test-session-parity"
        val session = SessionEntity(
            id = sessionId,
            title = "Test",
            projectPath = "/root/workspace",
            mode = AgentMode.BUILD.name,
            providerId = "opencode_zen",
            modelId = "nemotron-3-ultra-free"
        )
        dao.upsertSession(session)

        File(installer.workspaceDir, "AGENTS.md").writeText("# Reglas\nUsar pytest.")
        File(installer.workspaceDir, "opencode.json").writeText(
            """
            {
              "plugin": ["@example/audit-plugin"],
              "permission": {
                "bash": {
                  "git status": "allow",
                  "rm -rf *": "deny",
                  "*": "ask"
                },
                "edit": "allow"
              },
              "tools": {
                "websearch": true
              },
              "mcp": {
                "local_fs": {
                  "type": "local",
                  "command": ["npx", "-y", "@modelcontextprotocol/server-filesystem", "/root/workspace"],
                  "enabled": true
                }
              },
              "provider": {
                "opencode": {
                  "models": {
                    "big-pickle": {
                      "limit": {
                        "context": 262144,
                        "output": 65536
                      }
                    }
                  }
                }
              }
            }
            """.trimIndent()
        )
        File(installer.workspaceDir, ".opencode/commands").mkdirs()
        File(installer.workspaceDir, ".opencode/commands/review.md").writeText(
            """
            ---
            description: Revisar cambios en archivo
            agent: plan
            ---
            Revisa el archivo ${'$'}1 con detalle: ${'$'}ARGUMENTS
            """.trimIndent()
        )
        File(installer.workspaceDir, ".opencode/skills/android_audit").mkdirs()
        File(installer.workspaceDir, ".opencode/skills/android_audit/SKILL.md").writeText(
            """
            ---
            name: android_audit
            description: Audita rendimiento Compose
            ---
            Verifica recomposiciones y target de 48dp.
            """.trimIndent()
        )
        File(installer.workspaceDir, ".opencode/plugins").mkdirs()
        File(installer.workspaceDir, ".opencode/plugins/safety.json").writeText(
            """
            {
              "name": "safety-guard",
              "beforeToolRules": [
                {
                  "tool": "bash",
                  "argRegex": "dd\\s+if=",
                  "action": "deny",
                  "message": "Bloqueado por plugin safety-guard"
                }
              ],
              "ui": {
                "sections": {
                  "audit_dashboard": {
                    "title": "Auditoría",
                    "description": "Resumen y acciones declarativas",
                    "icon": "bug",
                    "elements": [
                      { "type": "heading", "text": "Estado de revisión" },
                      { "type": "text", "text": "Usa las acciones de abajo." },
                      { "type": "prompt", "label": "Revisar", "prompt": "Revisa el código sin editar." },
                      { "type": "workflow", "label": "Auditar", "workflow": "audit_workspace" }
                    ]
                  }
                }
              },
              "prompts": {
                "review_request": {
                  "label": "Revisión con evidencia",
                  "description": "Prompt del plugin JSON",
                  "prompt": "Inspecciona y reporta hallazgos sin editar."
                }
              },
              "workflows": {
                "audit_workspace": {
                  "label": "Auditar workspace",
                  "description": "Auditoría paso a paso",
                  "prompt": "Revisa el workspace con herramientas aprobadas y devuelve hallazgos."
                }
              },
              "agents": {
                "readonly_auditor": {
                  "description": "Agente auditor read-only",
                  "mode": "primary",
                  "baseMode": "PLAN",
                  "prompt": "Prioriza defectos verificables.",
                  "maxSteps": 4,
                  "disabledTools": ["websearch"]
                }
              },
              "modes": {
                "review": {
                  "label": "REVIEW",
                  "description": "Revisión de solo lectura",
                  "baseMode": "PLAN",
                  "prompt": "Busca bugs y evidencia.",
                  "disabledTools": ["websearch"]
                }
              },
              "tools": [
                {
                  "name": "env_check",
                  "description": "Verifica entorno Debian",
                  "command": "uname -a",
                  "permission": "read"
                }
              ]
            }
            """.trimIndent()
        )
        File(installer.workspaceDir, "src").mkdirs()
        val appFile = File(installer.workspaceDir, "src/app.py")
        appFile.writeText("print('ok')\n")

        val proot = ProotProcessManager(context, installer)
        val pluginHost = PluginHostManager(installer, proot)
        val executor = DebianToolExecutor(installer, proot, dao, pluginHost = pluginHost)
        val cfg = executor.loadProjectConfig()
        assertTrue(cfg.agentsInstructions?.contains("pytest") == true)
        assertTrue("@example/audit-plugin" in cfg.pluginSpecs)
        assertTrue(cfg.pluginFiles.any { it.name == "safety" && it.extension == "json" })
        assertEquals(1, cfg.mcpServers.size)
        assertEquals(McpTransport.LOCAL_STDIO, cfg.mcpServers.first().transport)
        assertEquals(1, cfg.customCommands.size)
        val overriddenBigPickle = ProviderCatalog.resolveModel(
            providerId = "opencode_zen",
            modelId = "big-pickle",
            limitOverrides = cfg.modelLimitOverrides
        )
        assertEquals(262_144, overriddenBigPickle.contextTokens)
        assertEquals(65_536, overriddenBigPickle.maxOutputTokens)
        assertEquals("256K", overriddenBigPickle.contextWindow)
        assertEquals(
            "Revisa el archivo Main.kt con detalle: Main.kt strict",
            OpencodeProjectConfigLoader.interpolateCommandTemplate(cfg.customCommands.first().template, "Main.kt strict")
        )
        assertEquals(
            ToolPermissionAction.ALLOW,
            executor.evaluateToolPermission(ToolCallRequest("1", "bash", """{"command":"git status"}"""), cfg, true, false)
        )
        assertEquals(
            ToolPermissionAction.DENY,
            executor.evaluateToolPermission(ToolCallRequest("2", "bash", """{"command":"rm -rf /"}"""), cfg, true, true)
        )

        val pluginState = pluginHost.reloadPlugins(cfg, "/root/workspace")
        assertTrue(pluginState.tools.any { it.toolName == "env_check" })
        val reviewMode = pluginState.modes.single { it.id == "review" }
        assertEquals("REVIEW", reviewMode.label)
        assertEquals(AgentMode.PLAN, reviewMode.baseMode)
        assertTrue("websearch" in reviewMode.disabledTools)
        assertTrue(pluginState.tools.single { it.toolName == "env_check" }.readOnly)
        assertTrue(AgentExtensionRegistry.allModes(pluginState.modes).any { it.id == "review" })
        assertTrue(pluginState.prompts.any { it.id == "safety-guard:review_request" && it.content.contains("sin editar") })
        assertTrue(pluginState.workflows.any { it.id == "safety-guard:audit_workspace" && it.prompt?.contains("herramientas aprobadas") == true })
        val uiSection = pluginState.uiSections.single { it.id == "safety-guard:audit_dashboard" }
        assertEquals("Auditoría", uiSection.title)
        assertEquals(listOf("heading", "text", "prompt", "workflow"), uiSection.elements.map { it.type })
        assertEquals("safety-guard:audit_workspace", uiSection.elements.last().targetId)
        val pluginAgent = pluginState.agents.single { it.name == "safety-guard:readonly_auditor" }
        assertEquals("primary", pluginAgent.mode)
        assertEquals("PLAN", pluginAgent.agentModeHint)
        assertEquals(4, pluginAgent.maxSteps)
        assertTrue("websearch" in pluginAgent.disabledTools)
        assertEquals(
            ToolPermissionAction.ALLOW,
            executor.evaluateToolPermission(
                ToolCallRequest("plugin_read_1", "env_check", "{}"),
                cfg,
                autoApproveSafeTools = true,
                autoApproveBash = false,
                trustedReadOnlyToolNames = setOf("env_check")
            )
        )
        val docsOutcome = executor.executeTool(
            sessionId,
            ToolCallRequest("docs_1", "app_docs", JSONObject().put("topic", "plugin_architecture").toString())
        )
        assertFalse(docsOutcome.isError)
        assertTrue(docsOutcome.output.contains("AgentModeDefinition"))
        val blockedByPlugin = pluginHost.runBeforeToolHooks(sessionId, "bash",  """{"command":"dd if=/dev/zero"}""")
        assertNotNull(blockedByPlugin.blockedReason)

        // Snapshots: capture -> modify + delete -> /undo -> /redo
        val snapshotMgr = WorkspaceSnapshotManager(installer, dao)
        val beforeTree = snapshotMgr.captureTreeMap("/root/workspace")
        appFile.writeText("print('v2')\n")
        val newFile = File(installer.workspaceDir, "src/extra.py").apply { writeText("x = 42\n") }
        val afterTree = snapshotMgr.captureTreeMap("/root/workspace")
        val recorded = snapshotMgr.recordTurnDiffSnapshot(sessionId, "/root/workspace", "Cambio multi", beforeTree, afterTree)
        assertNotNull(recorded)

        val undoRes = snapshotMgr.undoLastSnapshot(sessionId)
        assertNotNull(undoRes)
        assertEquals("print('ok')\n", appFile.readText())
        assertFalse(newFile.exists())

        val redoRes = snapshotMgr.redoLastSnapshot(sessionId)
        assertNotNull(redoRes)
        assertEquals("print('v2')\n", appFile.readText())
        assertTrue(newFile.exists())

        // Share export
        val shareBundle = SessionShareExporter.exportSession(
            installer = installer,
            session = session,
            messages = listOf(MessageEntity("m1", sessionId, MessageRole.USER.name, "Hola OpenCode")),
            diffs = listOf(
                DiffRecordEntity(
                    id = "d1",
                    sessionId = sessionId,
                    filePath = "/root/workspace/src/app.py",
                    beforeContent = "print('ok')\n",
                    afterContent = "print('v2')\n",
                    unifiedDiff = "@@ -1 +1 @@\n-print('ok')\n+print('v2')",
                    additions = 1,
                    deletions = 1
                )
            )
        )
        assertTrue(shareBundle.htmlFile.exists())
        assertTrue(shareBundle.jsonFile.exists())
        assertTrue(shareBundle.markdownSummary.contains("Hola OpenCode"))

        val skillRes = executor.executeTool(sessionId, ToolCallRequest("s1", "skill", """{"name":"android_audit"}"""))
        assertFalse(skillRes.isError)
        assertTrue(skillRes.output.contains("48dp"))

        val globRes = executor.executeTool(sessionId, ToolCallRequest("c1", "glob", """{"pattern":"**/*.py"}"""))
        assertFalse(globRes.isError)
        assertTrue(globRes.output.contains("src/app.py"))

        val todoWriteRes = executor.executeTool(
            sessionId,
            ToolCallRequest("c2", "todowrite", """{"todos":[{"id":"1","content":"Crear app.py","status":"completed"}]}""")
        )
        assertFalse(todoWriteRes.isError)
        val todoReadRes = executor.executeTool(sessionId, ToolCallRequest("c3", "todoread", "{}"))
        assertTrue(todoReadRes.output.contains("Crear app.py"))

        val report = DeviceCompatibilityInspector.inspect(context)
        assertEquals(36, report.apiLevel)
    }

    @Test
    fun parityCustomAgentsToolSchemasEditDeleteGrepIncludeAndLspQuery() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val installer = DebianRootfsInstaller(context)
        installer.initializeQuickWorkspace()
        val db = OpenCodeDatabase.getInstance(context)
        val dao = db.agentDao()
        val sessionId = "test-session-full-parity"
        dao.upsertSession(
            SessionEntity(
                id = sessionId,
                title = "Parity",
                projectPath = "/root/workspace",
                mode = AgentMode.BUILD.name,
                providerId = "opencode_zen",
                modelId = "big-pickle"
            )
        )

        File(installer.workspaceDir, ".opencode/agents").mkdirs()
        File(installer.workspaceDir, ".opencode/agents/reviewer.md").writeText(
            """
            ---
            description: Revisa seguridad y estilo
            mode: subagent
            steps: 6
            ---
            Revisa vulnerabilidades en el proyecto.
            """.trimIndent()
        )
        File(installer.workspaceDir, ".opencode/command").mkdirs()
        File(installer.workspaceDir, ".opencode/command/lintcheck.md").writeText("Ejecuta lint sobre ${'$'}1")
        File(installer.workspaceDir, "opencode.json").writeText(
            """
            {
              "agent": {
                "architect": {
                  "description": "Diseña arquitectura",
                  "mode": "primary",
                  "tools": { "bash": false }
                }
              }
            }
            """.trimIndent()
        )

        val proot = ProotProcessManager(context, installer)
        val executor = DebianToolExecutor(installer, proot, dao)
        val cfg = executor.loadProjectConfig()

        assertTrue(cfg.customAgents.any { it.name == "reviewer" && it.mode == "subagent" && it.maxSteps == 6 })
        assertTrue(cfg.customAgents.any { it.name == "architect" && it.mode == "primary" && "bash" in it.disabledTools })
        assertTrue(cfg.customCommands.any { it.name == "lintcheck" })

        val toolsArr = OpenCodeToolSchemas.openAiToolsJson(
            mode = AgentMode.BUILD,
            allowSubagents = true,
            customSubagents = cfg.customAgents
        )
        val toolMap = (0 until toolsArr.length()).associate { idx ->
            val fn = toolsArr.getJSONObject(idx).getJSONObject("function")
            fn.getString("name") to fn
        }
        assertTrue("lsp_query" in toolMap)
        assertTrue("delete_file" in toolMap)
        assertTrue(toolMap["task"]!!.getString("description").contains("reviewer"))
        assertTrue(toolMap["edit_file"]!!.getJSONObject("parameters").getJSONObject("properties").has("replace_all"))
        assertTrue(toolMap["grep_search"]!!.getJSONObject("parameters").getJSONObject("properties").has("include"))
        assertTrue(toolMap["webfetch"]!!.getJSONObject("parameters").getJSONObject("properties").has("format"))
        assertTrue(toolMap["bash"]!!.getJSONObject("parameters").getJSONObject("properties").has("workdir"))

        // edit_file replace_all + line-trimmed matching
        val targetPy = File(installer.workspaceDir, "sample_parity.py")
        targetPy.writeText("def greet():\n    val = 'old'\n    other = 'old'\n")
        val editAllRes = executor.executeTool(
            sessionId,
            ToolCallRequest(
                "e1",
                "edit_file",
                """{"path":"sample_parity.py","old_text":"old","new_text":"new","replace_all":true}"""
            )
        )
        assertFalse(editAllRes.isError)
        assertEquals("def greet():\n    val = 'new'\n    other = 'new'\n", targetPy.readText())

        val editTrimmedRes = executor.executeTool(
            sessionId,
            ToolCallRequest(
                "e2",
                "edit_file",
                """{"path":"sample_parity.py","old_text":"val = 'new'\nother = 'new'","new_text":"    val = 'trimmed'\n    other = 'trimmed'"}"""
            )
        )
        assertFalse(editTrimmedRes.isError)
        assertTrue(targetPy.readText().contains("trimmed"))

        // grep_search with include filter
        File(installer.workspaceDir, "notes.txt").writeText("trimmed\n")
        val grepFiltered = executor.executeTool(
            sessionId,
            ToolCallRequest("g1", "grep_search", """{"pattern":"trimmed","include":"*.py"}""")
        )
        assertFalse(grepFiltered.isError)
        assertTrue(grepFiltered.output.contains("sample_parity.py"))
        assertFalse(grepFiltered.output.contains("notes.txt"))

        // lsp_query documentSymbol fallback
        val lspQueryRes = executor.executeTool(
            sessionId,
            ToolCallRequest("l1", "lsp_query", """{"path":"sample_parity.py","operation":"documentSymbol"}""")
        )
        assertFalse(lspQueryRes.isError)
        assertTrue(lspQueryRes.output.contains("greet"))

        // delete_file + revertDiff restore
        val delRes = executor.executeTool(
            sessionId,
            ToolCallRequest("d1", "delete_file", """{"path":"sample_parity.py"}""")
        )
        assertFalse(delRes.isError)
        assertFalse(targetPy.exists())
        assertNotNull(delRes.diffRecord)
        assertTrue(executor.revertDiff(delRes.diffRecord!!))
        assertTrue(targetPy.exists())
        assertTrue(targetPy.readText().contains("trimmed"))
    }

    @Test
    fun egressLimitClassifierIpKeyRateLimiterAndProxyRouterMatchScriptParity() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // 1. Precedence: TLS -> NOOP -> ROTATE -> ASK
        assertEquals(
            ErrorCategory.TLS,
            LimitPatternMatcher.classifyError("SSLHandshakeException: certificate verify failed")
        )
        assertEquals(
            ErrorCategory.NOOP,
            LimitPatternMatcher.classifyError("compaction failed due to usage limit")
        )
        assertEquals(
            ErrorCategory.NOOP,
            LimitPatternMatcher.classifyError("context_length_exceeded: maximum context")
        )
        assertEquals(
            ErrorCategory.ROTATE,
            LimitPatternMatcher.classifyError("Free usage limit reached", httpCode = 403)
        )
        assertEquals(
            ErrorCategory.ROTATE,
            LimitPatternMatcher.classifyError("payment required", httpCode = 402)
        )
        assertEquals(
            ErrorCategory.ROTATE,
            LimitPatternMatcher.classifyError("Your IP is blocked by firewall")
        )
        assertEquals(
            ErrorCategory.ASK,
            LimitPatternMatcher.classifyError("Too many requests", httpCode = 429)
        )
        assertEquals(
            ErrorCategory.NONE,
            LimitPatternMatcher.classifyError("unexpected syntax error in user code", httpCode = 500)
        )

        // Custom patterns.conf override
        val tmpDir = File(context.cacheDir, "egress_test_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            val conf = File(tmpDir, "patterns.conf").apply {
                writeText("rotate=custom_quota_hit|free usage\nnoop=do_not_rotate_me\n")
            }
            val custom = LimitPatternMatcher.loadPatterns(conf)
            assertEquals(ErrorCategory.ROTATE, LimitPatternMatcher.classifyError("CUSTOM_QUOTA_HIT", patterns = custom))
            assertEquals(ErrorCategory.NOOP, LimitPatternMatcher.classifyError("do_not_rotate_me", patterns = custom))

            // 2. IPv4 + IPv6 /64 prefix key matching (`ip_key` / `same_ip`)
            assertTrue(LimitPatternMatcher.sameIp("104.28.10.5", "104.28.10.5"))
            assertFalse(LimitPatternMatcher.sameIp("104.28.10.5", "104.28.10.6"))
            assertTrue(LimitPatternMatcher.sameIp("2606:4700:1::1", "2606:4700:1:0:abcd::ffff"))
            assertFalse(LimitPatternMatcher.sameIp("2606:4700:1::1", "2606:4700:2::1"))
            assertTrue(LimitPatternMatcher.targetMatches("104.28.10.5", "US", "us", "104.28."))
            assertFalse(LimitPatternMatcher.targetMatches("104.28.10.5", "DE", "US", "104.28."))

            // 3. Anti-loop gate (max 5 rotations / 30 min) and 600s ASK cooldown
            val limiter = RotationRateLimiter(tmpDir)
            limiter.resetForTest()
            val t0 = 1_700_000_000L
            repeat(5) { idx ->
                assertTrue("Rotation $idx should be allowed", limiter.tryAcquireRotation(t0 + idx * 10L))
            }
            assertFalse("6th rotation in 30m must be blocked", limiter.tryAcquireRotation(t0 + 100L))
            assertTrue("Rotation allowed after 30m window", limiter.tryAcquireRotation(t0 + 1805L))

            assertTrue(limiter.canAskRateLimit(t0))
            limiter.markAsked(t0)
            assertFalse(limiter.canAskRateLimit(t0 + 300L))
            assertTrue(limiter.canAskRateLimit(t0 + 600L))

            limiter.resetRotations()
            assertEquals(0, limiter.countLast30m(t0 + 2000L))
            assertTrue(limiter.tryAcquireRotation(t0 + 2000L))
            assertEquals(1, limiter.countLast30m(t0 + 2005L))
            limiter.rollbackLastRotation()
            assertEquals(0, limiter.countLast30m(t0 + 2005L))
            repeat(5) { idx -> limiter.tryAcquireRotation(t0 + 2100L + idx) }
            assertEquals(5, limiter.countLast30m(t0 + 2110L))
            limiter.clearStaleLockoutOnce("test_limiter_migration")
            assertEquals(0, limiter.countLast30m(t0 + 2110L))
            repeat(5) { idx -> limiter.tryAcquireRotation(t0 + 2200L + idx) }
            // Second call with the same migration marker must be a no-op
            limiter.clearStaleLockoutOnce("test_limiter_migration")
            assertEquals(5, limiter.countLast30m(t0 + 2210L))

            // 4. Cloudflare trace parsing
            val trace = WarpEgressManager.parseCloudflareTrace(
                "fl=12f34\nip=104.28.55.12\nloc=US\nwarp=plus\n"
            )
            assertEquals("104.28.55.12", trace.ip)
            assertEquals("US", trace.country)
            assertEquals("plus", trace.warpStatus)
            assertTrue(trace.isWarpActive)
            assertTrue(WarpEgressManager(context, DebianRootfsInstaller(context), ProotProcessManager(context, DebianRootfsInstaller(context))).routeOk(EgressMode.WARP, trace))

            // 5. ProxyRouterHolder NO_PROXY bypass for loopback hosts
            try {
                ProxyRouterHolder.updateProxy("http://127.0.0.1:40000")
                assertEquals(Proxy.NO_PROXY, ProxyRouterHolder.selector.select(URI("http://localhost:4096/session")).first())
                assertEquals(Proxy.NO_PROXY, ProxyRouterHolder.selector.select(URI("http://127.0.0.1:11434/api/tags")).first())
                assertEquals(Proxy.NO_PROXY, ProxyRouterHolder.selector.select(URI("http://[::1]:4096/")).first())
                val remoteProxy = ProxyRouterHolder.selector.select(URI("https://opencode.ai/zen/v1/chat/completions")).first()
                assertEquals(Proxy.Type.HTTP, remoteProxy.type())
            } finally {
                ProxyRouterHolder.updateProxy(null)
            }
            // 6. Dangling symlink at etc/resolv.conf must be replaced without ENOENT
            val installer = DebianRootfsInstaller(context)
            val etcDir = File(installer.rootfsBaseDir, "etc").apply { mkdirs() }
            val brokenResolv = File(etcDir, "resolv.conf")
            brokenResolv.delete()
            java.nio.file.Files.createSymbolicLink(
                brokenResolv.toPath(),
                java.nio.file.Paths.get("/run/systemd/resolve/stub-resolv.conf")
            )
            assertTrue(java.nio.file.Files.isSymbolicLink(brokenResolv.toPath()))
            val egressMgr = WarpEgressManager(context, installer, ProotProcessManager(context, installer))
            egressMgr.ensureRootfsNetworkAndCerts()
            assertFalse(java.nio.file.Files.isSymbolicLink(brokenResolv.toPath()))
            assertTrue(brokenResolv.exists())
            assertTrue(brokenResolv.readText().contains("1.1.1.1"))

            // 7. Backend readiness checks before attempting/consuming rotations
            assertFalse(egressMgr.isEgressBackendReady(EgressMode.NONE, dev.jin.coder.egress.WarpBackend.NONE))
            assertFalse(egressMgr.isEgressBackendReady(EgressMode.WARP, dev.jin.coder.egress.WarpBackend.NONE))
            assertTrue(egressMgr.isEgressBackendReady(EgressMode.WARP, dev.jin.coder.egress.WarpBackend.USQUE))
            assertTrue(egressMgr.isEgressBackendReady(EgressMode.PROXY, dev.jin.coder.egress.WarpBackend.NONE))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun testBansosClientContract() {
        // 1. Acuñado de Session ID y Request ID v3
        val sid = dev.jin.coder.ai.BansosClient.generateSessionId()
        assertEquals(30, sid.length)
        assertTrue(sid.startsWith("ses_"))
        assertTrue(dev.jin.coder.ai.BansosClient.SESSION_REGEX.matches(sid))

        val reqId = dev.jin.coder.ai.BansosClient.generateRequestId()
        assertTrue(reqId.startsWith("msg_"))

        // 2. Catálogo de modelos registra bansos con OpenCode y KiloCode
        val provider = ProviderCatalog.findProvider("bansos")
        assertNotNull(provider)
        assertEquals("bansos", provider.id)
        assertEquals(ProviderProtocol.BANSOS, provider.protocol)
        assertTrue(provider.models.any { it.id == "deepseek-v4.1-flash-free" })
        assertTrue(provider.models.any { it.id == "big-pickle" })
        assertTrue(provider.models.any { it.id == "kilo-auto/free" })
        assertTrue(provider.models.any { it.id == "openrouter/free" })

        // Alias opencode-free redirige a bansos
        val aliased = ProviderCatalog.findProvider("opencode-free")
        assertEquals("bansos", aliased.id)

        // 3. Preparación de wire v3: inyección de <env> y aliasing
        val client = dev.jin.coder.ai.BansosClient()
        val msgs = listOf(dev.jin.coder.ai.ChatTurnMessage(role = "user", content = "hola"))
        val callerTools = org.json.JSONArray().apply {
            put(org.json.JSONObject().apply {
                put("type", "function")
                put("function", org.json.JSONObject().apply {
                    put("name", "read") // colisiona con opencode tool
                    put("description", "Caller read")
                })
            })
            put(org.json.JSONObject().apply {
                put("type", "function")
                put("function", org.json.JSONObject().apply {
                    put("name", "custom_tool")
                    put("description", "Custom tool")
                })
            })
        }
        val wire = client.prepareOpencodeWire(msgs, callerTools, "test_conv")
        assertTrue(wire.messages[0].content.contains("<env>"))
        assertTrue(wire.messages[0].content.contains("Working directory: /root/workspace"))
        assertEquals("read", wire.wireToCallerMap["read_pi"])
        assertTrue(wire.validCallerToolNames.contains("read"))
        assertTrue(wire.validCallerToolNames.contains("custom_tool"))

        // El modo de finalización debe suprimir también las herramientas exactas de OpenCode.
        val noTools = client.prepareOpencodeWire(msgs, callerTools, "test_conv", allowTools = false)
        assertEquals(0, noTools.wireTools.length())
        assertTrue(noTools.wireToCallerMap.isEmpty())
        assertTrue(noTools.validCallerToolNames.isEmpty())

        val generatedSchemas = dev.jin.coder.ai.OpenCodeToolSchemas.openAiToolsJson(
            mode = AgentMode.BUILD,
            allowTools = false
        )
        assertEquals(0, generatedSchemas.length())

        val openAiProvider = dev.jin.coder.ai.OpenCodeProvider(
            id = "test",
            name = "Test",
            subtitle = "Test provider",
            defaultBaseUrl = "https://example.invalid/v1",
            protocol = ProviderProtocol.OPENAI_COMPATIBLE,
            requiresApiKey = false,
            hasFreeModels = false,
            models = emptyList()
        )
        val openAiClient = dev.jin.coder.ai.OpenAiCompatibleClient()
        val emptyToolPayload = openAiClient.buildChatCompletionsPayload(
            provider = openAiProvider,
            modelId = "test-model",
            messages = msgs,
            openAiTools = generatedSchemas,
            contextTokens = 32_000,
            reasoningEffort = ModelReasoningEffort.AUTO
        )
        assertFalse(emptyToolPayload.has("tools"))
        assertFalse(emptyToolPayload.has("tool_choice"))
        val responsesPayload = openAiClient.buildResponsesPayload(
            modelId = "test-model",
            messages = msgs,
            openAiTools = generatedSchemas,
            reasoningEffort = ModelReasoningEffort.AUTO
        )
        assertFalse(responsesPayload.has("tools"))
        assertFalse(responsesPayload.has("tool_choice"))
    }

    @Test
    fun testBansosSsePreservesWhitespaceAndLiteralNullDeltas() {
        val accumulators = sortedMapOf<Int, dev.jin.coder.ai.BansosClient.MutableToolCall>()

        val chunks = listOf(
            org.json.JSONArray().put(
                org.json.JSONObject().apply {
                    put("index", 0)
                    put("id", org.json.JSONObject.NULL)
                    put(
                        "function",
                        org.json.JSONObject().apply {
                            put("name", "sh")
                            put("arguments", "{\"command\":\"head -c4 app.apk")
                        }
                    )
                }
            ),
            org.json.JSONArray().put(
                org.json.JSONObject().apply {
                    put("index", 0)
                    put("id", "call_shell_1")
                    put(
                        "function",
                        org.json.JSONObject().apply {
                            put("name", "ell")
                            put("arguments", " ")
                        }
                    )
                }
            ),
            org.json.JSONArray().put(
                org.json.JSONObject().apply {
                    put("index", 0)
                    put(
                        "function",
                        org.json.JSONObject().apply {
                            put("arguments", "2>&1 && apktool d input/app.apk -o ../decoded -f")
                        }
                    )
                }
            ),
            org.json.JSONArray().put(
                org.json.JSONObject().apply {
                    put("index", 0)
                    put(
                        "function",
                        org.json.JSONObject().apply {
                            put("arguments", " ")
                        }
                    )
                }
            ),
            org.json.JSONArray().put(
                org.json.JSONObject().apply {
                    put("index", 0)
                    put(
                        "function",
                        org.json.JSONObject().apply {
                            put("arguments", "2>&1 | tail -5\"}")
                        }
                    )
                }
            ),
            org.json.JSONArray().put(
                org.json.JSONObject().apply {
                    put("index", 0)
                    put(
                        "function",
                        org.json.JSONObject().apply {
                            put("arguments", org.json.JSONObject.NULL)
                        }
                    )
                }
            )
        )

        chunks.forEach { dev.jin.coder.ai.BansosClient.applyToolCallDeltas(it, accumulators) }

        val call = accumulators[0]
        assertNotNull(call)
        assertEquals("call_shell_1", call!!.id)
        assertEquals("shell", call.name)
        assertEquals(
            "{\"command\":\"head -c4 app.apk 2>&1 && apktool d input/app.apk -o ../decoded -f 2>&1 | tail -5\"}",
            call.arguments.toString()
        )

        val deltaWithLiteralNull = org.json.JSONObject().put("content", "null")
        val deltaWithJsonNull = org.json.JSONObject().put("content", org.json.JSONObject.NULL)
        val deltaWithSpace = org.json.JSONObject().put("content", " ")
        assertEquals("null", dev.jin.coder.ai.BansosClient.optNonNullString(deltaWithLiteralNull, "content"))
        assertNull(dev.jin.coder.ai.BansosClient.optNonNullString(deltaWithJsonNull, "content"))
        assertEquals(" ", dev.jin.coder.ai.BansosClient.optNonNullString(deltaWithSpace, "content"))
    }

    @Test
    fun testBansosMultimodalImageMessagesPayload() {
        val client = dev.jin.coder.ai.BansosClient()
        val messages = listOf(
            dev.jin.coder.ai.ChatTurnMessage(
                role = "user",
                content = "¿Qué hay en estas imágenes?",
                imageBase64List = listOf("AAAA\nBBBB\r", "data:image/png;base64,CCCC", "   ")
            ),
            dev.jin.coder.ai.ChatTurnMessage(
                role = "assistant",
                content = "",
                toolCalls = listOf(dev.jin.coder.ai.ToolCallRequest("tc_1", "list_files", "{}"))
            ),
            dev.jin.coder.ai.ChatTurnMessage(
                role = "user",
                content = "Solo texto"
            )
        )
        val arr = client.buildMessagesJson(messages)
        assertEquals(3, arr.length())

        val multimodal = arr.getJSONObject(0)
        assertEquals("user", multimodal.getString("role"))
        val parts = multimodal.getJSONArray("content")
        assertEquals(3, parts.length())
        assertEquals("text", parts.getJSONObject(0).getString("type"))
        assertEquals("¿Qué hay en estas imágenes?", parts.getJSONObject(0).getString("text"))
        assertEquals("image_url", parts.getJSONObject(1).getString("type"))
        assertEquals("data:image/jpeg;base64,AAAABBBB", parts.getJSONObject(1).getJSONObject("image_url").getString("url"))
        assertEquals("data:image/png;base64,CCCC", parts.getJSONObject(2).getJSONObject("image_url").getString("url"))

        val assistantToolMsg = arr.getJSONObject(1)
        assertTrue(assistantToolMsg.isNull("content"))

        val plainUser = arr.getJSONObject(2)
        assertEquals("Solo texto", plainUser.getString("content"))
    }

    @Test
    fun testBansosVisionFallbackRouting() {
        val textOnly = listOf(dev.jin.coder.ai.ChatTurnMessage(role = "user", content = "hola"))
        val withImage = listOf(
            dev.jin.coder.ai.ChatTurnMessage(
                role = "user",
                content = "que ves",
                imageBase64List = listOf("AAAA")
            )
        )
        assertFalse(dev.jin.coder.ai.BansosClient.hasImageAttachments(textOnly))
        assertTrue(dev.jin.coder.ai.BansosClient.hasImageAttachments(withImage))

        assertEquals(
            listOf(dev.jin.coder.ai.BansosClient.DEFAULT_KILO_FALLBACK_MODEL),
            dev.jin.coder.ai.BansosClient.resolveKiloFallbackModels("deepseek-v4.1-flash-free", hasImages = false)
        )

        val subqVisionChain = dev.jin.coder.ai.BansosClient.resolveKiloFallbackModels("subq-savant-1.4-free", hasImages = true)
        assertEquals("nvidia/nemotron-3.5-super-vl:free", subqVisionChain.first())
        assertTrue(subqVisionChain.contains("nvidia/nemotron-3.5-super-vl:free"))
        assertTrue(subqVisionChain.contains("openrouter/free"))
        assertFalse(subqVisionChain.contains("kilo-auto/free"))

        val genericVisionChain = dev.jin.coder.ai.BansosClient.resolveKiloFallbackModels("deepseek-v4.1-flash-free", hasImages = true)
        assertEquals("nvidia/nemotron-3.5-super-vl:free", genericVisionChain.first())
        assertFalse(genericVisionChain.contains("kilo-auto/free"))

        assertTrue(
            dev.jin.coder.ai.BansosClient.isImageUnsupportedError(
                404,
                """{"error":{"message":"No endpoints found that support image input","code":404}}"""
            )
        )
        assertFalse(dev.jin.coder.ai.BansosClient.isImageUnsupportedError(429, "rate limited"))
    }

    @Test
    fun testReactViteTemplateUsesWasmOverridesAndViteConfig() {
        val tmpDir = kotlin.io.path.createTempDirectory("jincoder-vite-tpl").toFile()
        try {
            dev.jin.coder.agent.WorkspaceProjectManager.writeTemplateFiles(
                dir = tmpDir,
                displayName = "WebBonita",
                template = dev.jin.coder.agent.ProjectTemplate.REACT_VITE
            )
            val pkgFile = java.io.File(tmpDir, "package.json")
            assertTrue(pkgFile.exists())
            val pkg = org.json.JSONObject(pkgFile.readText())
            val devDeps = pkg.getJSONObject("devDependencies")
            assertEquals("^6.4.6", devDeps.getString("vite"))
            assertEquals("^4.7.0", devDeps.getString("@vitejs/plugin-react"))
            val overrides = pkg.getJSONObject("overrides")
            assertEquals("npm:esbuild-wasm@^0.25.12", overrides.getString("esbuild"))
            assertEquals("npm:@rollup/wasm-node@^4.71.1", overrides.getString("rollup"))
            val cfgFile = java.io.File(tmpDir, "vite.config.js")
            assertTrue(cfgFile.exists())
            assertTrue(cfgFile.readText().contains("defineConfig"))
            assertTrue(cfgFile.readText().contains("react()"))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun testSessionUpdateDoesNotCascadeDeleteMessages() = kotlinx.coroutines.runBlocking {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val db = dev.jin.coder.data.OpenCodeDatabase.getInstance(app)
        val dao = db.agentDao()

        val sId = java.util.UUID.randomUUID().toString()
        val session = dev.jin.coder.data.SessionEntity(
            id = sId,
            title = "Test Cascade",
            projectPath = "/root/workspace",
            providerId = "bansos",
            modelId = "deepseek-v4.1-flash-free"
        )
        dao.upsertSession(session)

        val msgId = java.util.UUID.randomUUID().toString()
        dao.insertMessage(
            dev.jin.coder.data.MessageEntity(
                id = msgId,
                sessionId = sId,
                role = dev.jin.coder.data.MessageRole.ASSISTANT.name,
                content = "Respuesta del modelo"
            )
        )

        val beforeMsgs = dao.getMessagesOnce(sId)
        assertEquals(1, beforeMsgs.size)
        assertEquals("Respuesta del modelo", beforeMsgs[0].content)

        // Simular actualización de sesión al finalizar el turno
        dao.updateSession(session.copy(tokenEstimate = 120, updatedAt = System.currentTimeMillis()))

        val afterMsgs = dao.getMessagesOnce(sId)
        assertEquals(1, afterMsgs.size)
        assertEquals("Respuesta del modelo", afterMsgs[0].content)
    }

    @Test
    fun testSmartBlockReplacementAndFuzzyMatching() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val installer = DebianRootfsInstaller(app)
        val proot = ProotProcessManager(app, installer)
        val db = dev.jin.coder.data.OpenCodeDatabase.getInstance(app)
        val executor = DebianToolExecutor(installer, proot, db.agentDao())

        // 1. Coincidencia exacta con CRLF
        val crlfContent = "fun main() {\r\n    println(\"hello\")\r\n}"
        val resExact = executor.replaceSmartBlock(crlfContent, "println(\"hello\")", "println(\"world\")", false)
        assertNotNull(resExact)
        assertTrue(resExact!!.contains("println(\"world\")"))

        // 2. Coincidencia con sangría desalineada (trimmed line matcher)
        val indentedContent = "class Test {\n        val x = 1\n        val y = 2\n}"
        val unindentedSearch = "val x = 1\nval y = 2"
        val unindentedReplace = "val x = 10\nval y = 20"
        val resTrimmed = executor.replaceSmartBlock(indentedContent, unindentedSearch, unindentedReplace, false)
        assertNotNull(resTrimmed)
        assertTrue(resTrimmed!!.contains("val x = 10"))
        assertTrue(resTrimmed.contains("val y = 20"))

        // 3. Coincidencia difusa (fuzzy matcher con pequeña variación)
        val codeBlock = """
            fun calculateTotal(items: List<Item>): Double {
                var sum = 0.0
                for (item in items) {
                    sum += item.price
                }
                return sum
            }
        """.trimIndent()
        // searchBlock tiene un comentario adicional no presente en el original
        val searchWithSlightDiff = """
            var sum = 0.0
            for (item in items) {
                // summing item price
                sum += item.price
            }
            return sum
        """.trimIndent()
        val replaceBlock = """
            return items.sumOf { it.price }
        """.trimIndent()
        val resFuzzy = executor.replaceSmartBlock(codeBlock, searchWithSlightDiff, replaceBlock, false)
        assertNotNull(resFuzzy)
        assertTrue(resFuzzy!!.contains("items.sumOf { it.price }"))
    }

    @Test
    fun testTruncateTextHeadTailPreservesContext() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val installer = DebianRootfsInstaller(app)
        val proot = ProotProcessManager(app, installer)
        val db = dev.jin.coder.data.OpenCodeDatabase.getInstance(app)
        val executor = DebianToolExecutor(installer, proot, db.agentDao())

        // Texto corto no se trunca
        val shortText = "Línea 1\nLínea 2\nLínea 3"
        assertEquals(shortText, executor.truncateTextHeadTail(shortText))

        // Texto largo con 300 líneas
        val longLines = (1..300).map { "Línea de log $it con detalles del compilador y proceso" }.joinToString("\n")
        val truncated = executor.truncateTextHeadTail(longLines, maxHeadLines = 10, maxTailLines = 20, maxChars = 2000)

        assertTrue(truncated.contains("Línea de log 1"))
        assertTrue(truncated.contains("Línea de log 10"))
        assertTrue(truncated.contains("Salida truncada: omitidas"))
        assertTrue(truncated.contains("Línea de log 300"))
        assertTrue(truncated.contains("Línea de log 290"))
    }

    @Test
    fun testToolOutputContextEstimateMatchesHistoryTruncation() {
        val largeOutput = "x".repeat(100_000)
        val historyOutput = ToolCallSerialization.outputForContext(largeOutput)

        assertEquals(2_800 + "\n... [salida truncada en historial previo]".length, historyOutput.length)
        assertEquals((historyOutput.length / 4) + 16, ToolCallSerialization.estimateOutputContextTokens(largeOutput))
        assertTrue(ToolCallSerialization.estimateOutputContextTokens(largeOutput) < (largeOutput.length / 4) + 16)
        assertEquals("(sin salida)", ToolCallSerialization.outputForContext(""))
    }

    @Test
    fun testMultiTurnToolCallsSerializationAndDecoding() {
        val toolRecs = listOf(
            dev.jin.coder.agent.ToolCallUiRecord(
                id = "call_read_1",
                name = "read_file",
                summary = "read /root/workspace/index.js",
                arguments = "{\"path\": \"index.js\"}",
                output = "[Archivo completo: 2 líneas]\n1| console.log('ok');\n2| process.exit(0);",
                isError = false
            ),
            dev.jin.coder.agent.ToolCallUiRecord(
                id = "call_bash_2",
                name = "bash",
                summary = "bash: node index.js",
                arguments = "{\"command\": \"node index.js\"}",
                output = "ok\n[exit=0 · PRoot Debian · 120ms]",
                isError = false,
                durationMillis = 120L,
                finishedAtMillis = 1_800_000_000_000L,
                exitCode = 0
            )
        )

        val encoded = ToolCallSerialization.encode(toolRecs)
        assertTrue(encoded.contains("call_read_1"))
        assertTrue(encoded.contains("call_bash_2"))

        val decoded = ToolCallSerialization.decode(encoded)
        assertEquals(2, decoded.size)
        assertEquals("read_file", decoded[0].name)
        assertEquals("bash", decoded[1].name)
        assertEquals("ok\n[exit=0 · PRoot Debian · 120ms]", decoded[1].output)
        assertEquals(120L, decoded[1].durationMillis)
        assertEquals(1_800_000_000_000L, decoded[1].finishedAtMillis)
        assertEquals(0, decoded[1].exitCode)
    }

    @Test
    fun testToolSchemasIncludeFindSymbolAndMultiFileRead() {
        val tools = OpenCodeToolSchemas.openAiToolsJson(mode = AgentMode.BUILD)
        val toolNames = (0 until tools.length()).mapNotNull {
            tools.getJSONObject(it).getJSONObject("function").getString("name")
        }

        assertTrue("find_symbol debe estar registrado en el catálogo de herramientas", toolNames.contains("find_symbol"))
        assertTrue("read_file debe estar registrado", toolNames.contains("read_file"))
        assertTrue("bash debe estar registrado", toolNames.contains("bash"))

        // Verificar propiedades de read_file (paths array)
        val readFileFn = (0 until tools.length()).map { tools.getJSONObject(it).getJSONObject("function") }
            .first { it.getString("name") == "read_file" }
        val props = readFileFn.getJSONObject("parameters").getJSONObject("properties")
        assertTrue(props.has("path"))
        assertTrue(props.has("paths"))

        // Verificar propiedades de bash (background flag)
        val bashFn = (0 until tools.length()).map { tools.getJSONObject(it).getJSONObject("function") }
            .first { it.getString("name") == "bash" }
        val bashProps = bashFn.getJSONObject("parameters").getJSONObject("properties")
        assertTrue(bashProps.has("background"))
    }

    @Test
    fun testFindSymbolAndMultiFileReadExecution() = kotlinx.coroutines.runBlocking {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val installer = DebianRootfsInstaller(app)
        installer.initializeQuickWorkspace()
        val proot = ProotProcessManager(app, installer)
        val db = dev.jin.coder.data.OpenCodeDatabase.getInstance(app)
        db.agentDao().upsertSession(
            SessionEntity(
                id = "test_sess",
                title = "Test",
                projectPath = "/root/workspace",
                mode = AgentMode.BUILD.name,
                providerId = "bansos",
                modelId = "deepseek-v4.1-flash-free"
            )
        )
        val executor = DebianToolExecutor(installer, proot, db.agentDao())

        val testFile1 = File(installer.workspaceDir, "Calculator.kt")
        testFile1.writeText(
            """
            package dev.jin.coder.test

            class Calculator {
                fun calculateTax(amount: Double): Double {
                    return amount * 0.16
                }

                fun formatCurrency(value: Double): String {
                    return "$" + value
                }
            }
            """.trimIndent()
        )

        val testFile2 = File(installer.workspaceDir, "Main.kt")
        testFile2.writeText(
            """
            package dev.jin.coder.test

            fun main() {
                val calc = Calculator()
                println(calc.calculateTax(100.0))
            }
            """.trimIndent()
        )

        // 1. Probar find_symbol
        val symbolCall = ToolCallRequest(
            id = "sym_1",
            name = "find_symbol",
            argumentsJson = JSONObject().put("name", "calculateTax").toString()
        )
        val symOutcome = executor.executeTool("test_sess", symbolCall)
        assertFalse(symOutcome.isError)
        assertTrue(symOutcome.output.contains("calculateTax"))
        assertTrue(symOutcome.output.contains("Calculator.kt"))

        // 2. Probar read_file con paths múltiples
        val multiReadCall = ToolCallRequest(
            id = "multi_1",
            name = "read_file",
            argumentsJson = JSONObject().put("paths", org.json.JSONArray().put("Calculator.kt").put("Main.kt")).toString()
        )
        val multiOutcome = executor.executeTool("test_sess", multiReadCall)
        assertFalse(multiOutcome.isError)
        assertTrue(multiOutcome.output.contains("Calculator.kt"))
        assertTrue(multiOutcome.output.contains("Main.kt"))
        assertTrue(multiOutcome.output.contains("class Calculator"))
        assertTrue(multiOutcome.output.contains("fun main()"))

        // 3. Probar batch_replace
        val batchCall = ToolCallRequest(
            id = "batch_1",
            name = "batch_replace",
            argumentsJson = JSONObject()
                .put("find", "Calculator")
                .put("replace", "TaxCalculator")
                .put("include", "*.kt")
                .toString()
        )
        val batchOutcome = executor.executeTool("test_sess", batchCall)
        assertFalse(batchOutcome.isError)
        assertTrue(batchOutcome.output.contains("2 archivos modificados"))
        assertTrue(testFile1.readText().contains("TaxCalculator"))
        assertTrue(testFile2.readText().contains("TaxCalculator"))

        // 4. Probar job_manager list
        val jobCall = ToolCallRequest(
            id = "job_1",
            name = "job_manager",
            argumentsJson = JSONObject().put("action", "list").toString()
        )
        val jobOutcome = executor.executeTool("test_sess", jobCall)
        assertFalse(jobOutcome.isError)
        assertNotNull(jobOutcome.output)

        // 5. Probar list_ports
        val portsCall = ToolCallRequest(
            id = "ports_1",
            name = "list_ports",
            argumentsJson = "{}"
        )
        val portsOutcome = executor.executeTool("test_sess", portsCall)
        assertFalse(portsOutcome.isError)
        assertNotNull(portsOutcome.output)

        // 6. Probar git_status
        val gitCall = ToolCallRequest(
            id = "git_1",
            name = "git_status",
            argumentsJson = "{}"
        )
        val gitOutcome = executor.executeTool("test_sess", gitCall)
        assertNotNull(gitOutcome.output)

        // 7. Probar create_checkpoint y restore_checkpoint
        val ckptCreateCall = ToolCallRequest(
            id = "ckpt_1",
            name = "create_checkpoint",
            argumentsJson = JSONObject().put("label", "snap_inicial").toString()
        )
        val ckptOutcome = executor.executeTool("test_sess", ckptCreateCall)
        assertFalse(ckptOutcome.isError)
        assertTrue(ckptOutcome.output.contains("Punto de restauración creado"))

        // Modificar archivo y restaurar checkpoint
        testFile1.writeText("contenido_corrupto")
        assertEquals("contenido_corrupto", testFile1.readText())

        val ckptRestoreCall = ToolCallRequest(
            id = "ckpt_2",
            name = "restore_checkpoint",
            argumentsJson = JSONObject().put("label", "snap_inicial").toString()
        )
        val restoreOutcome = executor.executeTool("test_sess", ckptRestoreCall)
        assertFalse(restoreOutcome.isError)
        assertTrue(restoreOutcome.output.contains("restaurado correctamente"))
        assertTrue(testFile1.readText().contains("TaxCalculator"))

        // 8. Probar file_tree
        val treeCall = ToolCallRequest(
            id = "tree_1",
            name = "file_tree",
            argumentsJson = "{}"
        )
        val treeOutcome = executor.executeTool("test_sess", treeCall)
        assertFalse(treeOutcome.isError)
        assertTrue(treeOutcome.output.contains("Calculator.kt") || treeOutcome.output.contains("Main.kt"))

        // 9. Probar archive_tool (crear zip de prueba y listarlo)
        val testZip = File(installer.workspaceDir, "test.zip")
        java.util.zip.ZipOutputStream(testZip.outputStream()).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("hello.txt"))
            zos.write("Hola Mundo".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        val zipListCall = ToolCallRequest(
            id = "zip_1",
            name = "archive_tool",
            argumentsJson = JSONObject().put("path", "test.zip").put("action", "list").toString()
        )
        val zipListOutcome = executor.executeTool("test_sess", zipListCall)
        assertFalse(zipListOutcome.isError)
        assertTrue(zipListOutcome.output.contains("hello.txt"))

        // Extraer zip de prueba
        val zipExtractCall = ToolCallRequest(
            id = "zip_2",
            name = "archive_tool",
            argumentsJson = JSONObject().put("path", "test.zip").put("action", "extract").put("target_dir", "extracted").toString()
        )
        val zipExtractOutcome = executor.executeTool("test_sess", zipExtractCall)
        assertFalse(zipExtractOutcome.isError)
        val extractedFile = File(installer.workspaceDir, "extracted/hello.txt")
        assertTrue(extractedFile.exists())
        assertEquals("Hola Mundo", extractedFile.readText())
    }

    @Test
    fun testSecurityHardeningShellQuoteBearerAndLegacyCipher() {
        // POSIX single-quote escaping neutralizes command substitution, backticks, and quotes
        val quoted = DebianToolExecutor.shellQuote("hello 'world' \$(id) `uname`")
        assertEquals("'hello '\"'\"'world'\"'\"' \$(id) `uname`'", quoted)
        assertTrue(quoted.startsWith("'") && quoted.endsWith("'"))

        // CSPRNG LAN bearer token format and constant-time comparison
        val token = dev.jin.coder.agent.OpenCodeLocalServer.generateSecureToken()
        assertEquals(32, token.length)
        assertTrue(token.all { it in '0'..'9' || it in 'a'..'f' })
        assertTrue(dev.jin.coder.agent.OpenCodeLocalServer.isBearerAuthorized("Bearer $token", token))
        assertTrue(dev.jin.coder.agent.OpenCodeLocalServer.isBearerAuthorized("bearer $token", token))
        assertFalse(dev.jin.coder.agent.OpenCodeLocalServer.isBearerAuthorized("Bearer wrong", token))
        assertFalse(dev.jin.coder.agent.OpenCodeLocalServer.isBearerAuthorized(token, token))
        assertFalse(dev.jin.coder.agent.OpenCodeLocalServer.isBearerAuthorized(null, token))

        // Legacy plaintext API keys remain readable without losing data
        assertFalse(dev.jin.coder.data.ApiKeyCipher.isEncrypted("sk-legacy-123"))
        assertEquals("sk-legacy-123", dev.jin.coder.data.ApiKeyCipher.decrypt("sk-legacy-123"))
        assertEquals("", dev.jin.coder.data.ApiKeyCipher.decrypt(""))

        // PLAN mode blocks built-in mutating tools
        assertTrue(DebianToolExecutor.PLAN_BLOCKED_BUILTIN_TOOLS.contains("write_file"))
        assertTrue(DebianToolExecutor.PLAN_BLOCKED_BUILTIN_TOOLS.contains("bash"))
        assertFalse(DebianToolExecutor.PLAN_BLOCKED_BUILTIN_TOOLS.contains("read_file"))
    }

    @Test
    fun testWorkspaceProjectManagerCreateListAndValidation() = kotlinx.coroutines.runBlocking<Unit> {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val installer = DebianRootfsInstaller(app)
        installer.initializeQuickWorkspace()

        assertEquals("mi-app-web", dev.jin.coder.agent.WorkspaceProjectManager.sanitizeSlug("Mi App Wéb!!"))
        assertFalse(dev.jin.coder.agent.WorkspaceProjectManager.isValidSlug("../escape"))
        assertFalse(dev.jin.coder.agent.WorkspaceProjectManager.isValidSlug(""))
        assertEquals("Workspace raíz", dev.jin.coder.agent.WorkspaceProjectManager.displayNameForPath("/root/workspace"))
        assertEquals("demo-api", dev.jin.coder.agent.WorkspaceProjectManager.displayNameForPath("/root/workspace/demo-api"))

        val uniqueName = "Proyecto Test ${System.currentTimeMillis() % 100_000}"
        val created = dev.jin.coder.agent.WorkspaceProjectManager.createProject(
            installer = installer,
            rawName = uniqueName,
            template = dev.jin.coder.agent.ProjectTemplate.NODE,
            initMemoryFile = true
        )
        assertTrue(created.isSuccess)
        val info = created.getOrThrow()
        assertTrue(File(installer.workspaceDir, "${info.slug}/package.json").exists())
        assertTrue(File(installer.workspaceDir, "${info.slug}/.opencode/memory.md").exists())

        // Duplicate project creation fails cleanly
        val dup = dev.jin.coder.agent.WorkspaceProjectManager.createProject(
            installer = installer,
            rawName = uniqueName,
            template = dev.jin.coder.agent.ProjectTemplate.EMPTY
        )
        assertTrue(dup.isFailure)

        val listed = dev.jin.coder.agent.WorkspaceProjectManager.listProjects(installer, emptyList())
        assertTrue(listed.any { it.slug == info.slug && it.hasMemory })

        File(installer.workspaceDir, info.slug).deleteRecursively()
    }

    @Test
    fun testToolsetsAndWave1ExtendedTools() = kotlinx.coroutines.runBlocking {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val installer = DebianRootfsInstaller(app)
        installer.initializeQuickWorkspace()
        val proot = ProotProcessManager(app, installer)
        val db = dev.jin.coder.data.OpenCodeDatabase.getInstance(app)
        val sessId = "wave1_sess_${System.currentTimeMillis() % 100_000}"
        db.agentDao().upsertSession(
            SessionEntity(
                id = sessId,
                title = "Sesión Wave 1",
                projectPath = "/root/workspace",
                mode = AgentMode.BUILD.name,
                providerId = "bansos",
                modelId = "deepseek-v4.1-flash-free"
            )
        )
        db.agentDao().insertMessage(
            MessageEntity(
                id = "msg_$sessId",
                sessionId = sessId,
                role = MessageRole.USER.name,
                content = "Recuerda usar gradle testDebugUnitTest para validar cambios."
            )
        )
        val executor = DebianToolExecutor(installer, proot, db.agentDao(), appContext = app)

        // Toolsets toggle & schema gating
        dev.jin.coder.agent.AgentToolsets.disable("all")
        val toolsBefore = OpenCodeToolSchemas.openAiToolsJson(AgentMode.BUILD).toString()
        assertTrue(toolsBefore.contains("\"enable_toolset\""))
        assertFalse(toolsBefore.contains("\"code_outline\""))

        val enableOut = executor.executeTool(
            sessId,
            ToolCallRequest("ts_1", "enable_toolset", JSONObject().put("action", "enable").put("toolset", "code_quality").toString())
        )
        assertFalse(enableOut.isError)
        val toolsAfter = OpenCodeToolSchemas.openAiToolsJson(AgentMode.BUILD).toString()
        assertTrue(toolsAfter.contains("\"code_outline\""))
        assertTrue(toolsAfter.contains("\"move_or_copy_file\""))
        dev.jin.coder.agent.AgentToolsets.disable("all")

        // PLAN mode enforces action-level blocking
        assertFalse(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("git_branch", "{\"action\":\"list\"}"))
        assertTrue(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("git_branch", "{\"action\":\"create\",\"name\":\"feat\"}"))
        assertFalse(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("manage_checkpoints", "{\"action\":\"list\"}"))
        assertTrue(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("manage_checkpoints", "{\"action\":\"delete\"}"))
        assertFalse(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("project_memory", "{\"action\":\"read\"}"))
        assertTrue(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("project_memory", "{\"action\":\"write\",\"content\":\"x\"}"))
        assertTrue(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("move_or_copy_file", "{\"source\":\"a\",\"destination\":\"b\"}"))

        // code_outline
        val sampleFile = File(installer.workspaceDir, "OutlineSample.kt")
        sampleFile.writeText(
            """
            package demo
            class Greeter {
                fun hello(name: String): String = "Hola ${'$'}name"
            }
            """.trimIndent()
        )
        val outlineOut = executor.executeTool(
            sessId,
            ToolCallRequest("ol_1", "code_outline", JSONObject().put("path", "OutlineSample.kt").toString())
        )
        assertFalse(outlineOut.isError)
        assertTrue(outlineOut.output.contains("class Greeter"))
        assertTrue(outlineOut.output.contains("hello(name: String)"))

        // move_or_copy_file (copy + move)
        val copyOut = executor.executeTool(
            sessId,
            ToolCallRequest(
                "cp_1",
                "move_or_copy_file",
                JSONObject().put("source", "OutlineSample.kt").put("destination", "OutlineCopy.kt").put("action", "copy").put("overwrite", true).toString()
            )
        )
        assertFalse(copyOut.isError)
        assertTrue(File(installer.workspaceDir, "OutlineCopy.kt").exists())
        val moveOut = executor.executeTool(
            sessId,
            ToolCallRequest(
                "mv_1",
                "move_or_copy_file",
                JSONObject().put("source", "OutlineCopy.kt").put("destination", "OutlineMoved.kt").put("action", "move").put("overwrite", true).toString()
            )
        )
        assertFalse(moveOut.isError)
        assertFalse(File(installer.workspaceDir, "OutlineCopy.kt").exists())
        assertTrue(File(installer.workspaceDir, "OutlineMoved.kt").exists())

        // project_memory write/append/read/delete
        assertFalse(executor.executeTool(sessId, ToolCallRequest("pm_1", "project_memory", JSONObject().put("action", "write").put("content", "# Notas").toString())).isError)
        assertFalse(executor.executeTool(sessId, ToolCallRequest("pm_2", "project_memory", JSONObject().put("action", "append").put("section", "Build").put("content", "Usar Gradle").toString())).isError)
        val pmRead = executor.executeTool(sessId, ToolCallRequest("pm_3", "project_memory", JSONObject().put("action", "read").toString()))
        assertTrue(pmRead.output.contains("Usar Gradle"))
        assertFalse(executor.executeTool(sessId, ToolCallRequest("pm_4", "project_memory", JSONObject().put("action", "delete").toString())).isError)

        // session_search
        val ssOut = executor.executeTool(
            sessId,
            ToolCallRequest("ss_1", "session_search", JSONObject().put("query", "testDebugUnitTest").toString())
        )
        assertFalse(ssOut.isError)
        assertTrue(ssOut.output.contains("Sesión Wave 1"))

        // manage_checkpoints list/diff/delete
        val ckptOut = executor.executeTool(sessId, ToolCallRequest("ck_1", "create_checkpoint", JSONObject().put("label", "wave1_cp").toString()))
        assertFalse(ckptOut.isError)
        val ckList = executor.executeTool(sessId, ToolCallRequest("ck_2", "manage_checkpoints", JSONObject().put("action", "list").toString()))
        assertTrue(ckList.output.contains("wave1_cp"))
        val ckDiff = executor.executeTool(sessId, ToolCallRequest("ck_3", "manage_checkpoints", JSONObject().put("action", "diff").put("label", "wave1_cp").toString()))
        assertFalse(ckDiff.isError)
        val ckDel = executor.executeTool(sessId, ToolCallRequest("ck_4", "manage_checkpoints", JSONObject().put("action", "delete").put("label", "wave1_cp").toString()))
        assertFalse(ckDel.isError)

        // device_and_env_info
        val envOut = executor.executeTool(sessId, ToolCallRequest("env_1", "device_and_env_info", "{}"))
        assertFalse(envOut.isError)
        assertTrue(envOut.output.contains("Disco libre/total"))

        // Cleanup
        sampleFile.delete()
        File(installer.workspaceDir, "OutlineMoved.kt").delete()
        db.agentDao().deleteSession(sessId)
    }

    @Test
    fun testWave2QualityDataArchiveAndSecurityTools() = kotlinx.coroutines.runBlocking {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val installer = DebianRootfsInstaller(app)
        installer.initializeQuickWorkspace()
        val proot = ProotProcessManager(app, installer)
        val db = dev.jin.coder.data.OpenCodeDatabase.getInstance(app)
        val sessId = "wave2_sess_${System.currentTimeMillis() % 100_000}"
        db.agentDao().upsertSession(
            SessionEntity(
                id = sessId,
                title = "Sesión Wave 2",
                projectPath = "/root/workspace",
                mode = AgentMode.BUILD.name,
                providerId = "bansos",
                modelId = "deepseek-v4.1-flash-free"
            )
        )
        val executor = DebianToolExecutor(installer, proot, db.agentDao(), appContext = app)

        // PLAN guards for Wave 2 dual-mode tools
        assertTrue(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("http_request", "{\"method\":\"POST\",\"url\":\"https://example.com\"}"))
        assertFalse(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("http_request", "{\"method\":\"GET\",\"url\":\"https://example.com\"}"))
        assertTrue(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("format_and_lint", "{\"fix\":true}"))
        assertFalse(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("format_and_lint", "{\"fix\":false}"))
        assertTrue(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("sqlite_query", "{\"action\":\"query\",\"sql\":\"DELETE FROM users\"}"))
        assertTrue(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("sqlite_query", "{\"action\":\"query\",\"sql\":\"SELECT 1; DROP TABLE users\"}"))
        assertFalse(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("sqlite_query", "{\"action\":\"query\",\"sql\":\"SELECT * FROM items LIMIT 5\"}"))
        assertTrue(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("archive_tool", "{\"action\":\"create\",\"path\":\"out.zip\"}"))

        // find_references
        val refA = File(installer.workspaceDir, "RefA.kt")
        val refB = File(installer.workspaceDir, "RefB.kt")
        refA.writeText("fun computeScore(x: Int): Int = x * 2\n")
        refB.writeText("val total = computeScore(10)\n")
        val refOut = executor.executeTool(
            sessId,
            ToolCallRequest("fr_1", "find_references", JSONObject().put("symbol", "computeScore").toString())
        )
        assertFalse(refOut.isError)
        assertTrue(refOut.output.contains("[DEF]"))
        assertTrue(refOut.output.contains("[REF]"))

        // apply_unified_diff (valid + atomic failure)
        val patchTarget = File(installer.workspaceDir, "PatchMe.txt")
        patchTarget.writeText("alpha\nbeta\ngamma\n")
        val validPatch = """
            --- a/PatchMe.txt
            +++ b/PatchMe.txt
            @@ -1,3 +1,3 @@
             alpha
            -beta
            +BETA_UPDATED
             gamma
        """.trimIndent()
        val patchOut = executor.executeTool(
            sessId,
            ToolCallRequest("ap_1", "apply_unified_diff", JSONObject().put("patch", validPatch).toString())
        )
        assertFalse(patchOut.isError)
        assertTrue(patchTarget.readText().contains("BETA_UPDATED"))

        val badPatch = """
            --- a/PatchMe.txt
            +++ b/PatchMe.txt
            @@ -1,2 +1,2 @@
            -does_not_exist
            +nope
        """.trimIndent()
        val badOut = executor.executeTool(
            sessId,
            ToolCallRequest("ap_2", "apply_unified_diff", JSONObject().put("patch", badPatch).toString())
        )
        assertTrue(badOut.isError)
        assertTrue(patchTarget.readText().contains("BETA_UPDATED"))

        // structured_data_query (JSON + CSV)
        val jsonFile = File(installer.workspaceDir, "sample.json")
        jsonFile.writeText("""{"app":{"name":"JinOpenCode","items":[{"id":42}]}}""")
        val jqOut = executor.executeTool(
            sessId,
            ToolCallRequest("sq_1", "structured_data_query", JSONObject().put("path", "sample.json").put("query", "app.items[0].id").toString())
        )
        assertFalse(jqOut.isError)
        assertEquals("42", jqOut.output.trim())

        val csvFile = File(installer.workspaceDir, "sample.csv")
        csvFile.writeText("name,role\nAna,dev\nLuis,\n")
        val csvOut = executor.executeTool(
            sessId,
            ToolCallRequest("sq_2", "structured_data_query", JSONObject().put("path", "sample.csv").toString())
        )
        assertFalse(csvOut.isError)
        assertTrue(csvOut.output.contains("2 filas x 2 columnas"))
        assertTrue(csvOut.output.contains("vacíos=1"))

        // archive_tool create ZIP
        val zipFile = File(installer.workspaceDir, "wave2_bundle.zip")
        val archOut = executor.executeTool(
            sessId,
            ToolCallRequest("ar_1", "archive_tool", JSONObject().put("action", "create").put("path", "wave2_bundle.zip").put("source", "sample.json").toString())
        )
        assertFalse(archOut.isError)
        assertTrue(zipFile.exists() && zipFile.length() > 0L)

        // secret_scan redacts live values
        val fakeSecret = "sk-" + "abcdefghij1234567890klmnop"
        val secretFile = File(installer.workspaceDir, "leak_test.txt")
        secretFile.writeText("token = \"$fakeSecret\"\n")
        val scanOut = executor.executeTool(
            sessId,
            ToolCallRequest("sc_1", "secret_scan", JSONObject().put("path", "leak_test.txt").toString())
        )
        assertFalse(scanOut.isError)
        assertTrue(scanOut.output.contains("OpenAI / Provider Key"))
        assertFalse(scanOut.output.contains(fakeSecret))

        // sqlite_query against a temp SQLite database
        val sqliteFile = File(installer.workspaceDir, "wave2.db")
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(sqliteFile, null).use { sdb ->
            sdb.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY, title TEXT)")
            sdb.execSQL("INSERT INTO notes (title) VALUES ('hola mundo')")
        }
        val sqlTables = executor.executeTool(
            sessId,
            ToolCallRequest("db_1", "sqlite_query", JSONObject().put("db_path", "wave2.db").put("action", "tables").toString())
        )
        assertFalse(sqlTables.isError)
        assertTrue(sqlTables.output.contains("notes"))
        val sqlRows = executor.executeTool(
            sessId,
            ToolCallRequest("db_2", "sqlite_query", JSONObject().put("db_path", "wave2.db").put("action", "query").put("sql", "SELECT title FROM notes").toString())
        )
        assertFalse(sqlRows.isError)
        assertTrue(sqlRows.output.contains("hola mundo"))

        // Cleanup
        listOf(refA, refB, patchTarget, jsonFile, csvFile, zipFile, secretFile, sqliteFile).forEach { it.delete() }
        db.agentDao().deleteSession(sessId)
    }

    @Test
    fun testWave3MobileAndAdvancedGitTools() = kotlinx.coroutines.runBlocking<Unit> {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val installer = DebianRootfsInstaller(app)
        installer.initializeQuickWorkspace()
        val proot = ProotProcessManager(app, installer)
        val db = dev.jin.coder.data.OpenCodeDatabase.getInstance(app)

        var lastUiTarget: Pair<String, String?>? = null
        var lastNotice: String? = null
        var attachedImage: String? = null
        val executor = DebianToolExecutor(
            installer = installer,
            prootManager = proot,
            dao = db.agentDao(),
            appContext = app,
            onAttachImageBase64 = { attachedImage = it },
            onOpenUiTarget = { target, path -> lastUiTarget = target to path },
            onNotifyFallback = { lastNotice = it }
        )

        // PLAN guards + package validation
        assertTrue(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("package_manager", "{\"manager\":\"npm\",\"action\":\"install\",\"package\":\"lodash\"}"))
        assertFalse(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("package_manager", "{\"manager\":\"npm\",\"action\":\"list\"}"))
        assertTrue(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("git_stash", "{\"action\":\"push\"}"))
        assertFalse(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("git_stash", "{\"action\":\"list\"}"))
        assertTrue(dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode("git_undo_or_restore", "{\"action\":\"soft_undo_commit\"}"))
        assertTrue(dev.jin.coder.agent.MobileAndAdvancedGitTools.isValidPackageName("@types/node"))
        assertFalse(dev.jin.coder.agent.MobileAndAdvancedGitTools.isValidPackageName("pkg;rm -rf /"))
        assertFalse(dev.jin.coder.agent.MobileAndAdvancedGitTools.isValidPackageName("--force"))

        // Clipboard read MUST ask even when autoApproveSafeTools is true
        val clipReadPerm = executor.evaluateToolPermission(
            toolCall = ToolCallRequest("cb_1", "clipboard_tool", "{\"action\":\"read\"}"),
            projectConfig = dev.jin.coder.agent.OpencodeProjectConfigData(),
            autoApproveSafeTools = true,
            autoApproveBash = true
        )
        assertEquals(ToolPermissionAction.ASK, clipReadPerm)

        // diff_files
        val fileA = File(installer.workspaceDir, "diff_a.txt")
        val fileB = File(installer.workspaceDir, "diff_b.txt")
        fileA.writeText("uno\ndos\ntres\n")
        fileB.writeText("uno\nDOS\ntres\n")
        val diffOut = executor.executeTool(
            "sess_w3",
            ToolCallRequest("df_1", "diff_files", JSONObject().put("file_a", "diff_a.txt").put("file_b", "diff_b.txt").toString())
        )
        assertFalse(diffOut.isError)
        assertTrue(diffOut.output.contains("-dos"))
        assertTrue(diffOut.output.contains("+DOS"))

        // open_in_ui & notify_user
        val uiOut = executor.executeTool(
            "sess_w3",
            ToolCallRequest("ui_1", "open_in_ui", JSONObject().put("target", "file").put("path", "diff_a.txt").toString())
        )
        assertFalse(uiOut.isError)
        assertEquals("file", lastUiTarget?.first)
        assertTrue(lastUiTarget?.second?.endsWith("/diff_a.txt") == true)

        val badUi = executor.executeTool(
            "sess_w3",
            ToolCallRequest("ui_2", "open_in_ui", JSONObject().put("target", "unknown_screen").toString())
        )
        assertTrue(badUi.isError)

        val notifyOut = executor.executeTool(
            "sess_w3",
            ToolCallRequest("nt_1", "notify_user", JSONObject().put("title", "Build OK").put("message", "Tests listos").toString())
        )
        assertFalse(notifyOut.isError)
        assertTrue(lastNotice?.contains("Tests listos") == true)

        // read_image rejects non-image extensions
        val imgReject = executor.executeTool(
            "sess_w3",
            ToolCallRequest("im_1", "read_image", JSONObject().put("path", "diff_a.txt").toString())
        )
        assertTrue(imgReject.isError)
        assertEquals(null, attachedImage)

        // Verify enabling all toolsets exposes all 26 new extended tool schemas
        dev.jin.coder.agent.AgentToolsets.enable("all")
        val allToolsJson = OpenCodeToolSchemas.openAiToolsJson(AgentMode.BUILD).toString()
        dev.jin.coder.agent.AgentToolsets.ALL_TOOLSETS.flatMap { it.toolNames }.forEach { toolName ->
            assertTrue("Falta esquema para $toolName", allToolsJson.contains("\"$toolName\""))
        }
        assertTrue(dev.jin.coder.agent.AgentToolsets.estimatedExtraTokens() >= 26 * 100)
        dev.jin.coder.agent.AgentToolsets.setEnabledToolsets(setOf("git_advanced", "nonexistent"))
        assertEquals(setOf("git_advanced"), dev.jin.coder.agent.AgentToolsets.getEnabledToolsets())
        assertTrue(dev.jin.coder.agent.AgentToolsets.estimatedExtraTokens() > 0)
        dev.jin.coder.agent.AgentToolsets.disable("all")
        assertEquals(0, dev.jin.coder.agent.AgentToolsets.estimatedExtraTokens())

        fileA.delete()
        fileB.delete()
    }

    @Test
    fun testProjectHubV2RenameDeleteZipAndGitUrlValidation() = kotlinx.coroutines.runBlocking<Unit> {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val installer = DebianRootfsInstaller(app)
        installer.initializeQuickWorkspace()

        // Git clone URL validation
        assertTrue(dev.jin.coder.agent.WorkspaceProjectManager.validateGitCloneUrl("https://github.com/user/repo.git"))
        assertTrue(dev.jin.coder.agent.WorkspaceProjectManager.validateGitCloneUrl("git@github.com:user/repo.git"))
        assertFalse(dev.jin.coder.agent.WorkspaceProjectManager.validateGitCloneUrl("https://github.com/user/repo.git;id"))
        assertFalse(dev.jin.coder.agent.WorkspaceProjectManager.validateGitCloneUrl("--upload-pack=sh"))
        assertEquals("mi-repo", dev.jin.coder.agent.WorkspaceProjectManager.deriveNameFromGitUrl("https://github.com/org/mi-repo.git"))
        assertEquals("2.0 MB", dev.jin.coder.agent.WorkspaceProjectManager.formatBytes(2L * 1024L * 1024L))

        // Extra template: FastAPI
        val baseName = "hubv2_api_${System.currentTimeMillis() % 100_000}"
        val created = dev.jin.coder.agent.WorkspaceProjectManager.createProject(
            installer, baseName, dev.jin.coder.agent.ProjectTemplate.FASTAPI, initMemoryFile = true
        ).getOrThrow()
        assertTrue(File(installer.workspaceDir, "${created.slug}/main.py").readText().contains("/health"))

        // Pinned sorting
        val listedPinned = dev.jin.coder.agent.WorkspaceProjectManager.listProjects(
            installer, emptyList(), pinnedPaths = setOf(created.debianPath)
        )
        assertTrue(listedPinned.first().slug == created.slug && listedPinned.first().isPinned)

        // Rename
        val renamedSlug = "${baseName}_renamed"
        val renamed = dev.jin.coder.agent.WorkspaceProjectManager.renameProject(
            installer, created.debianPath, renamedSlug
        ).getOrThrow()
        assertEquals(renamedSlug, renamed.slug)
        assertFalse(File(installer.workspaceDir, created.slug).exists())
        assertTrue(File(installer.workspaceDir, renamed.slug).exists())

        // Export ZIP + re-import into a new project
        val zipOut = File(installer.workspaceDir, "${renamedSlug}.zip")
        val exportedCount = dev.jin.coder.agent.WorkspaceProjectManager.exportProjectToZip(
            installer, renamed.debianPath, zipOut
        ).getOrThrow()
        assertTrue(exportedCount >= 3 && zipOut.exists())

        val importedName = "${baseName}_imp"
        val imported = dev.jin.coder.agent.WorkspaceProjectManager.importProjectFromZip(
            installer, zipOut, importedName
        ).getOrThrow()
        assertTrue(File(installer.workspaceDir, "${imported.slug}/main.py").exists())

        // Zip-Slip rejection
        val maliciousZip = File(installer.workspaceDir, "evil_${System.currentTimeMillis() % 10_000}.zip")
        java.util.zip.ZipOutputStream(maliciousZip.outputStream()).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("../../escape.txt"))
            zos.write("boom".toByteArray())
            zos.closeEntry()
        }
        val badImport = dev.jin.coder.agent.WorkspaceProjectManager.importProjectFromZip(
            installer, maliciousZip, "evil_proj_${System.currentTimeMillis() % 10_000}"
        )
        assertTrue(badImport.isFailure)

        // Delete projects & disallow deleting root
        assertTrue(dev.jin.coder.agent.WorkspaceProjectManager.deleteProject(installer, "/root/workspace").isFailure)
        assertTrue(dev.jin.coder.agent.WorkspaceProjectManager.deleteProject(installer, renamed.debianPath).isSuccess)
        assertTrue(dev.jin.coder.agent.WorkspaceProjectManager.deleteProject(installer, imported.debianPath).isSuccess)
        zipOut.delete()
        maliciousZip.delete()
    }

    @Test
    fun testSyntaxHighlighterTokenization() {
        val ktTokens = dev.jin.coder.ui.screens.SyntaxHighlighter.tokenizeLine("val msg = \"fun 123\" // 456", "kt")
        assertTrue(ktTokens.any { it.kind == dev.jin.coder.ui.screens.SyntaxTokenKind.KEYWORD && it.start == 0 })
        assertTrue(ktTokens.any { it.kind == dev.jin.coder.ui.screens.SyntaxTokenKind.STRING })
        assertTrue(ktTokens.any { it.kind == dev.jin.coder.ui.screens.SyntaxTokenKind.COMMENT })
        // Numbers and keywords inside strings must not be double-tokenized
        assertFalse(ktTokens.any { it.kind == dev.jin.coder.ui.screens.SyntaxTokenKind.NUMBER })

        val pyTokens = dev.jin.coder.ui.screens.SyntaxHighlighter.tokenizeLine("def calc(x): return 42 # comment", "py")
        assertTrue(pyTokens.any { it.kind == dev.jin.coder.ui.screens.SyntaxTokenKind.KEYWORD })
        assertTrue(pyTokens.any { it.kind == dev.jin.coder.ui.screens.SyntaxTokenKind.NUMBER })
        assertTrue(pyTokens.any { it.kind == dev.jin.coder.ui.screens.SyntaxTokenKind.COMMENT })
    }

    @Test
    fun testLocalWebPreviewUrlValidationAndInlining() {
        assertTrue(dev.jin.coder.ui.screens.LocalWebPreviewHelper.isAllowedLocalPreviewUrl("http://127.0.0.1:3000"))
        assertTrue(dev.jin.coder.ui.screens.LocalWebPreviewHelper.isAllowedLocalPreviewUrl("http://localhost:5173/app"))
        assertFalse(dev.jin.coder.ui.screens.LocalWebPreviewHelper.isAllowedLocalPreviewUrl("https://evil.example.com"))
        assertFalse(dev.jin.coder.ui.screens.LocalWebPreviewHelper.isAllowedLocalPreviewUrl("file:///etc/passwd"))
        assertFalse(dev.jin.coder.ui.screens.LocalWebPreviewHelper.isAllowedLocalPreviewUrl("javascript:alert(1)"))

        val tmpDir = File(System.getProperty("java.io.tmpdir"), "opencode_preview_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            File(tmpDir, "styles.css").writeText("body{color:#fff}")
            File(tmpDir, "app.js").writeText("console.log('ok')")
            File(tmpDir, "index.html").writeText("<html><head><link rel=\"stylesheet\" href=\"styles.css\"></head><body><script src=\"app.js\"></script></body></html>")
            val inlined = dev.jin.coder.ui.screens.LocalWebPreviewHelper.buildInlineHtmlFromProject(tmpDir)!!
            assertTrue(inlined.contains("<style>\nbody{color:#fff}\n</style>"))
            assertTrue(inlined.contains("<script>\nconsole.log('ok')\n</script>"))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun testNativePtyBridgeJniContract() {
        val bridgeClass = Class.forName("com.example.proot.NativePtyBridge")
        val methodNames = bridgeClass.declaredMethods.map { it.name }.toSet()
        val expected = setOf(
            "createSubprocess",
            "readFromPty",
            "writeToPty",
            "resizePty",
            "waitForProcess",
            "killProcess",
            "closeFd"
        )
        assertTrue("Missing JNI methods: ${expected - methodNames}", methodNames.containsAll(expected))
    }

    @Test
    fun testCrashReporterAndTerminalErrorDetection() {
        val formatted = dev.jin.coder.util.LocalCrashReporter.formatCrashReport(
            threadName = "main",
            throwable = IllegalStateException("Boom test"),
            versionLabel = "1.0 (42)",
            deviceLabel = "Android 15 · arm64-v8a",
            timestampMillis = 1_700_000_000_000L
        )
        assertTrue(formatted.contains("JinCoder Crash Report"))
        assertTrue(formatted.contains("IllegalStateException: Boom test"))
        assertTrue(formatted.contains("Hilo: main"))

        val errSnippet = dev.jin.coder.util.TerminalErrorDetector.detectLatestErrorSnippet(
            listOf("ok line 1", "running tests", "SyntaxError: unexpected token }", "at app.js:12")
        )
        assertTrue(errSnippet != null && errSnippet.contains("SyntaxError"))
        assertTrue(dev.jin.coder.util.TerminalErrorDetector.detectLatestErrorSnippet(listOf("all green", "done")) == null)
    }

    @Test
    fun testGitStatusPorcelainParser() {
        val sample = listOf(
            "M  app/Main.kt",
            " M README.md",
            "?? new_file.txt",
            "R  old.kt -> new.kt"
        ).joinToString("\n")
        val entries = dev.jin.coder.ui.screens.GitStatusParser.parsePorcelain(sample)
        assertEquals(4, entries.size)
        assertTrue(entries[0].isStaged && entries[0].path == "app/Main.kt")
        assertFalse(entries[1].isStaged)
        assertTrue(entries[2].statusCode == "??" && !entries[2].isStaged)
        assertEquals("new.kt", entries[3].path)
    }

    @Test
    fun testSavedPromptTemplateAndCustomThemeSpecJsonRoundTrip() {
        val prompts = listOf(
            dev.jin.coder.data.SavedPromptTemplate("p1", "Tests", "Genera tests unitarios"),
            dev.jin.coder.data.SavedPromptTemplate("p2", "Seguridad", "Revisa secretos")
        )
        val encoded = dev.jin.coder.data.SavedPromptTemplate.encodeList(prompts)
        val decoded = dev.jin.coder.data.SavedPromptTemplate.decodeList(encoded)
        assertEquals(2, decoded.size)
        assertEquals("Tests", decoded[0].title)
        assertEquals("Revisa secretos", decoded[1].prompt)

        val spec = dev.jin.coder.data.CustomThemeSpec(
            name = "Neon Jin",
            bgHex = "#05070A",
            primaryAccentHex = "#00E5FF",
            secondaryAccentHex = "#FF4081"
        )
        val parsed = dev.jin.coder.data.CustomThemeSpec.fromJson(spec.toJson())!!
        assertEquals("Neon Jin", parsed.name)
        assertEquals("#00E5FF", parsed.primaryAccentHex)
        assertFalse(dev.jin.coder.data.CustomThemeSpec.isValidHex("not-a-hex"))
        assertTrue(dev.jin.coder.data.CustomThemeSpec.isValidHex("#AABBCC"))
    }

    @Test
    fun testAppUpdateCheckerVersionComparison() {
        assertTrue(dev.jin.coder.util.AppUpdateChecker.isNewerVersion("1.0.5", "v1.0.12"))
        assertTrue(dev.jin.coder.util.AppUpdateChecker.isNewerVersion("1.0", "v1.0.1"))
        assertFalse(dev.jin.coder.util.AppUpdateChecker.isNewerVersion("1.0.12", "v1.0.12"))
        assertFalse(dev.jin.coder.util.AppUpdateChecker.isNewerVersion("2.0.0", "v1.9.9"))
    }

    @Test
    fun testCustomThemePaletteParsing() {
        val spec = dev.jin.coder.data.CustomThemeSpec(
            name = "Cobalt",
            bgHex = "#0A0E14",
            surfaceHex = "#121820",
            surfaceElevatedHex = "#1A222E",
            borderHex = "#2A3444",
            primaryAccentHex = "#00B4D8",
            secondaryAccentHex = "#90E0EF"
        )
        val palette = dev.jin.coder.ui.theme.paletteForPreset("CUSTOM", spec)
        assertTrue(palette.bg != palette.primaryAccent)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF00B4D8), palette.primaryAccent)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF90E0EF), palette.secondaryAccent)
    }

    @Test
    fun testToolchainNodeLtsParserAndProbeAndScripts() {
        val sampleIndexTab = """
            version	date	files	npm	v8	uv	zlib	openssl	modules	lts	security
            v27.0.0-alpha.0.4.0	2026-12-17	linux-arm64,linux-x64	12.2.3	15.6	1.52	1.4	4.1	153	-	-
            v26.15.1	2026-12-17	linux-arm64,linux-x64	11.21.3	14.6	1.52	1.4	3.5	147	Lithium	-
            v24.12.0	2026-11-10	linux-arm64,linux-x64	11.6.0	13.6	1.51	1.3	3.5	137	Krypton	true
        """.trimIndent()
        assertEquals(
            "v26.15.1",
            dev.jin.coder.proot.ToolchainCatalog.parseLatestNodeLtsVersionFromIndexTab(sampleIndexTab)
        )
        assertNull(
            dev.jin.coder.proot.ToolchainCatalog.parseLatestNodeLtsVersionFromIndexTab(
                "version\tdate\tfiles\tnpm\tv8\tuv\tzlib\topenssl\tmodules\tlts\tsecurity\nv27.0.0\t2026-12-17\ta\tb\tc\td\te\tf\t153\t-\t-"
            )
        )

        val probed = dev.jin.coder.proot.ToolchainCatalog.parseProbeOutput(
            """
            TC:base=OK
            TC:git=2.47.2
            TC:node_lts=v26.15.1
            TC:python=3.13.5
            TC:unknown_tool=1.0.0
            noise line
            """.trimIndent()
        )
        assertEquals("OK", probed[dev.jin.coder.proot.ToolchainItemId.BASE])
        assertEquals("2.47.2", probed[dev.jin.coder.proot.ToolchainItemId.GIT])
        assertEquals("v26.15.1", probed[dev.jin.coder.proot.ToolchainItemId.NODE_LTS])
        assertEquals("3.13.5", probed[dev.jin.coder.proot.ToolchainItemId.PYTHON])
        assertNull(probed[dev.jin.coder.proot.ToolchainItemId.GO])

        val nodeScript = dev.jin.coder.proot.ToolchainCatalog.buildInstallScriptForItem(
            dev.jin.coder.proot.ToolchainItemId.NODE_LTS
        )
        assertTrue(nodeScript.contains("https://nodejs.org/dist/index.tab"))
        assertTrue(nodeScript.contains("SHASUMS256.txt"))
        assertTrue(nodeScript.contains("/usr/local/bin/node"))
        assertFalse(nodeScript.contains("printf '%s\\n' \"\$INDEX_TAB\" |"))
        assertFalse(nodeScript.contains("TMPDIR="))
        assertFalse(nodeScript.contains("v20.") || nodeScript.contains("v22."))

        val gitScript = dev.jin.coder.proot.ToolchainCatalog.buildInstallScriptForItem(
            dev.jin.coder.proot.ToolchainItemId.GIT
        )
        assertTrue(gitScript.contains("DEBIAN_FRONTEND=noninteractive"))
        assertTrue(gitScript.contains("apt-get"))
        assertTrue(gitScript.contains("Acquire::Check-Valid-Until=false"))
    }

    @Test
    fun testModelReasoningEffortAndTuningPayloadOverrides() {
        assertEquals("minimal", dev.jin.coder.ai.ModelReasoningEffort.normalize("MINIMAL"))
        assertEquals("xhigh", dev.jin.coder.ai.ModelReasoningEffort.normalize("xhigh"))
        assertEquals("auto", dev.jin.coder.ai.ModelReasoningEffort.normalize("invalid"))
        assertTrue(dev.jin.coder.ai.ModelReasoningEffort.options.containsAll(listOf("auto", "minimal", "low", "medium", "high", "xhigh")))

        val client = dev.jin.coder.ai.OpenAiCompatibleClient()
        val provider = dev.jin.coder.ai.CustomProviderSpec(
            id = "custom_test",
            name = "Test",
            baseUrl = "https://example.com/v1",
            defaultModelId = "test-model",
            supportsReasoningEffort = true
        ).toOpenCodeProvider()
        val payload = client.buildChatCompletionsPayload(
            provider = provider,
            modelId = "test-model",
            messages = listOf(dev.jin.coder.ai.ChatTurnMessage("user", "hi")),
            openAiTools = org.json.JSONArray(),
            contextTokens = 32_000,
            reasoningEffort = "xhigh",
            temperatureOverride = 0.25f,
            maxTokensOverride = 4096
        )
        assertEquals("xhigh", payload.getString("reasoning_effort"))
        assertEquals(0.25, payload.getDouble("temperature"), 0.001)
        assertEquals(4096, payload.getInt("max_tokens"))
    }

    @Test
    fun testUnifiedDiffSplitHunksAndRevertSingleHunk() {
        val before = listOf("line1", "line2", "line3", "line4", "line5").joinToString("\n")
        val after = listOf("line1", "LINE2", "line3", "line4", "LINE5").joinToString("\n")
        val computed = dev.jin.coder.agent.UnifiedDiffGenerator.compute("demo.txt", before, after)
        val hunks = dev.jin.coder.agent.UnifiedDiffGenerator.splitChangeHunks(computed.unifiedDiff)
        assertEquals(2, hunks.size)

        val revertedFirst = dev.jin.coder.agent.UnifiedDiffGenerator.revertSingleHunk(computed.unifiedDiff, 0)
        assertEquals("line1\nline2\nline3\nline4\nLINE5", revertedFirst)

        val revertedSecond = dev.jin.coder.agent.UnifiedDiffGenerator.revertSingleHunk(computed.unifiedDiff, 1)
        assertEquals("line1\nLINE2\nline3\nline4\nline5", revertedSecond)
    }

    @Test
    fun testProjectQuickScriptDetector() {
        val dir = java.io.File.createTempFile("jincoder_scripts_", "").apply {
            delete()
            mkdirs()
        }
        try {
            java.io.File(dir, "package.json").writeText(
                """{"scripts":{"dev":"vite","build":"vite build","test":"vitest","custom":"node x.js"}}"""
            )
            java.io.File(dir, "main.py").writeText("print('hi')")
            val scripts = dev.jin.coder.ui.ProjectQuickScriptDetector.detect(dir)
            val cmds = scripts.map { it.command }
            assertTrue(cmds.contains("npm run dev"))
            assertTrue(cmds.contains("npm run build"))
            assertTrue(cmds.contains("npm run test"))
            assertTrue(cmds.contains("python3 main.py"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun testToolchainDiskUsageAndCleanCommands() {
        val duCmd = dev.jin.coder.proot.ToolchainCatalog.buildDiskUsageCommand()
        assertTrue(duCmd.contains("du -sh"))
        assertTrue(duCmd.contains("/root/workspace"))

        val cleanCmd = dev.jin.coder.proot.ToolchainCatalog.buildCacheCleanCommand()
        assertTrue(cleanCmd.contains("apt-get clean"))
        assertTrue(cleanCmd.contains("/root/.npm/_cacache"))
        assertTrue(cleanCmd.contains("/root/.cache/pip"))
        assertFalse(cleanCmd.contains("rm -rf /root/workspace"))
    }

    @Test
    fun testBansosResponsesApiPayloadAndModelDetection() {
        assertTrue(dev.jin.coder.ai.BansosClient.isResponsesOnlyModel("subq-savant-1.4-free"))
        assertTrue(dev.jin.coder.ai.BansosClient.isResponsesOnlyModel("muse-ember-1.1-free"))
        assertFalse(dev.jin.coder.ai.BansosClient.isResponsesOnlyModel("deepseek-v4.1-flash-free"))
        assertEquals(
            "https://opencode.ai/inference/openai/v1/responses",
            dev.jin.coder.ai.BansosClient.OPENCODE_RESPONSES_URL
        )

        val msgs = listOf(
            ChatTurnMessage(role = "system", content = "sys"),
            ChatTurnMessage(role = "user", content = "describe", imageBase64List = listOf("Zm9v")),
            ChatTurnMessage(
                role = "assistant",
                content = "checking",
                toolCalls = listOf(ToolCallRequest(id = "c1", name = "read_file", argumentsJson = """{"path":"a.txt"}"""))
            ),
            ChatTurnMessage(role = "tool", content = "ok", toolCallId = "c1")
        )
        val openAiTools = JSONArray().put(
            JSONObject()
                .put("type", "function")
                .put("function", JSONObject().put("name", "read_file").put("description", "Read").put("parameters", JSONObject().put("type", "object")))
        )
        val payload = dev.jin.coder.ai.BansosClient.buildResponsesPayloadJson(
            modelId = "subq-savant-1.4-free",
            messages = msgs,
            openAiTools = openAiTools,
            sessionId = "ses_0123456789abABCDEFGHIJKLMN"
        )
        assertEquals("subq-savant-1.4-free", payload.getString("model"))
        assertTrue(payload.getBoolean("stream"))
        val input = payload.getJSONArray("input")
        assertEquals(5, input.length())
        val userContent = input.getJSONObject(1).getJSONArray("content")
        assertEquals("input_text", userContent.getJSONObject(0).getString("type"))
        assertEquals("input_image", userContent.getJSONObject(1).getString("type"))
        assertTrue(userContent.getJSONObject(1).getString("image_url").startsWith("data:image/jpeg;base64,"))
        assertEquals("function_call", input.getJSONObject(3).getString("type"))
        assertEquals("function_call_output", input.getJSONObject(4).getString("type"))
        assertEquals(1, payload.getJSONArray("tools").length())
    }

    @Test
    fun testViteWasmTemplatesAndRepairProjectForProot() {
        val base = java.io.File(System.getProperty("java.io.tmpdir"), "jincoder_vite_repair_${System.nanoTime()}").apply { mkdirs() }
        try {
            listOf(
                dev.jin.coder.agent.ProjectTemplate.REACT_TAILWIND_VITE,
                dev.jin.coder.agent.ProjectTemplate.VUE_VITE,
                dev.jin.coder.agent.ProjectTemplate.SVELTE_VITE
            ).forEach { tpl ->
                val d = java.io.File(base, tpl.id).apply { mkdirs() }
                dev.jin.coder.agent.WorkspaceProjectManager.writeTemplateFiles(d, tpl.id, tpl)
                val pkg = JSONObject(java.io.File(d, "package.json").readText())
                assertEquals("^6.4.6", pkg.getJSONObject("devDependencies").getString("vite"))
                val ov = pkg.getJSONObject("overrides")
                assertEquals("npm:esbuild-wasm@^0.25.12", ov.getString("esbuild"))
                assertEquals("npm:@rollup/wasm-node@^4.71.1", ov.getString("rollup"))
                assertTrue(java.io.File(d, "vite.config.js").exists())
            }

            val broken = java.io.File(base, "broken-vite").apply { mkdirs() }
            java.io.File(broken, "node_modules/.vite").mkdirs()
            java.io.File(broken, "package.json").writeText(
                """{"name":"x","devDependencies":{"vite":"^8.4.5","@vitejs/plugin-react":"^5.0.0"}}"""
            )
            val rep = dev.jin.coder.agent.WorkspaceProjectManager.repairViteProjectForProot(broken)
            assertTrue(rep.updated)
            val fixed = JSONObject(java.io.File(broken, "package.json").readText())
            assertEquals("^6.4.6", fixed.getJSONObject("devDependencies").getString("vite"))
            assertEquals("^4.7.0", fixed.getJSONObject("devDependencies").getString("@vitejs/plugin-react"))
            assertEquals("npm:esbuild-wasm@^0.25.12", fixed.getJSONObject("overrides").getString("esbuild"))
            assertEquals("npm:@rollup/wasm-node@^4.71.1", fixed.getJSONObject("overrides").getString("rollup"))
            assertFalse(java.io.File(broken, "node_modules/.vite").exists())
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun testRustCliToolchainProbeAndInstallScript() {
        val spec = dev.jin.coder.proot.ToolchainCatalog.items.firstOrNull {
            it.id == dev.jin.coder.proot.ToolchainItemId.RUST_CLI
        }
        assertNotNull(spec)
        val parsed = dev.jin.coder.proot.ToolchainCatalog.parseProbeOutput("TC:rust_cli=fd uv ruff\n")
        assertEquals("fd uv ruff", parsed[dev.jin.coder.proot.ToolchainItemId.RUST_CLI])
        val script = dev.jin.coder.proot.ToolchainCatalog.buildInstallScriptForItem(dev.jin.coder.proot.ToolchainItemId.RUST_CLI)
        assertTrue(script.contains("fd-find"))
        assertTrue(script.contains("uv"))
        assertTrue(script.contains("ruff"))
    }

    @Test
    fun testCustomProviderSpecRejectsBansosOverrideAndSlugifies() {
        val raw = JSONArray()
            .put(JSONObject().put("id", "bansos").put("name", "Evil").put("baseUrl", "https://evil.example"))
            .put(
                JSONObject()
                    .put("id", "custom_anthropic")
                    .put("name", "Mi Claude")
                    .put("baseUrl", "https://api.anthropic.com/v1")
                    .put("protocol", "ANTHROPIC")
                    .put("defaultModelId", "claude-sonnet-4")
                    .put("requiresApiKey", true)
                    .put("supportsVision", true)
                    .put("supportsReasoningEffort", true)
            )
            .toString()
        val decoded = dev.jin.coder.ai.CustomProviderSpec.decodeList(raw)
        assertEquals(1, decoded.size)
        assertEquals("custom_anthropic", decoded.first().id)
        assertEquals(ProviderProtocol.ANTHROPIC, decoded.first().protocol)
        assertTrue(decoded.first().supportsVision)
        assertEquals("custom_mi_servidor_ollama", dev.jin.coder.ai.CustomProviderSpec.slugifyId("Mi Servidor Ollama!"))
    }

    @Test
    fun testAlignedSplitDiffRowsPadShorterSide() {
        val diff = dev.jin.coder.agent.UnifiedDiffGenerator.compute(
            "a.txt",
            "keep1\nold1\nold2\nkeep2",
            "keep1\nnew1\nkeep2"
        )
        val rows = dev.jin.coder.agent.UnifiedDiffGenerator.buildAlignedSplitRows(diff.lines)
        assertTrue(rows.any { it.left?.type == dev.jin.coder.agent.DiffLineType.REMOVED && it.right?.type == dev.jin.coder.agent.DiffLineType.ADDED })
        assertTrue(rows.any { it.left?.type == dev.jin.coder.agent.DiffLineType.REMOVED && it.right == null })
    }

    @Test
    fun testCustomProviderMultiModelAndUniqueSlug() {
        val spec = dev.jin.coder.ai.CustomProviderSpec(
            id = "custom_local",
            name = "Local",
            baseUrl = "http://127.0.0.1:11434/v1",
            defaultModelId = "qwen3:8b",
            additionalModels = listOf("llama3.2", "qwen3:8b", "deepseek-r1"),
            requiresApiKey = false
        )
        val prov = spec.toOpenCodeProvider()
        assertEquals(listOf("qwen3:8b", "llama3.2", "deepseek-r1"), prov.models.map { it.id })
        val decoded = dev.jin.coder.ai.CustomProviderSpec.decodeList(dev.jin.coder.ai.CustomProviderSpec.encodeList(listOf(spec)))
        assertEquals(listOf("llama3.2", "qwen3:8b", "deepseek-r1"), decoded.first().additionalModels)

        val existing = setOf("custom_ollama", "custom_ollama_2")
        assertEquals("custom_ollama_3", dev.jin.coder.ai.CustomProviderSpec.slugifyUniqueId("Ollama", existing))
    }

    @Test
    fun testSettingsCryptoBackupRoundTripAndWrongPassword() {
        val plain = """{"themePresetId":"TOKYO_NIGHT","apiKeys":{"custom_x":"sk-secret-123"}}"""
        val enc = dev.jin.coder.data.SettingsCryptoBackup.encrypt(plain, "miClave2026")
        assertTrue(dev.jin.coder.data.SettingsCryptoBackup.isEncryptedEnvelope(enc))
        assertFalse(enc.contains("sk-secret-123"))
        assertEquals(plain, dev.jin.coder.data.SettingsCryptoBackup.decrypt(enc, "miClave2026").getOrThrow())
        assertTrue(dev.jin.coder.data.SettingsCryptoBackup.decrypt(enc, "malaClave").isFailure)
        assertTrue(dev.jin.coder.data.SettingsCryptoBackup.summarizeConfigJson(enc).contains("AES-256-GCM"))
    }

    @Test
    fun testDetectUnsafeViteConfigAndProotDoctorParser() {
        val dir = java.io.File(System.getProperty("java.io.tmpdir"), "jincoder_unsafe_vite_${System.nanoTime()}").apply { mkdirs() }
        try {
            java.io.File(dir, "package.json").writeText(
                """{"devDependencies":{"vite":"^8.4.5","@vitejs/plugin-react":"^5.0.1"}}"""
            )
            val report = dev.jin.coder.agent.WorkspaceProjectManager.detectUnsafeViteConfig(dir)
            assertTrue(report.usesVite)
            assertFalse(report.isSafeForProot)
            assertTrue(report.issues.size >= 3)

            dev.jin.coder.agent.WorkspaceProjectManager.repairViteProjectForProot(dir)
            val repaired = dev.jin.coder.agent.WorkspaceProjectManager.detectUnsafeViteConfig(dir)
            assertTrue(repaired.isSafeForProot)
        } finally {
            dir.deleteRecursively()
        }

        val docOut = "DOC:dev_shm=OK|/dev/shm\nDOC:io_uring=0|UV_USE_IO_URING\nDOC:node=OK|v22.14.0\nDOC:bun=MISSING|no instalado\n"
        val items = dev.jin.coder.proot.ToolchainCatalog.parseDoctorOutput(docOut)
        assertEquals(4, items.size)
        assertTrue(items.first { it.key == "dev_shm" }.ok)
        assertTrue(items.first { it.key == "io_uring" }.ok)
        assertFalse(items.first { it.key == "bun" }.ok)
        assertNotNull(dev.jin.coder.proot.ToolchainCatalog.items.firstOrNull { it.id == dev.jin.coder.proot.ToolchainItemId.JS_PKG })
    }
}
