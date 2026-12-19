package com.example.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import com.example.agent.AgentTodoItem
import com.example.agent.CustomAgentSpec
import com.example.agent.CustomSlashCommand
import com.example.agent.ToolCallSerialization
import com.example.agent.ToolCallUiRecord
import com.example.agent.WorkspaceFileEntry
import com.example.data.AgentMode
import com.example.data.MessageEntity
import com.example.data.MessageRole
import com.example.egress.PendingRateLimitRotation
import com.example.ui.PendingAgentQuestion
import com.example.ui.PendingPermissionPrompt
import com.example.ui.PermissionDecision
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalOpenCodePalette
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.OpenCodeAmber
import com.example.ui.theme.OpenCodeAmberContainer
import com.example.ui.theme.OpenCodePlanBlue
import com.example.ui.theme.OpenCodePlanContainer
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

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
    contextWindowTokens: Int = 128_000,
    maxOutputTokens: Int = 16_384,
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
    onOpenDiffs: () -> Unit = {},
    onSelectPrimaryAgent: (String?) -> Unit = {},
    onDismissError: () -> Unit,
    onResetAntiLoopAndRotate: () -> Unit = {},
    onSwitchToProxyAndRotate: () -> Unit = {},
    onOpenDebianTab: () -> Unit,
    onOpenProvidersTab: () -> Unit,
    modifier: Modifier = Modifier
) {
    var inputText by rememberSaveable { mutableStateOf("") }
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
        val lastIndex = (messages.size + (if (isGenerating) 1 else 0) - 1).coerceAtLeast(0)
        listState.scrollToItem(lastIndex)
    }
    LaunchedEffect(isNearBottom) {
        if (listState.isScrollInProgress) followLatest = isNearBottom
    }
    LaunchedEffect(messages.size, isGenerating) {
        if (followLatest) {
            val lastIndex = (messages.size + (if (isGenerating) 1 else 0) - 1).coerceAtLeast(0)
            listState.scrollToItem(lastIndex)
        }
    }
    LaunchedEffect(streamingText.length / 48, streamingReasoningSummary.length / 64) {
        if (isGenerating && followLatest) {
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
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bg)
    ) {
        AgentContextStatusBar(
            modelLabel = activeModelLabel,
            modeLabel = modeLabel,
            reasoningEffort = reasoningEffort,
            contextUsagePercent = contextUsagePercent,
            estimatedHistoryTokens = estimatedHistoryTokens,
            isGenerating = isGenerating,
            onOpenProviders = onOpenProvidersTab
        )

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

                items(messages, key = { it.id }) { msg ->
                    val isLatestAssistant = msg.id == latestConversationMessageId &&
                        msg.role == MessageRole.ASSISTANT.name
                    MessageCard(
                        msg = msg,
                        mode = mode,
                        onForkHere = { onForkUpToMessage(msg.id) },
                        onRetry = if (isLatestAssistant) onRetryLastPrompt else null,
                        onOpenDiffs = onOpenDiffs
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
                            val lastIndex = (messages.size + (if (isGenerating) 1 else 0) - 1).coerceAtLeast(0)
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
                    if (isRateLimitOrLoopError) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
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
                            OutlinedButton(
                                onClick = onOpenProvidersTab,
                                modifier = Modifier.testTag("error_change_model_button"),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text("Cambiar modelo", style = MaterialTheme.typography.labelMedium)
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
                        modifier = Modifier.clickable {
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
        val quickCommands = setOf("/help", "/compact", "/undo", "/fork")
        val slashPrefix = inputText.takeIf { it.startsWith("/") }
            ?.substringBefore(' ')?.lowercase().orEmpty()
        val commandSuggestions = when {
            slashPrefix.isNotEmpty() -> builtIns.filter { it.trim().lowercase().startsWith(slashPrefix) }
            inputText.isBlank() -> builtIns.filter { it in quickCommands }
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
                        modifier = Modifier.clickable {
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
                        modifier = Modifier.clickable { inputText = "/${custom.name} " }
                    ) {
                        Text(
                            text = "/${custom.name}",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.secondaryAccent,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
                        )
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

        // Composer
        Surface(
            color = ObsidianSurface,
            border = BorderStroke(1.dp, ObsidianBorder),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                IconButton(
                    onClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    enabled = !isGenerating,
                    modifier = Modifier.testTag("attach_image_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Image,
                        contentDescription = "Adjuntar imagen",
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = {
                        Text(
                            text = if (mode == AgentMode.BUILD) {
                                "Instrucción, !shell, @archivo o /comando..."
                            } else {
                                "Modo $modeLabel (solo lectura): pregunta, !shell o @archivo..."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextMuted
                        )
                    },
                    maxLines = 5,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("agent_prompt_input")
                )

                Spacer(Modifier.width(6.dp))

                if (isGenerating) {
                    IconButton(
                        onClick = onStopGeneration,
                        modifier = Modifier
                            .background(StatusError.copy(alpha = 0.2f), CircleShape)
                            .testTag("stop_generation_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = "Detener agente",
                            tint = StatusError,
                            modifier = Modifier.size(20.dp)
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
                            .background(
                                if (canSend) accent else ObsidianSurfaceElevated,
                                CircleShape
                            )
                            .testTag("send_prompt_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Enviar instrucción",
                            tint = if (canSend) ObsidianBg else TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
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
    contextUsagePercent: Int,
    estimatedHistoryTokens: Int,
    isGenerating: Boolean,
    onOpenProviders: () -> Unit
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
            "Esfuerzo ${reasoningEffort.uppercase()}",
            TextSecondary,
            palette.surfaceElevated,
            onClick = onOpenProviders
        )
        ContextUsageMeter(estimatedHistoryTokens, contextUsagePercent)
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
    Surface(
        color = ObsidianSurface,
        border = BorderStroke(1.dp, ObsidianBorder),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = if (mode == AgentMode.BUILD) OpenCodeAmberContainer else OpenCodePlanContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Code,
                        contentDescription = null,
                        tint = if (mode == AgentMode.BUILD) OpenCodeAmber else OpenCodePlanBlue,
                        modifier = Modifier
                            .padding(8.dp)
                            .size(22.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = "OpenCode Desktop · Android",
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
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.testTag("welcome_debian_button")
                ) {
                    Icon(Icons.Default.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Instalar Debian", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onOpenProvidersTab,
                    border = BorderStroke(1.dp, ObsidianBorder),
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
                        color = ObsidianSurfaceElevated,
                        border = BorderStroke(1.dp, ObsidianBorder),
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
    onRetry: (() -> Unit)? = null,
    onOpenDiffs: () -> Unit = {}
) {
    val palette = LocalOpenCodePalette.current
    val clipboard = LocalClipboardManager.current
    val role = runCatching { MessageRole.valueOf(msg.role) }.getOrDefault(MessageRole.ASSISTANT)
    val toolCalls = remember(msg.toolCallsJson) { ToolCallSerialization.decode(msg.toolCallsJson) }
    val attachments = remember(msg.attachmentsJson) { ToolCallSerialization.decodeAttachments(msg.attachmentsJson) }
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
                    IconButton(onClick = { clipboard.setText(AnnotatedString(msg.content)) }) {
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
                            Image(
                                bitmap = bmp,
                                contentDescription = "Imagen adjunta en mensaje",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(84.dp)
                                    .clip(RoundedCornerShape(8.dp))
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
}

@Suppress("DEPRECATION")
@Composable
private fun MarkdownMessageBody(text: String) {
    val palette = LocalOpenCodePalette.current
    val clipboard = LocalClipboardManager.current
    val segments = remember(text) { parseMarkdownSegments(text) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        segments.forEach { seg ->
            when (seg) {
                is MarkdownSegment.CodeBlock -> {
                    Surface(
                        color = ObsidianBg,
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
                                IconButton(onClick = { clipboard.setText(AnnotatedString(seg.code)) }) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = "Copiar código",
                                        tint = TextSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            val isDiffBlock = seg.language.lowercase() in setOf("diff", "patch", "udiff", "git-diff") ||
                                seg.code.lineSequence().any { it.startsWith("@@") || it.startsWith("diff --git ") }
                            if (isDiffBlock) {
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
                                Text(
                                    text = seg.code,
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(10.dp)
                                )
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
                                trimmed.startsWith("### ") -> Text(
                                    text = parseInlineMarkdown(trimmed.removePrefix("### "), palette.primaryAccent, palette.surfaceElevated),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                                trimmed.startsWith("## ") -> Text(
                                    text = parseInlineMarkdown(trimmed.removePrefix("## "), palette.primaryAccent, palette.surfaceElevated),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                                trimmed.startsWith("# ") -> Text(
                                    text = parseInlineMarkdown(trimmed.removePrefix("# "), palette.primaryAccent, palette.surfaceElevated),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = palette.primaryAccent
                                )
                                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                                    Row(modifier = Modifier.padding(start = 4.dp)) {
                                        Text(
                                            text = "• ",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = palette.primaryAccent
                                        )
                                        Text(
                                            text = parseInlineMarkdown(trimmed.drop(2), palette.primaryAccent, palette.surfaceElevated),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = TextPrimary
                                        )
                                    }
                                }
                                trimmed.isEmpty() -> Spacer(Modifier.height(2.dp))
                                else -> Text(
                                    text = parseInlineMarkdown(line, palette.primaryAccent, palette.surfaceElevated),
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

private fun parseMarkdownSegments(input: String): List<MarkdownSegment> {
    val lines = input.lines()
    val result = mutableListOf<MarkdownSegment>()
    val textBuf = mutableListOf<String>()
    val codeBuf = mutableListOf<String>()
    var inCode = false
    var codeLang = ""

    fun flushText() {
        val joined = textBuf.joinToString("\n").trimEnd()
        if (joined.isNotBlank()) result.add(MarkdownSegment.TextBlock(joined))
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

private fun parseInlineMarkdown(
    line: String,
    accentColor: androidx.compose.ui.graphics.Color,
    codeBg: androidx.compose.ui.graphics.Color
): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < line.length) {
        when {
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
    val clipboard = LocalClipboardManager.current
    var expanded by rememberSaveable(record.id) { mutableStateOf(false) }

    Surface(
        color = ObsidianBg,
        border = BorderStroke(
            1.dp,
            if (record.isError) StatusError.copy(alpha = 0.5f) else ObsidianBorder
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
                    onClick = { clipboard.setText(AnnotatedString(record.output)) },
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
        color = ObsidianBg,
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
    val accent = if (mode == AgentMode.BUILD) OpenCodeAmber else OpenCodePlanBlue
    Surface(
        color = ObsidianSurface,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(StatusSuccess)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = activeToolBanner ?: "Preparando respuesta…",
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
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
                color = accent,
                trackColor = ObsidianBg,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
            )
            if (streamingText.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "$streamingText ▍",
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextPrimary
                )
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
    Surface(
        color = OpenCodeAmberContainer,
        border = BorderStroke(1.dp, OpenCodeAmber),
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
                    tint = OpenCodeAmber,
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
                    colors = ButtonDefaults.buttonColors(containerColor = OpenCodeAmber, contentColor = ObsidianBg),
                    modifier = Modifier.testTag("permission_allow_once")
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Permitir", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = { onResolve(PermissionDecision.ALLOW_ALWAYS_BASH) },
                    border = BorderStroke(1.dp, OpenCodeAmber.copy(alpha = 0.6f))
                ) {
                    Text("Siempre", style = MaterialTheme.typography.labelMedium, color = OpenCodeAmber)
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
    var expanded by rememberSaveable { mutableStateOf(true) }
    val completedCount = todos.count { it.status == "completed" }

    Surface(
        color = ObsidianSurface,
        border = BorderStroke(1.dp, ObsidianBorder),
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
    val bmp = remember(base64) {
        runCatching {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }
    Surface(
        color = ObsidianSurfaceElevated,
        border = BorderStroke(1.dp, ObsidianBorder),
        shape = RoundedCornerShape(8.dp)
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = "Miniatura adjunta",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(6.dp))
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
    var customAnswer by rememberSaveable(prompt.question) { mutableStateOf("") }

    Surface(
        color = OpenCodePlanContainer,
        border = BorderStroke(1.dp, OpenCodePlanBlue),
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
                    tint = OpenCodePlanBlue,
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
                        border = BorderStroke(1.dp, OpenCodePlanBlue.copy(alpha = 0.7f))
                    ) {
                        Text(opt, style = MaterialTheme.typography.labelMedium, color = OpenCodePlanBlue)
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
                        focusedBorderColor = OpenCodePlanBlue,
                        unfocusedBorderColor = ObsidianBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(6.dp))
                Button(
                    onClick = { if (customAnswer.isNotBlank()) onAnswer(customAnswer) },
                    enabled = customAnswer.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = OpenCodePlanBlue, contentColor = ObsidianBg)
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
    Surface(
        color = OpenCodeAmberContainer,
        border = BorderStroke(1.dp, OpenCodeAmber),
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
                    tint = OpenCodeAmber,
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
                    colors = ButtonDefaults.buttonColors(containerColor = OpenCodeAmber, contentColor = ObsidianBg),
                    modifier = Modifier.testTag("rate_limit_rotate_button")
                ) {
                    Text("Rotar IP y continuar", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = { onResolve(false) },
                    border = BorderStroke(1.dp, ObsidianBorder)
                ) {
                    Text("Cancelar rotación", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                }
            }
        }
    }
}
