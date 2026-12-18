package com.example.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.ModelTraining
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Terminal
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
import com.example.agent.OpenCodeServerState
import com.example.ai.ProviderCatalog
import com.example.data.AgentMode
import com.example.data.SessionEntity
import com.example.egress.EgressMode
import com.example.egress.EgressRuntimeState
import com.example.proot.DebianInstallState
import com.example.proot.DebianRelease
import com.example.ui.OpenCodeViewModel
import com.example.ui.WorkspaceTab
import com.example.ui.theme.FreeBadgeContainer
import com.example.ui.theme.FreeBadgeGreen
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalOpenCodePalette
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun OpenCodeWorkspaceShell(
    viewModel: OpenCodeViewModel
) {
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val activeSessionId by viewModel.activeSessionId.collectAsStateWithLifecycle()
    val activeTodos by viewModel.activeTodos.collectAsStateWithLifecycle()
    val projectConfig by viewModel.projectConfig.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val diffs by viewModel.diffRecords.collectAsStateWithLifecycle()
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
    val debianState by viewModel.debianState.collectAsStateWithLifecycle()
    val compatReport by viewModel.compatibilityReport.collectAsStateWithLifecycle()
    val terminalLines by viewModel.terminalLines.collectAsStateWithLifecycle()
    val isShellRunning by viewModel.isShellRunning.collectAsStateWithLifecycle()
    val workingDir by viewModel.workingDirectory.collectAsStateWithLifecycle()
    val workspaceFiles by viewModel.workspaceFiles.collectAsStateWithLifecycle()
    val previewFile by viewModel.previewFileContent.collectAsStateWithLifecycle()
    val attachedImages by viewModel.attachedImagesBase64.collectAsStateWithLifecycle()
    val isGenerating by viewModel.isGenerating.collectAsStateWithLifecycle()
    val streamingText by viewModel.streamingText.collectAsStateWithLifecycle()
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
    val activeMode = runCatching {
        AgentMode.valueOf(activeSession?.mode ?: AgentMode.BUILD.name)
    }.getOrDefault(AgentMode.BUILD)

    val activeModel = ProviderCatalog.resolveModel(
        providerId = providerSettings.activeProviderId,
        modelId = providerSettings.activeModelId,
        liveModelsByProvider = liveModelsByProvider,
        limitOverrides = projectConfig.modelLimitOverrides
    )
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showWorktreeDialog by rememberSaveable { mutableStateOf(false) }
    var worktreeSlugInput by rememberSaveable { mutableStateOf("") }
    var showCommandPalette by rememberSaveable { mutableStateOf(false) }
    var paletteQuery by rememberSaveable { mutableStateOf("") }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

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
                putExtra(Intent.EXTRA_SUBJECT, activeSession?.title ?: "Sesión OpenCode")
                putExtra(Intent.EXTRA_TEXT, text)
            }
            context.startActivity(Intent.createChooser(sendIntent, "Compartir sesión OpenCode"))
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

    if (showCommandPalette) {
        OpenCodeCommandPaletteDialog(
            query = paletteQuery,
            onQueryChange = { paletteQuery = it },
            projectConfig = projectConfig,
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
                onDeleteSession = { id -> viewModel.deleteSession(id) },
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
                        sessionTitle = activeSession?.title ?: "Sesión OpenCode",
                        branchName = activeSession?.branchName,
                        mode = activeMode,
                        activePrimaryAgentName = activePrimaryAgentName,
                        modelLabel = activeModel.displayName,
                        contextWindow = activeModel.contextWindow,
                        contextTokens = activeModel.contextTokens,
                        isFreeModel = activeModel.isFree,
                        tokenEstimate = activeSession?.tokenEstimate ?: 0,
                        egressState = egressState,
                        selectedTab = selectedTab,
                        showDesktopTabs = isWideDesktopLayout,
                        onMenuClick = { scope.launch { drawerState.open() } },
                        onOpenPaletteClick = { showCommandPalette = true },
                        onToggleMode = {
                            if (activePrimaryAgentName != null) viewModel.selectPrimaryAgent(null)
                            else viewModel.toggleAgentMode()
                        },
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
                    if (!isWideDesktopLayout) {
                        NavigationBar(
                            containerColor = palette.sidebar,
                            windowInsets = WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
                            )
                        ) {
                            val navItems = listOf(
                                Triple(WorkspaceTab.AGENT, "Agente", Icons.Default.AutoAwesome),
                                Triple(WorkspaceTab.DIFFS, "Diffs", Icons.Default.Difference),
                                Triple(WorkspaceTab.TERMINAL, "Terminal", Icons.Default.Terminal),
                                Triple(WorkspaceTab.DEBIAN, "Debian", Icons.Default.Dns),
                                Triple(WorkspaceTab.PROVIDERS, "Ajustes", Icons.Default.ModelTraining)
                            )
                            navItems.forEach { (tab, label, icon) ->
                                val selected = selectedTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        if (tab == WorkspaceTab.TERMINAL || tab == WorkspaceTab.DEBIAN) {
                                            ensureNotificationPermissionIfNeeded()
                                        }
                                        viewModel.selectTab(tab)
                                    },
                                    icon = { Icon(icon, contentDescription = label) },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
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
                        WorkspaceTab.AGENT -> AgentChatPane(
                            messages = messages,
                            todos = activeTodos,
                            customCommands = projectConfig.customCommands,
                            customAgents = projectConfig.customAgents,
                            activePrimaryAgentName = activePrimaryAgentName,
                            workspaceFiles = workspaceFiles,
                            attachedImagesBase64 = attachedImages,
                            mode = activeMode,
                            activeModelLabel = activeModel.displayName,
                            isGenerating = isGenerating,
                            streamingText = streamingText,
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
                            onSelectPrimaryAgent = { viewModel.selectPrimaryAgent(it) },
                            onDismissError = { viewModel.clearError() },
                            onResetAntiLoopAndRotate = { viewModel.resetAntiLoopAndRotate() },
                            onSwitchToProxyAndRotate = { viewModel.switchToProxyAndRotate() },
                            onOpenDebianTab = { viewModel.selectTab(WorkspaceTab.DEBIAN) },
                            onOpenProvidersTab = { viewModel.selectTab(WorkspaceTab.PROVIDERS) }
                        )
                        WorkspaceTab.DIFFS -> DiffAndFilesPane(
                            diffs = diffs,
                            workspaceFiles = workspaceFiles,
                            previewFile = previewFile,
                            gitDiffOutput = gitDiffOutput,
                            onRefreshFiles = { viewModel.refreshWorkspaceFiles() },
                            onOpenFile = { viewModel.openWorkspaceFile(it) },
                            onClosePreview = { viewModel.closeFilePreview() },
                            onRevertDiff = { viewModel.revertSpecificDiff(it) },
                            onCreateFile = { path, content -> viewModel.createWorkspaceFile(path, content) },
                            onRefreshGitDiff = { viewModel.refreshGitDiffStatus() },
                            onClearGitDiff = { viewModel.clearGitDiffOutput() }
                        )
                        WorkspaceTab.TERMINAL -> DebianTerminalPane(
                            lines = terminalLines,
                            isShellRunning = isShellRunning,
                            workingDir = workingDir,
                            compatibilityReport = compatReport,
                            onStartShell = {
                                ensureNotificationPermissionIfNeeded()
                                viewModel.startTerminal()
                            },
                            onSendCommand = {
                                ensureNotificationPermissionIfNeeded()
                                viewModel.sendTerminalCommand(it)
                            },
                            onSendControl = { viewModel.sendTerminalControl(it) },
                            onResizeTerminal = { r, c -> viewModel.resizeTerminal(r, c) },
                            onClearTerminal = { viewModel.clearTerminal() }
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
                            onRefreshDiagnostics = { viewModel.refreshCompatibility() }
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
                            onUpdateApprovalSettings = { safe, bash -> viewModel.updateApprovalSettings(safe, bash) },
                            onSaveEgressConfig = { cfg -> viewModel.saveEgressConfig(cfg) },
                            onInstallWarpClient = { viewModel.installWarpClient() },
                            onConnectOrDisconnectEgress = { viewModel.connectOrDisconnectEgress() },
                            onRotateEgressNow = { viewModel.rotateEgressNow("manual") },
                            onSelectTheme = { presetId -> viewModel.setThemePreset(presetId) },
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
                    workspaceBody()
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
                workspaceBody()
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
    onDeleteSession: (String) -> Unit,
    onOpenDebianTab: () -> Unit
) {
    val palette = LocalOpenCodePalette.current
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
                Text("OpenCode", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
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

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(sessions, key = { it.id }) { session ->
                val isSelected = session.id == activeSessionId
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
private fun OpenCodeTopHeader(
    showMenuButton: Boolean,
    sessionTitle: String,
    branchName: String?,
    mode: AgentMode,
    activePrimaryAgentName: String?,
    modelLabel: String,
    contextWindow: String,
    contextTokens: Int,
    isFreeModel: Boolean,
    tokenEstimate: Int,
    egressState: EgressRuntimeState,
    selectedTab: WorkspaceTab,
    showDesktopTabs: Boolean,
    onMenuClick: () -> Unit,
    onOpenPaletteClick: () -> Unit,
    onToggleMode: () -> Unit,
    onModelChipClick: () -> Unit,
    onUndoClick: () -> Unit,
    onRedoClick: () -> Unit,
    onForkClick: () -> Unit,
    onShareClick: () -> Unit,
    onSelectTab: (WorkspaceTab) -> Unit
) {
    val palette = LocalOpenCodePalette.current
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

                // BUILD / PLAN / Custom Primary Agent toggle chip (48dp touch target safe)
                Surface(
                    color = if (mode == AgentMode.BUILD) palette.primaryContainer else palette.secondaryContainer,
                    border = BorderStroke(
                        1.dp,
                        if (mode == AgentMode.BUILD) palette.primaryAccent else palette.secondaryAccent
                    ),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable { onToggleMode() }
                        .testTag("mode_toggle_button")
                ) {
                    Text(
                        text = activePrimaryAgentName?.uppercase() ?: mode.name,
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (mode == AgentMode.BUILD) palette.primaryAccent else palette.secondaryAccent,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                    )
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
                        WorkspaceTab.PROVIDERS to "Modelos, Plugins & Temas"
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
    projectConfig: com.example.agent.OpencodeProjectConfigData,
    onDismiss: () -> Unit,
    onExecuteSlash: (String) -> Unit,
    onSelectPrimaryAgent: (String?) -> Unit,
    onSelectTheme: (String) -> Unit
) {
    val palette = LocalOpenCodePalette.current
    val items = remember(projectConfig) {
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
            add(PaletteActionItem("/debian", "Configurar entorno Debian PRoot") { onExecuteSlash("/debian") })
            add(PaletteActionItem("/clear", "Limpiar mensajes de la sesión") { onExecuteSlash("/clear") })
            add(PaletteActionItem("Agente: BUILD", "Modo edición completa estándar") { onExecuteSlash("/agent build") })
            add(PaletteActionItem("Agente: PLAN", "Modo análisis solo lectura") { onExecuteSlash("/agent plan") })
            projectConfig.customAgents.filter { it.mode != "subagent" }.forEach { ag ->
                add(PaletteActionItem("Agente: ${ag.name}", ag.description) { onSelectPrimaryAgent(ag.name) })
            }
            projectConfig.customCommands.forEach { cmd ->
                add(PaletteActionItem("/${cmd.name}", cmd.description) { onExecuteSlash("/${cmd.name}") })
            }
            com.example.ui.theme.OpenCodeThemePreset.entries.forEach { preset ->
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
