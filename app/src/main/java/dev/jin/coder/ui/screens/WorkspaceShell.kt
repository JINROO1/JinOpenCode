package dev.jin.coder.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Difference
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.ModelTraining
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jin.coder.agent.AgentExtensionRegistry
import dev.jin.coder.agent.AgentModeDefinition
import dev.jin.coder.agent.CustomAgentSpec
import dev.jin.coder.agent.OpenCodeServerState
import dev.jin.coder.agent.PluginUiAction
import dev.jin.coder.agent.PluginWorkflow
import dev.jin.coder.agent.PluginPrompt
import dev.jin.coder.agent.PluginUiSection
import dev.jin.coder.ai.ProviderCatalog
import dev.jin.coder.ai.ModelReasoningEffort
import dev.jin.coder.data.AgentMode
import dev.jin.coder.data.SessionEntity
import dev.jin.coder.egress.EgressMode
import dev.jin.coder.egress.EgressRuntimeState
import dev.jin.coder.proot.DebianInstallState
import dev.jin.coder.proot.DebianRelease
import dev.jin.coder.ui.OpenCodeViewModel
import dev.jin.coder.ui.WorkspaceTab
import dev.jin.coder.ui.theme.FreeBadgeContainer
import dev.jin.coder.ui.theme.FreeBadgeGreen
import dev.jin.coder.ui.theme.JetBrainsMonoFamily
import dev.jin.coder.ui.theme.LocalOpenCodePalette
import dev.jin.coder.ui.theme.StatusError
import dev.jin.coder.ui.theme.StatusSuccess
import dev.jin.coder.ui.theme.StatusWarning
import dev.jin.coder.ui.theme.TextMuted
import dev.jin.coder.ui.theme.TextPrimary
import dev.jin.coder.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun OpenCodeWorkspaceShell(
    viewModel: OpenCodeViewModel
) {
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val activeSessionId by viewModel.activeSessionId.collectAsStateWithLifecycle()
    val isProjectSelected by viewModel.isProjectSelected.collectAsStateWithLifecycle()
    val workspaceProjects by viewModel.workspaceProjects.collectAsStateWithLifecycle()
    val prootProcesses by viewModel.prootProcesses.collectAsStateWithLifecycle()
    val doctorReport by viewModel.doctorReport.collectAsStateWithLifecycle()
    val unsafeViteIssues by viewModel.unsafeViteIssues.collectAsStateWithLifecycle()
    val activeTodos by viewModel.activeTodos.collectAsStateWithLifecycle()
    val projectConfig by viewModel.projectConfig.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val diffs by viewModel.diffRecords.collectAsStateWithLifecycle()
    val activeSnapshots by viewModel.activeSnapshots.collectAsStateWithLifecycle()
    val providerSettings by viewModel.providerSettings.collectAsStateWithLifecycle()
    val discoveredMcpTools by viewModel.discoveredMcpTools.collectAsStateWithLifecycle()
    val mcpStatusMessage by viewModel.mcpStatusMessage.collectAsStateWithLifecycle()
    val pluginState by viewModel.pluginState.collectAsStateWithLifecycle()
    val serverState by viewModel.serverState.collectAsStateWithLifecycle()
    val githubOAuthState by viewModel.githubOAuthState.collectAsStateWithLifecycle()
    val sharePayloadText by viewModel.sharePayloadText.collectAsStateWithLifecycle()
    val liveModelsByProvider by viewModel.liveModelsByProvider.collectAsStateWithLifecycle()
    val refreshingProviderId by viewModel.isRefreshingModels.collectAsStateWithLifecycle()
    val modelRefreshMsg by viewModel.modelRefreshMessage.collectAsStateWithLifecycle()
    val testingProviderId by viewModel.testingProviderId.collectAsStateWithLifecycle()
    val providerTestResults by viewModel.providerTestResults.collectAsStateWithLifecycle()
    val debianState by viewModel.debianState.collectAsStateWithLifecycle()
    val toolchainState by viewModel.toolchainState.collectAsStateWithLifecycle()
    val debianDiskUsageText by viewModel.debianDiskUsageText.collectAsStateWithLifecycle()
    val compatReport by viewModel.compatibilityReport.collectAsStateWithLifecycle()
    val terminalLines by viewModel.terminalLines.collectAsStateWithLifecycle()
    val terminalCommandHistory by viewModel.terminalCommandHistory.collectAsStateWithLifecycle()
    val isShellRunning by viewModel.isShellRunning.collectAsStateWithLifecycle()
    val workingDir by viewModel.workingDirectory.collectAsStateWithLifecycle()
    val workspaceFiles by viewModel.workspaceFiles.collectAsStateWithLifecycle()
    val previewFile by viewModel.previewFileContent.collectAsStateWithLifecycle()
    val attachedImages by viewModel.attachedImagesBase64.collectAsStateWithLifecycle()
    val isGenerating by viewModel.isGenerating.collectAsStateWithLifecycle()
    val streamingText by viewModel.streamingText.collectAsStateWithLifecycle()
    val providerReportedTokens by viewModel.providerReportedTokens.collectAsStateWithLifecycle()
    val providerInputTokens by viewModel.providerInputTokens.collectAsStateWithLifecycle()
    val providerOutputTokens by viewModel.providerOutputTokens.collectAsStateWithLifecycle()
    val providerLatencyMillis by viewModel.providerLatencyMillis.collectAsStateWithLifecycle()
    val streamingReasoningSummary by viewModel.streamingReasoningSummary.collectAsStateWithLifecycle()
    val activeToolBanner by viewModel.activeToolBanner.collectAsStateWithLifecycle()
    val pendingPermission by viewModel.pendingPermission.collectAsStateWithLifecycle()
    val pendingQuestion by viewModel.pendingQuestion.collectAsStateWithLifecycle()
    val egressState by viewModel.egressState.collectAsStateWithLifecycle()
    val pendingRateLimitRotation by viewModel.pendingRateLimitRotation.collectAsStateWithLifecycle()
    val agentError by viewModel.agentError.collectAsStateWithLifecycle()
    val activePrimaryAgentName by viewModel.activePrimaryAgentName.collectAsStateWithLifecycle()
    val openDrawerSignal by viewModel.openDrawerSignal.collectAsStateWithLifecycle()
    val gitDiffOutput by viewModel.gitDiffOutput.collectAsStateWithLifecycle()
    val statusToast by viewModel.statusToast.collectAsStateWithLifecycle()

    val palette = LocalOpenCodePalette.current
    val activeSession = sessions.firstOrNull { it.id == activeSessionId }
    val activeProjectLabel = dev.jin.coder.agent.WorkspaceProjectManager.displayNameForPath(
        activeSession?.projectPath.orEmpty()
    )
    val toolMetrics by viewModel.toolMetrics.collectAsStateWithLifecycle()
    val queuedPrompts by viewModel.queuedPrompts.collectAsStateWithLifecycle()
    val gitControlState by viewModel.gitControlState.collectAsStateWithLifecycle()
    val terminalTabs by viewModel.terminalTabs.collectAsStateWithLifecycle()
    val activeTerminalTabId by viewModel.activeTerminalTabId.collectAsStateWithLifecycle()
    val activeTerminalLines by viewModel.activeTerminalLines.collectAsStateWithLifecycle()
    val activeTerminalRunning by viewModel.activeTerminalRunning.collectAsStateWithLifecycle()
    val activeTerminalCwd by viewModel.activeTerminalCwd.collectAsStateWithLifecycle()
    var showWebPreviewDialog by remember { mutableStateOf(false) }
    var showGitControlDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var pendingCrashReport by remember { mutableStateOf(dev.jin.coder.util.LocalCrashReporter.readPendingCrash(context)) }
    var pendingExportZipPath by remember { mutableStateOf<String?>(null) }
    val importZipLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importProjectZipFromUri(uri)
        }
    }
    val exportZipLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val path = pendingExportZipPath
        pendingExportZipPath = null
        if (uri != null && path != null) {
            viewModel.exportProjectZipToUri(path, uri)
        }
    }
    val exportSessionMdLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        if (uri != null) viewModel.exportActiveSessionToUri(uri, asJson = false)
    }
    val exportSessionJsonLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) viewModel.exportActiveSessionToUri(uri, asJson = true)
    }
    val modeOptions = remember(pluginState.modes) { AgentExtensionRegistry.allModes(pluginState.modes) }
    val availableAgents = remember(projectConfig.customAgents, pluginState.agents) {
        (projectConfig.customAgents + pluginState.agents).distinctBy { it.name.trim().lowercase() }
    }
    val activeModeDefinition = AgentExtensionRegistry.find(activeSession?.mode, pluginState.modes)
        ?: AgentExtensionRegistry.builtInModes.first()
    val activeMode = activeModeDefinition.baseMode

    val activeModel = ProviderCatalog.resolveModel(
        providerId = providerSettings.activeProviderId,
        modelId = providerSettings.activeModelId,
        liveModelsByProvider = liveModelsByProvider,
        limitOverrides = projectConfig.modelLimitOverrides
    )
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showWorktreeDialog by rememberSaveable { mutableStateOf(false) }
    var worktreeSlugInput by rememberSaveable { mutableStateOf("") }
    var showCommandPalette by rememberSaveable { mutableStateOf(false) }
    var paletteQuery by rememberSaveable { mutableStateOf("") }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    fun dispatchPluginWorkflow(workflowId: String) {
        val workflow = pluginState.workflows.firstOrNull { it.id == workflowId }
        val staticPrompt = workflow?.prompt
        if (!staticPrompt.isNullOrBlank()) viewModel.sendPrompt(staticPrompt)
        else viewModel.runPluginWorkflow(workflowId)
    }

    fun ensureNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(statusToast) {
        statusToast?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearToast()
        }
    }

    LaunchedEffect(sharePayloadText) {
        val text = sharePayloadText ?: return@LaunchedEffect
        runCatching {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, activeSession?.title ?: "Sesión JinCoder")
                putExtra(Intent.EXTRA_TEXT, text)
            }
            context.startActivity(Intent.createChooser(sendIntent, "Compartir sesión JinCoder"))
        }
        viewModel.consumeSharePayload()
    }

    BackHandler(enabled = selectedTab != WorkspaceTab.AGENT) {
        viewModel.selectTab(WorkspaceTab.AGENT)
    }

    if (showWorktreeDialog) {
        AlertDialog(
            onDismissRequest = { showWorktreeDialog = false },
            containerColor = palette.surface,
            title = {
                Text("Nuevo Git Worktree", color = TextPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Crea una rama y directorio aislado en /root/.opencode/worktrees/ para trabajar en paralelo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = worktreeSlugInput,
                        onValueChange = { worktreeSlugInput = it },
                        singleLine = true,
                        label = { Text("Nombre de rama / slug") },
                        placeholder = { Text("feat/auth-fix") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.primaryAccent,
                            unfocusedBorderColor = palette.border,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("worktree_slug_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val slug = worktreeSlugInput.trim().ifBlank { "wt-${System.currentTimeMillis() % 10000}" }
                        viewModel.createWorktreeSession(slug)
                        worktreeSlugInput = ""
                        showWorktreeDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primaryAccent, contentColor = palette.bg),
                    modifier = Modifier.testTag("confirm_worktree_button")
                ) {
                    Text("Crear Worktree")
                }
            },
            dismissButton = {
                TextButton(onClick = { showWorktreeDialog = false }) {
                    Text("Cancelar", color = TextSecondary)
                }
            }
        )
    }

    if (pendingCrashReport != null) {
        val crashText = pendingCrashReport.orEmpty()
        AlertDialog(
            onDismissRequest = {
                dev.jin.coder.util.LocalCrashReporter.clearPendingCrash(context)
                pendingCrashReport = null
            },
            containerColor = palette.surface,
            title = { Text("Se detectó un cierre inesperado", color = StatusError) },
            text = {
                SelectionContainer {
                    Text(
                        text = crashText.take(2_500),
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextPrimary,
                        modifier = Modifier.fillMaxWidth().height(200.dp).verticalScroll(rememberScrollState())
                    )
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { copyPlainTextToClipboard(context, crashText) }) {
                        Text("Copiar", color = palette.secondaryAccent)
                    }
                    TextButton(onClick = {
                        dev.jin.coder.util.LocalCrashReporter.clearPendingCrash(context)
                        pendingCrashReport = null
                    }) { Text("Descartar", color = TextSecondary) }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        dev.jin.coder.util.LocalCrashReporter.clearPendingCrash(context)
                        pendingCrashReport = null
                        viewModel.sendErrorToAgentOrQueue("Crash Reporter local", crashText)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.primaryAccent, contentColor = palette.bg)
                ) { Text("Enviar al agente") }
            }
        )
    }

    if (showGitControlDialog) {
        GitControlDialog(
            state = gitControlState,
            onRefresh = { viewModel.loadGitControlState() },
            onToggleStage = { entry -> viewModel.gitToggleStage(entry) },
            onCommit = { msg -> viewModel.gitCommit(msg) },
            onSwitchBranch = { b -> viewModel.gitSwitchBranch(b) },
            onPull = { viewModel.gitPull() },
            onPush = { viewModel.gitPush() },
            onDismiss = { showGitControlDialog = false }
        )
    }

    if (showWebPreviewDialog) {
        LocalWebPreviewDialog(
            projectLabel = activeProjectLabel,
            inlineHtml = remember(activeProjectLabel) { viewModel.buildInlineWebPreviewHtml() },
            detectedPorts = remember(prootProcesses) { prootProcesses.flatMap { it.ports }.distinct().sorted() },
            onFixConsoleError = { errSnippet -> viewModel.sendErrorToAgentOrQueue("Consola JS (Vista previa web)", errSnippet) },
            onDismiss = { showWebPreviewDialog = false }
        )
    }

    if (showCommandPalette) {
        OpenCodeCommandPaletteDialog(
            query = paletteQuery,
            onQueryChange = { paletteQuery = it },
            projectConfig = projectConfig,
            agentOptions = availableAgents,
            modeOptions = modeOptions,
            pluginUiActions = pluginState.uiActions,
            pluginWorkflows = pluginState.workflows,
            pluginPrompts = pluginState.prompts,
            onDismiss = {
                showCommandPalette = false
                paletteQuery = ""
            },
            onExecuteSlash = { cmd ->
                showCommandPalette = false
                paletteQuery = ""
                viewModel.sendPrompt(cmd)
            },
            onSelectPrimaryAgent = { agentName ->
                showCommandPalette = false
                paletteQuery = ""
                viewModel.selectPrimaryAgent(agentName)
            },
            onSelectMode = { modeId ->
                showCommandPalette = false
                paletteQuery = ""
                viewModel.selectAgentMode(modeId)
            },
            onRunPluginUiAction = { actionId ->
                showCommandPalette = false
                paletteQuery = ""
                viewModel.runPluginUiAction(actionId)
            },
            onRunPluginWorkflow = { workflowId ->
                showCommandPalette = false
                paletteQuery = ""
                dispatchPluginWorkflow(workflowId)
            },
            onUsePluginPrompt = { prompt ->
                showCommandPalette = false
                paletteQuery = ""
                viewModel.sendPrompt(prompt)
            },
            onOpenPluginSections = {
                showCommandPalette = false
                paletteQuery = ""
                viewModel.selectTab(WorkspaceTab.EXTENSIONS)
            },
            onSelectTheme = { presetId ->
                showCommandPalette = false
                paletteQuery = ""
                viewModel.setThemePreset(presetId)
            }
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bg)
    ) {
        val isWideDesktopLayout = maxWidth >= 840.dp
        val isCompactLandscape = maxHeight < 500.dp && maxWidth >= 560.dp
        val useNavigationRail = !isWideDesktopLayout && (maxWidth >= 600.dp || isCompactLandscape)
        var splitSideMode by rememberSaveable { mutableStateOf(0) }
        val drawerState = rememberDrawerState(DrawerValue.Closed)

        LaunchedEffect(openDrawerSignal) {
            if (openDrawerSignal > 0 && !isWideDesktopLayout) {
                drawerState.open()
            }
        }

        val sidebarContent: @Composable () -> Unit = {
            OpenCodeDesktopSidebar(
                sessions = sessions,
                activeSessionId = activeSessionId,
                debianState = debianState,
                serverState = serverState,
                executionModeLabel = compatReport.executionModeLabel,
                workspaceFileCount = workspaceFiles.size,
                pluginCount = pluginState.plugins.size,
                onNewSession = {
                    viewModel.createNewSession()
                    scope.launch { drawerState.close() }
                },
                onNewWorktree = {
                    scope.launch { drawerState.close() }
                    showWorktreeDialog = true
                },
                onSelectSession = { id ->
                    viewModel.selectSession(id)
                    scope.launch { drawerState.close() }
                },
                pinnedSessionIds = providerSettings.pinnedSessionIds,
                archivedSessionIds = providerSettings.archivedSessionIds,
                onTogglePinSession = { id -> viewModel.togglePinnedSession(id) },
                onToggleArchiveSession = { id -> viewModel.toggleArchivedSession(id) },
                onExportActiveMd = {
                    val slug = (activeSession?.title ?: "chat").lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "chat" }
                    exportSessionMdLauncher.launch("$slug.md")
                },
                onExportActiveJson = {
                    val slug = (activeSession?.title ?: "chat").lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "chat" }
                    exportSessionJsonLauncher.launch("$slug.json")
                },
                onDeleteSession = { id -> viewModel.deleteSession(id) },
                onSearchMessages = { q -> viewModel.searchAllSessionsMessages(q) },
                onOpenDebianTab = {
                    viewModel.selectTab(WorkspaceTab.DEBIAN)
                    scope.launch { drawerState.close() }
                }
            )
        }

        val workspaceBody: @Composable () -> Unit = {
            Scaffold(
                containerColor = palette.bg,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = if (isWideDesktopLayout) {
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.End)
                } else {
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
                },
                topBar = {
                    OpenCodeTopHeader(
                        showMenuButton = !isWideDesktopLayout,
                        sessionTitle = activeSession?.title ?: "Sesión JinCoder",
                        branchName = activeSession?.branchName,
                        mode = activeMode,
                        modeId = activeModeDefinition.id,
                        modeLabel = activeModeDefinition.label,
                        modeOptions = modeOptions,
                        activePrimaryAgentName = activePrimaryAgentName,
                        modelLabel = activeModel.displayName,
                        showReasoningEffort = activeModel.supportsReasoningEffort,
                        reasoningEffort = providerSettings.reasoningEffortFor(activeModel.providerId, activeModel.id),
                        onSelectReasoningEffort = { viewModel.setModelReasoningEffort(activeModel.providerId, activeModel.id, it) },
                        contextWindow = activeModel.contextWindow,
                        contextTokens = activeModel.contextTokens,
                        isFreeModel = activeModel.isFree,
                        tokenEstimate = activeSession?.tokenEstimate ?: 0,
                        egressState = egressState,
                        selectedTab = selectedTab,
                        showDesktopTabs = isWideDesktopLayout,
                        onMenuClick = { scope.launch { drawerState.open() } },
                        onOpenPaletteClick = { showCommandPalette = true },
                        onSelectMode = { viewModel.selectAgentMode(it) },
                        onModelChipClick = { viewModel.selectTab(WorkspaceTab.PROVIDERS) },
                        onUndoClick = { viewModel.undoLastChange() },
                        onRedoClick = { viewModel.redoLastChange() },
                        onForkClick = { viewModel.forkSession() },
                        onShareClick = { viewModel.shareActiveSession() },
                        onSelectTab = { tab ->
                            if (tab == WorkspaceTab.TERMINAL || tab == WorkspaceTab.DEBIAN) {
                                ensureNotificationPermissionIfNeeded()
                            }
                            viewModel.selectTab(tab)
                        }
                    )
                },
                bottomBar = {
                    if (!isWideDesktopLayout && !useNavigationRail) {
                        NavigationBar(
                            containerColor = palette.sidebar,
                            windowInsets = WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                            )
                        ) {
                            var moreNavExpanded by rememberSaveable { mutableStateOf(false) }
                            val navItems = listOf(
                                Triple(WorkspaceTab.AGENT, "Agente", Icons.Default.AutoAwesome),
                                Triple(WorkspaceTab.DIFFS, "Diffs", Icons.Default.Difference),
                                Triple(WorkspaceTab.TERMINAL, "Terminal", Icons.Default.Terminal),
                                Triple(WorkspaceTab.PROVIDERS, "Ajustes", Icons.Default.ModelTraining)
                            )
                            navItems.forEach { (tab, label, icon) ->
                                val selected = selectedTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        if (tab == WorkspaceTab.TERMINAL) ensureNotificationPermissionIfNeeded()
                                        viewModel.selectTab(tab)
                                    },
                                    icon = { Icon(icon, contentDescription = label) },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = palette.primaryAccent,
                                        selectedTextColor = palette.primaryAccent,
                                        indicatorColor = palette.primaryContainer,
                                        unselectedIconColor = TextSecondary,
                                        unselectedTextColor = TextSecondary
                                    )
                                )
                            }
                            val moreSelected = selectedTab == WorkspaceTab.DEBIAN || selectedTab == WorkspaceTab.EXTENSIONS
                            NavigationBarItem(
                                selected = moreSelected,
                                onClick = { moreNavExpanded = true },
                                icon = {
                                    Box {
                                        Icon(Icons.Default.MoreVert, contentDescription = "Más secciones")
                                        DropdownMenu(
                                            expanded = moreNavExpanded,
                                            onDismissRequest = { moreNavExpanded = false }
                                        ) {
                                            listOf(
                                                Triple(WorkspaceTab.DEBIAN, "Debian", Icons.Default.Dns),
                                                Triple(WorkspaceTab.EXTENSIONS, "Extensiones", Icons.Default.Extension)
                                            ).forEach { (tab, label, icon) ->
                                                DropdownMenuItem(
                                                    text = { Text(label) },
                                                    leadingIcon = { Icon(icon, contentDescription = null) },
                                                    onClick = {
                                                        moreNavExpanded = false
                                                        if (tab == WorkspaceTab.DEBIAN) ensureNotificationPermissionIfNeeded()
                                                        viewModel.selectTab(tab)
                                                    }
                                                )
                                            }
                                        }
                                    }
                                },
                                label = { Text("Más", style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = palette.primaryAccent,
                                    selectedTextColor = palette.primaryAccent,
                                    indicatorColor = palette.primaryContainer,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                )
                            )
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                        .imePadding()
                ) {
                    when (selectedTab) {
                        WorkspaceTab.AGENT -> if (!isProjectSelected) {
                            AgentProjectHubPane(
                                projects = workspaceProjects,
                                activeModelLabel = activeModel.displayName,
                                modeLabel = activePrimaryAgentName ?: activeModeDefinition.label,
                                onCreateProject = { name, template, initGit, initMemory, onError ->
                                    viewModel.createProject(name, template, initGit, initMemory, onError)
                                },
                                onCloneGitProject = { url, optName, onError ->
                                    viewModel.cloneProjectFromGit(url, optName, onError)
                                },
                                onSelectProject = { debianPath, startNewSession ->
                                    viewModel.selectProject(debianPath, startNewSession)
                                },
                                onTogglePinProject = { path -> viewModel.togglePinProject(path) },
                                onRenameProject = { oldPath, newName, onSuccess, onError ->
                                    viewModel.renameProject(oldPath, newName, onSuccess, onError)
                                },
                                onDeleteProject = { path, delSess -> viewModel.deleteProject(path, delSess) },
                                onRepairViteProject = { path -> viewModel.repairViteProject(path) },
                                prootProcesses = prootProcesses,
                                onRefreshProotProcesses = { viewModel.refreshProotProcesses() },
                                onKillProotProcess = { pid -> viewModel.killProotProcess(pid) },
                                onCleanupProotProcesses = { viewModel.cleanupStaleProotProcesses() },
                                unsafeViteIssues = unsafeViteIssues,
                                doctorReport = doctorReport,
                                onRunProotDoctor = { viewModel.runProotDoctor() },
                                onExportProjectZip = { path ->
                                    pendingExportZipPath = path
                                    val slug = dev.jin.coder.agent.WorkspaceProjectManager.sanitizeSlug(
                                        dev.jin.coder.agent.WorkspaceProjectManager.displayNameForPath(path)
                                    ).ifBlank { "proyecto" }
                                    exportZipLauncher.launch("${slug}_backup.zip")
                                },
                                onImportProjectZip = { importZipLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                                onRefreshProjects = { viewModel.refreshProjects() },
                                onOpenProvidersTab = { viewModel.selectTab(WorkspaceTab.PROVIDERS) }
                            )
                        } else AgentChatPane(
                            messages = messages,
                            todos = activeTodos,
                            customCommands = projectConfig.customCommands,
                            customAgents = availableAgents,
                            activePrimaryAgentName = activePrimaryAgentName,
                            workspaceFiles = workspaceFiles,
                            attachedImagesBase64 = attachedImages,
                            mode = activeMode,
                            modeLabel = activePrimaryAgentName ?: activeModeDefinition.label,
                            activeModelLabel = activeModel.displayName,
                            reasoningEffort = providerSettings.reasoningEffortFor(activeModel.providerId, activeModel.id),
                            supportsReasoningEffort = activeModel.supportsReasoningEffort,
                            temperatureOverride = providerSettings.temperatureFor(activeModel.providerId, activeModel.id),
                            maxTokensOverride = providerSettings.maxTokensFor(activeModel.providerId, activeModel.id),
                            contextWindowTokens = activeModel.contextTokens,
                            maxOutputTokens = activeModel.maxOutputTokens,
                            providerReportedTokens = providerReportedTokens,
                            providerInputTokens = providerInputTokens,
                            providerOutputTokens = providerOutputTokens,
                            providerLatencyMillis = providerLatencyMillis,
                            isGenerating = isGenerating,
                            streamingText = streamingText,
                            streamingReasoningSummary = streamingReasoningSummary,
                            activeToolBanner = activeToolBanner,
                            pendingPermission = pendingPermission,
                            pendingQuestion = pendingQuestion,
                            pendingRateLimitRotation = pendingRateLimitRotation,
                            errorMessage = agentError,
                            onSendPrompt = { viewModel.sendPrompt(it) },
                            onStopGeneration = { viewModel.stopGeneration() },
                            onResolvePermission = { viewModel.resolvePermission(it) },
                            onResolveQuestion = { viewModel.resolveQuestion(it) },
                            onResolveRateLimitRotation = { viewModel.resolveRateLimitRotation(it) },
                            onAttachImageUri = { viewModel.attachImageUri(it) },
                            onRemoveAttachedImage = { viewModel.removeAttachedImage(it) },
                            onForkUpToMessage = { viewModel.forkSession(it) },
                            onRetryLastPrompt = { viewModel.retryLastPrompt() },
                            onEditAndResendMessage = { msgId, newText -> viewModel.editAndResendUserMessage(msgId, newText) },
                            onSelectReasoningEffort = { effort -> viewModel.setModelReasoningEffort(activeModel.providerId, activeModel.id, effort) },
                            onSaveModelTuning = { temp, maxTok ->
                                viewModel.setModelTemperature(activeModel.providerId, activeModel.id, temp)
                                viewModel.setModelMaxTokens(activeModel.providerId, activeModel.id, maxTok)
                            },
                            onOpenDiffs = { viewModel.selectTab(WorkspaceTab.DIFFS) },
                            onOpenWorkspaceFile = { viewModel.openWorkspaceFile(it) },
                            onSelectPrimaryAgent = { viewModel.selectPrimaryAgent(it) },
                            onDismissError = { viewModel.clearError() },
                            onResetAntiLoopAndRotate = { viewModel.resetAntiLoopAndRotate() },
                            onSwitchToProxyAndRotate = { viewModel.switchToProxyAndRotate() },
                            onOpenDebianTab = { viewModel.selectTab(WorkspaceTab.DEBIAN) },
                            onOpenProvidersTab = { viewModel.selectTab(WorkspaceTab.PROVIDERS) },
                            activeProjectLabel = activeProjectLabel,
                            onReturnToProjectHub = { viewModel.returnToProjectHub() },
                            enabledToolsets = providerSettings.enabledToolsets,
                            autoInjectMemory = providerSettings.autoInjectMemory,
                            toolMetrics = toolMetrics.values.toList(),
                            onToggleToolset = { id, on -> viewModel.toggleToolset(id, on) },
                            onSetAllToolsets = { on -> viewModel.setAllToolsetsEnabled(on) },
                            onToggleAutoInjectMemory = { on -> viewModel.setAutoInjectMemory(on) },
                            onClearToolMetrics = { viewModel.clearToolMetrics() },
                            queuedPrompts = queuedPrompts,
                            onEnqueuePrompt = { text -> viewModel.enqueuePrompt(text) },
                            onRemoveQueuedPrompt = { idx -> viewModel.removeQueuedPrompt(idx) },
                            savedPrompts = providerSettings.savedPrompts,
                            customSystemPrompt = providerSettings.customSystemPrompt,
                            autoCompactEnabled = providerSettings.autoCompactEnabled,
                            autoCompactThresholdPercent = providerSettings.autoCompactThresholdPercent,
                            onSavePromptTemplate = { t, p -> viewModel.savePromptTemplate(t, p) },
                            onDeletePromptTemplate = { id -> viewModel.deletePromptTemplate(id) },
                            onSaveCustomSystemPrompt = { p -> viewModel.setCustomSystemPrompt(p) },
                            onSaveAutoCompact = { on, pct -> viewModel.setAutoCompactPreferences(on, pct) }
                        )
                        WorkspaceTab.DIFFS -> DiffAndFilesPane(
                            diffs = diffs,
                            workspaceFiles = workspaceFiles,
                            previewFile = previewFile,
                            gitDiffOutput = gitDiffOutput,
                            activeProjectLabel = activeProjectLabel,
                            snapshots = activeSnapshots,
                            onRenameFile = { p, newRel -> viewModel.renameWorkspaceFile(p, newRel) },
                            onDeleteFile = { p -> viewModel.deleteWorkspaceFile(p) },
                            onSearchProject = { q -> viewModel.searchInActiveProject(q) },
                            onCreateCheckpoint = { lbl -> viewModel.createManualCheckpoint(lbl) },
                            onRestoreCheckpoint = { lbl -> viewModel.restoreManualCheckpoint(lbl) },
                            onDeleteCheckpoint = { id -> viewModel.deleteManualCheckpoint(id) },
                            onLoadProjectMemory = { viewModel.loadProjectMemoryText() },
                            onSaveProjectMemory = { text -> viewModel.saveProjectMemoryText(text) },
                            onOpenWebPreview = { showWebPreviewDialog = true },
                            onOpenGitControl = {
                                viewModel.loadGitControlState()
                                showGitControlDialog = true
                            },
                            onRevertAllDiffs = { viewModel.revertAllActiveDiffs() },
                            onRefreshFiles = { viewModel.refreshWorkspaceFiles() },
                            onOpenFile = { viewModel.openWorkspaceFile(it) },
                            onClosePreview = { viewModel.closeFilePreview() },
                            onRevertDiff = { viewModel.revertSpecificDiff(it) },
                            onRevertDiffHunk = { d, idx -> viewModel.revertDiffHunk(d, idx) },
                            editorFontSizeSp = providerSettings.editorFontSizeSp,
                            onEditorFontSizeChange = { sp -> viewModel.setEditorFontSizeSp(sp) },
                            onCreateFile = { path, content -> viewModel.createWorkspaceFile(path, content) },
                            onSaveFile = { path, content -> viewModel.saveWorkspaceFile(path, content) },
                            onRefreshGitDiff = { viewModel.refreshGitDiffStatus() },
                            onClearGitDiff = { viewModel.clearGitDiffOutput() }
                        )
                        WorkspaceTab.TERMINAL -> DebianTerminalPane(
                            lines = activeTerminalLines,
                            isShellRunning = activeTerminalRunning,
                            workingDir = activeTerminalCwd,
                            compatibilityReport = compatReport,
                            commandHistory = remember(providerSettings.terminalHistory, terminalCommandHistory) { (providerSettings.terminalHistory + terminalCommandHistory).distinct().takeLast(80) },
                            onStartShell = {
                                ensureNotificationPermissionIfNeeded()
                                viewModel.startTerminal()
                            },
                            onSendCommand = {
                                ensureNotificationPermissionIfNeeded()
                                viewModel.appendTerminalHistory(it); viewModel.sendTerminalCommand(it)
                            },
                            onSendControl = { viewModel.sendTerminalControl(it) },
                            onResizeTerminal = { r, c -> viewModel.resizeTerminal(r, c) },
                            onSendOutputToChat = { snippet -> viewModel.sendTerminalOutputToChat(snippet) },
                            onFixErrorWithAgent = { err -> viewModel.sendErrorToAgentOrQueue("Terminal", err) },
                            onClearTerminal = { viewModel.clearTerminal() },
                            activeProjectLabel = activeProjectLabel,
                            terminalTabs = terminalTabs.map { it.id to it.label },
                            activeTerminalTabId = activeTerminalTabId,
                            onSelectTerminalTab = { viewModel.selectTerminalTab(it) },
                            onCreateTerminalTab = { viewModel.createTerminalTab() },
                            onCloseTerminalTab = { viewModel.closeTerminalTab(it) },
                            onRenameTerminalTab = { id, label -> viewModel.renameTerminalTab(id, label) },
                            persistedFontSizeSp = providerSettings.terminalFontSizeSp,
                            onFontSizeChange = { sp -> viewModel.setTerminalFontSizeSp(sp) },
                            terminalAliases = providerSettings.terminalAliases,
                            onSaveTerminalAliases = { list -> viewModel.saveTerminalAliases(list) }
                        )
                        WorkspaceTab.DEBIAN -> DebianSetupPane(
                            debianState = debianState,
                            compatReport = compatReport,
                            onInstallDebian = { release: DebianRelease ->
                                ensureNotificationPermissionIfNeeded()
                                viewModel.installDebian(release)
                            },
                            onInitQuickWorkspace = { viewModel.initializeQuickWorkspace() },
                            onWipeDebian = { viewModel.wipeDebian() },
                            onOpenTerminal = {
                                ensureNotificationPermissionIfNeeded()
                                viewModel.selectTab(WorkspaceTab.TERMINAL)
                            },
                            onRefreshDiagnostics = { viewModel.refreshCompatibility() },
                            toolchainState = toolchainState,
                            onInstallToolchain = { selected ->
                                ensureNotificationPermissionIfNeeded()
                                viewModel.installSelectedToolchain(selected)
                            },
                            onCancelToolchain = { viewModel.cancelToolchainInstall() },
                            onRefreshToolchain = { viewModel.refreshToolchainStatus() },
                            persistedToolchainIds = providerSettings.selectedToolchainIds
                                .mapNotNull { id -> dev.jin.coder.proot.ToolchainItemId.entries.firstOrNull { it.id == id } }
                                .toSet(),
                            onToolchainSelectionChange = { ids -> viewModel.saveToolchainSelection(ids) },
                            debianDiskUsageText = debianDiskUsageText,
                            onRefreshDiskUsage = { viewModel.refreshDebianDiskUsage() },
                            onCleanDebianCaches = { viewModel.cleanDebianCaches() }
                        )
                        WorkspaceTab.PROVIDERS -> ProvidersSettingsPane(
                            settings = providerSettings,
                            liveModelsByProvider = liveModelsByProvider,
                            refreshingProviderId = refreshingProviderId,
                            refreshMessage = modelRefreshMsg,
                            mcpServers = providerSettings.mcpServers,
                            discoveredMcpTools = discoveredMcpTools,
                            mcpStatusMessage = mcpStatusMessage,
                            pluginState = pluginState,
                            serverState = serverState,
                            githubOAuthState = githubOAuthState,
                            egressState = egressState,
                            onSelectModel = { pId, mId -> viewModel.selectModel(pId, mId) },
                            onSaveProviderConfig = { pId, key, url -> viewModel.saveProviderConfig(pId, key, url) },
                            onRefreshModels = { pId -> viewModel.refreshLiveModels(pId) },
                            onSaveCustomProvider = { name, url, proto, model, key, reqKey, vis, reas, extraCsv, existingId ->
                                viewModel.saveCustomProvider(name, url, proto, model, key, reqKey, vis, reas, extraCsv, existingId)
                            },
                            onDeleteCustomProvider = { pId -> viewModel.deleteCustomProvider(pId) },
                            onUpdateApprovalSettings = { safe, bash -> viewModel.updateApprovalSettings(safe, bash) },
                            onSaveEgressConfig = { cfg -> viewModel.saveEgressConfig(cfg) },
                            onInstallWarpClient = { viewModel.installWarpClient() },
                            onConnectOrDisconnectEgress = { viewModel.connectOrDisconnectEgress() },
                            onRotateEgressNow = { viewModel.rotateEgressNow("manual") },
                            onSelectTheme = { presetId -> viewModel.setThemePreset(presetId) },
                            onToggleAmoledHighContrast = { viewModel.setAmoledHighContrastText(it) },
                            onToggleTerminalFollowsTheme = { viewModel.setTerminalFollowsTheme(it) },
                            onSaveCustomTheme = { spec -> viewModel.saveCustomThemeSpec(spec) },
                            onToggleBiometricLock = { enabled -> viewModel.setBiometricLockEnabled(enabled) },
                            onToggleKeepScreenOn = { enabled -> viewModel.setKeepScreenOnDuringTasks(enabled) },
                            onToggleNotifyOnCompletion = { enabled -> viewModel.setNotifyOnTaskCompletion(enabled) },
                            testingProviderId = testingProviderId,
                            providerTestResults = providerTestResults,
                            onTestProviderConnection = { pId, key, url -> viewModel.testProviderConnection(pId, key, url) },
                            onExportSettingsJson = { viewModel.exportNonSecretSettingsJson() },
                            onExportEncryptedSettingsJson = { pw -> viewModel.exportEncryptedSettingsJson(pw) },
                            onImportSettingsJson = { json, pw -> viewModel.importSettingsJsonMaybeEncrypted(json, pw) },
                            onReloadPlugins = { viewModel.reloadPlugins() },
                            onInstallNodeForPlugins = { viewModel.installNodeForPlugins() },
                            onCreateStarterPlugin = { viewModel.createStarterPlugin() },
                            onToggleServer = { exposeLan -> viewModel.toggleLocalServer(exposeLan) },
                            onStartGithubOAuth = { viewModel.startGithubCopilotOAuth() },
                            onCancelGithubOAuth = { viewModel.cancelGithubOAuth() },
                            onAddMcpServer = { name, url, token -> viewModel.addMcpServer(name, url, token) },
                            onAddLocalStdioMcpServer = { name, cmd -> viewModel.addLocalStdioMcpServer(name, cmd) },
                            onToggleMcpServer = { name -> viewModel.toggleMcpServer(name) },
                            onRemoveMcpServer = { name -> viewModel.removeMcpServer(name) },
                            onRefreshMcpTools = { viewModel.refreshMcpTools() }
                        )
                        WorkspaceTab.EXTENSIONS -> PluginSectionsPane(
                            sections = pluginState.uiSections,
                            onSendPrompt = { viewModel.sendPrompt(it) },
                            onRunUiAction = { viewModel.runPluginUiAction(it) },
                            onRunWorkflow = { dispatchPluginWorkflow(it) }
                        )
                    }
                }
            }
        }

        if (isWideDesktopLayout) {
            Row(modifier = Modifier.fillMaxSize()) {
                Surface(
                    color = palette.sidebar,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier
                        .width(280.dp)
                        .fillMaxHeight()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(
                                WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)
                            )
                    ) {
                        sidebarContent()
                    }
                }
                Box(modifier = Modifier.weight(1f)) {
                    if (isProjectSelected && selectedTab == WorkspaceTab.AGENT && splitSideMode != 0) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            Box(modifier = Modifier.weight(1f)) {
                                workspaceBody()
                            }
                            Surface(
                                color = palette.border,
                                modifier = Modifier.width(1.dp).fillMaxHeight()
                            ) {}
                            Column(modifier = Modifier.weight(0.95f).fillMaxHeight()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().background(palette.surface).padding(horizontal = 8.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextButton(onClick = { splitSideMode = 1 }) {
                                        Text("Diffs/Editor", color = if (splitSideMode == 1) palette.primaryAccent else TextSecondary, style = MaterialTheme.typography.labelSmall)
                                    }
                                    TextButton(onClick = { splitSideMode = 2 }) {
                                        Text("Terminal", color = if (splitSideMode == 2) palette.primaryAccent else TextSecondary, style = MaterialTheme.typography.labelSmall)
                                    }
                                    Spacer(Modifier.weight(1f))
                                    TextButton(onClick = { splitSideMode = 0 }) {
                                        Text("Cerrar panel", color = TextMuted, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                Box(modifier = Modifier.weight(1f)) {
                                    if (splitSideMode == 1) {
                                        DiffAndFilesPane(
                                            diffs = diffs,
                                            workspaceFiles = workspaceFiles,
                                            previewFile = previewFile,
                                            gitDiffOutput = gitDiffOutput,
                                            activeProjectLabel = activeProjectLabel,
                                            snapshots = activeSnapshots,
                                            onRenameFile = { p, newRel -> viewModel.renameWorkspaceFile(p, newRel) },
                                            onDeleteFile = { p -> viewModel.deleteWorkspaceFile(p) },
                                            onSearchProject = { q -> viewModel.searchInActiveProject(q) },
                                            onCreateCheckpoint = { lbl -> viewModel.createManualCheckpoint(lbl) },
                                            onRestoreCheckpoint = { lbl -> viewModel.restoreManualCheckpoint(lbl) },
                                            onDeleteCheckpoint = { id -> viewModel.deleteManualCheckpoint(id) },
                                            onLoadProjectMemory = { viewModel.loadProjectMemoryText() },
                                            onSaveProjectMemory = { text -> viewModel.saveProjectMemoryText(text) },
                                            onOpenWebPreview = { showWebPreviewDialog = true },
                                            onOpenGitControl = { viewModel.loadGitControlState(); showGitControlDialog = true },
                                            onRevertAllDiffs = { viewModel.revertAllActiveDiffs() },
                                            onRefreshFiles = { viewModel.refreshWorkspaceFiles() },
                                            onOpenFile = { viewModel.openWorkspaceFile(it) },
                                            onClosePreview = { viewModel.closeFilePreview() },
                                            onRevertDiff = { viewModel.revertSpecificDiff(it) },
                            onRevertDiffHunk = { d, idx -> viewModel.revertDiffHunk(d, idx) },
                            editorFontSizeSp = providerSettings.editorFontSizeSp,
                            onEditorFontSizeChange = { sp -> viewModel.setEditorFontSizeSp(sp) },
                                            onCreateFile = { path, content -> viewModel.createWorkspaceFile(path, content) },
                                            onSaveFile = { path, content -> viewModel.saveWorkspaceFile(path, content) },
                                            onRefreshGitDiff = { viewModel.refreshGitDiffStatus() },
                                            onClearGitDiff = { viewModel.clearGitDiffOutput() }
                                        )
                                    } else {
                                        DebianTerminalPane(
                                            lines = activeTerminalLines,
                                            isShellRunning = activeTerminalRunning,
                                            workingDir = activeTerminalCwd,
                                            compatibilityReport = compatReport,
                                            commandHistory = remember(providerSettings.terminalHistory, terminalCommandHistory) { (providerSettings.terminalHistory + terminalCommandHistory).distinct().takeLast(80) },
                                            onStartShell = { ensureNotificationPermissionIfNeeded(); viewModel.startTerminal() },
                                            onSendCommand = { ensureNotificationPermissionIfNeeded(); viewModel.appendTerminalHistory(it); viewModel.sendTerminalCommand(it) },
                                            onSendControl = { viewModel.sendTerminalControl(it) },
                                            onResizeTerminal = { r, c -> viewModel.resizeTerminal(r, c) },
                                            onSendOutputToChat = { snippet -> viewModel.sendTerminalOutputToChat(snippet) },
                                            onFixErrorWithAgent = { err -> viewModel.sendErrorToAgentOrQueue("Terminal", err) },
                                            onClearTerminal = { viewModel.clearTerminal() },
                                            activeProjectLabel = activeProjectLabel,
                                            terminalTabs = terminalTabs.map { it.id to it.label },
                                            activeTerminalTabId = activeTerminalTabId,
                                            onSelectTerminalTab = { viewModel.selectTerminalTab(it) },
                                            onCreateTerminalTab = { viewModel.createTerminalTab() },
                                            onCloseTerminalTab = { viewModel.closeTerminalTab(it) },
                            onRenameTerminalTab = { id, label -> viewModel.renameTerminalTab(id, label) },
                            persistedFontSizeSp = providerSettings.terminalFontSizeSp,
                            onFontSizeChange = { sp -> viewModel.setTerminalFontSizeSp(sp) },
                            terminalAliases = providerSettings.terminalAliases,
                            onSaveTerminalAliases = { list -> viewModel.saveTerminalAliases(list) }
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Box(modifier = Modifier.fillMaxSize()) {
                            workspaceBody()
                            if (isProjectSelected && selectedTab == WorkspaceTab.AGENT) {
                                Surface(
                                    color = palette.surfaceElevated,
                                    border = BorderStroke(1.dp, palette.border),
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(end = 16.dp, bottom = 76.dp)
                                        .clickable { splitSideMode = 1 }
                                ) {
                                    Text(
                                        text = "Vista dividida",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.secondaryAccent,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(
                        drawerContainerColor = palette.sidebar,
                        windowInsets = WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Vertical + WindowInsetsSides.Start
                        ),
                        modifier = Modifier.width(300.dp)
                    ) {
                        sidebarContent()
                    }
                }
            ) {
                if (useNavigationRail) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        NavigationRail(
                            containerColor = palette.sidebar,
                            windowInsets = WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Vertical + WindowInsetsSides.Start
                            )
                        ) {
                            listOf(
                                Triple(WorkspaceTab.AGENT, "Agente", Icons.Default.AutoAwesome),
                                Triple(WorkspaceTab.DIFFS, "Diffs", Icons.Default.Difference),
                                Triple(WorkspaceTab.TERMINAL, "Term", Icons.Default.Terminal),
                                Triple(WorkspaceTab.DEBIAN, "Debian", Icons.Default.Dns),
                                Triple(WorkspaceTab.PROVIDERS, "Ajustes", Icons.Default.ModelTraining)
                            ).forEach { (tab, label, icon) ->
                                NavigationRailItem(
                                    selected = selectedTab == tab,
                                    onClick = {
                                        if (tab == WorkspaceTab.TERMINAL || tab == WorkspaceTab.DEBIAN) {
                                            ensureNotificationPermissionIfNeeded()
                                        }
                                        viewModel.selectTab(tab)
                                    },
                                    icon = { Icon(icon, contentDescription = label, modifier = Modifier.size(18.dp)) },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = palette.primaryAccent,
                                        selectedTextColor = palette.primaryAccent,
                                        indicatorColor = palette.primaryContainer,
                                        unselectedIconColor = TextSecondary,
                                        unselectedTextColor = TextSecondary
                                    )
                                )
                            }
                        }
                        Box(modifier = Modifier.weight(1f)) {
                            workspaceBody()
                        }
                    }
                } else {
                    workspaceBody()
                }
            }
        }
    }
}

@Composable
private fun OpenCodeDesktopSidebar(
    sessions: List<SessionEntity>,
    activeSessionId: String?,
    debianState: DebianInstallState,
    serverState: OpenCodeServerState,
    executionModeLabel: String,
    workspaceFileCount: Int,
    pluginCount: Int,
    onNewSession: () -> Unit,
    onNewWorktree: () -> Unit,
    onSelectSession: (String) -> Unit,
    pinnedSessionIds: Set<String> = emptySet(),
    archivedSessionIds: Set<String> = emptySet(),
    onTogglePinSession: (String) -> Unit = {},
    onToggleArchiveSession: (String) -> Unit = {},
    onExportActiveMd: (() -> Unit)? = null,
    onExportActiveJson: (() -> Unit)? = null,
    onDeleteSession: (String) -> Unit,
    onSearchMessages: (suspend (String) -> List<Pair<SessionEntity, dev.jin.coder.data.MessageEntity>>)? = null,
    onOpenDebianTab: () -> Unit
) {
    val palette = LocalOpenCodePalette.current
    var chatSearchQuery by rememberSaveable { mutableStateOf("") }
    var chatSearchResults by remember { mutableStateOf<List<Pair<SessionEntity, dev.jin.coder.data.MessageEntity>>>(emptyList()) }
    LaunchedEffect(chatSearchQuery) {
        chatSearchResults = if (chatSearchQuery.trim().length >= 2 && onSearchMessages != null) {
            onSearchMessages(chatSearchQuery)
        } else {
            emptyList()
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                color = palette.primaryContainer,
                shape = RoundedCornerShape(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Code,
                    contentDescription = null,
                    tint = palette.primaryAccent,
                    modifier = Modifier
                        .padding(7.dp)
                        .size(20.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("JinCoder", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text("Desktop · Android", style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
            if (serverState.isRunning) {
                Surface(
                    color = FreeBadgeContainer,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = ":${serverState.port}",
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = FreeBadgeGreen,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onNewSession,
                colors = ButtonDefaults.buttonColors(containerColor = palette.primaryAccent, contentColor = palette.bg),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("new_session_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Sesión", style = MaterialTheme.typography.labelMedium)
            }

            OutlinedButton(
                onClick = onNewWorktree,
                border = BorderStroke(1.dp, palette.border),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("new_worktree_button")
            ) {
                Icon(
                    Icons.Default.AccountTree,
                    contentDescription = null,
                    tint = palette.secondaryAccent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text("Worktree", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
            }
        }

        Spacer(Modifier.height(14.dp))

        Text(
            text = "SESIONES",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )
        Spacer(Modifier.height(6.dp))

        if (onSearchMessages != null) {
            OutlinedTextField(
                value = chatSearchQuery,
                onValueChange = { chatSearchQuery = it },
                singleLine = true,
                placeholder = { Text("Buscar en chats…", style = MaterialTheme.typography.labelSmall) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
                trailingIcon = if (chatSearchQuery.isNotEmpty()) ({
                    IconButton(onClick = { chatSearchQuery = "" }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Limpiar", modifier = Modifier.size(14.dp))
                    }
                }) else null,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.primaryAccent,
                    unfocusedBorderColor = palette.border,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                ),
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).testTag("sidebar_chat_search")
            )
        }

        var sessionFilter by rememberSaveable { mutableStateOf(0) }
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("Todas", "Fijadas", "Archivo").forEachIndexed { idx, lbl ->
                val sel = sessionFilter == idx
                Surface(
                    color = if (sel) palette.primaryContainer else palette.sidebar,
                    border = BorderStroke(1.dp, if (sel) palette.primaryAccent else palette.border),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.clickable { sessionFilter = idx }
                ) {
                    Text(
                        lbl,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (sel) palette.primaryAccent else TextSecondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            if (onExportActiveMd != null) {
                Text(
                    ".md",
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondaryAccent,
                    modifier = Modifier.clickable { onExportActiveMd() }.padding(horizontal = 4.dp, vertical = 4.dp)
                )
            }
            if (onExportActiveJson != null) {
                Text(
                    ".json",
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondaryAccent,
                    modifier = Modifier.clickable { onExportActiveJson() }.padding(horizontal = 4.dp, vertical = 4.dp)
                )
            }
        }
        val filteredSessions = remember(sessions, pinnedSessionIds, archivedSessionIds, sessionFilter) {
            val base = when (sessionFilter) {
                1 -> sessions.filter { it.id in pinnedSessionIds && it.id !in archivedSessionIds }
                2 -> sessions.filter { it.id in archivedSessionIds }
                else -> sessions.filter { it.id !in archivedSessionIds }
            }
            base.sortedByDescending { it.id in pinnedSessionIds }
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (chatSearchQuery.trim().length >= 2 && onSearchMessages != null) {
                if (chatSearchResults.isEmpty()) {
                    item {
                        Text("Sin mensajes coincidentes.", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    }
                } else {
                    items(chatSearchResults, key = { it.second.id }) { (session, msg) ->
                        Surface(
                            color = palette.surfaceElevated,
                            border = BorderStroke(1.dp, palette.border),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().clickable {
                                chatSearchQuery = ""
                                onSelectSession(session.id)
                            }
                        ) {
                            Column(Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                                Text(session.title, style = MaterialTheme.typography.labelSmall, color = palette.primaryAccent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(msg.content.replace('\n', ' ').take(100), style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            } else {
            items(filteredSessions, key = { it.id }) { session ->
                val isSelected = session.id == activeSessionId
                val isPinned = session.id in pinnedSessionIds
                val isArchived = session.id in archivedSessionIds
                Surface(
                    color = if (isSelected) palette.surfaceElevated else palette.sidebar,
                    border = BorderStroke(1.dp, if (isSelected) palette.primaryAccent.copy(alpha = 0.6f) else palette.border),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectSession(session.id) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = session.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (!session.branchName.isNullOrBlank()) {
                                    Spacer(Modifier.width(6.dp))
                                    Surface(
                                        color = palette.secondaryContainer,
                                        shape = RoundedCornerShape(4.dp)
                                    ) {
                                        Text(
                                            text = session.branchName,
                                            fontFamily = JetBrainsMonoFamily,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.secondaryAccent,
                                            maxLines = 1,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = "${session.mode} · ${session.modelId}",
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (session.mode == AgentMode.BUILD.name) palette.primaryAccent else palette.secondaryAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = if (isPinned) "★" else "☆",
                            color = if (isPinned) palette.primaryAccent else TextMuted,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.clickable { onTogglePinSession(session.id) }.padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                        Text(
                            text = if (isArchived) "↩" else "⇣",
                            color = if (isArchived) palette.secondaryAccent else TextMuted,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.clickable { onToggleArchiveSession(session.id) }.padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                        IconButton(onClick = { onDeleteSession(session.id) }) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Eliminar sesión",
                                tint = TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
            }
        }

        HorizontalDivider(color = palette.border, modifier = Modifier.padding(vertical = 10.dp))

        // Debian PRoot status widget in sidebar
        Surface(
            color = palette.surface,
            border = BorderStroke(1.dp, palette.border),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenDebianTab() }
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val isInstalled = debianState is DebianInstallState.Installed
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isInstalled) StatusSuccess else StatusWarning)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = when (debianState) {
                            is DebianInstallState.Installed -> if (debianState.isFullRootfs) "Debian PRoot listo" else "Workspace activo"
                            is DebianInstallState.Downloading -> "Descargando Debian..."
                            is DebianInstallState.Extracting -> "Extrayendo Debian..."
                            else -> "Configurar Debian"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "$executionModeLabel · $workspaceFileCount archivos · $pluginCount plugins",
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
private fun PluginSectionsPane(
    sections: List<PluginUiSection>,
    onSendPrompt: (String) -> Unit,
    onRunUiAction: (String) -> Unit,
    onRunWorkflow: (String) -> Unit
) {
    val palette = LocalOpenCodePalette.current
    if (sections.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Extension, contentDescription = null, tint = TextMuted, modifier = Modifier.size(32.dp))
                Spacer(Modifier.height(10.dp))
                Text("No hay secciones de plugin cargadas", color = TextSecondary)
                Text("Los plugins pueden aportar pantallas declarativas en ui.sections.", color = TextMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(sections, key = { "${it.pluginName}:${it.id}" }) { section ->
            Surface(
                color = palette.surface,
                border = BorderStroke(1.dp, palette.border),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val sectionIcon = when (section.icon.lowercase()) {
                            "code" -> Icons.Default.Code
                            "search" -> Icons.Default.Search
                            "terminal" -> Icons.Default.Terminal
                            "database" -> Icons.Default.Dns
                            else -> Icons.Default.Extension
                        }
                        Icon(sectionIcon, contentDescription = null, tint = palette.primaryAccent, modifier = Modifier.size(24.dp))
                        Column {
                            Text(section.title, color = TextPrimary, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text("${section.pluginName} · ${section.description}", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    section.elements.forEach { element ->
                        when (element.type) {
                            "heading" -> Text(element.text, color = TextPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            "text" -> Text(element.text, color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                            "divider" -> HorizontalDivider(color = palette.border)
                            "prompt" -> OutlinedButton(onClick = { onSendPrompt(element.text) }, modifier = Modifier.fillMaxWidth()) {
                                Text(element.label.ifBlank { "Enviar prompt" }, maxLines = 2)
                            }
                            "action" -> OutlinedButton(
                                onClick = { element.targetId?.let(onRunUiAction) },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(element.label.ifBlank { "Ejecutar acción" }, maxLines = 2) }
                            "workflow" -> OutlinedButton(
                                onClick = { element.targetId?.let(onRunWorkflow) },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(element.label.ifBlank { "Iniciar flujo" }, maxLines = 2) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OpenCodeTopHeader(
    showMenuButton: Boolean,
    sessionTitle: String,
    branchName: String?,
    mode: AgentMode,
    modeId: String,
    modeLabel: String,
    modeOptions: List<AgentModeDefinition>,
    activePrimaryAgentName: String?,
    modelLabel: String,
    showReasoningEffort: Boolean,
    reasoningEffort: String,
    onSelectReasoningEffort: (String) -> Unit,
    contextWindow: String,
    contextTokens: Int,
    isFreeModel: Boolean,
    tokenEstimate: Int,
    egressState: EgressRuntimeState,
    selectedTab: WorkspaceTab,
    showDesktopTabs: Boolean,
    onMenuClick: () -> Unit,
    onOpenPaletteClick: () -> Unit,
    onSelectMode: (String) -> Unit,
    onModelChipClick: () -> Unit,
    onUndoClick: () -> Unit,
    onRedoClick: () -> Unit,
    onForkClick: () -> Unit,
    onShareClick: () -> Unit,
    onSelectTab: (WorkspaceTab) -> Unit
) {
    val palette = LocalOpenCodePalette.current
    var modeMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var effortMenuExpanded by rememberSaveable { mutableStateOf(false) }
    Surface(
        color = palette.sidebar,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    if (showDesktopTabs) {
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End)
                    } else {
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                    }
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showMenuButton) {
                    IconButton(
                        onClick = onMenuClick,
                        modifier = Modifier.testTag("open_drawer_button")
                    ) {
                        Icon(Icons.Default.Menu, contentDescription = "Abrir panel lateral", tint = TextPrimary)
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = sessionTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (!branchName.isNullOrBlank()) {
                            Spacer(Modifier.width(6.dp))
                            Surface(
                                color = palette.secondaryContainer,
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = branchName,
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.secondaryAccent,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable { onModelChipClick() }
                    ) {
                        Text(
                            text = modelLabel,
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isFreeModel) {
                            Spacer(Modifier.width(6.dp))
                            Surface(color = FreeBadgeContainer, shape = RoundedCornerShape(4.dp)) {
                                Text(
                                    text = "FREE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = FreeBadgeGreen,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        val pct = ((tokenEstimate * 100.0) / contextTokens.coerceAtLeast(1)).toInt().coerceIn(0, 100)
                        Text(
                            text = if (tokenEstimate > 0) "~${tokenEstimate}t ($pct%)" else "$contextWindow ctx",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            maxLines = 1
                        )
                        if (egressState.isRotating || egressState.isConnected) {
                            Spacer(Modifier.width(6.dp))
                            Surface(
                                color = if (egressState.isRotating) palette.primaryContainer else FreeBadgeContainer,
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = when {
                                        egressState.isRotating -> "ROTANDO"
                                        !egressState.countryCode.isNullOrBlank() -> "${egressState.mode.displayName}:${egressState.countryCode}"
                                        else -> egressState.mode.displayName
                                    },
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (egressState.isRotating) palette.primaryAccent else FreeBadgeGreen,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }

                IconButton(
                    onClick = onOpenPaletteClick,
                    modifier = Modifier.testTag("command_palette_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Paleta de comandos OpenCode",
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Registry-driven mode selector: native and plugin-contributed definitions share one UI.
                Box {
                    Surface(
                        color = if (mode == AgentMode.BUILD) palette.primaryContainer else palette.secondaryContainer,
                        border = BorderStroke(
                            1.dp,
                            if (mode == AgentMode.BUILD) palette.primaryAccent else palette.secondaryAccent
                        ),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable { modeMenuExpanded = true }
                            .testTag("mode_toggle_button")
                    ) {
                        Text(
                            text = activePrimaryAgentName?.uppercase() ?: modeLabel,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (mode == AgentMode.BUILD) palette.primaryAccent else palette.secondaryAccent,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = modeMenuExpanded,
                        onDismissRequest = { modeMenuExpanded = false }
                    ) {
                        modeOptions.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(option.label, fontWeight = if (option.id.equals(modeId, true)) FontWeight.Bold else FontWeight.SemiBold)
                                        if (option.description.isNotBlank()) {
                                            Text(option.description, style = MaterialTheme.typography.labelSmall, maxLines = 2)
                                        }
                                        if (!option.pluginName.isNullOrBlank()) {
                                            Text("Plugin: ${option.pluginName}", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                },
                                onClick = {
                                    modeMenuExpanded = false
                                    onSelectMode(option.id)
                                },
                                modifier = Modifier.testTag("mode_option_${option.id}")
                            )
                        }
                    }
                }

                if (showReasoningEffort) {
                    Box {
                        TextButton(
                            onClick = { effortMenuExpanded = true },
                            modifier = Modifier.testTag("reasoning_effort_button")
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(reasoningEffort.uppercase(), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                        DropdownMenu(
                            expanded = effortMenuExpanded,
                            onDismissRequest = { effortMenuExpanded = false }
                        ) {
                            ModelReasoningEffort.options.forEach { effort ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(effort.replaceFirstChar { it.uppercase() }, fontWeight = if (effort == reasoningEffort) FontWeight.Bold else FontWeight.Normal)
                                            if (effort == ModelReasoningEffort.AUTO) {
                                                Text("Deja que el proveedor elija", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                            }
                                        }
                                    },
                                    onClick = {
                                        effortMenuExpanded = false
                                        onSelectReasoningEffort(effort)
                                    },
                                    modifier = Modifier.testTag("reasoning_effort_$effort")
                                )
                            }
                        }
                    }
                }

                if (showDesktopTabs) {
                    IconButton(
                        onClick = onUndoClick,
                        modifier = Modifier.testTag("header_undo_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Undo,
                            contentDescription = "Revertir snapshot (/undo)",
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    IconButton(
                        onClick = onRedoClick,
                        modifier = Modifier.testTag("header_redo_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Redo,
                            contentDescription = "Reaplicar snapshot (/redo)",
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    IconButton(
                        onClick = onForkClick,
                        modifier = Modifier.testTag("header_fork_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.CallSplit,
                            contentDescription = "Bifurcar sesión (/fork)",
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    IconButton(
                        onClick = onShareClick,
                        modifier = Modifier.testTag("header_share_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "Exportar y compartir sesión (/share)",
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else {
                    var actionsMenuExpanded by remember { mutableStateOf(false) }
                    IconButton(
                        onClick = onUndoClick,
                        modifier = Modifier.testTag("header_undo_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Undo,
                            contentDescription = "Revertir snapshot (/undo)",
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { actionsMenuExpanded = true },
                            modifier = Modifier.testTag("header_more_actions_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Más acciones de sesión",
                                tint = TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = actionsMenuExpanded,
                            onDismissRequest = { actionsMenuExpanded = false },
                            modifier = Modifier.background(palette.surfaceElevated)
                        ) {
                            DropdownMenuItem(
                                text = { Text("Reaplicar (/redo)", color = TextPrimary) },
                                leadingIcon = {
                                    Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = null, tint = TextSecondary)
                                },
                                onClick = {
                                    actionsMenuExpanded = false
                                    onRedoClick()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Bifurcar sesión (/fork)", color = TextPrimary) },
                                leadingIcon = {
                                    Icon(Icons.AutoMirrored.Filled.CallSplit, contentDescription = null, tint = TextSecondary)
                                },
                                onClick = {
                                    actionsMenuExpanded = false
                                    onForkClick()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Compartir / Exportar (/share)", color = TextPrimary) },
                                leadingIcon = {
                                    Icon(Icons.Default.Share, contentDescription = null, tint = TextSecondary)
                                },
                                onClick = {
                                    actionsMenuExpanded = false
                                    onShareClick()
                                }
                            )
                        }
                    }
                }
            }

            if (showDesktopTabs) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val tabs = listOf(
                        WorkspaceTab.AGENT to "Agente",
                        WorkspaceTab.DIFFS to "Diffs & Archivos",
                        WorkspaceTab.TERMINAL to "Terminal Debian",
                        WorkspaceTab.DEBIAN to "Entorno PRoot",
                        WorkspaceTab.PROVIDERS to "Modelos, Plugins & Temas",
                        WorkspaceTab.EXTENSIONS to "Extensiones"
                    )
                    tabs.forEach { (tab, title) ->
                        val active = selectedTab == tab
                        Surface(
                            color = if (active) palette.primaryContainer else palette.surface,
                            border = BorderStroke(1.dp, if (active) palette.primaryAccent else palette.border),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { onSelectTab(tab) }
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (active) palette.primaryAccent else TextSecondary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class PaletteActionItem(
    val title: String,
    val subtitle: String,
    val onRun: () -> Unit
)

@Composable
private fun OpenCodeCommandPaletteDialog(
    query: String,
    onQueryChange: (String) -> Unit,
    projectConfig: dev.jin.coder.agent.OpencodeProjectConfigData,
    agentOptions: List<CustomAgentSpec>,
    modeOptions: List<AgentModeDefinition>,
    pluginUiActions: List<PluginUiAction>,
    pluginWorkflows: List<PluginWorkflow>,
    pluginPrompts: List<PluginPrompt>,
    onDismiss: () -> Unit,
    onExecuteSlash: (String) -> Unit,
    onSelectPrimaryAgent: (String?) -> Unit,
    onSelectMode: (String) -> Unit,
    onRunPluginUiAction: (String) -> Unit,
    onRunPluginWorkflow: (String) -> Unit,
    onUsePluginPrompt: (String) -> Unit,
    onOpenPluginSections: () -> Unit,
    onSelectTheme: (String) -> Unit
) {
    val palette = LocalOpenCodePalette.current
    val items = remember(projectConfig, agentOptions, modeOptions, pluginUiActions, pluginWorkflows, pluginPrompts) {
        buildList {
            add(PaletteActionItem("/new", "Crear nueva sesión de chat") { onExecuteSlash("/new") })
            add(PaletteActionItem("/status", "Ver proveedor, modelo, contexto, MCP y Debian") { onExecuteSlash("/status") })
            add(PaletteActionItem("/help", "Mostrar guía de comandos y atajos") { onExecuteSlash("/help") })
            add(PaletteActionItem("/compact", "Resumir y compactar historial (/summarize)") { onExecuteSlash("/compact") })
            add(PaletteActionItem("/undo", "Revertir último snapshot de workspace") { onExecuteSlash("/undo") })
            add(PaletteActionItem("/redo", "Reaplicar snapshot revertido") { onExecuteSlash("/redo") })
            add(PaletteActionItem("/fork", "Bifurcar conversación actual") { onExecuteSlash("/fork") })
            add(PaletteActionItem("/share", "Exportar y compartir sesión (/export)") { onExecuteSlash("/share") })
            add(PaletteActionItem("/init", "Generar/actualizar AGENTS.md del proyecto") { onExecuteSlash("/init") })
            add(PaletteActionItem("/serve", "Iniciar/detener API local opencode serve :4096") { onExecuteSlash("/serve") })
            add(PaletteActionItem("/rotate", "Rotar IP WARP / Egress ahora manteniendo sesión") { onExecuteSlash("/rotate") })
            add(PaletteActionItem("/warp", "Ver estado de Cloudflare WARP y anti-FreeLimit") { onExecuteSlash("/warp") })
            add(PaletteActionItem("/warp install", "Descargar e instalar cliente WARP (usque)") { onExecuteSlash("/warp install") })
            add(PaletteActionItem("/warp on", "Conectar túnel proxy Cloudflare WARP") { onExecuteSlash("/warp on") })
            add(PaletteActionItem("/warp off", "Desconectar túnel proxy Cloudflare WARP") { onExecuteSlash("/warp off") })
            add(PaletteActionItem("/diffs", "Abrir Diffs, Archivos y Git Diff") { onExecuteSlash("/diffs") })
            add(PaletteActionItem("/terminal", "Abrir Terminal Debian PRoot") { onExecuteSlash("/terminal") })
            add(PaletteActionItem("/models", "Seleccionar proveedor y modelo IA") { onExecuteSlash("/models") })
            add(PaletteActionItem("/mcp", "Gestionar y descubrir servidores MCP") { onExecuteSlash("/mcp") })
            add(PaletteActionItem("/plugins", "Recargar plugins OpenCode") { onExecuteSlash("/plugins") })
            add(PaletteActionItem("Extensiones de plugins", "Abrir secciones de UI aportadas por plugins") { onOpenPluginSections() })
            add(PaletteActionItem("/debian", "Configurar entorno Debian PRoot") { onExecuteSlash("/debian") })
            add(PaletteActionItem("/clear", "Limpiar mensajes de la sesión") { onExecuteSlash("/clear") })
            modeOptions.forEach { mode ->
                add(PaletteActionItem("Modo: ${mode.label}", mode.description) { onSelectMode(mode.id) })
            }
            pluginUiActions.forEach { action ->
                add(PaletteActionItem("Plugin: ${action.label}", action.description) { onRunPluginUiAction(action.id) })
            }
            pluginWorkflows.forEach { workflow ->
                add(PaletteActionItem("Flujo: ${workflow.label}", "${workflow.pluginName} · ${workflow.description}") { onRunPluginWorkflow(workflow.id) })
            }
            pluginPrompts.forEach { prompt ->
                add(PaletteActionItem("Prompt: ${prompt.label}", "${prompt.pluginName} · ${prompt.description}") { onUsePluginPrompt(prompt.content) })
            }
            agentOptions.filter { it.mode != "subagent" }.forEach { ag ->
                add(PaletteActionItem("Agente: ${ag.name}", ag.description) { onSelectPrimaryAgent(ag.name) })
            }
            projectConfig.customCommands.forEach { cmd ->
                add(PaletteActionItem("/${cmd.name}", cmd.description) { onExecuteSlash("/${cmd.name}") })
            }
            dev.jin.coder.ui.theme.OpenCodeThemePreset.entries.forEach { preset ->
                add(PaletteActionItem("Tema: ${preset.displayName}", "Cambiar paleta de color") { onSelectTheme(preset.name) })
            }
        }
    }
    val filtered = remember(items, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) items else items.filter {
            it.title.lowercase().contains(q) || it.subtitle.lowercase().contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Paleta de Comandos OpenCode", color = TextPrimary) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    placeholder = { Text("Buscar comando, agente o tema...", color = TextMuted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.primaryAccent,
                        unfocusedBorderColor = palette.border,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("command_palette_input")
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filtered) { item ->
                        Surface(
                            color = palette.surfaceElevated,
                            border = BorderStroke(1.dp, palette.border),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clickable { item.onRun() }
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Text(
                                    text = item.title,
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = palette.primaryAccent
                                )
                                Text(
                                    text = item.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar", color = TextSecondary)
            }
        },
        modifier = Modifier.testTag("command_palette_dialog")
    )
}
