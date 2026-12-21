package dev.jin.coder.ui.screens

import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import dev.jin.coder.agent.AgentTodoItem
import dev.jin.coder.agent.CustomAgentSpec
import dev.jin.coder.agent.CustomSlashCommand
import dev.jin.coder.agent.ToolCallSerialization
import dev.jin.coder.agent.ToolCallUiRecord
import dev.jin.coder.agent.WorkspaceFileEntry
import dev.jin.coder.data.AgentMode
import dev.jin.coder.data.MessageEntity
import dev.jin.coder.data.MessageRole
import dev.jin.coder.egress.PendingRateLimitRotation
import dev.jin.coder.ui.PendingAgentQuestion
import dev.jin.coder.ui.PendingPermissionPrompt
import dev.jin.coder.ui.PermissionDecision
import dev.jin.coder.ui.theme.JetBrainsMonoFamily
import dev.jin.coder.ui.theme.LocalOpenCodePalette
import dev.jin.coder.ui.theme.OpenCodeAmber
import dev.jin.coder.ui.theme.OpenCodePlanBlue
import dev.jin.coder.ui.theme.StatusError
import dev.jin.coder.ui.theme.StatusSuccess
import dev.jin.coder.ui.theme.StatusWarning
import dev.jin.coder.ui.theme.TextMuted
import dev.jin.coder.ui.theme.TextPrimary
import dev.jin.coder.ui.theme.TextSecondary

@Composable
fun AgentChatPane(
    messages: List<MessageEntity>,
    todos: List<AgentTodoItem> = emptyList(),
    customCommands: List<CustomSlashCommand> = emptyList(),
    customAgents: List<CustomAgentSpec> = emptyList(),
    activePrimaryAgentName: String? = null,
    workspaceFiles: List<WorkspaceFileEntry> = emptyList(),
    attachedImagesBase64: List<String> = emptyList(),
    mode: AgentMode,
    modeLabel: String = mode.name,
    activeModelLabel: String,
    reasoningEffort: String = "auto",
    supportsReasoningEffort: Boolean = true,
    temperatureOverride: Float? = null,
    maxTokensOverride: Int? = null,
    contextWindowTokens: Int = 128_000,
    maxOutputTokens: Int = 16_384,
    providerReportedTokens: Int? = null,
    providerInputTokens: Int? = null,
    providerOutputTokens: Int? = null,
    providerLatencyMillis: Long? = null,
    isGenerating: Boolean,
    streamingText: String,
    streamingReasoningSummary: String = "",
    activeToolBanner: String?,
    pendingPermission: PendingPermissionPrompt?,
    pendingQuestion: PendingAgentQuestion? = null,
    pendingRateLimitRotation: PendingRateLimitRotation? = null,
    errorMessage: String?,
    onSendPrompt: (String) -> Unit,
    onStopGeneration: () -> Unit,
    onResolvePermission: (PermissionDecision) -> Unit,
    onResolveQuestion: (String) -> Unit = {},
    onResolveRateLimitRotation: (Boolean) -> Unit = {},
    onAttachImageUri: (Uri) -> Unit = {},
    onRemoveAttachedImage: (Int) -> Unit = {},
    onForkUpToMessage: (String) -> Unit = {},
    onRetryLastPrompt: () -> Unit = {},
    onEditAndResendMessage: ((String, String) -> Unit)? = null,
    onSelectReasoningEffort: ((String) -> Unit)? = null,
    onSaveModelTuning: ((Float?, Int?) -> Unit)? = null,
    onOpenDiffs: () -> Unit = {},
    onOpenWorkspaceFile: (WorkspaceFileEntry) -> Unit = {},
    onSelectPrimaryAgent: (String?) -> Unit = {},
    onDismissError: () -> Unit,
    onResetAntiLoopAndRotate: () -> Unit = {},
    onSwitchToProxyAndRotate: () -> Unit = {},
    onOpenDebianTab: () -> Unit,
    onOpenProvidersTab: () -> Unit,
    activeProjectLabel: String? = null,
    onReturnToProjectHub: (() -> Unit)? = null,
    enabledToolsets: Set<String> = emptySet(),
    autoInjectMemory: Boolean = true,
    toolMetrics: List<dev.jin.coder.ui.ToolMetricEntry> = emptyList(),
    onToggleToolset: ((String, Boolean) -> Unit)? = null,
    onSetAllToolsets: ((Boolean) -> Unit)? = null,
    onToggleAutoInjectMemory: ((Boolean) -> Unit)? = null,
    onClearToolMetrics: (() -> Unit)? = null,
    queuedPrompts: List<String> = emptyList(),
    onEnqueuePrompt: ((String) -> Unit)? = null,
    onRemoveQueuedPrompt: ((Int) -> Unit)? = null,
    savedPrompts: List<dev.jin.coder.data.SavedPromptTemplate> = emptyList(),
    customSystemPrompt: String = "",
    autoCompactEnabled: Boolean = true,
    autoCompactThresholdPercent: Int = 80,
    onSavePromptTemplate: ((title: String, prompt: String) -> Unit)? = null,
    onDeletePromptTemplate: ((id: String) -> Unit)? = null,
    onSaveCustomSystemPrompt: ((String) -> Unit)? = null,
    onSaveAutoCompact: ((enabled: Boolean, thresholdPercent: Int) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var inputText by rememberSaveable { mutableStateOf("") }
    var conversationQuery by rememberSaveable { mutableStateOf("") }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var showToolsetsDialog by rememberSaveable { mutableStateOf(false) }
    var showMetricsDialog by rememberSaveable { mutableStateOf(false) }
    var showPromptsDialog by rememberSaveable { mutableStateOf(false) }
    var showQuickCommands by rememberSaveable { mutableStateOf(false) }
    var showModelTuningDialog by rememberSaveable { mutableStateOf(false) }
    var editingMessageId by remember { mutableStateOf<String?>(null) }
    var editingMessageDraft by remember { mutableStateOf("") }
    var newPromptTitle by rememberSaveable { mutableStateOf("") }
    var newPromptBody by rememberSaveable { mutableStateOf("") }
    var sysPromptDraft by rememberSaveable(customSystemPrompt) { mutableStateOf(customSystemPrompt) }
    var voiceErrorNotice by remember { mutableStateOf<String?>(null) }
    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (spoken.isNotEmpty()) {
                inputText = if (inputText.isBlank()) spoken else "$inputText $spoken"
            }
        }
    }
    var selectedQuickActions by rememberSaveable { mutableStateOf(listOf("/help", "/compact", "/undo", "/fork")) }
    var quickActionsMenuExpanded by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val listCoroutineScope = rememberCoroutineScope()
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onAttachImageUri(uri)
        }
    }

    var followLatest by rememberSaveable { mutableStateOf(true) }
    val isNearBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount == 0 || lastVisible >= info.totalItemsCount - 2
        }
    }
    LaunchedEffect(messages.firstOrNull()?.id) {
        followLatest = true
        if (conversationQuery.isBlank()) {
            val lastIndex = (messages.size + (if (isGenerating) 1 else 0) - 1).coerceAtLeast(0)
            listState.scrollToItem(lastIndex)
        }
    }
    LaunchedEffect(isNearBottom) {
        if (listState.isScrollInProgress) followLatest = isNearBottom
    }
    LaunchedEffect(messages.size, isGenerating) {
        if (followLatest && conversationQuery.isBlank()) {
            val lastIndex = (messages.size + (if (isGenerating) 1 else 0) - 1).coerceAtLeast(0)
            listState.scrollToItem(lastIndex)
        }
    }
    LaunchedEffect(streamingText.length / 48, streamingReasoningSummary.length / 64) {
        if (isGenerating && followLatest && conversationQuery.isBlank()) {
            val lastIndex = (messages.size + 1 - 1).coerceAtLeast(0)
            listState.scrollToItem(lastIndex)
        }
    }

    val palette = LocalOpenCodePalette.current
    val persistedHistoryTokens = remember(messages) {
        messages.sumOf { message ->
            val contentTokens = (message.content.length / 4) + 24
            val imageTokens = ToolCallSerialization.decodeAttachments(message.attachmentsJson).size * 512
            val toolTokens = if (message.role == MessageRole.ASSISTANT.name && message.toolCallsJson.isNotBlank()) {
                ToolCallSerialization.decode(message.toolCallsJson)
                    .sumOf { ToolCallSerialization.estimateOutputContextTokens(it.output) }
            } else 0
            contentTokens + imageTokens + toolTokens
        }
    }
    val estimatedHistoryTokens = persistedHistoryTokens + (streamingText.length / 4)
    val usableContextTokens = (contextWindowTokens - maxOutputTokens).coerceAtLeast(16_000)
    val contextUsagePercent = ((estimatedHistoryTokens.toFloat() / usableContextTokens) * 100)
        .toInt().coerceIn(0, 100)
    val latestConversationMessageId = messages.lastOrNull { it.role != MessageRole.SYSTEM.name }?.id
    val visibleMessages = remember(messages, conversationQuery) {
        val query = conversationQuery.trim()
        if (query.isEmpty()) messages else messages.filter { message ->
            listOf(message.content, message.toolCallsJson, message.reasoningSummary)
                .any { it.contains(query, ignoreCase = true) }
        }
    }
    val currentErrorMatches = !errorMessage.isNullOrBlank() && conversationQuery.isNotBlank() &&
        errorMessage.contains(conversationQuery.trim(), ignoreCase = true)
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bg)
    ) {
        if (searchOpen) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = conversationQuery,
                    onValueChange = { conversationQuery = it },
                    modifier = Modifier.weight(1f).testTag("conversation_search"),
                    singleLine = true,
                    placeholder = { Text("Buscar en la conversación…") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = if (conversationQuery.isNotEmpty()) ({
                        IconButton(onClick = { conversationQuery = "" }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.Clear, contentDescription = "Limpiar búsqueda", modifier = Modifier.size(16.dp))
                        }
                    }) else null
                )
                Text(
                    "${visibleMessages.size + if (currentErrorMatches) 1 else 0}/${messages.size + if (conversationQuery.isNotBlank() && !errorMessage.isNullOrBlank()) 1 else 0}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                IconButton(
                    onClick = { searchOpen = false; conversationQuery = "" },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Cerrar búsqueda", tint = TextSecondary, modifier = Modifier.size(18.dp))
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag("agent_context_status"),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onReturnToProjectHub != null) {
                    Surface(
                        color = palette.surfaceElevated,
                        border = BorderStroke(1.dp, palette.border),
                        shape = RoundedCornerShape(7.dp),
                        modifier = Modifier
                            .testTag("agent_switch_project_button")
                            .clickable { onReturnToProjectHub() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.Folder,
                                contentDescription = null,
                                tint = palette.primaryAccent,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = activeProjectLabel?.takeIf { it.isNotBlank() } ?: "Proyectos",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 110.dp)
                            )
                        }
                    }
                }
                ContextStatusPill(
                    activeModelLabel,
                    palette.primaryAccent,
                    palette.primaryContainer,
                    maxWidth = 155.dp,
                    onClick = onOpenProvidersTab
                )
                ContextStatusPill(
                    if (supportsReasoningEffort) "Esfuerzo ${reasoningEffort.uppercase()}" else "${reasoningEffort.uppercase()}*",
                    if (reasoningEffort != "auto") palette.primaryAccent else TextSecondary,
                    if (reasoningEffort != "auto") palette.primaryContainer else palette.surfaceElevated,
                    onClick = { showModelTuningDialog = true }
                )
                if (temperatureOverride != null) {
                    ContextStatusPill(
                        "T=${"%.2f".format(temperatureOverride)}",
                        palette.secondaryAccent,
                        palette.secondaryContainer,
                        onClick = { showModelTuningDialog = true }
                    )
                }
                if (maxTokensOverride != null) {
                    ContextStatusPill(
                        "Max ${formatCompactTokenCount(maxTokensOverride)}",
                        TextSecondary,
                        palette.surfaceElevated,
                        onClick = { showModelTuningDialog = true }
                    )
                }
                if (onToggleToolset != null) {
                    val activeCount = enabledToolsets.size
                    val estTokens = dev.jin.coder.agent.AgentToolsets.estimatedExtraTokens(enabledToolsets)
                    Surface(
                        color = if (activeCount > 0) palette.primaryContainer else palette.surfaceElevated,
                        border = BorderStroke(1.dp, if (activeCount > 0) palette.primaryAccent.copy(alpha = 0.45f) else palette.border),
                        shape = RoundedCornerShape(7.dp),
                        modifier = Modifier
                            .testTag("agent_toolsets_button")
                            .clickable { showToolsetsDialog = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                Icons.Default.Tune,
                                contentDescription = "Toolsets",
                                tint = if (activeCount > 0) palette.primaryAccent else TextSecondary,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = if (activeCount > 0) "$activeCount/${dev.jin.coder.agent.AgentToolsets.ALL_TOOLSET_IDS.size} · +${estTokens}t" else "Tools",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (activeCount > 0) palette.primaryAccent else TextSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
                if (toolMetrics.isNotEmpty()) {
                    val totalCalls = toolMetrics.sumOf { it.callCount }
                    val totalErrs = toolMetrics.sumOf { it.errorCount }
                    Surface(
                        color = if (totalErrs > 0) StatusWarning.copy(alpha = 0.12f) else palette.surfaceElevated,
                        border = BorderStroke(1.dp, if (totalErrs > 0) StatusWarning.copy(alpha = 0.45f) else palette.border),
                        shape = RoundedCornerShape(7.dp),
                        modifier = Modifier.clickable { showMetricsDialog = true }
                    ) {
                        Text(
                            text = if (totalErrs > 0) "$totalCalls·${totalErrs}!" else "${totalCalls}x",
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (totalErrs > 0) StatusWarning else TextSecondary
                        )
                    }
                }
                ContextUsageMeter(estimatedHistoryTokens, contextUsagePercent)
                if (providerReportedTokens != null && providerReportedTokens > 0) {
                    val tokLabel = if (providerInputTokens != null && providerOutputTokens != null) {
                        "${providerReportedTokens}t (E:${providerInputTokens}/S:${providerOutputTokens})"
                    } else {
                        "${providerReportedTokens}t"
                    }
                    ContextStatusPill(tokLabel, palette.secondaryAccent, palette.secondaryContainer)
                }
                if (providerLatencyMillis != null) {
                    ContextStatusPill("${providerLatencyMillis} ms", TextSecondary, palette.surfaceElevated)
                }
                if (isGenerating) {
                    ContextStatusPill("EN VIVO", StatusSuccess, StatusSuccess.copy(alpha = 0.12f))
                }
                IconButton(
                    onClick = { searchOpen = true },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = "Buscar en la conversación",
                        tint = palette.secondaryAccent,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        if (showToolsetsDialog && onToggleToolset != null) {
            val extraTokens = dev.jin.coder.agent.AgentToolsets.estimatedExtraTokens(enabledToolsets)
            AlertDialog(
                onDismissRequest = { showToolsetsDialog = false },
                containerColor = palette.surface,
                title = { Text("Toolsets y Memoria", color = TextPrimary, fontWeight = FontWeight.Bold) },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Activa solo los grupos que necesites. Coste estimado extra por turno: +$extraTokens tokens.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        if (onToggleAutoInjectMemory != null) {
                            Surface(
                                color = palette.surfaceElevated,
                                border = BorderStroke(1.dp, palette.border),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Auto-leer memory.md", style = MaterialTheme.typography.labelMedium, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                                        Text("Inyecta hasta 1500 chars de .opencode/memory.md.", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                    }
                                    Switch(checked = autoInjectMemory, onCheckedChange = onToggleAutoInjectMemory)
                                }
                            }
                        }
                        dev.jin.coder.agent.AgentToolsets.ALL_TOOLSETS.forEach { spec ->
                            val isOn = spec.id in enabledToolsets
                            Surface(
                                color = if (isOn) palette.primaryContainer else palette.surfaceElevated,
                                border = BorderStroke(1.dp, if (isOn) palette.primaryAccent.copy(alpha = 0.45f) else palette.border),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${spec.label} (${spec.toolNames.size})", style = MaterialTheme.typography.labelMedium, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                                        Text(spec.description, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                        Text(spec.toolNames.sorted().joinToString(", "), style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                    Switch(checked = isOn, onCheckedChange = { onToggleToolset(spec.id, it) })
                                }
                            }
                        }
                        if (onSetAllToolsets != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(onClick = { onSetAllToolsets(false) }, modifier = Modifier.weight(1f)) {
                                    Text("Desactivar todos", style = MaterialTheme.typography.labelSmall)
                                }
                                Button(
                                    onClick = { onSetAllToolsets(true) },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.primaryAccent, contentColor = palette.bg)
                                ) {
                                    Text("Activar todos", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showToolsetsDialog = false }) { Text("Cerrar") }
                }
            )
        }

        if (voiceErrorNotice != null) {
            AlertDialog(
                onDismissRequest = { voiceErrorNotice = null },
                containerColor = palette.surface,
                title = { Text("Dictado por voz", color = TextPrimary) },
                text = { Text(voiceErrorNotice.orEmpty(), color = TextSecondary, style = MaterialTheme.typography.bodySmall) },
                confirmButton = { TextButton(onClick = { voiceErrorNotice = null }) { Text("Entendido") } }
            )
        }

        if (showModelTuningDialog) {
            var tempEnabled by remember(temperatureOverride) { mutableStateOf(temperatureOverride != null) }
            var tempValue by remember(temperatureOverride) { mutableStateOf(temperatureOverride ?: 0.7f) }
            var maxTokInput by remember(maxTokensOverride) { mutableStateOf(maxTokensOverride?.toString().orEmpty()) }
            AlertDialog(
                onDismissRequest = { showModelTuningDialog = false },
                containerColor = palette.surface,
                title = { Text("Esfuerzo y parámetros del modelo", color = TextPrimary) },
                text = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    ) {
                        Text(activeModelLabel, style = MaterialTheme.typography.labelMedium, color = palette.secondaryAccent)
                        Text("Esfuerzo de pensamiento", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                        if (!supportsReasoningEffort) {
                            Text(
                                "Este modelo no declara soporte explícito de reasoning_effort; puedes ajustarlo igual o dejarlo en AUTO.",
                                style = MaterialTheme.typography.labelSmall,
                                color = StatusWarning
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            dev.jin.coder.ai.ModelReasoningEffort.options.forEach { eff ->
                                val selected = eff == reasoningEffort
                                Surface(
                                    color = if (selected) palette.primaryContainer else palette.bg,
                                    border = BorderStroke(1.dp, if (selected) palette.primaryAccent else palette.border),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.clickable {
                                        onSelectReasoningEffort?.invoke(eff)
                                    }
                                ) {
                                    Text(
                                        text = eff.uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (selected) palette.primaryAccent else TextSecondary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = palette.border)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Temperatura personalizada", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                                Text(
                                    if (tempEnabled) "%.2f (0 = determinista, 1+ = creativo)".format(tempValue) else "Automática del proveedor",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                            Switch(
                                checked = tempEnabled,
                                onCheckedChange = { tempEnabled = it }
                            )
                        }
                        if (tempEnabled) {
                            Slider(
                                value = tempValue,
                                onValueChange = { tempValue = it },
                                valueRange = 0f..2f,
                                colors = SliderDefaults.colors(
                                    thumbColor = palette.primaryAccent,
                                    activeTrackColor = palette.primaryAccent
                                )
                            )
                        }
                        OutlinedTextField(
                            value = maxTokInput,
                            onValueChange = { v -> maxTokInput = v.filter(Char::isDigit).take(6) },
                            singleLine = true,
                            label = { Text("max_tokens opcional (vacío = auto)") },
                            placeholder = { Text("Ej. 4096 o 16384") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showModelTuningDialog = false }) { Text("Cancelar", color = TextSecondary) }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val parsedMax = maxTokInput.toIntOrNull()?.takeIf { it >= 256 }
                            onSaveModelTuning?.invoke(if (tempEnabled) tempValue else null, parsedMax)
                            showModelTuningDialog = false
                        }
                    ) {
                        Text("Guardar", color = palette.primaryAccent)
                    }
                }
            )
        }

        if (editingMessageId != null) {
            val targetId = editingMessageId.orEmpty()
            AlertDialog(
                onDismissRequest = { editingMessageId = null },
                containerColor = palette.surface,
                title = { Text("Editar y reenviar mensaje", color = TextPrimary) },
                text = {
                    OutlinedTextField(
                        value = editingMessageDraft,
                        onValueChange = { editingMessageDraft = it },
                        label = { Text("Nuevo mensaje") },
                        minLines = 3,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                dismissButton = {
                    TextButton(onClick = { editingMessageId = null }) { Text("Cancelar", color = TextSecondary) }
                },
                confirmButton = {
                    TextButton(
                        enabled = editingMessageDraft.trim().isNotEmpty() && !isGenerating,
                        onClick = {
                            val updated = editingMessageDraft.trim()
                            editingMessageId = null
                            onEditAndResendMessage?.invoke(targetId, updated)
                        }
                    ) {
                        Text("Reenviar", color = palette.primaryAccent)
                    }
                }
            )
        }

        if (showPromptsDialog) {
            val builtInPresets = listOf(
                "Revisar seguridad" to "Audita el proyecto buscando vulnerabilidades, secretos expuestos o entradas sin validar.",
                "Generar tests" to "Escribe tests unitarios concisos para las funciones clave modificadas recientemente.",
                "Optimizar" to "Analiza cuellos de botella de rendimiento y sugiere mejoras seguras sin romper contratos."
            )
            AlertDialog(
                onDismissRequest = { showPromptsDialog = false },
                containerColor = palette.surface,
                title = { Text("Prompts, Reglas y Auto-Compact", color = TextPrimary) },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (onSaveAutoCompact != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Auto-compactar contexto", color = TextPrimary, style = MaterialTheme.typography.labelMedium)
                                Switch(
                                    checked = autoCompactEnabled,
                                    onCheckedChange = { onSaveAutoCompact(it, autoCompactThresholdPercent) }
                                )
                            }
                            if (autoCompactEnabled) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(70, 80, 90).forEach { pct ->
                                        val active = autoCompactThresholdPercent == pct
                                        Surface(
                                            color = if (active) palette.primaryContainer else palette.bg,
                                            border = BorderStroke(1.dp, if (active) palette.primaryAccent else palette.border),
                                            shape = RoundedCornerShape(999.dp),
                                            modifier = Modifier.clickable { onSaveAutoCompact(true, pct) }
                                        ) {
                                            Text("$pct%", style = MaterialTheme.typography.labelSmall, color = if (active) palette.primaryAccent else TextSecondary, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                                        }
                                    }
                                }
                            }
                        }

                        if (onSaveCustomSystemPrompt != null) {
                            OutlinedTextField(
                                value = sysPromptDraft,
                                onValueChange = { sysPromptDraft = it },
                                label = { Text("System prompt global") },
                                minLines = 2,
                                maxLines = 4,
                                modifier = Modifier.fillMaxWidth()
                            )
                            TextButton(onClick = { onSaveCustomSystemPrompt(sysPromptDraft) }) {
                                Text("Guardar system prompt", style = MaterialTheme.typography.labelSmall, color = palette.secondaryAccent)
                            }
                        }

                        Text("Plantillas rápidas", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                        builtInPresets.forEach { (title, body) ->
                            Surface(
                                color = palette.bg,
                                border = BorderStroke(1.dp, palette.border),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    inputText = body
                                    showPromptsDialog = false
                                }
                            ) {
                                Column(Modifier.padding(8.dp)) {
                                    Text(title, style = MaterialTheme.typography.labelSmall, color = palette.primaryAccent, fontWeight = FontWeight.Bold)
                                    Text(body, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }

                        if (savedPrompts.isNotEmpty()) {
                            Text("Mis prompts (${savedPrompts.size})", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                            savedPrompts.forEach { item ->
                                Surface(
                                    color = palette.surfaceElevated,
                                    border = BorderStroke(1.dp, palette.border),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        inputText = item.prompt
                                        showPromptsDialog = false
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(item.title, style = MaterialTheme.typography.labelSmall, color = palette.primaryAccent, fontWeight = FontWeight.Bold)
                                            Text(item.prompt, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        if (onDeletePromptTemplate != null) {
                                            IconButton(onClick = { onDeletePromptTemplate(item.id) }, modifier = Modifier.size(26.dp)) {
                                                Icon(Icons.Default.Close, contentDescription = "Eliminar prompt", tint = TextMuted, modifier = Modifier.size(14.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (onSavePromptTemplate != null) {
                            OutlinedTextField(
                                value = newPromptTitle,
                                onValueChange = { newPromptTitle = it },
                                singleLine = true,
                                label = { Text("Título del nuevo prompt") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = newPromptBody,
                                onValueChange = { newPromptBody = it },
                                minLines = 2,
                                maxLines = 3,
                                label = { Text("Contenido") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    onSavePromptTemplate(newPromptTitle, newPromptBody)
                                    newPromptTitle = ""
                                    newPromptBody = ""
                                },
                                enabled = newPromptTitle.isNotBlank() && newPromptBody.isNotBlank(),
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = palette.primaryAccent, contentColor = palette.bg)
                            ) { Text("Añadir prompt") }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showPromptsDialog = false }) { Text("Cerrar") } }
            )
        }

        if (showMetricsDialog) {
            AlertDialog(
                onDismissRequest = { showMetricsDialog = false },
                containerColor = palette.surface,
                title = { Text("Métricas de herramientas", color = TextPrimary, fontWeight = FontWeight.Bold) },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val totalCalls = toolMetrics.sumOf { it.callCount }
                        val totalErrs = toolMetrics.sumOf { it.errorCount }
                        Text("Total: $totalCalls llamadas · $totalErrs error(es)", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        toolMetrics.sortedByDescending { it.callCount }.forEach { m ->
                            Surface(
                                color = palette.surfaceElevated,
                                border = BorderStroke(1.dp, if (m.errorCount > 0) StatusWarning.copy(alpha = 0.4f) else palette.border),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(m.toolName, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = TextPrimary, modifier = Modifier.weight(1f))
                                    Text("${m.callCount}x · ${m.errorCount} err · ${m.avgDurationMillis}ms", style = MaterialTheme.typography.labelSmall, color = if (m.errorCount > 0) StatusWarning else TextSecondary)
                                }
                            }
                        }
                    }
                },
                dismissButton = if (onClearToolMetrics != null) ({
                    TextButton(onClick = { onClearToolMetrics(); showMetricsDialog = false }) { Text("Reiniciar") }
                }) else null,
                confirmButton = {
                    TextButton(onClick = { showMetricsDialog = false }) { Text("Cerrar") }
                }
            )
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (messages.isEmpty() && !isGenerating) {
                    item {
                        AgentEmptyWelcomeCard(
                            mode = mode,
                            activeModelLabel = activeModelLabel,
                            onQuickPrompt = { onSendPrompt(it) },
                            onOpenDebianTab = onOpenDebianTab,
                            onOpenProvidersTab = onOpenProvidersTab
                        )
                    }
                }

                if (currentErrorMatches) {
                    item(key = "search_error_result") {
                        Surface(
                            color = StatusError.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, StatusError.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text("Error actual", color = StatusError, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(4.dp))
                                Text(errorMessage.orEmpty(), color = TextPrimary, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                if (visibleMessages.isEmpty() && conversationQuery.isNotBlank() && !currentErrorMatches) {
                    item(key = "search_empty") {
                        Text(
                            "No hay mensajes que coincidan con «${conversationQuery.take(80)}».",
                            color = TextSecondary,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.fillMaxWidth().padding(24.dp)
                        )
                    }
                }
                items(visibleMessages, key = { it.id }) { msg ->
                    val isLatestAssistant = msg.id == latestConversationMessageId &&
                        msg.role == MessageRole.ASSISTANT.name
                    MessageCard(
                        msg = msg,
                        mode = mode,
                        onForkHere = { onForkUpToMessage(msg.id) },
                        onRetry = if (isLatestAssistant) onRetryLastPrompt else null,
                        onEditUserMessage = if (msg.role == MessageRole.USER.name && onEditAndResendMessage != null && !isGenerating) {
                            {
                                editingMessageId = msg.id
                                editingMessageDraft = msg.content
                            }
                        } else null,
                        onOpenDiffs = onOpenDiffs,
                        workspaceFiles = workspaceFiles,
                        onOpenWorkspaceFile = onOpenWorkspaceFile
                    )
                }

                if (isGenerating) {
                    item {
                        StreamingAssistantCard(
                            streamingText = streamingText,
                            reasoningSummary = streamingReasoningSummary,
                            activeToolBanner = activeToolBanner,
                            mode = mode
                        )
                    }
                }
            }

            if (!followLatest) {
                Surface(
                    color = palette.surfaceElevated,
                    contentColor = palette.primaryAccent,
                    shape = CircleShape,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(18.dp)
                        .clickable {
                            followLatest = true
                            val lastIndex = (visibleMessages.size + (if (isGenerating) 1 else 0) + (if (currentErrorMatches) 1 else 0) - 1).coerceAtLeast(0)
                            listCoroutineScope.launch {
                                listState.animateScrollToItem(lastIndex)
                            }
                        }
                        .testTag("chat_jump_to_latest")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Ir al último", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        if (todos.isNotEmpty()) {
            AgentTodosBannerCard(todos = todos)
        }

        if (pendingQuestion != null) {
            AgentQuestionCard(
                prompt = pendingQuestion,
                onAnswer = onResolveQuestion
            )
        }

        if (pendingPermission != null) {
            PermissionApprovalCard(
                prompt = pendingPermission,
                onResolve = onResolvePermission
            )
        }

        if (pendingRateLimitRotation != null) {
            RateLimitRotationCard(
                prompt = pendingRateLimitRotation,
                onResolve = onResolveRateLimitRotation
            )
        }

        if (!errorMessage.isNullOrBlank()) {
            val isRateLimitOrLoopError = errorMessage.contains("anti-loop", ignoreCase = true) ||
                errorMessage.contains("rotaciones", ignoreCase = true) ||
                errorMessage.contains("429", ignoreCase = true) ||
                errorMessage.contains("Free usage limit", ignoreCase = true) ||
                errorMessage.contains("Rotación", ignoreCase = true)
            Surface(
                color = StatusError.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, StatusError.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = "Error del agente",
                            tint = StatusError,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismissError) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Cerrar error",
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onRetryLastPrompt,
                            modifier = Modifier.testTag("error_retry_button"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text("Reintentar", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = onOpenProvidersTab,
                            modifier = Modifier.testTag("error_change_model_button"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text("Cambiar modelo", style = MaterialTheme.typography.labelMedium)
                        }
                        if (isRateLimitOrLoopError) {
                            OutlinedButton(
                                onClick = onResetAntiLoopAndRotate,
                                modifier = Modifier.testTag("error_reset_rotate_button"),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text("Reiniciar y rotar IP", style = MaterialTheme.typography.labelMedium)
                            }
                            OutlinedButton(
                                onClick = onSwitchToProxyAndRotate,
                                modifier = Modifier.testTag("error_switch_proxy_button"),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text("Usar Proxy HTTP", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }

        // Fuzzy @archivo inline autocomplete popup
        val lastToken = inputText.substringAfterLast(' ').substringAfterLast('\n')
        val atMatches = remember(lastToken, workspaceFiles) {
            if (lastToken.startsWith("@")) {
                val query = lastToken.drop(1).trim().lowercase()
                workspaceFiles
                    .filter { !it.isDirectory }
                    .filter { query.isEmpty() || it.relativePath.lowercase().contains(query) }
                    .take(8)
            } else emptyList()
        }
        if (atMatches.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("at_file_autocomplete_bar"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                atMatches.forEach { fileEntry ->
                    Surface(
                        color = palette.surfaceElevated,
                        border = BorderStroke(1.dp, palette.primaryAccent.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.minimumInteractiveComponentSize().clickable {
                            val prefix = inputText.dropLast(lastToken.length)
                            inputText = "$prefix@${fileEntry.relativePath} "
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = null,
                                tint = palette.primaryAccent,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "@${fileEntry.relativePath}",
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }
        }

        // Primary custom agents selector strip (when configured in .opencode/agents or opencode.json)
        val primaryAgents = remember(customAgents) {
            customAgents.filter { it.mode != "subagent" }
        }
        if (primaryAgents.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.SmartToy,
                    contentDescription = "Agentes personalizados",
                    tint = palette.secondaryAccent,
                    modifier = Modifier.size(16.dp)
                )
                Surface(
                    color = if (activePrimaryAgentName == null) palette.primaryContainer else palette.surface,
                    border = BorderStroke(
                        1.dp,
                        if (activePrimaryAgentName == null) palette.primaryAccent else palette.border
                    ),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.clickable { onSelectPrimaryAgent(null) }
                ) {
                    Text(
                        text = "Estándar",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (activePrimaryAgentName == null) palette.primaryAccent else TextSecondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
                primaryAgents.forEach { ag ->
                    val selected = activePrimaryAgentName.equals(ag.name, ignoreCase = true)
                    Surface(
                        color = if (selected) palette.secondaryContainer else palette.surface,
                        border = BorderStroke(
                            1.dp,
                            if (selected) palette.secondaryAccent else palette.border
                        ),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.clickable { onSelectPrimaryAgent(ag.name) }
                    ) {
                        Text(
                            text = ag.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) palette.secondaryAccent else TextSecondary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        val builtIns = listOf(
            "/help", "/status", "/warp", "/rotate", "/new", "/compact", "/undo", "/redo", "/fork",
            "/share", "/agent ", "/rename ", "/theme", "/worktree ", "/serve",
            "/mcp", "/plugins", "/init", "/clear"
        )
        val quickCommands = selectedQuickActions.toSet()
        // Inline slash autocomplete & Edit-last-prompt + Queue chips
        if (queuedPrompts.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                queuedPrompts.forEachIndexed { idx, qText ->
                    Surface(
                        color = palette.primaryContainer,
                        border = BorderStroke(1.dp, palette.primaryAccent.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Default.Schedule, contentDescription = null, tint = palette.primaryAccent, modifier = Modifier.size(12.dp))
                            Text("#${idx + 1}: ${qText.take(28)}", style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1)
                            if (onRemoveQueuedPrompt != null) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Quitar de cola",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(14.dp).clickable { onRemoveQueuedPrompt(idx) }
                                )
                            }
                        }
                    }
                }
            }
        }
        val lastUserPromptText = remember(messages) {
            messages.lastOrNull { it.role == MessageRole.USER.name }?.content?.takeIf { it.isNotBlank() }
        }
        if (!isGenerating && inputText.isEmpty() && lastUserPromptText != null) {
        }
        val slashPrefix = inputText.takeIf { it.startsWith("/") }
            ?.substringBefore(' ')?.lowercase().orEmpty()
        val commandSuggestions = when {
            slashPrefix.isNotEmpty() -> builtIns.filter { it.trim().lowercase().startsWith(slashPrefix) }
            showQuickCommands && inputText.isBlank() -> builtIns.filter { it in quickCommands }
            else -> emptyList()
        }
        val customSuggestions = if (slashPrefix.isNotEmpty()) {
            customCommands.filter { "/${it.name}".startsWith(slashPrefix, ignoreCase = true) }
        } else emptyList()

        if (commandSuggestions.isNotEmpty() || customSuggestions.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("chat_command_suggestions"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (slashPrefix.isNotEmpty()) "COMANDOS" else "RÁPIDO",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
                commandSuggestions.forEach { cmd ->
                    Surface(
                        color = palette.surface,
                        border = BorderStroke(1.dp, palette.border),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.minimumInteractiveComponentSize().clickable {
                            if (cmd.endsWith(" ")) {
                                inputText = cmd
                            } else {
                                inputText = ""
                                onSendPrompt(cmd)
                            }
                        }
                    ) {
                        Text(
                            text = cmd.trim(),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
                        )
                    }
                }
                customSuggestions.forEach { custom ->
                    Surface(
                        color = palette.secondaryContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, palette.secondaryAccent.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.minimumInteractiveComponentSize().clickable { inputText = "/${custom.name} " }
                    ) {
                        Text(
                            text = "/${custom.name}",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.secondaryAccent,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
                        )
                    }
                }
                if (slashPrefix.isEmpty()) {
                    Box {
                        IconButton(onClick = { quickActionsMenuExpanded = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Configurar acciones rápidas", tint = palette.secondaryAccent)
                        }
                        DropdownMenu(
                            expanded = quickActionsMenuExpanded,
                            onDismissRequest = { quickActionsMenuExpanded = false }
                        ) {
                            Text("Acciones rápidas", modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
                            listOf("/help", "/status", "/compact", "/undo", "/redo", "/fork", "/share", "/new").forEach { action ->
                                val isSelected = action in selectedQuickActions
                                DropdownMenuItem(
                                    text = { Text(action) },
                                    leadingIcon = {
                                        if (isSelected) Icon(Icons.Default.Check, contentDescription = "Seleccionada")
                                        else Spacer(Modifier.size(24.dp))
                                    },
                                    onClick = {
                                        selectedQuickActions = when {
                                            isSelected && selectedQuickActions.size > 1 -> selectedQuickActions - action
                                            !isSelected -> selectedQuickActions + action
                                            else -> selectedQuickActions
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (attachedImagesBase64.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                attachedImagesBase64.forEachIndexed { idx, b64 ->
                    AttachedImageChip(
                        base64 = b64,
                        onRemove = { onRemoveAttachedImage(idx) }
                    )
                }
            }
        }

        // Composer (2-story compact: full-width input above action icons row)
        Surface(
            color = palette.surface,
            border = BorderStroke(1.dp, palette.border),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = {
                        Text(
                            text = if (mode == AgentMode.BUILD) {
                                "Instrucción, !shell, @archivo o /comando..."
                            } else {
                                "Modo $modeLabel (solo lectura): pregunta o @archivo..."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    minLines = 1,
                    maxLines = 4,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("agent_prompt_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { showModelTuningDialog = true },
                        modifier = Modifier.size(36.dp).testTag("chat_reasoning_tuning_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "Esfuerzo de pensamiento y parámetros",
                            tint = if (reasoningEffort != "auto" || temperatureOverride != null || maxTokensOverride != null) palette.primaryAccent else TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    IconButton(
                        onClick = { showPromptsDialog = true },
                        modifier = Modifier.size(36.dp).testTag("prompt_library_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.BookmarkBorder,
                            contentDescription = "Prompts guardados y reglas",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            runCatching {
                                val intent = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Dicta tu instrucción para JinCoder…")
                                }
                                speechLauncher.launch(intent)
                            }.onFailure {
                                voiceErrorNotice = "No hay motor de voz disponible en este dispositivo."
                            }
                        },
                        enabled = !isGenerating,
                        modifier = Modifier.size(36.dp).testTag("voice_input_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = "Dictar por voz",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        enabled = !isGenerating,
                        modifier = Modifier.size(36.dp).testTag("attach_image_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Image,
                            contentDescription = "Adjuntar imagen",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Surface(
                        color = if (showQuickCommands) palette.primaryContainer else palette.bg.copy(alpha = 0.6f),
                        border = BorderStroke(1.dp, if (showQuickCommands) palette.primaryAccent.copy(alpha = 0.5f) else palette.border),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .padding(start = 2.dp)
                            .clickable { showQuickCommands = !showQuickCommands }
                            .testTag("toggle_quick_commands_button")
                    ) {
                        Text(
                            text = "/",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (showQuickCommands) palette.primaryAccent else TextSecondary,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }

                    val prevPrompt = lastUserPromptText
                    if (!prevPrompt.isNullOrEmpty() && inputText.isEmpty() && !isGenerating) {
                        TextButton(
                            onClick = { inputText = prevPrompt },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text("↑ Último", style = MaterialTheme.typography.labelSmall, color = palette.secondaryAccent)
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    if (isGenerating) {
                        if (inputText.isNotBlank() && onEnqueuePrompt != null) {
                            IconButton(
                                onClick = {
                                    val toQueue = inputText
                                    inputText = ""
                                    onEnqueuePrompt(toQueue)
                                },
                                modifier = Modifier
                                    .size(36.dp)
                                    .background(palette.primaryContainer, CircleShape)
                                    .testTag("queue_prompt_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = "Encolar prompt",
                                    tint = palette.primaryAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                        }
                        IconButton(
                            onClick = onStopGeneration,
                            modifier = Modifier
                                .size(36.dp)
                                .background(StatusError.copy(alpha = 0.2f), CircleShape)
                                .testTag("stop_generation_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Stop,
                                contentDescription = "Detener agente",
                                tint = StatusError,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else {
                        val canSend = inputText.isNotBlank() || attachedImagesBase64.isNotEmpty()
                        val accent = if (mode == AgentMode.BUILD) OpenCodeAmber else OpenCodePlanBlue
                        IconButton(
                            onClick = {
                                val toSend = inputText
                                if (canSend) {
                                    inputText = ""
                                    onSendPrompt(toSend)
                                }
                            },
                            enabled = canSend,
                            modifier = Modifier
                                .size(36.dp)
                                .background(
                                    if (canSend) accent else palette.surfaceElevated,
                                    CircleShape
                                )
                                .testTag("send_prompt_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Enviar instrucción",
                                tint = if (canSend) palette.bg else TextMuted,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentContextStatusBar(
    modelLabel: String,
    modeLabel: String,
    reasoningEffort: String,
    supportsReasoningEffort: Boolean,
    temperatureOverride: Float?,
    maxTokensOverride: Int?,
    contextUsagePercent: Int,
    estimatedHistoryTokens: Int,
    providerReportedTokens: Int?,
    providerInputTokens: Int?,
    providerOutputTokens: Int?,
    providerLatencyMillis: Long?,
    isGenerating: Boolean,
    onOpenProviders: () -> Unit,
    onOpenReasoningTuning: () -> Unit
) {
    val palette = LocalOpenCodePalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .testTag("agent_context_status"),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ContextStatusPill(
            modelLabel,
            palette.primaryAccent,
            palette.primaryContainer,
            maxWidth = 190.dp,
            onClick = onOpenProviders
        )
        ContextStatusPill(modeLabel, palette.secondaryAccent, palette.secondaryContainer, maxWidth = 140.dp)
        ContextStatusPill(
            if (supportsReasoningEffort) "Esfuerzo ${reasoningEffort.uppercase()}" else "Esfuerzo ${reasoningEffort.uppercase()}*",
            if (reasoningEffort != "auto") palette.primaryAccent else TextSecondary,
            if (reasoningEffort != "auto") palette.primaryContainer else palette.surfaceElevated,
            onClick = onOpenReasoningTuning
        )
        if (temperatureOverride != null) {
            ContextStatusPill(
                "T=${"%.2f".format(temperatureOverride)}",
                palette.secondaryAccent,
                palette.secondaryContainer,
                onClick = onOpenReasoningTuning
            )
        }
        if (maxTokensOverride != null) {
            ContextStatusPill(
                "Max ${formatCompactTokenCount(maxTokensOverride)}",
                TextSecondary,
                palette.surfaceElevated,
                onClick = onOpenReasoningTuning
            )
        }
        ContextUsageMeter(estimatedHistoryTokens, contextUsagePercent)
        if (providerReportedTokens != null && providerReportedTokens > 0) {
            val tokLabel = if (providerInputTokens != null && providerOutputTokens != null) {
                "Tokens: ${providerReportedTokens} (E:${providerInputTokens}/S:${providerOutputTokens})"
            } else {
                "Proveedor: $providerReportedTokens tokens"
            }
            ContextStatusPill(tokLabel, palette.secondaryAccent, palette.secondaryContainer)
        }
        if (providerLatencyMillis != null) {
            ContextStatusPill("Latencia real ${providerLatencyMillis} ms", TextSecondary, palette.surfaceElevated)
        }
        if (isGenerating) {
            ContextStatusPill("EN VIVO", StatusSuccess, StatusSuccess.copy(alpha = 0.12f))
        }
    }
}

@Composable
private fun ContextUsageMeter(estimatedTokens: Int, usagePercent: Int) {
    val palette = LocalOpenCodePalette.current
    val meterColor = if (usagePercent >= 85) StatusWarning else palette.secondaryAccent
    Surface(
        color = palette.surfaceElevated,
        border = BorderStroke(1.dp, meterColor.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .semantics {
                contentDescription = "Historial estimado: $usagePercent por ciento, $estimatedTokens tokens. No incluye el prompt del sistema."
            }
            .testTag("context_usage_meter")
    ) {
        Column(modifier = Modifier.width(150.dp).padding(horizontal = 9.dp, vertical = 5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Historial ~${usagePercent}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = meterColor,
                    maxLines = 1
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = formatCompactTokenCount(estimatedTokens),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 1
                )
            }
            Spacer(Modifier.height(3.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(palette.bg)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(usagePercent / 100f)
                        .fillMaxSize()
                        .background(meterColor)
                )
            }
        }
    }
}

private fun formatCompactTokenCount(tokens: Int): String = when {
    tokens >= 1_000_000 -> "${tokens / 1_000_000}M"
    tokens >= 1_000 -> "${tokens / 1_000}k"
    else -> tokens.toString()
}

@Composable
private fun ContextStatusPill(
    label: String,
    tint: androidx.compose.ui.graphics.Color,
    container: androidx.compose.ui.graphics.Color,
    maxWidth: androidx.compose.ui.unit.Dp = 220.dp,
    onClick: (() -> Unit)? = null
) {
    Surface(
        color = container,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.32f)),
        shape = CircleShape,
        modifier = if (onClick == null) Modifier else Modifier.clickable { onClick() }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = maxWidth).padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun AgentEmptyWelcomeCard(
    mode: AgentMode,
    activeModelLabel: String,
    onQuickPrompt: (String) -> Unit,
    onOpenDebianTab: () -> Unit,
    onOpenProvidersTab: () -> Unit
) {
    val palette = LocalOpenCodePalette.current
    Surface(
        color = palette.surface,
        border = BorderStroke(1.dp, palette.border),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = if (mode == AgentMode.BUILD) palette.primaryContainer else palette.secondaryContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Code,
                        contentDescription = null,
                        tint = if (mode == AgentMode.BUILD) palette.primaryAccent else palette.secondaryAccent,
                        modifier = Modifier
                            .padding(8.dp)
                            .size(22.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = "JinCoder Desktop · Android",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = "Modelo activo: $activeModelLabel",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Text(
                text = "El agente opera directamente sobre `/root/workspace` en tu contenedor Debian y registra cada cambio para revisión en el visor de Diffs.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )

            Spacer(Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onOpenDebianTab,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.testTag("welcome_debian_button")
                ) {
                    Icon(Icons.Default.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Instalar Debian", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onOpenProvidersTab,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.testTag("welcome_models_button")
                ) {
                    Text("Modelos gratis", style = MaterialTheme.typography.labelMedium)
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                text = "Acciones rápidas",
                style = MaterialTheme.typography.labelMedium,
                color = TextMuted
            )
            Spacer(Modifier.height(8.dp))

            val starters = listOf(
                "Explora /root/workspace y crea un script Python hola_opencode.py con pruebas.",
                "/init",
                "Verifica la versión del sistema y herramientas disponibles en Debian."
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                starters.forEach { prompt ->
                    Surface(
                        color = palette.surfaceElevated,
                        border = BorderStroke(1.dp, palette.border),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onQuickPrompt(prompt) }
                    ) {
                        Text(
                            text = prompt,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun MessageCard(
    msg: MessageEntity,
    mode: AgentMode,
    onForkHere: () -> Unit = {},
    onEditUserMessage: (() -> Unit)? = null,
    onRetry: (() -> Unit)? = null,
    onOpenDiffs: () -> Unit = {},
    workspaceFiles: List<WorkspaceFileEntry> = emptyList(),
    onOpenWorkspaceFile: (WorkspaceFileEntry) -> Unit = {}
) {
    val palette = LocalOpenCodePalette.current
    val context = LocalContext.current
    val role = runCatching { MessageRole.valueOf(msg.role) }.getOrDefault(MessageRole.ASSISTANT)
    val toolCalls = remember(msg.toolCallsJson) { ToolCallSerialization.decode(msg.toolCallsJson) }
    val attachments = remember(msg.attachmentsJson) { ToolCallSerialization.decodeAttachments(msg.attachmentsJson) }
    val referencedFiles = remember(msg.content, workspaceFiles) {
        workspaceFiles.asSequence()
            .filterNot { it.isDirectory }
            .filter { it.relativePath.isNotBlank() && msg.content.contains(it.relativePath, ignoreCase = true) }
            .sortedByDescending { it.relativePath.length }
            .take(4)
            .toList()
    }
    var actionsExpanded by rememberSaveable(msg.id) { mutableStateOf(false) }

    val borderColor = when {
        msg.isNotice -> StatusWarning.copy(alpha = 0.6f)
        role == MessageRole.USER -> palette.border
        role == MessageRole.SYSTEM -> palette.secondaryAccent.copy(alpha = 0.4f)
        mode == AgentMode.BUILD -> palette.primaryAccent.copy(alpha = 0.45f)
        else -> palette.secondaryAccent.copy(alpha = 0.45f)
    }

    val containerColor = when (role) {
        MessageRole.USER -> palette.surfaceElevated
        MessageRole.SYSTEM -> palette.secondaryContainer.copy(alpha = 0.4f)
        MessageRole.ASSISTANT -> palette.surface
    }

    Surface(
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            when (role) {
                                MessageRole.USER -> TextSecondary
                                MessageRole.SYSTEM -> palette.secondaryAccent
                                MessageRole.ASSISTANT -> if (mode == AgentMode.BUILD) palette.primaryAccent else palette.secondaryAccent
                            }
                        )
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when (role) {
                        MessageRole.USER -> "TÚ"
                        MessageRole.SYSTEM -> "SISTEMA"
                        MessageRole.ASSISTANT -> "OPENCODE AGENT"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (msg.content.isNotBlank()) {
                    IconButton(onClick = { copyPlainTextToClipboard(context, msg.content) }) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copiar mensaje",
                            tint = TextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                if (onRetry != null || (role == MessageRole.ASSISTANT && toolCalls.isNotEmpty()) || role != MessageRole.SYSTEM) {
                    Box {
                        IconButton(
                            onClick = { actionsExpanded = true },
                            modifier = Modifier.testTag("message_actions_menu")
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Más acciones del mensaje",
                                tint = TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = actionsExpanded,
                            onDismissRequest = { actionsExpanded = false }
                        ) {
                            if (onEditUserMessage != null) {
                                DropdownMenuItem(
                                    text = { Text("Editar y reenviar") },
                                    leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                    onClick = {
                                        actionsExpanded = false
                                        onEditUserMessage()
                                    },
                                    modifier = Modifier.testTag("edit_resend_message")
                                )
                            }
                            if (onRetry != null) {
                                DropdownMenuItem(
                                    text = { Text("Reintentar última solicitud") },
                                    leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                                    onClick = {
                                        actionsExpanded = false
                                        onRetry?.invoke()
                                    },
                                    modifier = Modifier.testTag("retry_last_prompt")
                                )
                            }
                            if (role == MessageRole.ASSISTANT && toolCalls.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("Revisar actividad y cambios") },
                                    leadingIcon = { Icon(Icons.Default.Code, contentDescription = null) },
                                    onClick = {
                                        actionsExpanded = false
                                        onOpenDiffs()
                                    },
                                    modifier = Modifier.testTag("review_agent_changes")
                                )
                            }
                            if (role != MessageRole.SYSTEM) {
                                DropdownMenuItem(
                                    text = { Text("Bifurcar desde aquí") },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.CallSplit, contentDescription = null) },
                                    onClick = {
                                        actionsExpanded = false
                                        onForkHere()
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (msg.isNotice) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = "Aviso Firebase",
                        tint = StatusWarning,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Modo demostración Firebase",
                        style = MaterialTheme.typography.labelMedium,
                        color = StatusWarning
                    )
                }
            }

            if (attachments.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    attachments.forEach { b64 ->
                        val bmp = remember(b64) {
                            runCatching {
                                val bytes = Base64.decode(b64, Base64.DEFAULT)
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                            }.getOrNull()
                        }
                        if (bmp != null) {
                            var showSentZoom by remember(b64) { mutableStateOf(false) }
                            if (showSentZoom) {
                                FullscreenZoomImageDialog(bitmap = bmp, onDismiss = { showSentZoom = false })
                            }
                            Image(
                                bitmap = bmp,
                                contentDescription = "Imagen adjunta en mensaje (tocar para ampliar)",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(84.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { showSentZoom = true }
                            )
                        }
                    }
                }
            }

            if (msg.content.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                SelectionContainer {
                    MarkdownMessageBody(text = msg.content)
                }
            }

            if (referencedFiles.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    referencedFiles.forEach { file ->
                        Surface(
                            color = palette.surfaceElevated,
                            border = BorderStroke(1.dp, palette.border),
                            shape = RoundedCornerShape(7.dp),
                            modifier = Modifier.minimumInteractiveComponentSize().clickable { onOpenWorkspaceFile(file) }
                        ) {
                            Text(
                                text = "Abrir ${file.relativePath}",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.secondaryAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 260.dp).padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }

            if (role == MessageRole.ASSISTANT && msg.reasoningSummary.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                ReasoningSummaryCard(summary = msg.reasoningSummary)
            }

            if (toolCalls.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                AgentActivityTimeline(records = toolCalls)
            }
        }
    }
}

private sealed interface MarkdownSegment {
    data class TextBlock(val text: String) : MarkdownSegment
    data class CodeBlock(val language: String, val code: String) : MarkdownSegment
    data class TableBlock(val rows: List<List<String>>) : MarkdownSegment
}

@Suppress("DEPRECATION")
@Composable
private fun MarkdownMessageBody(text: String) {
    val palette = LocalOpenCodePalette.current
    val context = LocalContext.current
    val segments = remember(text) { parseMarkdownSegments(text) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        segments.forEach { seg ->
            when (seg) {
                is MarkdownSegment.TableBlock -> {
                    Surface(
                        color = palette.surface,
                        border = BorderStroke(1.dp, palette.border),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.horizontalScroll(rememberScrollState())) {
                            seg.rows.forEachIndexed { rowIndex, cells ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    cells.forEach { cell ->
                                        MarkdownInlineText(
                                            text = cell.trim(),
                                            modifier = Modifier.widthIn(min = 96.dp).padding(horizontal = 10.dp, vertical = 8.dp),
                                            style = if (rowIndex == 0) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodySmall,
                                            fontWeight = if (rowIndex == 0) FontWeight.Bold else FontWeight.Normal,
                                            accentColor = palette.primaryAccent,
                                            codeBg = palette.surfaceElevated,
                                            color = TextPrimary
                                        )
                                    }
                                }
                                if (rowIndex == 0) androidx.compose.material3.HorizontalDivider(color = palette.border)
                            }
                        }
                    }
                }
                is MarkdownSegment.CodeBlock -> {
                    var codeExpanded by remember(seg.code) { mutableStateOf(seg.code.lineSequence().count() <= 24) }
                    var copiedCode by remember(seg.code) { mutableStateOf(false) }
                    LaunchedEffect(copiedCode) {
                        if (copiedCode) {
                            kotlinx.coroutines.delay(1500)
                            copiedCode = false
                        }
                    }
                    Surface(
                        color = palette.bg,
                        border = BorderStroke(1.dp, palette.border),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.surfaceElevated)
                                    .padding(horizontal = 10.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = seg.language.ifBlank { "code" },
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.primaryAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { codeExpanded = !codeExpanded },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = if (codeExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = if (codeExpanded) "Plegar bloque de código" else "Expandir bloque de código",
                                        tint = palette.secondaryAccent
                                    )
                                }
                                IconButton(onClick = {
                                    copyPlainTextToClipboard(context, seg.code)
                                    copiedCode = true
                                }) {
                                    Icon(
                                        imageVector = if (copiedCode) Icons.Default.Check else Icons.Default.ContentCopy,
                                        contentDescription = if (copiedCode) "Copiado" else "Copiar código",
                                        tint = if (copiedCode) StatusSuccess else TextSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            val isDiffBlock = seg.language.lowercase() in setOf("diff", "patch", "udiff", "git-diff") ||
                                seg.code.lineSequence().any { it.startsWith("@@") || it.startsWith("diff --git ") }
                            if (!codeExpanded) {
                                Text(
                                    "${seg.code.lineSequence().count()} líneas de código plegadas",
                                    color = TextSecondary,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(10.dp)
                                )
                            } else if (isDiffBlock) {
                                Column(
                                    modifier = Modifier
                                        .horizontalScroll(rememberScrollState())
                                        .padding(10.dp)
                                ) {
                                    seg.code.lines().forEach { line ->
                                        val lineColor = when {
                                            line.startsWith("+") && !line.startsWith("+++") -> StatusSuccess
                                            line.startsWith("-") && !line.startsWith("---") -> StatusError
                                            line.startsWith("@@") -> palette.secondaryAccent
                                            else -> TextSecondary
                                        }
                                        Text(
                                            text = line.ifEmpty { " " },
                                            fontFamily = JetBrainsMonoFamily,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = lineColor,
                                            maxLines = 1
                                        )
                                    }
                                }
                            } else {
                                val ext = seg.language.trim().lowercase().ifBlank { "txt" }
                                val highlightedLines = remember(seg.code, ext, palette) {
                                    seg.code.lines().map { line ->
                                        SyntaxHighlighter.highlightLine(
                                            line = line,
                                            fileExtension = ext,
                                            baseColor = TextPrimary,
                                            keywordColor = palette.primaryAccent,
                                            stringColor = StatusSuccess,
                                            commentColor = TextMuted,
                                            numberColor = palette.secondaryAccent
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(10.dp)
                                ) {
                                    highlightedLines.forEach { hl ->
                                        Text(
                                            text = hl,
                                            fontFamily = JetBrainsMonoFamily,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                is MarkdownSegment.TextBlock -> {
                    val lines = seg.text.lines()
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        lines.forEach { line ->
                            val trimmed = line.trimStart()
                            when {
                                trimmed.startsWith("### ") -> MarkdownInlineText(
                                    text = trimmed.removePrefix("### "),
                                    accentColor = palette.primaryAccent,
                                    codeBg = palette.surfaceElevated,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                                trimmed.startsWith("## ") -> MarkdownInlineText(
                                    text = trimmed.removePrefix("## "),
                                    accentColor = palette.primaryAccent,
                                    codeBg = palette.surfaceElevated,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                                trimmed.startsWith("# ") -> MarkdownInlineText(
                                    text = trimmed.removePrefix("# "),
                                    accentColor = palette.primaryAccent,
                                    codeBg = palette.surfaceElevated,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.primaryAccent
                                )
                                trimmed.startsWith("- [ ") || trimmed.startsWith("- [x]", ignoreCase = true) ||
                                    trimmed.startsWith("* [ ") || trimmed.startsWith("* [x]", ignoreCase = true) -> {
                                    val checked = trimmed.getOrNull(3)?.equals('x', ignoreCase = true) == true
                                    Row(modifier = Modifier.padding(start = 4.dp), verticalAlignment = Alignment.Top) {
                                        Text(
                                            text = if (checked) "☑ " else "☐ ",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = palette.primaryAccent
                                        )
                                        MarkdownInlineText(
                                            text = trimmed.drop(6),
                                            accentColor = palette.primaryAccent,
                                            codeBg = palette.surfaceElevated,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = TextPrimary
                                        )
                                    }
                                }
                                trimmed.isEmpty() -> Spacer(Modifier.height(2.dp))
                                else -> MarkdownInlineText(
                                    text = line,
                                    accentColor = palette.primaryAccent,
                                    codeBg = palette.surfaceElevated,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun splitMarkdownTables(text: String): List<MarkdownSegment> {
    val lines = text.lines()
    val result = mutableListOf<MarkdownSegment>()
    val prose = mutableListOf<String>()
    fun flushProse() {
        val block = prose.joinToString("\n").trim()
        if (block.isNotBlank()) result += MarkdownSegment.TextBlock(block)
        prose.clear()
    }
    fun cells(line: String) = line.trim().removePrefix("|").removeSuffix("|").split('|')
    fun isSeparator(line: String) = cells(line).isNotEmpty() && cells(line).all { it.trim().matches(Regex(":?-{3,}:?")) }
    var i = 0
    while (i < lines.size) {
        if (i + 1 < lines.size && lines[i].contains('|') && isSeparator(lines[i + 1])) {
            flushProse()
            val rows = mutableListOf(cells(lines[i]))
            i += 2
            while (i < lines.size && lines[i].contains('|')) {
                rows += cells(lines[i])
                i++
            }
            result += MarkdownSegment.TableBlock(rows)
        } else {
            prose += lines[i]
            i++
        }
    }
    flushProse()
    return result
}

private fun parseMarkdownSegments(input: String): List<MarkdownSegment> {
    val lines = input.lines()
    val result = mutableListOf<MarkdownSegment>()
    val textBuf = mutableListOf<String>()
    val codeBuf = mutableListOf<String>()
    var inCode = false
    var codeLang = ""

    fun flushText() {
        val joined = textBuf.joinToString("\n").trimEnd()
        if (joined.isNotBlank()) result.addAll(splitMarkdownTables(joined))
        textBuf.clear()
    }

    for (line in lines) {
        val trimmed = line.trim()
        if (trimmed.startsWith("```")) {
            if (!inCode) {
                flushText()
                inCode = true
                codeLang = trimmed.removePrefix("```").trim()
                codeBuf.clear()
            } else {
                result.add(MarkdownSegment.CodeBlock(codeLang, codeBuf.joinToString("\n")))
                codeBuf.clear()
                inCode = false
                codeLang = ""
            }
        } else if (inCode) {
            codeBuf.add(line)
        } else {
            textBuf.add(line)
        }
    }
    if (inCode) {
        result.add(MarkdownSegment.CodeBlock(codeLang, codeBuf.joinToString("\n")))
    } else {
        flushText()
    }
    return result
}

internal fun copyPlainTextToClipboard(context: android.content.Context, text: String) {
    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
    cm?.setPrimaryClip(android.content.ClipData.newPlainText("JinCoder", text))
}

@Composable
private fun MarkdownInlineText(
    text: String,
    accentColor: androidx.compose.ui.graphics.Color,
    codeBg: androidx.compose.ui.graphics.Color,
    style: TextStyle,
    color: androidx.compose.ui.graphics.Color = TextPrimary,
    fontWeight: FontWeight? = null,
    modifier: Modifier = Modifier
) {
    val annotated = remember(text, accentColor, codeBg) { parseInlineMarkdown(text, accentColor, codeBg) }
    Text(
        text = annotated,
        style = style.copy(color = color, fontWeight = fontWeight ?: style.fontWeight),
        modifier = modifier
    )
}

private fun parseInlineMarkdown(
    line: String,
    accentColor: androidx.compose.ui.graphics.Color,
    codeBg: androidx.compose.ui.graphics.Color
): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < line.length) {
        when {
            line[i] == '[' -> {
                val labelEnd = line.indexOf("](", i + 1)
                val urlEnd = if (labelEnd >= 0) line.indexOf(')', labelEnd + 2) else -1
                val url = if (urlEnd > labelEnd) line.substring(labelEnd + 2, urlEnd) else ""
                if (labelEnd > i + 1 && urlEnd > labelEnd && (url.startsWith("https://") || url.startsWith("http://"))) {
                    pushLink(
                        androidx.compose.ui.text.LinkAnnotation.Url(
                            url = url,
                            styles = androidx.compose.ui.text.TextLinkStyles(
                                style = SpanStyle(color = accentColor, textDecoration = TextDecoration.Underline)
                            )
                        )
                    )
                    append(line.substring(i + 1, labelEnd))
                    pop()
                    i = urlEnd + 1
                } else {
                    append(line[i])
                    i++
                }
            }
            line.startsWith("**", i) -> {
                val end = line.indexOf("**", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = TextPrimary)) {
                        append(line.substring(i + 2, end))
                    }
                    i = end + 2
                } else {
                    append("**")
                    i += 2
                }
            }
            line[i] == '`' -> {
                val end = line.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(
                        SpanStyle(
                            fontFamily = JetBrainsMonoFamily,
                            color = accentColor,
                            background = codeBg
                        )
                    ) {
                        append(" ${line.substring(i + 1, end)} ")
                    }
                    i = end + 1
                } else {
                    append('`')
                    i++
                }
            }
            else -> {
                append(line[i])
                i++
            }
        }
    }
}

@Composable
private fun AgentActivityTimeline(records: List<ToolCallUiRecord>) {
    val palette = LocalOpenCodePalette.current
    val errorCount = records.count { it.isError }
    val stepLabel = "${records.size} ${if (records.size == 1) "paso" else "pasos"}"
    var expanded by rememberSaveable(records.firstOrNull()?.id) { mutableStateOf(false) }
    Surface(
        color = palette.surfaceElevated.copy(alpha = 0.72f),
        border = BorderStroke(
            1.dp,
            if (errorCount > 0) StatusError.copy(alpha = 0.42f) else palette.border
        ),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().testTag("agent_activity_timeline")
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 4.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (errorCount > 0) Icons.Default.Warning else Icons.Default.Build,
                    contentDescription = null,
                    tint = if (errorCount > 0) StatusWarning else palette.primaryAccent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Actividad del agente",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (errorCount == 0) "$stepLabel · completados" else "$errorCount con error · $stepLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (errorCount > 0) StatusError else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 150.dp)
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Contraer actividad" else "Expandir actividad",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    records.forEachIndexed { index, record ->
                        Row(verticalAlignment = Alignment.Top) {
                            Column(
                                modifier = Modifier.width(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    Modifier
                                        .padding(top = 8.dp)
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (record.isError) StatusError else StatusSuccess)
                                )
                                if (index < records.lastIndex) {
                                    Spacer(
                                        Modifier
                                            .padding(top = 3.dp)
                                            .width(1.dp)
                                            .height(10.dp)
                                            .background(palette.border)
                                    )
                                }
                            }
                            ToolExecutionCard(record = record, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun ToolExecutionCard(record: ToolCallUiRecord, modifier: Modifier = Modifier) {
    val palette = LocalOpenCodePalette.current
    val context = LocalContext.current
    var expanded by rememberSaveable(record.id) { mutableStateOf(false) }

    Surface(
        color = palette.bg,
        border = BorderStroke(
            1.dp,
            if (record.isError) StatusError.copy(alpha = 0.5f) else palette.border
        ),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.Build,
                    contentDescription = null,
                    tint = if (record.isError) StatusError else StatusSuccess,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = record.summary,
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { copyPlainTextToClipboard(context, record.output) },
                    modifier = Modifier.size(30.dp).testTag("copy_tool_output_${record.id}")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copiar salida de ${record.name}", tint = TextMuted, modifier = Modifier.size(15.dp))
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Contraer herramienta" else "Expandir herramienta",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    val completionTime = if (record.finishedAtMillis > 0L) {
                        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(record.finishedAtMillis))
                    } else "hora no disponible"
                    val runDetails = buildList {
                        if (record.durationMillis > 0L) add("${record.durationMillis} ms")
                        add(completionTime)
                        record.exitCode?.let { add("código de salida $it") }
                    }.joinToString(" · ")
                    Text(
                        text = runDetails,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (record.exitCode != null && record.exitCode != 0) StatusError else TextSecondary,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                    Text(
                        text = "Args: ${record.arguments}",
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                    Spacer(Modifier.height(6.dp))
                    SelectionContainer {
                        Text(
                            text = record.output.take(3000),
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (record.isError) StatusError else TextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReasoningSummaryCard(summary: String, testTag: String = "reasoning_summary_card") {
    val palette = LocalOpenCodePalette.current
    var expanded by rememberSaveable(testTag) { mutableStateOf(false) }
    Surface(
        color = palette.bg,
        border = BorderStroke(1.dp, palette.border),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .testTag(testTag)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Description, contentDescription = null, tint = palette.secondaryAccent, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(7.dp))
                Text("Resumen de razonamiento", style = MaterialTheme.typography.labelMedium, color = TextSecondary, modifier = Modifier.weight(1f))
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Contraer resumen de razonamiento" else "Expandir resumen de razonamiento",
                    tint = TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
            AnimatedVisibility(visible = expanded) {
                SelectionContainer {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StreamingAssistantCard(
    streamingText: String,
    reasoningSummary: String,
    activeToolBanner: String?,
    mode: AgentMode
) {
    val palette = LocalOpenCodePalette.current
    val accent = if (mode == AgentMode.BUILD) palette.primaryAccent else palette.secondaryAccent
    val stageText = activeToolBanner.orEmpty().lowercase(Locale.ROOT)
    val isPermissionStage = stageText.contains("permiso") || stageText.contains("aprobación") || stageText.contains("confirmación")
    val isRetryStage = stageText.contains("reintent") || stageText.contains("reanudando") || stageText.contains("rotando")
    val isCompactStage = stageText.contains("compact") || stageText.contains("contexto")
    val isToolStage = stageText.contains("ejecutando") || stageText.contains("herramienta")
    val stageColor = when {
        isPermissionStage -> palette.primaryAccent
        isRetryStage -> StatusWarning
        isCompactStage -> palette.secondaryAccent
        isToolStage -> accent
        else -> StatusSuccess
    }
    val stageIcon = when {
        isPermissionStage -> Icons.Default.Security
        isRetryStage -> Icons.Default.Refresh
        isCompactStage -> Icons.Default.Info
        isToolStage -> Icons.Default.Build
        else -> Icons.Default.SmartToy
    }
    Surface(
        color = palette.surface,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = stageIcon,
                    contentDescription = when {
                        isPermissionStage -> "Esperando permiso"
                        isRetryStage -> "Reintentando solicitud"
                        isCompactStage -> "Compactando contexto"
                        isToolStage -> "Ejecutando herramienta"
                        else -> "Pensando"
                    },
                    tint = stageColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = activeToolBanner ?: if (streamingText.isBlank()) "Pensando…" else "Generando respuesta…",
                    style = MaterialTheme.typography.labelMedium,
                    color = stageColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "EN VIVO",
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusSuccess
                )
            }
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                color = stageColor,
                trackColor = palette.bg,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
            )
            if (streamingText.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                MarkdownMessageBody(text = "$streamingText ▍")
            }
            if (reasoningSummary.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                ReasoningSummaryCard(reasoningSummary, testTag = "streaming_reasoning_summary_card")
            }
        }
    }
}

@Composable
private fun PermissionApprovalCard(
    prompt: PendingPermissionPrompt,
    onResolve: (PermissionDecision) -> Unit
) {
    val palette = LocalOpenCodePalette.current
    Surface(
        color = palette.primaryContainer,
        border = BorderStroke(1.dp, palette.primaryAccent),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = "Permiso requerido",
                    tint = palette.primaryAccent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Aprobación requerida: ${prompt.toolName}",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = prompt.detail,
                fontFamily = JetBrainsMonoFamily,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onResolve(PermissionDecision.ALLOW_ONCE) },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primaryAccent, contentColor = palette.bg),
                    modifier = Modifier.testTag("permission_allow_once")
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Permitir", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = { onResolve(PermissionDecision.ALLOW_ALWAYS_BASH) },
                    border = BorderStroke(1.dp, palette.primaryAccent.copy(alpha = 0.6f))
                ) {
                    Text("Siempre", style = MaterialTheme.typography.labelMedium, color = palette.primaryAccent)
                }
                OutlinedButton(
                    onClick = { onResolve(PermissionDecision.DENY) },
                    border = BorderStroke(1.dp, StatusError.copy(alpha = 0.6f))
                ) {
                    Text("Denegar", style = MaterialTheme.typography.labelMedium, color = StatusError)
                }
            }
        }
    }
}

@Composable
private fun AgentTodosBannerCard(todos: List<AgentTodoItem>) {
    val palette = LocalOpenCodePalette.current
    var expanded by rememberSaveable { mutableStateOf(true) }
    val completedCount = todos.count { it.status == "completed" }

    Surface(
        color = palette.surface,
        border = BorderStroke(1.dp, palette.border),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .testTag("agent_todos_card")
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.PlaylistAddCheck,
                    contentDescription = "Tareas del agente",
                    tint = OpenCodeAmber,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Plan de tareas ($completedCount/${todos.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Contraer tareas" else "Expandir tareas",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    todos.forEach { todo ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = when (todo.status) {
                                    "completed" -> Icons.Default.CheckCircle
                                    "in_progress" -> Icons.Default.Build
                                    else -> Icons.Default.RadioButtonUnchecked
                                },
                                contentDescription = todo.status,
                                tint = when (todo.status) {
                                    "completed" -> StatusSuccess
                                    "in_progress" -> OpenCodeAmber
                                    "cancelled" -> TextMuted
                                    else -> TextSecondary
                                },
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = todo.content,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (todo.status == "completed" || todo.status == "cancelled") TextMuted else TextPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AttachedImageChip(
    base64: String,
    onRemove: () -> Unit
) {
    val palette = LocalOpenCodePalette.current
    var showZoomDialog by remember(base64) { mutableStateOf(false) }
    val bmp = remember(base64) {
        runCatching {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }
    if (showZoomDialog && bmp != null) {
        FullscreenZoomImageDialog(bitmap = bmp, onDismiss = { showZoomDialog = false })
    }
    Surface(
        color = palette.surfaceElevated,
        border = BorderStroke(1.dp, palette.border),
        shape = RoundedCornerShape(8.dp)
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = "Miniatura adjunta (tocar para ampliar)",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { showZoomDialog = true }
                )
            }
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Quitar imagen adjunta",
                    tint = TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun AgentQuestionCard(
    prompt: PendingAgentQuestion,
    onAnswer: (String) -> Unit
) {
    val palette = LocalOpenCodePalette.current
    var customAnswer by rememberSaveable(prompt.question) { mutableStateOf("") }

    Surface(
        color = palette.secondaryContainer,
        border = BorderStroke(1.dp, palette.secondaryAccent),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("agent_question_card")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                    contentDescription = "Pregunta del agente",
                    tint = palette.secondaryAccent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = prompt.question,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                prompt.options.forEach { opt ->
                    OutlinedButton(
                        onClick = { onAnswer(opt) },
                        border = BorderStroke(1.dp, palette.secondaryAccent.copy(alpha = 0.7f))
                    ) {
                        Text(opt, style = MaterialTheme.typography.labelMedium, color = palette.secondaryAccent)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = customAnswer,
                    onValueChange = { customAnswer = it },
                    placeholder = { Text("O escribe una respuesta personalizada...", style = MaterialTheme.typography.bodySmall, color = TextMuted) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.secondaryAccent,
                        unfocusedBorderColor = palette.border,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(6.dp))
                Button(
                    onClick = { if (customAnswer.isNotBlank()) onAnswer(customAnswer) },
                    enabled = customAnswer.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.secondaryAccent, contentColor = palette.bg)
                ) {
                    Text("Responder", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun RateLimitRotationCard(
    prompt: PendingRateLimitRotation,
    onResolve: (Boolean) -> Unit
) {
    val palette = LocalOpenCodePalette.current
    Surface(
        color = palette.primaryContainer,
        border = BorderStroke(1.dp, palette.primaryAccent),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("rate_limit_ask_card")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = "Límite de tasa detectado",
                    tint = palette.primaryAccent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Límite de tasa (429) detectado · ¿Rotar IP ahora?",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
            }
            Text(
                text = prompt.errorSummary,
                fontFamily = JetBrainsMonoFamily,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onResolve(true) },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primaryAccent, contentColor = palette.bg),
                    modifier = Modifier.testTag("rate_limit_rotate_button")
                ) {
                    Text("Rotar IP y continuar", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = { onResolve(false) },
                    border = BorderStroke(1.dp, palette.border)
                ) {
                    Text("Cancelar rotación", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun FullscreenZoomImageDialog(
    bitmap: androidx.compose.ui.graphics.ImageBitmap,
    onDismiss: () -> Unit
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.94f))
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.2f) {
                                scale = 1f; offsetX = 0f; offsetY = 0f
                            } else {
                                scale = 2.5f
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val next = (scale * zoom).coerceIn(1f, 5f)
                        scale = next
                        if (next > 1f) {
                            offsetX += pan.x
                            offsetY += pan.y
                        } else {
                            offsetX = 0f
                            offsetY = 0f
                        }
                    }
                }
        ) {
            Image(
                bitmap = bitmap,
                contentDescription = "Vista ampliada",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offsetX,
                        translationY = offsetY
                    )
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Cerrar visor",
                    tint = androidx.compose.ui.graphics.Color.White
                )
            }
            Text(
                text = "Pellizca o doble toque para zoom (${"%.1f".format(scale)}x)",
                color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.75f),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 20.dp)
            )
        }
    }
}
