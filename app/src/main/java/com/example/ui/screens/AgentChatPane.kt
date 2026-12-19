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
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onAttachImageUri(uri)
        }
    }

    LaunchedEffect(messages.size, streamingText.length, streamingReasoningSummary.length) {
        val total = messages.size + if (streamingText.isNotEmpty()) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem((total - 1).coerceAtLeast(0))
        }
    }

    val palette = LocalOpenCodePalette.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bg)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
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
                MessageCard(
                    msg = msg,
                    mode = mode,
                    onForkHere = { onForkUpToMessage(msg.id) }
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

        // Quick slash-command strip (built-in + custom .opencode/commands/*.md)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val builtIns = listOf(
                "/help", "/status", "/warp", "/rotate", "/new", "/compact", "/undo", "/redo", "/fork",
                "/share", "/agent ", "/rename ", "/theme", "/worktree ", "/serve",
                "/mcp", "/plugins", "/init", "/clear"
            )
            val slashPrefix = if (inputText.startsWith("/") && !inputText.contains(' ')) inputText.lowercase() else ""
            builtIns
                .filter { slashPrefix.isEmpty() || it.lowercase().startsWith(slashPrefix) }
                .forEach { cmd ->
                    Surface(
                        color = palette.surface,
                        border = BorderStroke(1.dp, palette.border),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.clickable {
                            if (cmd.endsWith(" ")) {
                                inputText = cmd
                            } else {
                                onSendPrompt(cmd)
                            }
                        }
                    ) {
                        Text(
                            text = cmd.trim(),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }
            customCommands
                .filter { slashPrefix.isEmpty() || "/${it.name}".startsWith(slashPrefix) }
                .forEach { custom ->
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
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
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
    onForkHere: () -> Unit = {}
) {
    val palette = LocalOpenCodePalette.current
    val clipboard = LocalClipboardManager.current
    val role = runCatching { MessageRole.valueOf(msg.role) }.getOrDefault(MessageRole.ASSISTANT)
    val toolCalls = remember(msg.toolCallsJson) { ToolCallSerialization.decode(msg.toolCallsJson) }
    val attachments = remember(msg.attachmentsJson) { ToolCallSerialization.decodeAttachments(msg.attachmentsJson) }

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
                if (role != MessageRole.SYSTEM) {
                    IconButton(onClick = onForkHere) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.CallSplit,
                            contentDescription = "Bifurcar sesión aquí (/fork)",
                            tint = TextMuted,
                            modifier = Modifier.size(16.dp)
                        )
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
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    toolCalls.forEach { tc ->
                        ToolExecutionCard(tc)
                    }
                }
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
private fun ToolExecutionCard(record: ToolCallUiRecord) {
    var expanded by rememberSaveable(record.id) { mutableStateOf(false) }

    Surface(
        color = ObsidianBg,
        border = BorderStroke(
            1.dp,
            if (record.isError) StatusError.copy(alpha = 0.5f) else ObsidianBorder
        ),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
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
                    modifier = Modifier.weight(1f)
                )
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
                Text(
                    text = activeToolBanner ?: "OPENCODE GENERANDO...",
                    style = MaterialTheme.typography.labelMedium,
                    color = accent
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
                    text = streamingText,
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
