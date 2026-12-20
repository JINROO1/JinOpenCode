package dev.jin.coder.agent

import dev.jin.coder.ai.AiRepository
import dev.jin.coder.ai.AiStreamEvent
import dev.jin.coder.ai.ChatTurnMessage
import dev.jin.coder.ai.McpDiscoveredTool
import dev.jin.coder.ai.McpServerConfig
import dev.jin.coder.ai.OpenCodeProvider
import dev.jin.coder.ai.ProviderCatalog
import dev.jin.coder.ai.ToolCallRequest
import dev.jin.coder.data.AgentMode
import org.json.JSONObject

private data class ResolvedModelTarget(
    val provider: OpenCodeProvider,
    val modelId: String,
    val apiKey: String?,
    val baseUrl: String?
)

class SubagentExecutor(
    private val aiRepository: AiRepository,
    private val toolExecutor: DebianToolExecutor
) {
    suspend fun runSubagent(
        sessionId: String,
        toolCall: ToolCallRequest,
        provider: OpenCodeProvider,
        modelId: String,
        apiKey: String?,
        customBaseUrl: String?,
        mcpServers: List<McpServerConfig>,
        mcpTools: List<McpDiscoveredTool>,
        pluginTools: List<PluginDiscoveredTool> = emptyList(),
        projectConfig: OpencodeProjectConfigData = OpencodeProjectConfigData(),
        projectPathDebian: String = "/root/workspace",
        allApiKeys: Map<String, String> = emptyMap(),
        allCustomBaseUrls: Map<String, String> = emptyMap(),
        onBeforeTool: (suspend (toolCall: ToolCallRequest) -> BeforeToolHookResult)? = null,
        onAuthorizeTool: (suspend (toolCall: ToolCallRequest, subMode: AgentMode, disabledTools: Set<String>) -> ToolPermissionAction)? = null,
        onProgressBanner: (String) -> Unit
    ): ToolExecutionOutcome {
        val args = runCatching { JSONObject(toolCall.argumentsJson) }.getOrDefault(JSONObject())
        val subagentType = args.optString("subagent_type", "explore").lowercase()
        val description = args.optString("description").ifBlank { "Subtarea $subagentType" }
        val prompt = args.optString("prompt").trim()
        if (prompt.isEmpty()) {
            return ToolExecutionOutcome(
                output = "Falta parámetro prompt para lanzar el subagente.",
                isError = true,
                summaryLabel = "task error"
            )
        }

        val customSpec = projectConfig.customAgents.firstOrNull {
            it.name.equals(subagentType, ignoreCase = true) && it.mode != "primary"
        }
        val subMode = customSpec?.agentModeHint?.let { hint ->
            runCatching { AgentMode.valueOf(hint.uppercase()) }.getOrNull()
        } ?: when {
            subagentType == "explore" -> AgentMode.PLAN
            customSpec?.mode == "plan" || customSpec?.mode == "readonly" -> AgentMode.PLAN
            else -> AgentMode.BUILD
        }
        val effectiveDisabledTools = projectConfig.disabledTools + (customSpec?.disabledTools ?: emptySet())
        val (effectiveProvider, effectiveModelId, effectiveApiKey, effectiveBaseUrl) = resolveModelSpec(
            spec = customSpec?.model,
            defaultProvider = provider,
            defaultModelId = modelId,
            defaultApiKey = apiKey,
            defaultBaseUrl = customBaseUrl,
            allApiKeys = allApiKeys,
            allCustomBaseUrls = allCustomBaseUrls
        )
        val maxSteps = customSpec?.maxSteps ?: 5

        val subHistory = mutableListOf(
            ChatTurnMessage(
                role = "system",
                content = buildString {
                    appendLine("Eres un subagente aislado de OpenCode ($subagentType) trabajando en $projectPathDebian.")
                    appendLine("Tarea asignada: $description")
                    val customPrompt = customSpec?.prompt
                    if (!customPrompt.isNullOrBlank()) {
                        appendLine("\n--- Instrucciones del subagente ($subagentType) ---")
                        appendLine(customPrompt)
                    }
                    appendLine(
                        if (subMode == AgentMode.PLAN) {
                            "Modo solo lectura: inspecciona archivos y responde con hallazgos precisos."
                        } else {
                            "Ejecuta los pasos necesarios y devuelve un resumen conciso de resultados."
                        }
                    )
                }
            ),
            ChatTurnMessage(role = "user", content = prompt)
        )

        val traceSummaries = mutableListOf<String>()
        val modifiedFiles = mutableListOf<String>()
        var lastDiffRecord: dev.jin.coder.data.DiffRecordEntity? = null
        var finalReport = ""
        var step = 0

        while (step < maxSteps) {
            step++
            onProgressBanner("Subagente ($subagentType) · paso $step/$maxSteps...")

            var completed: AiStreamEvent.Completed? = null
            var errorMsg: String? = null

            val effectiveResolved = ProviderCatalog.resolveModel(
                providerId = effectiveProvider.id,
                modelId = effectiveModelId
            )

            aiRepository.streamTurn(
                provider = effectiveProvider,
                modelId = effectiveModelId,
                apiKey = effectiveApiKey,
                customBaseUrl = effectiveBaseUrl,
                mode = subMode,
                messages = subHistory,
                mcpTools = mcpTools,
                pluginTools = pluginTools,
                allowSubagents = false,
                disabledTools = effectiveDisabledTools,
                contextTokens = effectiveResolved.contextTokens,
                maxOutputTokens = effectiveResolved.maxOutputTokens,
                sessionId = sessionId,
                usesResponsesApi = effectiveResolved.usesResponsesApi,
                modelApiBaseUrl = effectiveResolved.apiBaseUrl
            ).collect { event ->
                when (event) {
                    is AiStreamEvent.TextDelta, is AiStreamEvent.ReasoningSummaryDelta -> Unit
                    is AiStreamEvent.Completed -> completed = event
                    is AiStreamEvent.Error -> errorMsg = event.message
                }
            }

            if (errorMsg != null) {
                return ToolExecutionOutcome(
                    output = "Error en subagente ($subagentType): $errorMsg",
                    isError = true,
                    summaryLabel = "task:$subagentType error"
                )
            }

            val done = completed ?: break
            if (done.toolCalls.isEmpty()) {
                finalReport = done.fullText
                break
            }

            subHistory.add(
                ChatTurnMessage(
                    role = "assistant",
                    content = done.fullText,
                    toolCalls = done.toolCalls
                )
            )

            for (subTc in done.toolCalls) {
                val blockedBySubMode = effectiveDisabledTools.any { it.equals(subTc.name, ignoreCase = true) } ||
                    (subMode == AgentMode.PLAN && (
                        AgentToolsets.isBlockedInPlanMode(subTc.name, subTc.argumentsJson) ||
                            pluginTools.any { it.toolName.equals(subTc.name, ignoreCase = true) && !it.readOnly } ||
                            mcpTools.any { it.qualifiedName.equals(subTc.name, ignoreCase = true) && !it.readOnly }
                        ))

                val subOutcome = when {
                    subTc.name == "task" -> ToolExecutionOutcome(
                        output = "No se permite recursión de subagentes desde otro subagente.",
                        isError = true,
                        summaryLabel = "task bloqueado"
                    )
                    blockedBySubMode -> ToolExecutionOutcome(
                        output = "Herramienta '${subTc.name}' bloqueada en subagente '$subagentType' (modo $subMode).",
                        isError = true,
                        summaryLabel = "${subTc.name} bloqueado (modo)"
                    )
                    else -> {
                        val beforeHook = try {
                            onBeforeTool?.invoke(subTc) ?: BeforeToolHookResult()
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            BeforeToolHookResult(
                                blockedReason = "Error en hook plugin antes de ${subTc.name}: ${error.localizedMessage ?: error.javaClass.simpleName}."
                            )
                        }
                        if (beforeHook.blockedReason != null) {
                            ToolExecutionOutcome(
                                output = beforeHook.blockedReason,
                                isError = true,
                                summaryLabel = "${subTc.name} bloqueado (plugin)"
                            )
                        } else {
                            val effectiveSubTc = if (!beforeHook.updatedArgsJson.isNullOrBlank()) {
                                subTc.copy(argumentsJson = beforeHook.updatedArgsJson)
                            } else subTc
                            val trustedReadOnly = pluginTools.filter { it.readOnly }.map { it.toolName }.toSet() +
                                mcpTools.filter { it.readOnly }.map { it.qualifiedName }.toSet()
                            val permAction = if (onAuthorizeTool != null) {
                                onAuthorizeTool(effectiveSubTc, subMode, effectiveDisabledTools)
                            } else {
                                toolExecutor.evaluateToolPermission(
                                    toolCall = effectiveSubTc,
                                    projectConfig = projectConfig,
                                    autoApproveSafeTools = true,
                                    autoApproveBash = false,
                                    trustedReadOnlyToolNames = trustedReadOnly
                                )
                            }
                            if (permAction != ToolPermissionAction.ALLOW) {
                                ToolExecutionOutcome(
                                    output = "Herramienta '${effectiveSubTc.name}' denegada por permisos en subagente '$subagentType'.",
                                    isError = true,
                                    summaryLabel = "${effectiveSubTc.name} denegado (permiso)"
                                )
                            } else {
                                onProgressBanner("Subagente ($subagentType): ${effectiveSubTc.name}...")
                                toolExecutor.executeTool(
                                    sessionId = sessionId,
                                    toolCall = effectiveSubTc,
                                    mcpServers = mcpServers,
                                    mcpTools = mcpTools,
                                    pluginTools = pluginTools,
                                    projectConfig = projectConfig,
                                    projectPathDebian = projectPathDebian
                                )
                            }
                        }
                    }
                }
                if (subOutcome.diffRecord != null) {
                    lastDiffRecord = subOutcome.diffRecord
                    modifiedFiles.add(subOutcome.diffRecord.filePath)
                }
                traceSummaries.add("${subTc.name} -> ${subOutcome.summaryLabel}")
                subHistory.add(
                    ChatTurnMessage(
                        role = "tool",
                        content = subOutcome.output,
                        toolCallId = subTc.id,
                        toolName = subTc.name
                    )
                )
            }
        }

        val combinedOutput = buildString {
            appendLine("[Subagente $subagentType: $description]")
            if (modifiedFiles.isNotEmpty()) {
                appendLine("Archivos modificados (${modifiedFiles.distinct().size}): ${modifiedFiles.distinct().joinToString(", ")}")
            }
            if (traceSummaries.isNotEmpty()) {
                appendLine("Acciones: ${traceSummaries.joinToString(" | ")}")
            }
            appendLine()
            append(finalReport.ifBlank { "Subagente finalizó los pasos solicitados." })
        }.trim()

        return ToolExecutionOutcome(
            output = combinedOutput,
            isError = false,
            diffRecord = lastDiffRecord,
            summaryLabel = "task:$subagentType ($description)"
        )
    }

    private fun resolveModelSpec(
        spec: String?,
        defaultProvider: OpenCodeProvider,
        defaultModelId: String,
        defaultApiKey: String?,
        defaultBaseUrl: String?,
        allApiKeys: Map<String, String>,
        allCustomBaseUrls: Map<String, String>
    ): ResolvedModelTarget {
        val clean = spec?.trim()?.takeIf { it.isNotBlank() }
            ?: return ResolvedModelTarget(defaultProvider, defaultModelId, defaultApiKey, defaultBaseUrl)
        if ("/" in clean) {
            val rawProv = clean.substringBefore("/").lowercase()
            val rawModel = clean.substringAfter("/")
            val mappedProvId = when (rawProv) {
                "opencode" -> "opencode_zen"
                "github-copilot" -> "github_copilot"
                "github-models" -> "github_models"
                "custom" -> "custom_openai"
                else -> rawProv
            }
            val matchedProv = ProviderCatalog.defaultProviders.firstOrNull { it.id == mappedProvId }
            if (matchedProv != null && rawModel.isNotBlank()) {
                return ResolvedModelTarget(
                    provider = matchedProv,
                    modelId = rawModel,
                    apiKey = allApiKeys[matchedProv.id] ?: if (matchedProv.id == defaultProvider.id) defaultApiKey else null,
                    baseUrl = allCustomBaseUrls[matchedProv.id] ?: if (matchedProv.id == defaultProvider.id) defaultBaseUrl else null
                )
            }
        }
        return ResolvedModelTarget(defaultProvider, clean, defaultApiKey, defaultBaseUrl)
    }
}
