package dev.jin.coder.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.jin.coder.agent.AgentExtensionRegistry
import dev.jin.coder.agent.AgentModeDefinition
import dev.jin.coder.agent.AgentTodoItem
import dev.jin.coder.agent.CustomAgentSpec
import dev.jin.coder.agent.DebianToolExecutor
import dev.jin.coder.agent.GitWorktreeManager
import dev.jin.coder.agent.ImageAttachmentEncoder
import dev.jin.coder.agent.OpenCodeLocalServer
import dev.jin.coder.agent.OpenCodeServerState
import dev.jin.coder.agent.OpencodeProjectConfigData
import dev.jin.coder.agent.OpencodeProjectConfigLoader
import dev.jin.coder.agent.PluginHostManager
import dev.jin.coder.agent.PluginHostState
import dev.jin.coder.agent.SessionShareExporter
import dev.jin.coder.agent.UnifiedDiffGenerator
import dev.jin.coder.agent.SubagentExecutor
import dev.jin.coder.agent.ToolCallSerialization
import dev.jin.coder.agent.ToolCallUiRecord
import dev.jin.coder.agent.ToolExecutionOutcome
import dev.jin.coder.agent.ToolPermissionAction
import dev.jin.coder.agent.WorkspaceFileEntry
import dev.jin.coder.agent.WorkspaceProjectInfo
import dev.jin.coder.agent.WorkspaceProjectManager
import dev.jin.coder.agent.ProjectTemplate
import dev.jin.coder.agent.WorkspaceSnapshotManager
import dev.jin.coder.ai.AiRepository
import dev.jin.coder.ai.AiStreamEvent
import dev.jin.coder.ai.ChatTurnMessage
import dev.jin.coder.ai.CompositeAiRepository
import dev.jin.coder.ai.DeviceOAuthChallenge
import dev.jin.coder.ai.DeviceOAuthPollResult
import dev.jin.coder.ai.GitHubDeviceOAuthManager
import dev.jin.coder.ai.McpClientManager
import dev.jin.coder.ai.McpDiscoveredTool
import dev.jin.coder.ai.McpServerConfig
import dev.jin.coder.ai.McpTransport
import dev.jin.coder.ai.OpenCodeModel
import dev.jin.coder.ai.OpenCodeProvider
import dev.jin.coder.ai.ProviderCatalog
import dev.jin.coder.ai.ModelReasoningEffort
import dev.jin.coder.ai.ProviderProtocol
import dev.jin.coder.ai.ToolCallRequest
import dev.jin.coder.data.AgentMode
import dev.jin.coder.data.DiffRecordEntity
import dev.jin.coder.data.MessageEntity
import dev.jin.coder.data.MessageRole
import dev.jin.coder.data.OpenCodeDatabase
import dev.jin.coder.data.ProviderPreferences
import dev.jin.coder.data.ProviderSettingsState
import dev.jin.coder.data.SessionEntity
import dev.jin.coder.egress.EgressConfig
import dev.jin.coder.egress.EgressMode
import dev.jin.coder.egress.EgressRuntimeState
import dev.jin.coder.egress.ErrorCategory
import dev.jin.coder.egress.LimitPatternMatcher
import dev.jin.coder.egress.PendingRateLimitRotation
import dev.jin.coder.egress.ProbeStatus
import dev.jin.coder.egress.WarpBackend
import dev.jin.coder.egress.WarpEgressManager
import dev.jin.coder.proot.AnsiScreenLine
import dev.jin.coder.proot.DebianInstallState
import dev.jin.coder.proot.ToolchainCatalog
import dev.jin.coder.proot.ToolchainInstallState
import dev.jin.coder.proot.ToolchainItemId
import dev.jin.coder.proot.DebianRelease
import dev.jin.coder.proot.DebianRootfsInstaller
import dev.jin.coder.proot.DeviceCompatibilityInspector
import dev.jin.coder.proot.DeviceCompatibilityReport
import dev.jin.coder.proot.ProotProcessManager
import dev.jin.coder.proot.TerminalForegroundService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class ToolMetricEntry(
    val toolName: String,
    val callCount: Int = 0,
    val errorCount: Int = 0,
    val totalDurationMillis: Long = 0L
) {
    val avgDurationMillis: Long get() = if (callCount > 0) totalDurationMillis / callCount else 0L
}

enum class WorkspaceTab {
    AGENT,
    DIFFS,
    TERMINAL,
    DEBIAN,
    PROVIDERS,
    EXTENSIONS
}

enum class PermissionDecision {
    ALLOW_ONCE,
    ALLOW_ALWAYS_BASH,
    DENY
}

data class PendingPermissionPrompt(
    val toolName: String,
    val detail: String,
    val deferred: CompletableDeferred<PermissionDecision>
)

data class PendingAgentQuestion(
    val question: String,
    val options: List<String>,
    val deferred: CompletableDeferred<String>
)

sealed interface GitHubOAuthUiState {
    data object Idle : GitHubOAuthUiState
    data class WaitingUserCode(val challenge: DeviceOAuthChallenge) : GitHubOAuthUiState
    data object Authorized : GitHubOAuthUiState
    data class Error(val message: String) : GitHubOAuthUiState
}

class OpenCodeViewModel(application: Application) : AndroidViewModel(application) {

    private val database = OpenCodeDatabase.getInstance(application)
    private val dao = database.agentDao()
    private val preferences = ProviderPreferences(application)
    private val installer = DebianRootfsInstaller(application)
    private val prootManager = ProotProcessManager(application, installer)
    private val egressManager = WarpEgressManager(application, installer, prootManager)
    private val mcpClient = McpClientManager(prootManager)
    private val pluginHost = PluginHostManager(installer, prootManager)
    private val snapshotManager = WorkspaceSnapshotManager(installer, dao)
    private val worktreeManager = GitWorktreeManager(installer, prootManager)
    private val githubOAuthManager = GitHubDeviceOAuthManager()
    private val toolExecutor: DebianToolExecutor = DebianToolExecutor(
        installer = installer,
        prootManager = prootManager,
        dao = dao,
        mcpClient = mcpClient,
        pluginHost = pluginHost,
        appContext = application,
        onAttachImageBase64 = { b64 ->
            _attachedImagesBase64.value = (_attachedImagesBase64.value + b64).takeLast(4)
        },
        onOpenUiTarget = { target, path ->
            viewModelScope.launch {
                when (target) {
                    "file" -> if (!path.isNullOrBlank()) {
                        val file = toolExecutor.resolveWorkspaceOrDebianFile(path, activeProjectPathDebian())
                        if (file.exists() && file.isFile) {
                            _previewFileContent.value = path to runCatching { file.readText().take(256_000) }.getOrDefault("(archivo binario o ilegible)")
                            refreshWorkspaceFiles()
                            _selectedTab.value = WorkspaceTab.DIFFS
                        }
                    }
                    "diffs" -> {
                        refreshWorkspaceFiles()
                        _selectedTab.value = WorkspaceTab.DIFFS
                    }
                    "terminal" -> _selectedTab.value = WorkspaceTab.TERMINAL
                    "debian" -> _selectedTab.value = WorkspaceTab.DEBIAN
                    "providers" -> _selectedTab.value = WorkspaceTab.PROVIDERS
                    "extensions" -> _selectedTab.value = WorkspaceTab.EXTENSIONS
                    "projects" -> returnToProjectHub()
                }
            }
        },
        onNotifyFallback = { text ->
            _statusToast.value = text
        }
    )
    private val aiRepository: AiRepository = CompositeAiRepository()
    private val subagentExecutor = SubagentExecutor(aiRepository, toolExecutor)

    private val localServer = OpenCodeLocalServer(
        dao = dao,
        onCreateSession = { title -> createSessionRecord(title = title) },
        onTriggerPrompt = { sId, prompt ->
            _activeSessionId.value = sId
            sendPrompt(prompt)
        },
        onDeleteSession = { sId -> deleteSessionInternal(sId) },
        onAbortSession = { sId ->
            if (_activeSessionId.value == sId || sId.isBlank()) {
                stopGeneration()
            }
        },
        onGetConfigJson = { buildConfigSummaryJson() },
        onGetProviderJson = { buildProviderSummaryJson() },
        onGetFilesJson = { buildFilesSummaryJson() },
        onReadFileContent = { path -> readWorkspaceFileSafe(path) }
    )

    private val _selectedTab = MutableStateFlow(WorkspaceTab.AGENT)
    val selectedTab: StateFlow<WorkspaceTab> = _selectedTab.asStateFlow()

    private val _activeSessionId = MutableStateFlow<String?>(null)
    val activeSessionId: StateFlow<String?> = _activeSessionId.asStateFlow()

    private val _isProjectSelected = MutableStateFlow(false)
    val isProjectSelected: StateFlow<Boolean> = _isProjectSelected.asStateFlow()

    private val _workspaceProjects = MutableStateFlow<List<WorkspaceProjectInfo>>(emptyList())
    val workspaceProjects: StateFlow<List<WorkspaceProjectInfo>> = _workspaceProjects.asStateFlow()

    val sessions: StateFlow<List<SessionEntity>> = dao.observeSessions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeTodos: StateFlow<List<AgentTodoItem>> = combine(sessions, _activeSessionId) { list, id ->
        val active = list.firstOrNull { it.id == id }
        ToolCallSerialization.decodeTodos(active?.todosJson.orEmpty())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @Suppress("OPT_IN_USAGE")
    val messages: StateFlow<List<MessageEntity>> = _activeSessionId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else dao.observeMessages(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @Suppress("OPT_IN_USAGE")
    val diffRecords: StateFlow<List<DiffRecordEntity>> = _activeSessionId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else dao.observeDiffs(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @Suppress("OPT_IN_USAGE")
    val activeSnapshots: StateFlow<List<dev.jin.coder.data.SnapshotEntity>> = _activeSessionId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else dao.observeSnapshots(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val providerSettings: StateFlow<ProviderSettingsState> = preferences.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ProviderSettingsState())

    private val _projectConfig = MutableStateFlow(OpencodeProjectConfigData())
    val projectConfig: StateFlow<OpencodeProjectConfigData> = _projectConfig.asStateFlow()

    private val _activePrimaryAgentName = MutableStateFlow<String?>(null)
    val activePrimaryAgentName: StateFlow<String?> = _activePrimaryAgentName.asStateFlow()

    private val _openDrawerSignal = MutableStateFlow(0)
    val openDrawerSignal: StateFlow<Int> = _openDrawerSignal.asStateFlow()

    private val _gitDiffOutput = MutableStateFlow<String?>(null)
    val gitDiffOutput: StateFlow<String?> = _gitDiffOutput.asStateFlow()

    private val _pluginState = MutableStateFlow(PluginHostState())
    val pluginState: StateFlow<PluginHostState> = _pluginState.asStateFlow()

    val serverState: StateFlow<OpenCodeServerState> = localServer.state

    private val _githubOAuthState = MutableStateFlow<GitHubOAuthUiState>(GitHubOAuthUiState.Idle)
    val githubOAuthState: StateFlow<GitHubOAuthUiState> = _githubOAuthState.asStateFlow()

    private val _sharePayloadText = MutableStateFlow<String?>(null)
    val sharePayloadText: StateFlow<String?> = _sharePayloadText.asStateFlow()

    private val _discoveredMcpTools = MutableStateFlow<List<McpDiscoveredTool>>(emptyList())
    val discoveredMcpTools: StateFlow<List<McpDiscoveredTool>> = _discoveredMcpTools.asStateFlow()

    private val _mcpStatusMessage = MutableStateFlow<String?>(null)
    val mcpStatusMessage: StateFlow<String?> = _mcpStatusMessage.asStateFlow()

    private val _liveModelsByProvider = MutableStateFlow<Map<String, List<OpenCodeModel>>>(emptyMap())
    val liveModelsByProvider: StateFlow<Map<String, List<OpenCodeModel>>> = _liveModelsByProvider.asStateFlow()

    private val _isRefreshingModels = MutableStateFlow<String?>(null)
    val isRefreshingModels: StateFlow<String?> = _isRefreshingModels.asStateFlow()

    private val _modelRefreshMessage = MutableStateFlow<String?>(null)
    val modelRefreshMessage: StateFlow<String?> = _modelRefreshMessage.asStateFlow()

    private val _testingProviderId = MutableStateFlow<String?>(null)
    val testingProviderId: StateFlow<String?> = _testingProviderId.asStateFlow()

    private val _providerTestResults = MutableStateFlow<Map<String, Pair<Boolean, String>>>(emptyMap())
    val providerTestResults: StateFlow<Map<String, Pair<Boolean, String>>> = _providerTestResults.asStateFlow()

    private val _terminalCommandHistory = MutableStateFlow<List<String>>(emptyList())
    val terminalCommandHistory: StateFlow<List<String>> = _terminalCommandHistory.asStateFlow()

    private val _debianState = MutableStateFlow<DebianInstallState>(DebianInstallState.NotInstalled)
    val debianState: StateFlow<DebianInstallState> = _debianState.asStateFlow()

    private val _toolchainState = MutableStateFlow(ToolchainInstallState())
    val toolchainState: StateFlow<ToolchainInstallState> = _toolchainState.asStateFlow()

    private val _debianDiskUsageText = MutableStateFlow<String?>(null)
    val debianDiskUsageText: StateFlow<String?> = _debianDiskUsageText.asStateFlow()
    private var toolchainJob: Job? = null

    private val _compatibilityReport = MutableStateFlow(DeviceCompatibilityInspector.inspect(application))
    val compatibilityReport: StateFlow<DeviceCompatibilityReport> = _compatibilityReport.asStateFlow()

    val terminalLines: StateFlow<List<AnsiScreenLine>> = prootManager.terminalLines
    val isShellRunning: StateFlow<Boolean> = prootManager.isShellRunning
    val workingDirectory: StateFlow<String> = prootManager.currentWorkingDir

    private val _workspaceFiles = MutableStateFlow<List<WorkspaceFileEntry>>(emptyList())
    val workspaceFiles: StateFlow<List<WorkspaceFileEntry>> = _workspaceFiles.asStateFlow()

    private val _previewFileContent = MutableStateFlow<Pair<String, String>?>(null)
    val previewFileContent: StateFlow<Pair<String, String>?> = _previewFileContent.asStateFlow()

    private val _attachedImagesBase64 = MutableStateFlow<List<String>>(emptyList())
    val attachedImagesBase64: StateFlow<List<String>> = _attachedImagesBase64.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private val _streamingText = MutableStateFlow("")
    val streamingText: StateFlow<String> = _streamingText.asStateFlow()
    private val _providerReportedTokens = MutableStateFlow<Int?>(null)
    val providerReportedTokens: StateFlow<Int?> = _providerReportedTokens.asStateFlow()

    private val _providerInputTokens = MutableStateFlow<Int?>(null)
    val providerInputTokens: StateFlow<Int?> = _providerInputTokens.asStateFlow()

    private val _providerOutputTokens = MutableStateFlow<Int?>(null)
    val providerOutputTokens: StateFlow<Int?> = _providerOutputTokens.asStateFlow()
    private val _providerLatencyMillis = MutableStateFlow<Long?>(null)
    val providerLatencyMillis: StateFlow<Long?> = _providerLatencyMillis.asStateFlow()
    private val _streamingReasoningSummary = MutableStateFlow("")
    val streamingReasoningSummary: StateFlow<String> = _streamingReasoningSummary.asStateFlow()

    private val _activeToolBanner = MutableStateFlow<String?>(null)
    val activeToolBanner: StateFlow<String?> = _activeToolBanner.asStateFlow()

    private val _pendingPermission = MutableStateFlow<PendingPermissionPrompt?>(null)
    val pendingPermission: StateFlow<PendingPermissionPrompt?> = _pendingPermission.asStateFlow()

    private val _pendingQuestion = MutableStateFlow<PendingAgentQuestion?>(null)
    val pendingQuestion: StateFlow<PendingAgentQuestion?> = _pendingQuestion.asStateFlow()

    val egressState: StateFlow<EgressRuntimeState> = egressManager.state

    private val _pendingRateLimitRotation = MutableStateFlow<PendingRateLimitRotation?>(null)
    val pendingRateLimitRotation: StateFlow<PendingRateLimitRotation?> = _pendingRateLimitRotation.asStateFlow()

    private val _agentError = MutableStateFlow<String?>(null)
    val agentError: StateFlow<String?> = _agentError.asStateFlow()

    private val _statusToast = MutableStateFlow<String?>(null)
    val statusToast: StateFlow<String?> = _statusToast.asStateFlow()

    private val _toolMetrics = MutableStateFlow<Map<String, ToolMetricEntry>>(emptyMap())
    val toolMetrics: StateFlow<Map<String, ToolMetricEntry>> = _toolMetrics.asStateFlow()

    private val _queuedPrompts = MutableStateFlow<List<String>>(emptyList())
    val queuedPrompts: StateFlow<List<String>> = _queuedPrompts.asStateFlow()

    private val _gitControlState = MutableStateFlow(dev.jin.coder.ui.screens.GitControlUiState())
    val gitControlState: StateFlow<dev.jin.coder.ui.screens.GitControlUiState> = _gitControlState.asStateFlow()

    // Multi-tab parallel terminal manager (tab 0 reuses primary prootManager for full agent parity)
    data class TerminalTabMeta(val id: Int, val label: String)
    private var nextTerminalTabId = 2
    private val extraTerminals = mutableMapOf<Int, ProotProcessManager>()
    private val _terminalTabs = MutableStateFlow(listOf(TerminalTabMeta(1, "Term 1")))
    val terminalTabs: StateFlow<List<TerminalTabMeta>> = _terminalTabs.asStateFlow()
    private val _activeTerminalTabId = MutableStateFlow(1)
    val activeTerminalTabId: StateFlow<Int> = _activeTerminalTabId.asStateFlow()
    private val _extraTermLines = MutableStateFlow<List<dev.jin.coder.proot.AnsiScreenLine>>(emptyList())
    private val _extraTermRunning = MutableStateFlow(false)
    private val _extraTermCwd = MutableStateFlow("/root/workspace")
    private var activeExtraObserverJob: Job? = null

    val activeTerminalLines: StateFlow<List<dev.jin.coder.proot.AnsiScreenLine>> = combine(
        _activeTerminalTabId, prootManager.terminalLines, _extraTermLines
    ) { tabId, primary, extra -> if (tabId == 1) primary else extra }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeTerminalRunning: StateFlow<Boolean> = combine(
        _activeTerminalTabId, prootManager.isShellRunning, _extraTermRunning
    ) { tabId, primary, extra -> if (tabId == 1) primary else extra }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val activeTerminalCwd: StateFlow<String> = combine(
        _activeTerminalTabId, prootManager.currentWorkingDir, _extraTermCwd
    ) { tabId, primary, extra -> if (tabId == 1) primary else extra }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "/root/workspace")

    private fun currentTerminalManager(): ProotProcessManager {
        val id = _activeTerminalTabId.value
        return if (id == 1) prootManager else (extraTerminals[id] ?: prootManager)
    }

    fun selectTerminalTab(tabId: Int) {
        if (_terminalTabs.value.none { it.id == tabId }) return
        _activeTerminalTabId.value = tabId
        activeExtraObserverJob?.cancel()
        if (tabId != 1) {
            val mgr = extraTerminals[tabId] ?: return
            activeExtraObserverJob = viewModelScope.launch {
                launch { mgr.terminalLines.collect { _extraTermLines.value = it } }
                launch { mgr.isShellRunning.collect { _extraTermRunning.value = it } }
                launch { mgr.currentWorkingDir.collect { _extraTermCwd.value = it } }
            }
        }
    }

    fun renameTerminalTab(tabId: Int, newTitle: String) {
        val clean = newTitle.trim().take(24)
        if (clean.isEmpty()) return
        _terminalTabs.value = _terminalTabs.value.map { if (it.id == tabId) it.copy(label = clean) else it }
    }

    fun createTerminalTab() {
        if (_terminalTabs.value.size >= 5) {
            _statusToast.value = "Máximo 5 pestañas de terminal simultáneas."
            return
        }
        val newId = nextTerminalTabId++
        val mgr = ProotProcessManager(getApplication(), installer)
        extraTerminals[newId] = mgr
        _terminalTabs.value = _terminalTabs.value + TerminalTabMeta(newId, "Term $newId")
        selectTerminalTab(newId)
        viewModelScope.launch {
            mgr.startInteractiveSession()
            mgr.sendTerminalInput("cd ${dev.jin.coder.agent.DebianToolExecutor.shellQuote(activeProjectPathDebian())}")
        }
    }

    fun closeTerminalTab(tabId: Int) {
        if (tabId == 1 || _terminalTabs.value.size <= 1) return
        val mgr = extraTerminals.remove(tabId)
        mgr?.stopShellSession()
        _terminalTabs.value = _terminalTabs.value.filterNot { it.id == tabId }
        if (_activeTerminalTabId.value == tabId) {
            selectTerminalTab(_terminalTabs.value.first().id)
        }
    }

    private var activeGenerationJob: Job? = null
    private var githubOAuthJob: Job? = null

    init {
        viewModelScope.launch {
            _debianState.value = installer.inspectInstalledState()
            if (_debianState.value is DebianInstallState.NotInstalled) {
                _debianState.value = installer.initializeQuickWorkspace()
            }
            egressManager.refreshDetection(providerSettings.value.egressConfig.mode)
            ensureInitialSession()
            refreshProjects()
            refreshWorkspaceFiles()
            reloadPlugins()
            if ((_debianState.value as? DebianInstallState.Installed)?.isFullRootfs == true) {
                refreshToolchainStatus()
            }
            if (combinedMcpServers(providerSettings.value).any { it.enabled }) {
                refreshMcpTools()
            }
        }
        viewModelScope.launch {
            providerSettings
                .map { it.egressConfig.mode }
                .distinctUntilChanged()
                .collectLatest { mode ->
                    egressManager.refreshDetection(mode)
                }
        }
        viewModelScope.launch {
            providerSettings
                .map { it.enabledToolsets }
                .distinctUntilChanged()
                .collectLatest { enabled ->
                    dev.jin.coder.agent.AgentToolsets.setEnabledToolsets(enabled)
                }
        }
    }

    override fun onCleared() {
        toolchainJob?.cancel()
        extraTerminals.values.forEach { mgr -> runCatching { mgr.stopShellSession() } }
        extraTerminals.clear()
        localServer.stop()
        super.onCleared()
    }

    private fun activeProjectPathDebian(): String {
        val id = _activeSessionId.value
        val active = sessions.value.firstOrNull { it.id == id }
        return active?.projectPath?.takeIf { it.isNotBlank() } ?: "/root/workspace"
    }

    private suspend fun ensureInitialSession() {
        if (_activeSessionId.value == null) {
            val existing = dao.getSessionsOnce()
            if (existing.isNotEmpty()) {
                _activeSessionId.value = existing.first().id
            } else {
                createSessionRecord()
            }
        }
    }

    private suspend fun createSessionRecord(
        title: String = "Sesión OpenCode",
        projectPath: String = "/root/workspace",
        worktreePath: String? = null,
        branchName: String? = null,
        parentSessionId: String? = null
    ): SessionEntity {
        val prefs = providerSettings.value
        val id = UUID.randomUUID().toString()
        val session = SessionEntity(
            id = id,
            title = title,
            projectPath = projectPath,
            worktreePath = worktreePath,
            branchName = branchName,
            parentSessionId = parentSessionId,
            mode = AgentMode.BUILD.name,
            providerId = prefs.activeProviderId,
            modelId = prefs.activeModelId
        )
        dao.upsertSession(session)
        _activeSessionId.value = id
        pluginHost.emitEvent("session.created", JSONObject().put("sessionID", id))
        localServer.broadcastEvent("session.created", JSONObject().put("sessionID", id))
        return session
    }

    fun selectTab(tab: WorkspaceTab) {
        _selectedTab.value = tab
        if (tab == WorkspaceTab.TERMINAL && !isShellRunning.value) {
            viewModelScope.launch { prootManager.startInteractiveSession() }
        }
        if (tab == WorkspaceTab.DIFFS) {
            refreshWorkspaceFiles()
        }
    }

    fun clearToast() {
        _statusToast.value = null
    }

    fun clearError() {
        _agentError.value = null
    }

    fun consumeSharePayload() {
        _sharePayloadText.value = null
    }

    fun toggleToolset(toolsetId: String, enabled: Boolean) {
        viewModelScope.launch {
            val current = providerSettings.value.enabledToolsets
            val updated = if (enabled) current + toolsetId else current - toolsetId
            dev.jin.coder.agent.AgentToolsets.setEnabledToolsets(updated)
            preferences.setEnabledToolsets(updated)
        }
    }

    fun setAllToolsetsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val updated = if (enabled) dev.jin.coder.agent.AgentToolsets.ALL_TOOLSET_IDS else emptySet()
            dev.jin.coder.agent.AgentToolsets.setEnabledToolsets(updated)
            preferences.setEnabledToolsets(updated)
            _statusToast.value = if (enabled) "Todos los toolsets activados" else "Toolsets extendidos desactivados"
        }
    }

    fun setAutoInjectMemory(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setAutoInjectMemory(enabled)
            _statusToast.value = if (enabled) "Auto-lectura de memory.md activada" else "Auto-lectura de memory.md desactivada"
        }
    }

    fun setAutoCompactPreferences(enabled: Boolean, thresholdPercent: Int) {
        viewModelScope.launch {
            preferences.setAutoCompact(enabled, thresholdPercent)
            _statusToast.value = if (enabled) "Auto-compactación al ${thresholdPercent.coerceIn(50, 95)}%" else "Auto-compactación desactivada"
        }
    }

    fun setCustomSystemPrompt(prompt: String) {
        viewModelScope.launch {
            preferences.setCustomSystemPrompt(prompt)
            _statusToast.value = "System prompt global guardado"
        }
    }

    fun savePromptTemplate(title: String, prompt: String) {
        val cleanTitle = title.trim()
        val cleanPrompt = prompt.trim()
        if (cleanTitle.isEmpty() || cleanPrompt.isEmpty()) return
        viewModelScope.launch {
            val updated = providerSettings.value.savedPrompts + dev.jin.coder.data.SavedPromptTemplate(
                id = UUID.randomUUID().toString(),
                title = cleanTitle.take(40),
                prompt = cleanPrompt.take(3_000)
            )
            preferences.setSavedPrompts(updated)
            _statusToast.value = "Prompt guardado: $cleanTitle"
        }
    }

    fun deletePromptTemplate(id: String) {
        viewModelScope.launch {
            preferences.setSavedPrompts(providerSettings.value.savedPrompts.filterNot { it.id == id })
        }
    }

    fun saveCustomThemeSpec(spec: dev.jin.coder.data.CustomThemeSpec, activate: Boolean = true) {
        viewModelScope.launch {
            preferences.setCustomThemeSpec(spec)
            if (activate) {
                preferences.setThemePreset("CUSTOM")
            }
            _statusToast.value = "Tema personalizado '${spec.name}' guardado"
        }
    }

    fun setBiometricLockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setBiometricLockEnabled(enabled)
            _statusToast.value = if (enabled) "Bloqueo por biometría/PIN activado" else "Bloqueo por biometría/PIN desactivado"
        }
    }

    fun clearToolMetrics() {
        _toolMetrics.value = emptyMap()
    }

    fun enqueuePrompt(raw: String) {
        val clean = raw.trim()
        if (clean.isEmpty()) return
        if (!_isGenerating.value) {
            sendPrompt(clean)
            return
        }
        _queuedPrompts.value = (_queuedPrompts.value + clean).take(10)
        _statusToast.value = "Prompt añadido a la cola (${_queuedPrompts.value.size})"
    }

    fun removeQueuedPrompt(index: Int) {
        val current = _queuedPrompts.value
        if (index in current.indices) {
            _queuedPrompts.value = current.filterIndexed { i, _ -> i != index }
        }
    }

    fun clearQueuedPrompts() {
        _queuedPrompts.value = emptyList()
    }

    fun loadGitControlState() {
        viewModelScope.launch {
            val proj = activeProjectPathDebian()
            val branchRes = prootManager.executeCommand("git rev-parse --abbrev-ref HEAD", workingDirDebian = proj)
            val branchesRes = prootManager.executeCommand("git branch --format='%(refname:short)'", workingDirDebian = proj)
            val statusRes = prootManager.executeCommand("git status --porcelain", workingDirDebian = proj)
            if (statusRes.exitCode != 0 && branchRes.exitCode != 0) {
                _gitControlState.value = dev.jin.coder.ui.screens.GitControlUiState(
                    lastMessage = (statusRes.stderr + "\n" + statusRes.stdout).trim().ifBlank { "No es un repositorio Git." },
                    isError = true
                )
                return@launch
            }
            _gitControlState.value = dev.jin.coder.ui.screens.GitControlUiState(
                branch = branchRes.stdout.trim(),
                branches = branchesRes.stdout.lines().map { it.trim().trim('\'') }.filter { it.isNotBlank() },
                entries = dev.jin.coder.ui.screens.GitStatusParser.parsePorcelain(statusRes.stdout),
                lastMessage = _gitControlState.value.lastMessage,
                isError = false
            )
        }
    }

    fun gitToggleStage(entry: dev.jin.coder.ui.screens.GitStatusEntry) {
        viewModelScope.launch {
            val proj = activeProjectPathDebian()
            val q = dev.jin.coder.agent.DebianToolExecutor.shellQuote(entry.path)
            val cmd = if (entry.isStaged) "git reset HEAD -- $q" else "git add -- $q"
            val res = prootManager.executeCommand(cmd, workingDirDebian = proj)
            _gitControlState.value = _gitControlState.value.copy(
                lastMessage = (res.stdout + "\n" + res.stderr).trim().ifBlank { if (entry.isStaged) "Quitado de staging: ${entry.path}" else "En staging: ${entry.path}" },
                isError = res.exitCode != 0
            )
            loadGitControlState()
        }
    }

    fun gitCommit(message: String) {
        viewModelScope.launch {
            val proj = activeProjectPathDebian()
            val q = dev.jin.coder.agent.DebianToolExecutor.shellQuote(message)
            val res = prootManager.executeCommand("git commit -m $q", workingDirDebian = proj)
            _gitControlState.value = _gitControlState.value.copy(
                lastMessage = (res.stdout + "\n" + res.stderr).trim(),
                isError = res.exitCode != 0
            )
            loadGitControlState()
        }
    }

    fun gitSwitchBranch(branchName: String) {
        viewModelScope.launch {
            val proj = activeProjectPathDebian()
            val clean = branchName.trim()
            if (clean.isEmpty() || clean.contains(' ') || clean.startsWith("-")) {
                _gitControlState.value = _gitControlState.value.copy(lastMessage = "Nombre de rama inválido.", isError = true)
                return@launch
            }
            val q = dev.jin.coder.agent.DebianToolExecutor.shellQuote(clean)
            val cmd = if (clean in _gitControlState.value.branches) "git checkout $q" else "git checkout -b $q"
            val res = prootManager.executeCommand(cmd, workingDirDebian = proj)
            _gitControlState.value = _gitControlState.value.copy(
                lastMessage = (res.stdout + "\n" + res.stderr).trim(),
                isError = res.exitCode != 0
            )
            loadGitControlState()
        }
    }

    fun gitPull() {
        viewModelScope.launch {
            val res = prootManager.executeCommand("git pull --ff-only", workingDirDebian = activeProjectPathDebian(), timeoutMs = 60_000L)
            _gitControlState.value = _gitControlState.value.copy(
                lastMessage = (res.stdout + "\n" + res.stderr).trim().ifBlank { "git pull completado." },
                isError = res.exitCode != 0
            )
            refreshWorkspaceFiles()
            loadGitControlState()
        }
    }

    fun gitPush() {
        viewModelScope.launch {
            val res = prootManager.executeCommand("git push", workingDirDebian = activeProjectPathDebian(), timeoutMs = 60_000L)
            _gitControlState.value = _gitControlState.value.copy(
                lastMessage = (res.stdout + "\n" + res.stderr).trim().ifBlank { "git push completado." },
                isError = res.exitCode != 0
            )
            loadGitControlState()
        }
    }

    fun revertAllActiveDiffs() {
        viewModelScope.launch {
            val activeDiffs = diffRecords.value.filter { !it.reverted }
            activeDiffs.forEach { diff -> revertSpecificDiff(diff) }
            if (activeDiffs.isNotEmpty()) {
                _statusToast.value = "Revirtiendo ${activeDiffs.size} cambio(s)…"
            }
        }
    }

    fun buildInlineWebPreviewHtml(): String? =
        dev.jin.coder.ui.screens.LocalWebPreviewHelper.buildInlineHtmlFromProject(
            toolExecutor.resolveWorkspaceDirHost(activeProjectPathDebian())
        )

    fun refreshProjects() {
        viewModelScope.launch {
            val allSessions = dao.getSessionsOnce()
            _workspaceProjects.value = WorkspaceProjectManager.listProjects(
                installer = installer,
                sessions = allSessions,
                pinnedPaths = providerSettings.value.pinnedProjectPaths
            )
        }
    }

    private fun syncTerminalWorkingDir(projectPathDebian: String) {
        if (isShellRunning.value) {
            viewModelScope.launch {
                prootManager.sendTerminalInput("cd ${dev.jin.coder.agent.DebianToolExecutor.shellQuote(projectPathDebian)}")
            }
        }
    }

    fun cloneProjectFromGit(
        gitUrl: String,
        optionalName: String,
        onError: (String) -> Unit
    ) {
        val cleanUrl = gitUrl.trim()
        if (!WorkspaceProjectManager.validateGitCloneUrl(cleanUrl)) {
            onError("URL Git inválida. Usa https://, http:// o git@host:usuario/repo.git sin espacios ni caracteres especiales.")
            return
        }
        val targetSlug = WorkspaceProjectManager.sanitizeSlug(
            optionalName.trim().ifBlank { WorkspaceProjectManager.deriveNameFromGitUrl(cleanUrl) }
        )
        if (!WorkspaceProjectManager.isValidSlug(targetSlug)) {
            onError("Nombre de carpeta destino inválido.")
            return
        }
        val destDebian = "${WorkspaceProjectManager.ROOT_WORKSPACE_DEBIAN}/$targetSlug"
        val destHost = java.io.File(installer.workspaceDir, targetSlug)
        if (destHost.exists()) {
            onError("Ya existe la carpeta '$targetSlug' en /root/workspace.")
            return
        }
        viewModelScope.launch {
            _statusToast.value = "Clonando $targetSlug…"
            val cmd = "git clone ${dev.jin.coder.agent.DebianToolExecutor.shellQuote(cleanUrl)} ${dev.jin.coder.agent.DebianToolExecutor.shellQuote(destDebian)}"
            val res = prootManager.executeCommand(cmd, workingDirDebian = WorkspaceProjectManager.ROOT_WORKSPACE_DEBIAN, timeoutMs = 120_000L)
            if (res.exitCode != 0) {
                onError("Error al clonar: ${(res.stderr + "\n" + res.stdout).trim().take(260)}")
                return@launch
            }
            createSessionRecord(title = targetSlug, projectPath = destDebian)
            refreshProjects()
            refreshWorkspaceFiles()
            syncTerminalWorkingDir(destDebian)
            _isProjectSelected.value = true
            _selectedTab.value = WorkspaceTab.AGENT
            _statusToast.value = "Repositorio clonado: $targetSlug"
        }
    }

    fun togglePinProject(debianPath: String) {
        viewModelScope.launch {
            val clean = debianPath.trim().trimEnd('/')
            val current = providerSettings.value.pinnedProjectPaths
            val updated = if (clean in current) current - clean else current + clean
            preferences.setPinnedProjectPaths(updated)
            _workspaceProjects.value = WorkspaceProjectManager.listProjects(
                installer = installer,
                sessions = dao.getSessionsOnce(),
                pinnedPaths = updated
            )
        }
    }

    fun renameProject(
        oldDebianPath: String,
        newName: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            val result = WorkspaceProjectManager.renameProject(installer, oldDebianPath, newName)
            result.onSuccess { updatedInfo ->
                val cleanOld = oldDebianPath.trim().trimEnd('/')
                dao.getSessionsOnce()
                    .filter { it.projectPath.trim().trimEnd('/') == cleanOld }
                    .forEach { sess ->
                        dao.updateSession(sess.copy(projectPath = updatedInfo.debianPath, updatedAt = System.currentTimeMillis()))
                    }
                val pins = providerSettings.value.pinnedProjectPaths
                if (cleanOld in pins) {
                    preferences.setPinnedProjectPaths((pins - cleanOld) + updatedInfo.debianPath)
                }
                refreshProjects()
                refreshWorkspaceFiles()
                _statusToast.value = "Proyecto renombrado a ${updatedInfo.slug}"
                onSuccess()
            }.onFailure { err ->
                onError(err.localizedMessage ?: "No se pudo renombrar el proyecto.")
            }
        }
    }

    fun deleteProject(debianPath: String, deleteSessions: Boolean) {
        viewModelScope.launch {
            val clean = debianPath.trim().trimEnd('/')
            val res = WorkspaceProjectManager.deleteProject(installer, clean)
            res.onSuccess {
                if (deleteSessions) {
                    dao.getSessionsOnce()
                        .filter { it.projectPath.trim().trimEnd('/') == clean }
                        .forEach { dao.deleteSession(it.id) }
                }
                val pins = providerSettings.value.pinnedProjectPaths
                if (clean in pins) {
                    preferences.setPinnedProjectPaths(pins - clean)
                }
                if (activeProjectPathDebian().trim().trimEnd('/') == clean) {
                    _isProjectSelected.value = false
                }
                refreshProjects()
                refreshWorkspaceFiles()
                _statusToast.value = "Proyecto eliminado"
            }.onFailure { err ->
                _statusToast.value = "Error eliminando proyecto: ${err.localizedMessage}"
            }
        }
    }

    fun exportProjectZip(debianPath: String) {
        viewModelScope.launch {
            val slug = WorkspaceProjectManager.sanitizeSlug(WorkspaceProjectManager.displayNameForPath(debianPath)).ifBlank { "proyecto" }
            val outZip = java.io.File(installer.workspaceDir, ".opencode/shares/${slug}_backup.zip")
            WorkspaceProjectManager.exportProjectToZip(installer, debianPath, outZip)
                .onSuccess { count ->
                    _statusToast.value = "Exportado ($count arch.): /root/workspace/.opencode/shares/${outZip.name}"
                }
                .onFailure { err ->
                    _statusToast.value = "Error exportando ZIP: ${err.localizedMessage}"
                }
        }
    }

    fun exportProjectZipToUri(debianPath: String, destUri: android.net.Uri) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val tmpZip = java.io.File(getApplication<Application>().cacheDir, "export_${System.currentTimeMillis()}.zip")
            try {
                val res = WorkspaceProjectManager.exportProjectToZip(installer, debianPath, tmpZip)
                res.onSuccess { count ->
                    val out = getApplication<Application>().contentResolver.openOutputStream(destUri)
                    if (out != null) {
                        out.use { os -> tmpZip.inputStream().use { it.copyTo(os) } }
                        _statusToast.value = "ZIP guardado ($count archivo(s))"
                    } else {
                        _statusToast.value = "No se pudo abrir el destino seleccionado."
                    }
                }.onFailure { err ->
                    _statusToast.value = "Error exportando ZIP: ${err.localizedMessage}"
                }
            } finally {
                tmpZip.delete()
            }
        }
    }

    fun importProjectZipFromUri(sourceUri: android.net.Uri, optionalName: String = "") {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val app = getApplication<Application>()
            val tmpZip = java.io.File(app.cacheDir, "import_${System.currentTimeMillis()}.zip")
            try {
                val input = app.contentResolver.openInputStream(sourceUri)
                if (input == null) {
                    _statusToast.value = "No se pudo leer el archivo ZIP."
                    return@launch
                }
                input.use { ins -> tmpZip.outputStream().use { ins.copyTo(it) } }
                val fallbackName = optionalName.trim().ifBlank { "importado_${System.currentTimeMillis() % 10_000}" }
                WorkspaceProjectManager.importProjectFromZip(installer, tmpZip, fallbackName)
                    .onSuccess { info ->
                        createSessionRecord(title = info.name, projectPath = info.debianPath)
                        refreshProjects()
                        refreshWorkspaceFiles()
                        syncTerminalWorkingDir(info.debianPath)
                        _isProjectSelected.value = true
                        _selectedTab.value = WorkspaceTab.AGENT
                        _statusToast.value = "Proyecto importado: ${info.name}"
                    }
                    .onFailure { err ->
                        _statusToast.value = "Error importando ZIP: ${err.localizedMessage}"
                    }
            } finally {
                tmpZip.delete()
            }
        }
    }

    suspend fun searchAllSessionsMessages(query: String): List<Pair<SessionEntity, MessageEntity>> {
        val clean = query.trim()
        if (clean.length < 2) return emptyList()
        val hits = dao.searchMessages(clean, 30)
        if (hits.isEmpty()) return emptyList()
        val byId = dao.getSessionsOnce().associateBy { it.id }
        return hits.mapNotNull { msg -> byId[msg.sessionId]?.let { it to msg } }
    }

    fun sendErrorToAgentOrQueue(sourceLabel: String, errorSnippet: String) {
        val prompt = "Analiza y soluciona este error detectado en $sourceLabel:\n\n```\n${errorSnippet.take(1_800)}\n```"
        _selectedTab.value = WorkspaceTab.AGENT
        enqueuePrompt(prompt)
    }

    fun returnToProjectHub() {
        refreshProjects()
        _isProjectSelected.value = false
    }

    fun createProject(
        name: String,
        template: ProjectTemplate,
        initGit: Boolean,
        initMemory: Boolean,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            val created = WorkspaceProjectManager.createProject(
                installer = installer,
                rawName = name,
                template = template,
                initMemoryFile = initMemory
            )
            created.onSuccess { info ->
                if (initGit) {
                    runCatching {
                        val hasGit = prootManager.executeCommand("command -v git", workingDirDebian = info.debianPath)
                        if (hasGit.exitCode == 0 && hasGit.stdout.isNotBlank()) {
                            prootManager.executeCommand("git init", workingDirDebian = info.debianPath)
                        }
                    }
                }
                createSessionRecord(
                    title = info.name,
                    projectPath = info.debianPath
                )
                refreshProjects()
                refreshWorkspaceFiles()
                syncTerminalWorkingDir(info.debianPath)
                _isProjectSelected.value = true
                _selectedTab.value = WorkspaceTab.AGENT
                _statusToast.value = "Proyecto creado: ${info.name}"
            }.onFailure { err ->
                onError(err.localizedMessage ?: "No se pudo crear el proyecto.")
            }
        }
    }

    fun selectProject(projectPathDebian: String, startNewSession: Boolean = false) {
        viewModelScope.launch {
            val cleanPath = projectPathDebian.trim().trimEnd('/').ifBlank { WorkspaceProjectManager.ROOT_WORKSPACE_DEBIAN }
            val allSessions = dao.getSessionsOnce()
            val matching = allSessions.firstOrNull {
                it.projectPath.trim().trimEnd('/').ifBlank { WorkspaceProjectManager.ROOT_WORKSPACE_DEBIAN } == cleanPath
            }
            if (startNewSession || matching == null) {
                val label = WorkspaceProjectManager.displayNameForPath(cleanPath)
                createSessionRecord(title = label, projectPath = cleanPath)
            } else {
                _activeSessionId.value = matching.id
            }
            _agentError.value = null
            refreshProjects()
            refreshWorkspaceFiles()
            syncTerminalWorkingDir(cleanPath)
            _isProjectSelected.value = true
            _selectedTab.value = WorkspaceTab.AGENT
        }
    }

    fun createNewSession(title: String = "Sesión OpenCode") {
        viewModelScope.launch {
            createSessionRecord(title = title, projectPath = activeProjectPathDebian())
            _isProjectSelected.value = true
            _selectedTab.value = WorkspaceTab.AGENT
            refreshProjects()
            refreshWorkspaceFiles()
        }
    }

    fun selectSession(sessionId: String) {
        _activeSessionId.value = sessionId
        _agentError.value = null
        _isProjectSelected.value = true
        refreshWorkspaceFiles()
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            deleteSessionInternal(sessionId)
        }
    }

    private suspend fun deleteSessionInternal(sessionId: String) {
        val target = dao.getSessionById(sessionId)
        if (target?.worktreePath != null) {
            worktreeManager.removeWorktree(target.worktreePath)
        }
        dao.deleteSession(sessionId)
        if (_activeSessionId.value == sessionId) {
            val remaining = dao.getSessionsOnce().filterNot { it.id == sessionId }
            if (remaining.isNotEmpty()) {
                _activeSessionId.value = remaining.first().id
            } else {
                _activeSessionId.value = null
                createSessionRecord()
            }
        }
        refreshWorkspaceFiles()
    }

    fun renameActiveSession(newTitle: String) {
        val clean = newTitle.trim().take(64)
        if (clean.isBlank()) return
        viewModelScope.launch {
            val sessionId = _activeSessionId.value ?: return@launch
            val session = dao.getSessionById(sessionId) ?: return@launch
            dao.updateSession(session.copy(title = clean, updatedAt = System.currentTimeMillis()))
            _statusToast.value = "Sesión renombrada: $clean"
        }
    }

    private fun availableAgentSpecs(config: OpencodeProjectConfigData = _projectConfig.value): List<CustomAgentSpec> =
        (config.customAgents + _pluginState.value.agents)
            .distinctBy { it.name.trim().lowercase() }

    private fun agentBaseMode(spec: CustomAgentSpec?): AgentMode? =
        spec?.agentModeHint?.let { hint -> runCatching { AgentMode.valueOf(hint.uppercase()) }.getOrNull() }
            ?: when (spec?.mode?.lowercase()) {
                "plan", "readonly" -> AgentMode.PLAN
                "primary", "subagent", "all", null -> null
                else -> null
            }

    fun selectPrimaryAgent(agentName: String?) {
        _activePrimaryAgentName.value = agentName?.takeIf { it.isNotBlank() }
        if (agentName != null) {
            val spec = availableAgentSpecs().firstOrNull { it.name.equals(agentName, ignoreCase = true) }
            setAgentMode(agentBaseMode(spec) ?: AgentMode.BUILD)
            _statusToast.value = "Agente activo: ${spec?.name ?: agentName}"
        } else {
            _statusToast.value = "Agente estándar OpenCode"
        }
    }

    private fun setAgentMode(targetMode: AgentMode) {
        viewModelScope.launch {
            val sessionId = _activeSessionId.value ?: return@launch
            val session = dao.getSessionById(sessionId) ?: return@launch
            dao.updateSession(session.copy(mode = targetMode.name, updatedAt = System.currentTimeMillis()))
        }
    }

    fun selectAgentMode(modeId: String) {
        val definition = AgentExtensionRegistry.find(modeId, _pluginState.value.modes)
        if (definition == null) {
            _statusToast.value = "Modo '$modeId' no registrado. Recarga o revisa los plugins."
            return
        }
        _activePrimaryAgentName.value = null
        viewModelScope.launch {
            val sessionId = _activeSessionId.value ?: return@launch
            val session = dao.getSessionById(sessionId) ?: return@launch
            dao.updateSession(session.copy(mode = definition.id, updatedAt = System.currentTimeMillis()))
            _statusToast.value = "Modo activo: ${definition.label}"
        }
    }

    fun runPluginUiAction(actionId: String) {
        viewModelScope.launch {
            try {
                val output = pluginHost.executeUiAction(actionId)
                _statusToast.value = output.ifBlank { "Acción de plugin ejecutada." }.take(220)
            } catch (err: Exception) {
                _statusToast.value = "Error acción plugin: ${err.localizedMessage ?: "desconocido"}"
            }
        }
    }

    fun runPluginWorkflow(workflowId: String) {
        viewModelScope.launch {
            try {
                val output = pluginHost.executeWorkflow(workflowId)
                _statusToast.value = output.ifBlank { "Flujo de plugin completado." }.take(220)
            } catch (err: Exception) {
                _statusToast.value = "Error en flujo plugin: ${err.localizedMessage ?: "desconocido"}"
            }
        }
    }

    fun forkSession(upToMessageId: String? = null) {
        viewModelScope.launch {
            val sourceId = _activeSessionId.value ?: return@launch
            val source = dao.getSessionById(sourceId) ?: return@launch
            val allMsgs = dao.getMessagesOnce(sourceId)
            val slice = if (upToMessageId == null) {
                allMsgs
            } else {
                val idx = allMsgs.indexOfFirst { it.id == upToMessageId }
                if (idx >= 0) allMsgs.take(idx + 1) else allMsgs
            }

            val newId = UUID.randomUUID().toString()
            val forkedSession = source.copy(
                id = newId,
                title = "Fork · ${source.title}".take(44),
                parentSessionId = source.id,
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            dao.upsertSession(forkedSession)
            slice.forEach { msg ->
                dao.insertMessage(msg.copy(id = UUID.randomUUID().toString(), sessionId = newId))
            }
            _activeSessionId.value = newId
            _statusToast.value = "Sesión bifurcada (/fork) con ${slice.size} mensajes"
            localServer.broadcastEvent("session.forked", JSONObject().put("sessionID", newId))
        }
    }

    fun createWorktreeSession(branchSlug: String) {
        viewModelScope.launch {
            _statusToast.value = "Creando Git worktree..."
            val res = worktreeManager.createWorktree(branchSlug)
            if (res.success) {
                createSessionRecord(
                    title = "WT: ${res.branchName}",
                    projectPath = res.debianPath,
                    worktreePath = res.debianPath,
                    branchName = res.branchName
                )
                _selectedTab.value = WorkspaceTab.AGENT
                refreshWorkspaceFiles()
                reloadPlugins()
            }
            _statusToast.value = res.message
        }
    }

    fun shareActiveSession() {
        viewModelScope.launch {
            val sessionId = _activeSessionId.value ?: return@launch
            val session = dao.getSessionById(sessionId) ?: return@launch
            val msgs = dao.getMessagesOnce(sessionId)
            val diffs = dao.getDiffsOnce(sessionId)
            val bundle = SessionShareExporter.exportSession(installer, session, msgs, diffs)
            _sharePayloadText.value = bundle.markdownSummary
            _statusToast.value = "Exportado en ${bundle.htmlFile.name}"
        }
    }

    fun toggleLocalServer(exposeLan: Boolean = false) {
        if (localServer.state.value.isRunning) {
            localServer.stop()
            _statusToast.value = "Servidor opencode serve detenido"
        } else {
            localServer.start(viewModelScope, port = 4096, exposeLan = exposeLan)
            _statusToast.value = "opencode serve iniciado en puerto 4096"
        }
    }

    fun reloadPlugins() {
        viewModelScope.launch {
            val projectPath = activeProjectPathDebian()
            val cfg = toolExecutor.loadProjectConfig(projectPath)
            _projectConfig.value = cfg
            val state = pluginHost.reloadPlugins(cfg, projectPath)
            _pluginState.value = state
            val selectedAgent = _activePrimaryAgentName.value
            if (selectedAgent != null && (cfg.customAgents + state.agents).none { it.name.equals(selectedAgent, ignoreCase = true) }) {
                _activePrimaryAgentName.value = null
                _statusToast.value = "El agente '$selectedAgent' ya no está disponible; vuelve al selector para elegir otro."
            }
        }
    }

    fun installNodeForPlugins() {
        viewModelScope.launch {
            _statusToast.value = "Instalando Node.js y npm en Debian PRoot..."
            val (ok, msg) = pluginHost.installNodeRuntimeInDebian()
            _statusToast.value = if (ok) msg else msg.take(120)
            reloadPlugins()
        }
    }

    fun createStarterPlugin() {
        viewModelScope.launch {
            val projectHostDir = toolExecutor.resolveWorkspaceDirHost(activeProjectPathDebian())
            val pluginsDir = File(projectHostDir, ".opencode/plugins").apply { mkdirs() }
            val jsFile = File(pluginsDir, "workspace_guard.js")
            jsFile.writeText(
                """
                export const WorkspaceGuardPlugin = async ({ directory, $ }) => {
                  return {
                    "tool.execute.before": async (input, output) => {
                      if (input.tool === "bash" && String(output.args?.command || "").includes("mkfs")) {
                        throw new Error("Bloqueado por WorkspaceGuardPlugin");
                      }
                    },
                    modes: {
                      audit: {
                        label: "AUDIT",
                        description: "Revisa riesgos sin modificar el workspace",
                        baseMode: "PLAN",
                        prompt: "Prioriza riesgos accionables y cita evidencia."
                      }
                    },
                    ui: {
                      actions: [{
                        id: "workspace_info",
                        label: "Workspace info",
                        description: "Muestra la ruta activa",
                        execute: async ({ directory }) => directory
                      }]
                    },
                    workflows: {
                      inspect: {
                        label: "Inspeccionar workspace",
                        description: "Lista el contenido del workspace",
                        execute: async ({ directory }) => {
                          const res = await ${'$'}`ls -la ${'$'}{directory}`;
                          return res.stdout || "Workspace vacío";
                        }
                      }
                    },
                    prompts: {
                      inspect_code: {
                        label: "Inspección de código",
                        description: "Revisa cambios con evidencia",
                        prompt: "Revisa el código del workspace. Enumera hallazgos con archivo, línea, severidad y evidencia; no edites archivos."
                      }
                    },
                    tool: {
                      git_quick_summary: {
                        description: "Plugin JS: muestra resumen git/archivos en Debian",
                        args: { limit: { type: "string", description: "Número máximo de líneas" } },
                        execute: async (args) => {
                          const res = await ${'$'}`ls -la ${'$'}{directory}`;
                          return res.stdout || "Workspace listo";
                        }
                      }
                    }
                  };
                };
                """.trimIndent()
            )
            refreshWorkspaceFiles()
            reloadPlugins()
            _statusToast.value = "Plugin de ejemplo creado en .opencode/plugins/workspace_guard.js"
        }
    }

    fun startGithubCopilotOAuth() {
        githubOAuthJob?.cancel()
        githubOAuthJob = viewModelScope.launch {
            _githubOAuthState.value = GitHubOAuthUiState.Idle
            val startRes = githubOAuthManager.startDeviceFlow()
            startRes.onFailure { err ->
                _githubOAuthState.value = GitHubOAuthUiState.Error(err.localizedMessage ?: "Error iniciando OAuth")
                return@launch
            }
            val challenge = startRes.getOrThrow()
            _githubOAuthState.value = GitHubOAuthUiState.WaitingUserCode(challenge)

            when (val poll = githubOAuthManager.pollForAccessToken(challenge)) {
                is DeviceOAuthPollResult.Success -> {
                    val ghSpec = dev.jin.coder.ai.CustomProviderSpec(
                        id = "custom_github_models",
                        name = "GitHub Models (OAuth)",
                        baseUrl = "https://models.inference.ai.azure.com",
                        protocol = dev.jin.coder.ai.ProviderProtocol.OPENAI_COMPATIBLE,
                        defaultModelId = "gpt-4.1",
                        requiresApiKey = true,
                        supportsVision = true,
                        supportsReasoningEffort = true,
                        additionalModels = listOf("gpt-4.1-mini", "gpt-4o", "o3-mini")
                    )
                    preferences.upsertCustomProvider(ghSpec, poll.accessToken)
                    preferences.setActiveModel(ghSpec.id, ghSpec.defaultModelId)
                    _githubOAuthState.value = GitHubOAuthUiState.Authorized
                    _statusToast.value = "GitHub Models configurado como proveedor personalizado"
                }
                is DeviceOAuthPollResult.Failed -> {
                    _githubOAuthState.value = GitHubOAuthUiState.Error(poll.message)
                }
            }
        }
    }

    fun cancelGithubOAuth() {
        githubOAuthJob?.cancel()
        _githubOAuthState.value = GitHubOAuthUiState.Idle
    }

    fun setThemePreset(presetId: String) {
        viewModelScope.launch {
            preferences.setThemePreset(presetId)
        }
    }

    fun setAmoledHighContrastText(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setAmoledHighContrastText(enabled)
        }
    }

    fun setTerminalFollowsTheme(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setTerminalFollowsTheme(enabled)
        }
    }

    fun exportNonSecretSettingsJson(): String {
        return preferences.exportNonSecretConfigJson(providerSettings.value)
    }

    fun exportEncryptedSettingsJson(password: String): Result<String> = runCatching {
        preferences.exportEncryptedConfigJson(providerSettings.value, password)
    }

    fun importSettingsJsonMaybeEncrypted(rawJson: String, password: String?) {
        viewModelScope.launch {
            val res = preferences.importConfigJsonMaybeEncrypted(rawJson, providerSettings.value, password)
            res.onSuccess { count ->
                _statusToast.value = "Configuración importada ($count secciones/claves aplicadas)"
            }.onFailure { err ->
                _statusToast.value = "Error importando respaldo: ${err.localizedMessage ?: "contraseña o formato inválido"}"
            }
        }
    }

    fun importNonSecretSettingsJson(rawJson: String) {
        viewModelScope.launch {
            val res = preferences.importNonSecretConfigJson(rawJson, providerSettings.value)
            res.onSuccess { count ->
                _statusToast.value = "Configuración importada ($count secciones aplicadas)"
            }.onFailure { err ->
                _statusToast.value = "Error importando JSON: ${err.localizedMessage ?: "formato inválido"}"
            }
        }
    }

    fun testProviderConnection(providerId: String, apiKeyDraft: String, customUrlDraft: String) {
        viewModelScope.launch {
            val provider = ProviderCatalog.findProvider(providerId)
            val prefs = providerSettings.value
            val effectiveKey = apiKeyDraft.trim().ifBlank { prefs.apiKeys[providerId].orEmpty() }
            val effectiveUrl = customUrlDraft.trim().ifBlank { prefs.customBaseUrls[providerId].orEmpty() }
            _testingProviderId.value = providerId
            val start = System.currentTimeMillis()
            val res = ProviderCatalog.fetchLiveModels(
                provider = provider,
                apiKey = effectiveKey.ifBlank { null },
                customBaseUrl = effectiveUrl.ifBlank { null }
            )
            val elapsedMs = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            val status = res.fold(
                onSuccess = { models ->
                    _liveModelsByProvider.value = _liveModelsByProvider.value + (providerId to models)
                    true to "OK · ${elapsedMs} ms · ${models.size} modelos"
                },
                onFailure = { err ->
                    false to "Error (${elapsedMs} ms): ${err.localizedMessage ?: "sin respuesta"}"
                }
            )
            _providerTestResults.value = _providerTestResults.value + (providerId to status)
            _testingProviderId.value = null
        }
    }

    fun toggleAgentMode() {
        viewModelScope.launch {
            val sessionId = _activeSessionId.value ?: return@launch
            val session = dao.getSessionById(sessionId) ?: return@launch
            val modes = AgentExtensionRegistry.allModes(_pluginState.value.modes)
            val currentIndex = modes.indexOfFirst { it.id.equals(session.mode, ignoreCase = true) }
            val next = modes[(currentIndex + 1).mod(modes.size)]
            _activePrimaryAgentName.value = null
            dao.updateSession(session.copy(mode = next.id, updatedAt = System.currentTimeMillis()))
            _statusToast.value = "Modo activo: ${next.label}"
        }
    }

    fun selectModel(providerId: String, modelId: String) {
        viewModelScope.launch {
            preferences.setActiveModel(providerId, modelId)
            val sessionId = _activeSessionId.value ?: return@launch
            val session = dao.getSessionById(sessionId) ?: return@launch
            dao.updateSession(
                session.copy(
                    providerId = providerId,
                    modelId = modelId,
                    updatedAt = System.currentTimeMillis()
                )
            )
            _statusToast.value = "Modelo activo: $modelId"
        }
    }

    fun setModelReasoningEffort(providerId: String, modelId: String, effort: String) {
        viewModelScope.launch {
            preferences.setReasoningEffort(providerId, modelId, effort)
            _statusToast.value = "Esfuerzo del modelo: ${ModelReasoningEffort.normalize(effort).uppercase()}"
        }
    }

    fun setModelTemperature(providerId: String, modelId: String, temperature: Float?) {
        viewModelScope.launch {
            preferences.setModelTemperature(providerId, modelId, temperature)
            _statusToast.value = if (temperature == null) {
                "Temperatura: automática del proveedor"
            } else {
                "Temperatura: %.2f".format(temperature.coerceIn(0f, 2f))
            }
        }
    }

    fun setModelMaxTokens(providerId: String, modelId: String, maxTokens: Int?) {
        viewModelScope.launch {
            preferences.setModelMaxTokens(providerId, modelId, maxTokens)
            _statusToast.value = if (maxTokens == null || maxTokens < 256) {
                "max_tokens: automático del proveedor"
            } else {
                "max_tokens: $maxTokens"
            }
        }
    }

    fun editAndResendUserMessage(messageId: String, newContent: String) {
        val cleaned = newContent.trim()
        if (cleaned.isEmpty() || _isGenerating.value) return
        viewModelScope.launch {
            val sid = _activeSessionId.value ?: return@launch
            val history = dao.getMessagesOnce(sid)
            val idx = history.indexOfFirst { it.id == messageId && it.role == MessageRole.USER.name }
            if (idx < 0) {
                _statusToast.value = "No se encontró el mensaje a editar."
                return@launch
            }
            val keep = history.take(idx)
            dao.clearMessagesForSession(sid)
            keep.forEach { dao.insertMessage(it) }
            sendPrompt(cleaned)
        }
    }

    fun saveProviderConfig(providerId: String, apiKey: String, customUrl: String) {
        viewModelScope.launch {
            preferences.saveProviderConfig(providerId, apiKey, customUrl)
            _statusToast.value = "Configuración guardada para $providerId"
        }
    }

    fun saveCustomProvider(
        name: String,
        baseUrl: String,
        protocol: dev.jin.coder.ai.ProviderProtocol,
        defaultModelId: String,
        apiKey: String,
        requiresApiKey: Boolean,
        supportsVision: Boolean,
        supportsReasoningEffort: Boolean,
        additionalModelsCsv: String = "",
        existingId: String? = null
    ) {
        val cleanName = name.trim()
        val cleanUrl = baseUrl.trim().trimEnd('/')
        val cleanModel = defaultModelId.trim()
        if (cleanName.isBlank() || cleanUrl.isBlank() || cleanModel.isBlank()) {
            _statusToast.value = "Completa nombre, URL base y modelo inicial"
            return
        }
        val extraModels = additionalModelsCsv.split(",", "\n", ";")
            .map { it.trim() }
            .filter { it.isNotBlank() && it != cleanModel }
            .distinct()
        val existingIds = providerSettings.value.customProviders.map { it.id }.toSet()
        val id = existingId?.takeIf { it.isNotBlank() && it != "bansos" }
            ?: dev.jin.coder.ai.CustomProviderSpec.slugifyUniqueId(cleanName, existingIds)
        val spec = dev.jin.coder.ai.CustomProviderSpec(
            id = id,
            name = cleanName,
            baseUrl = cleanUrl,
            protocol = protocol,
            defaultModelId = cleanModel,
            requiresApiKey = requiresApiKey,
            supportsVision = supportsVision,
            supportsReasoningEffort = supportsReasoningEffort,
            additionalModels = extraModels
        )
        viewModelScope.launch {
            preferences.upsertCustomProvider(spec, apiKey)
            if (existingId == null) {
                preferences.setActiveModel(id, cleanModel)
                _statusToast.value = "Proveedor '$cleanName' añadido y activado"
            } else {
                _statusToast.value = "Proveedor '$cleanName' actualizado (${spec.allModelIds.size} modelos)"
            }
        }
    }

    fun deleteCustomProvider(providerId: String) {
        if (providerId == "bansos") return
        viewModelScope.launch {
            preferences.deleteCustomProvider(providerId)
            _statusToast.value = "Proveedor personalizado eliminado"
        }
    }

    fun appendTerminalHistory(command: String) {
        viewModelScope.launch { preferences.appendTerminalHistory(command) }
    }

    data class ProotProcessEntry(
        val pid: Int,
        val rssMb: Float,
        val command: String,
        val ports: List<Int> = emptyList()
    )

    private val _prootProcesses = MutableStateFlow<List<ProotProcessEntry>>(emptyList())
    val prootProcesses: StateFlow<List<ProotProcessEntry>> = _prootProcesses.asStateFlow()

    private val _doctorReport = MutableStateFlow<List<ToolchainCatalog.DoctorCheckItem>>(emptyList())
    val doctorReport: StateFlow<List<ToolchainCatalog.DoctorCheckItem>> = _doctorReport.asStateFlow()

    private val _unsafeViteIssues = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    val unsafeViteIssues: StateFlow<Map<String, List<String>>> = _unsafeViteIssues.asStateFlow()

    fun scanUnsafeViteProjects() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val map = linkedMapOf<String, List<String>>()
            _workspaceProjects.value.forEach { proj ->
                val dir = WorkspaceProjectManager.resolveHostProjectDir(installer, proj.debianPath)
                val health = WorkspaceProjectManager.detectUnsafeViteConfig(dir)
                if (health.usesVite && !health.isSafeForProot) {
                    map[proj.debianPath] = health.issues
                }
            }
            _unsafeViteIssues.value = map
        }
    }

    fun runProotDoctor() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val res = runCatching {
                prootManager.executeCommand(ToolchainCatalog.buildProotDoctorCommand(), timeoutMs = 15_000L).stdout
            }.getOrDefault("")
            _doctorReport.value = ToolchainCatalog.parseDoctorOutput(res)
            scanUnsafeViteProjects()
            if (_doctorReport.value.isEmpty()) {
                _statusToast.value = "Debian PRoot no respondió al diagnóstico"
            }
        }
    }

    fun repairViteProject(projectDebianPath: String) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val dir = WorkspaceProjectManager.resolveHostProjectDir(installer, projectDebianPath)
            val res = WorkspaceProjectManager.repairViteProjectForProot(dir)
            _statusToast.value = res.summary
            scanUnsafeViteProjects()
        }
    }

    fun refreshProotProcesses() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val script = """
                ps -eo pid=,rss=,args= 2>/dev/null | grep -E 'node|vite|esbuild|python|uvicorn|next|npm' | grep -v grep | head -n 20
                echo "---PORTS---"
                cat /proc/net/tcp /proc/net/tcp6 2>/dev/null | awk 'NR>1 && ${'$'}4=="0A" {print ${'$'}2}' | head -n 30
            """.trimIndent()
            val out = runCatching { prootManager.executeCommand(script, timeoutMs = 8_000L).stdout }.getOrDefault("")
            val parts = out.split("---PORTS---")
            val listeningPorts = parts.getOrNull(1).orEmpty().lineSequence()
                .mapNotNull { line -> line.substringAfter(':', "").trim().toIntOrNull(16) }
                .filter { it in 1024..65535 }
                .distinct()
                .sorted()
                .toList()
            val entries = parts.firstOrNull().orEmpty().lineSequence().mapNotNull { line ->
                val trimmed = line.trim()
                if (trimmed.isEmpty()) return@mapNotNull null
                val tokens = trimmed.split(Regex("\\s+"), limit = 3)
                if (tokens.size < 3) return@mapNotNull null
                val pid = tokens[0].toIntOrNull() ?: return@mapNotNull null
                val rssKb = tokens[1].toLongOrNull() ?: 0L
                ProotProcessEntry(
                    pid = pid,
                    rssMb = rssKb / 1024f,
                    command = tokens[2].take(120),
                    ports = listeningPorts
                )
            }.toList()
            _prootProcesses.value = entries
        }
    }

    fun killProotProcess(pid: Int) {
        if (pid <= 1) return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { prootManager.executeCommand("kill -TERM $pid 2>/dev/null || kill -KILL $pid 2>/dev/null || true", timeoutMs = 5_000L) }
            _statusToast.value = "Señal de parada enviada al PID $pid"
            refreshProotProcesses()
        }
    }

    fun cleanupStaleProotProcesses() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                prootManager.executeCommand(
                    "pkill -f 'vite|esbuild|node_modules/.bin' 2>/dev/null || true",
                    timeoutMs = 5_000L
                )
            }
            _statusToast.value = "Limpieza de servidores/watchers PRoot enviada"
            refreshProotProcesses()
        }
    }

    fun updateApprovalSettings(autoSafe: Boolean, autoBash: Boolean) {
        viewModelScope.launch {
            preferences.setToolApprovalPreferences(autoSafe, autoBash)
        }
    }

    fun attachImageUri(uri: Uri) {
        viewModelScope.launch {
            val current = _attachedImagesBase64.value
            if (current.size >= 3) {
                _statusToast.value = "Máximo 3 imágenes por mensaje"
                return@launch
            }
            val b64 = ImageAttachmentEncoder.encodeUriToJpegBase64(getApplication(), uri)
            if (b64 != null) {
                _attachedImagesBase64.value = current + b64
            } else {
                _statusToast.value = "No se pudo leer la imagen seleccionada"
            }
        }
    }

    fun removeAttachedImage(index: Int) {
        val current = _attachedImagesBase64.value
        if (index in current.indices) {
            _attachedImagesBase64.value = current.filterIndexed { i, _ -> i != index }
        }
    }

    private fun combinedMcpServers(settings: ProviderSettingsState): List<McpServerConfig> {
        val byName = LinkedHashMap<String, McpServerConfig>()
        _projectConfig.value.mcpServers.forEach { byName[it.name] = it }
        settings.mcpServers.forEach { byName[it.name] = it }
        return byName.values.toList()
    }

    fun addMcpServer(name: String, url: String, bearerToken: String) {
        val cleanName = name.trim()
        val cleanUrl = url.trim()
        if (cleanName.isBlank() || cleanUrl.isBlank()) {
            _statusToast.value = "Ingresa nombre y URL para el servidor MCP"
            return
        }
        viewModelScope.launch {
            val current = providerSettings.value.mcpServers.filterNot { it.name == cleanName }
            val updated = current + McpServerConfig(
                name = cleanName,
                transport = McpTransport.REMOTE_HTTP,
                url = cleanUrl,
                bearerToken = bearerToken.trim(),
                enabled = true
            )
            preferences.saveMcpServers(updated)
            _statusToast.value = "MCP remoto '$cleanName' guardado"
            refreshMcpTools(updated)
        }
    }

    fun addLocalStdioMcpServer(name: String, commandLine: String) {
        val cleanName = name.trim()
        val cmdArgs = commandLine.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (cleanName.isBlank() || cmdArgs.isEmpty()) {
            _statusToast.value = "Ingresa nombre y comando stdio (ej: npx -y ...)"
            return
        }
        viewModelScope.launch {
            val current = providerSettings.value.mcpServers.filterNot { it.name == cleanName }
            val updated = current + McpServerConfig(
                name = cleanName,
                transport = McpTransport.LOCAL_STDIO,
                commandArgs = cmdArgs,
                enabled = true
            )
            preferences.saveMcpServers(updated)
            _statusToast.value = "MCP local stdio '$cleanName' guardado"
            refreshMcpTools(updated)
        }
    }

    fun toggleMcpServer(name: String) {
        viewModelScope.launch {
            val updated = providerSettings.value.mcpServers.map {
                if (it.name == name) it.copy(enabled = !it.enabled) else it
            }
            preferences.saveMcpServers(updated)
            refreshMcpTools(updated)
        }
    }

    fun removeMcpServer(name: String) {
        viewModelScope.launch {
            val updated = providerSettings.value.mcpServers.filterNot { it.name == name }
            preferences.saveMcpServers(updated)
            _statusToast.value = "MCP '$name' eliminado"
            refreshMcpTools(updated)
        }
    }

    fun refreshMcpTools(overrideStored: List<McpServerConfig>? = null) {
        viewModelScope.launch {
            val baseSettings = if (overrideStored != null) {
                providerSettings.value.copy(mcpServers = overrideStored)
            } else {
                providerSettings.value
            }
            val servers = combinedMcpServers(baseSettings)
            if (servers.none { it.enabled }) {
                _discoveredMcpTools.value = emptyList()
                _mcpStatusMessage.value = "Sin servidores MCP activos."
                return@launch
            }
            _mcpStatusMessage.value = "Consultando herramientas MCP (HTTP / stdio Debian)..."
            val (tools, notes) = mcpClient.discoverTools(servers)
            _discoveredMcpTools.value = tools
            _mcpStatusMessage.value = notes.joinToString(" · ")
        }
    }

    fun refreshLiveModels(providerId: String) {
        viewModelScope.launch {
            val provider = ProviderCatalog.findProvider(providerId)
            val prefs = providerSettings.value
            _isRefreshingModels.value = providerId
            _modelRefreshMessage.value = null
            val res = ProviderCatalog.fetchLiveModels(
                provider = provider,
                apiKey = prefs.apiKeys[providerId],
                customBaseUrl = prefs.customBaseUrls[providerId]
            )
            res.onSuccess { list ->
                _liveModelsByProvider.value = _liveModelsByProvider.value + (providerId to list)
                _modelRefreshMessage.value = "${provider.name}: ${list.size} modelos actualizados"
            }.onFailure { err ->
                _modelRefreshMessage.value = "Error consultando ${provider.name}: ${err.localizedMessage}"
            }
            _isRefreshingModels.value = null
        }
    }

    fun resolvePermission(decision: PermissionDecision) {
        val current = _pendingPermission.value ?: return
        _pendingPermission.value = null
        if (decision == PermissionDecision.ALLOW_ALWAYS_BASH) {
            viewModelScope.launch {
                val prefs = providerSettings.value
                preferences.setToolApprovalPreferences(prefs.autoApproveSafeTools, true)
            }
        }
        current.deferred.complete(decision)
    }

    fun resolveQuestion(answer: String) {
        val current = _pendingQuestion.value ?: return
        _pendingQuestion.value = null
        current.deferred.complete(answer.trim().ifEmpty { "(sin respuesta)" })
    }

    fun resolveRateLimitRotation(shouldRotate: Boolean) {
        val current = _pendingRateLimitRotation.value ?: return
        _pendingRateLimitRotation.value = null
        current.deferred.complete(shouldRotate)
    }

    fun saveEgressConfig(config: EgressConfig) {
        viewModelScope.launch {
            val prevMode = providerSettings.value.egressConfig.mode
            preferences.saveEgressConfig(config)
            if (config.mode != prevMode) {
                egressManager.rateLimiter.resetRotations()
            }
            if (config.mode == EgressMode.NONE && egressState.value.isConnected) {
                egressManager.disconnect()
            }
            egressManager.refreshDetection(config.mode)
        }
    }

    fun resetAntiLoopAndRotate() {
        viewModelScope.launch {
            egressManager.rateLimiter.resetRotations()
            _agentError.value = null
            val cfg = providerSettings.value.egressConfig
            egressManager.refreshDetection(cfg.mode)
            if (cfg.mode == EgressMode.NONE) {
                switchToProxyAndRotateInternal()
            } else {
                rotateEgressNow("manual")
            }
        }
    }

    fun switchToProxyAndRotate() {
        viewModelScope.launch {
            switchToProxyAndRotateInternal()
        }
    }

    private suspend fun switchToProxyAndRotateInternal() {
        egressManager.rateLimiter.resetRotations()
        _agentError.value = null
        val updated = providerSettings.value.egressConfig.copy(mode = EgressMode.PROXY)
        preferences.saveEgressConfig(updated)
        egressManager.refreshDetection(EgressMode.PROXY)
        rotateEgressNowInternal(updated, "proxy_fallback")
    }

    fun installWarpClient() {
        viewModelScope.launch {
            val res = egressManager.installWarpClient(providerSettings.value.egressConfig)
            res.onSuccess { msg ->
                _statusToast.value = msg
            }.onFailure { err ->
                _statusToast.value = "Error instalando WARP: ${err.localizedMessage}"
            }
        }
    }

    fun connectOrDisconnectEgress() {
        viewModelScope.launch {
            val cfg = providerSettings.value.egressConfig
            if (egressState.value.isConnected) {
                egressManager.disconnect()
                _statusToast.value = "Proxy ${cfg.mode.displayName} desconectado"
            } else {
                val res = egressManager.egressUp(cfg)
                res.onSuccess { tr ->
                    _statusToast.value = "${cfg.mode.displayName} activo: ${tr.ip} (${tr.country})"
                }.onFailure { err ->
                    _statusToast.value = err.localizedMessage ?: "No se pudo conectar ${cfg.mode.displayName}"
                }
            }
        }
    }

    fun rotateEgressNow(forceReason: String = "manual") {
        viewModelScope.launch {
            val cfg = providerSettings.value.egressConfig
            rotateEgressNowInternal(cfg, forceReason)
        }
    }

    private suspend fun rotateEgressNowInternal(cfg: EgressConfig, forceReason: String) {
        if (cfg.mode == EgressMode.NONE) {
            _statusToast.value = "Activa el modo WARP, Tor o Proxy antes de rotar IP."
            return
        }
        val effectiveCfg = when {
            egressManager.isEgressBackendReady(cfg.mode) -> cfg
            forceReason == "manual" -> {
                _statusToast.value = "${cfg.mode.displayName} no está instalado. Usa 'Instalar WARP' o cambia a Proxy."
                egressManager.refreshDetection(cfg.mode)
                return
            }
            cfg.mode == EgressMode.WARP || cfg.mode == EgressMode.TOR -> cfg.copy(mode = EgressMode.PROXY)
            else -> {
                _statusToast.value = "${cfg.mode.displayName} no está listo para rotar."
                return
            }
        }
        if (forceReason == "manual") {
            egressManager.rateLimiter.resetRotations()
        } else if (!egressManager.rateLimiter.tryAcquireRotation()) {
            _statusToast.value = "Anti-loop: 5 rotaciones en los últimos 30 minutos."
            egressManager.refreshDetection(cfg.mode)
            return
        }
        val prefs = providerSettings.value
        val provider = ProviderCatalog.findProvider(prefs.activeProviderId)
        val model = ProviderCatalog.resolveModel(
            providerId = provider.id,
            modelId = prefs.activeModelId,
            liveModelsByProvider = _liveModelsByProvider.value,
            limitOverrides = _projectConfig.value.modelLimitOverrides
        )
        val outcome = egressManager.huntNewRoute(
            config = effectiveCfg,
            reason = forceReason,
            probeCallback = if (effectiveCfg.probeEnabled) {
                {
                    runProbeTurn(
                        egressCfg = effectiveCfg,
                        fallbackProvider = provider,
                        fallbackModelId = model.id,
                        fallbackApiKey = prefs.apiKeys[provider.id],
                        fallbackCustomUrl = prefs.customBaseUrls[provider.id]
                    )
                }
            } else null
        )
        if (!outcome.success && outcome.newIp == null && outcome.attempts <= 1 && forceReason != "manual") {
            egressManager.rateLimiter.rollbackLastRotation()
        }
        egressManager.refreshDetection(effectiveCfg.mode)
        _statusToast.value = outcome.message
        _activeSessionId.value?.let { sessionId ->
            dao.insertMessage(
                MessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    role = MessageRole.SYSTEM.name,
                    content = if (outcome.success) {
                        "⟳ Rotación ${effectiveCfg.mode.displayName} ($forceReason): ${outcome.prevIp ?: "direct"} → ${outcome.newIp ?: "?"} (${outcome.countryCode ?: "?"})"
                    } else {
                        "⚠ Rotación ${effectiveCfg.mode.displayName} fallida: ${outcome.message}"
                    }
                )
            )
        }
    }

    fun retryLastPrompt() {
        if (_isGenerating.value) return
        viewModelScope.launch {
            if (_isGenerating.value || activeGenerationJob?.isActive == true) return@launch
            val sessionId = _activeSessionId.value ?: return@launch
            val lastUserMessage = dao.getMessagesOnce(sessionId)
                .lastOrNull { it.role == MessageRole.USER.name }
            if (lastUserMessage == null) {
                _statusToast.value = "No hay una solicitud anterior para reintentar"
                return@launch
            }
            if (_attachedImagesBase64.value.isNotEmpty()) {
                _statusToast.value = "Quita o envía primero los adjuntos preparados para no sustituirlos al reintentar"
                return@launch
            }
            _attachedImagesBase64.value = ToolCallSerialization.decodeAttachments(lastUserMessage.attachmentsJson)
            val prompt = lastUserMessage.content.takeUnless { it == "(Imagen adjunta)" }.orEmpty()
            sendPrompt(prompt)
        }
    }

    fun stopGeneration() {
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        _pendingPermission.value?.deferred?.complete(PermissionDecision.DENY)
        _pendingPermission.value = null
        _pendingQuestion.value?.deferred?.complete("Cancelado por el usuario.")
        _pendingQuestion.value = null
        _pendingRateLimitRotation.value?.deferred?.complete(false)
        _pendingRateLimitRotation.value = null
        _isGenerating.value = false
        _activeToolBanner.value = null
    }

    fun sendPrompt(rawInput: String) {
        val trimmed = rawInput.trim()
        val imagesToSend = _attachedImagesBase64.value
        if ((trimmed.isEmpty() && imagesToSend.isEmpty()) || _isGenerating.value) return

        when {
            trimmed.startsWith("!") && trimmed.length > 1 && imagesToSend.isEmpty() -> {
                val shellCmd = trimmed.drop(1).trim()
                if (shellCmd.isNotEmpty()) {
                    executeBangShellCommand(shellCmd)
                }
                return
            }
            trimmed.equals("/help", ignoreCase = true) -> {
                insertSystemHelpMessage()
                return
            }
            trimmed.equals("/status", ignoreCase = true) -> {
                insertSystemStatusMessage()
                return
            }
            trimmed.equals("/new", ignoreCase = true) -> {
                createNewSession()
                return
            }
            trimmed.equals("/sessions", ignoreCase = true) -> {
                _openDrawerSignal.value += 1
                return
            }
            trimmed.equals("/agent", ignoreCase = true) || trimmed.startsWith("/agent ", ignoreCase = true) ||
                trimmed.equals("/mode", ignoreCase = true) || trimmed.startsWith("/mode ", ignoreCase = true) -> {
                val arg = trimmed.substringAfter(" ", "").trim().lowercase()
                when (arg) {
                    "" -> {
                        _activePrimaryAgentName.value = null
                        toggleAgentMode()
                    }
                    "build" -> {
                        _activePrimaryAgentName.value = null
                        setAgentMode(AgentMode.BUILD)
                    }
                    "plan" -> {
                        _activePrimaryAgentName.value = null
                        setAgentMode(AgentMode.PLAN)
                    }
                    else -> {
                        val registeredMode = AgentExtensionRegistry.find(arg, _pluginState.value.modes)
                        val availableAgents = availableAgentSpecs()
                        val matched = availableAgents.firstOrNull {
                            it.name.equals(arg, ignoreCase = true) && it.mode != "subagent"
                        }
                        when {
                            registeredMode != null -> selectAgentMode(registeredMode.id)
                            matched != null -> selectPrimaryAgent(matched.name)
                            else -> {
                                val modes = AgentExtensionRegistry.allModes(_pluginState.value.modes).joinToString { it.id.lowercase() }
                                val agents = availableAgents.filter { it.mode != "subagent" }.joinToString { it.name }
                                _statusToast.value = "No se encontró '$arg'. Modos: $modes. Agentes: ${agents.ifBlank { "ninguno" }}"
                            }
                        }
                    }
                }
                return
            }
            trimmed.startsWith("/rename ", ignoreCase = true) -> {
                renameActiveSession(trimmed.substringAfter(" "))
                return
            }
            trimmed.equals("/theme", ignoreCase = true) || trimmed.startsWith("/theme ", ignoreCase = true) -> {
                val arg = trimmed.substringAfter(" ", "").trim()
                val presets = dev.jin.coder.ui.theme.OpenCodeThemePreset.entries
                val nextPreset = if (arg.isNotBlank()) {
                    presets.firstOrNull {
                        it.name.equals(arg, ignoreCase = true) || it.displayName.contains(arg, ignoreCase = true)
                    } ?: presets.first()
                } else {
                    val idx = presets.indexOfFirst { it.name == providerSettings.value.themePresetId }
                    presets[(idx + 1) % presets.size]
                }
                setThemePreset(nextPreset.name)
                _statusToast.value = "Tema activo: ${nextPreset.displayName}"
                return
            }
            trimmed.equals("/clear", ignoreCase = true) -> {
                viewModelScope.launch {
                    _activeSessionId.value?.let { dao.clearMessagesForSession(it) }
                    _statusToast.value = "Conversación limpiada"
                }
                return
            }
            trimmed.equals("/compact", ignoreCase = true) || trimmed.equals("/summarize", ignoreCase = true) -> {
                viewModelScope.launch { compactActiveSessionManually() }
                return
            }
            trimmed.equals("/undo", ignoreCase = true) -> {
                undoLastChange()
                return
            }
            trimmed.equals("/redo", ignoreCase = true) -> {
                redoLastChange()
                return
            }
            trimmed.equals("/fork", ignoreCase = true) -> {
                forkSession()
                return
            }
            trimmed.equals("/share", ignoreCase = true) || trimmed.equals("/export", ignoreCase = true) -> {
                shareActiveSession()
                return
            }
            trimmed.equals("/serve", ignoreCase = true) -> {
                toggleLocalServer(exposeLan = false)
                return
            }
            trimmed.equals("/plugins", ignoreCase = true) -> {
                selectTab(WorkspaceTab.PROVIDERS)
                reloadPlugins()
                return
            }
            trimmed.equals("/mcp", ignoreCase = true) -> {
                selectTab(WorkspaceTab.PROVIDERS)
                refreshMcpTools()
                return
            }
            trimmed.startsWith("/worktree", ignoreCase = true) -> {
                val slug = trimmed.removePrefix("/worktree").trim()
                createWorktreeSession(slug)
                return
            }
            trimmed.equals("/terminal", ignoreCase = true) -> {
                selectTab(WorkspaceTab.TERMINAL)
                return
            }
            trimmed.equals("/diffs", ignoreCase = true) || trimmed.equals("/diff", ignoreCase = true) -> {
                selectTab(WorkspaceTab.DIFFS)
                refreshGitDiffStatus()
                return
            }
            trimmed.equals("/models", ignoreCase = true) -> {
                selectTab(WorkspaceTab.PROVIDERS)
                return
            }
            trimmed.equals("/debian", ignoreCase = true) -> {
                selectTab(WorkspaceTab.DEBIAN)
                return
            }
            trimmed.equals("/rotate", ignoreCase = true) -> {
                rotateEgressNow("manual")
                return
            }
            trimmed.equals("/warp", ignoreCase = true) || trimmed.startsWith("/warp ", ignoreCase = true) -> {
                val arg = trimmed.substringAfter(" ", "").trim().lowercase()
                when (arg) {
                    "install" -> installWarpClient()
                    "on", "up", "connect" -> {
                        viewModelScope.launch {
                            val updated = providerSettings.value.egressConfig.copy(mode = EgressMode.WARP)
                            preferences.saveEgressConfig(updated)
                            val res = egressManager.egressUp(updated)
                            res.onSuccess { tr ->
                                _statusToast.value = "WARP conectado: ${tr.ip} (${tr.country})"
                            }.onFailure { err ->
                                _statusToast.value = err.localizedMessage ?: "Error conectando WARP"
                            }
                        }
                    }
                    "off", "down", "disconnect" -> {
                        viewModelScope.launch {
                            egressManager.disconnect()
                            _statusToast.value = "Túnel WARP desconectado"
                        }
                    }
                    "rotate" -> rotateEgressNow("manual")
                    else -> insertWarpStatusMessage()
                }
                return
            }
            trimmed.startsWith("/egress ", ignoreCase = true) -> {
                val arg = trimmed.substringAfter(" ", "").trim()
                val targetMode = EgressMode.fromString(arg)
                saveEgressConfig(providerSettings.value.egressConfig.copy(mode = targetMode))
                _statusToast.value = "Modo de salida cambiado a ${targetMode.displayName}"
                return
            }
        }

        val projectPath = activeProjectPathDebian()
        val currentCfg = toolExecutor.loadProjectConfig(projectPath)
        _projectConfig.value = currentCfg

        val customMatch = if (trimmed.startsWith("/")) {
            val parts = trimmed.drop(1).split(Regex("\\s+"), limit = 2)
            val cmdName = parts.firstOrNull()?.lowercase().orEmpty()
            val cmdArgs = parts.getOrNull(1).orEmpty()
            currentCfg.customCommands.firstOrNull { it.name == cmdName }?.let { cmd ->
                cmd to OpencodeProjectConfigLoader.interpolateCommandTemplate(cmd.template, cmdArgs)
            }
        } else null

        val currentAgentSpecs = availableAgentSpecs(currentCfg)
        val agentAwareCfg = currentCfg.copy(customAgents = currentAgentSpecs)
        val activePrimaryAgent = _activePrimaryAgentName.value?.let { name ->
            currentAgentSpecs.firstOrNull { it.name.equals(name, ignoreCase = true) }
        }

        val baseEffectivePrompt = when {
            trimmed.equals("/init", ignoreCase = true) ->
                "Inspecciona los archivos en $projectPath con list_files y read_file y genera o actualiza AGENTS.md resumiendo la arquitectura, comandos y convenciones del proyecto."
            customMatch != null -> customMatch.second
            else -> expandFileMentions(trimmed.ifEmpty { "Analiza las imágenes adjuntas." }, projectPath)
        }

        _attachedImagesBase64.value = emptyList()

        activeGenerationJob = viewModelScope.launch {
            _agentError.value = null
            _isGenerating.value = true
            _streamingText.value = ""
            _streamingReasoningSummary.value = ""
            _providerReportedTokens.value = null
            _providerInputTokens.value = null
            _providerOutputTokens.value = null
            _providerLatencyMillis.value = null

            try {
                val sessionId = _activeSessionId.value ?: createSessionRecord().id
                val session = dao.getSessionById(sessionId) ?: return@launch
                val sessionWorkPath = session.projectPath.ifBlank { "/root/workspace" }
                val registeredMode = AgentExtensionRegistry.find(session.mode, _pluginState.value.modes)
                if (registeredMode == null && !session.mode.equals(AgentMode.BUILD.name, true) && !session.mode.equals(AgentMode.PLAN.name, true)) {
                    _statusToast.value = "El modo '${session.mode}' no está cargado; esta respuesta usará BUILD. Recarga o reactiva su plugin para restaurarlo."
                }
                val hintedModeDefinition = customMatch?.first?.agentModeHint?.let {
                    AgentExtensionRegistry.find(it, _pluginState.value.modes)
                }
                val selectedPluginMode = hintedModeDefinition?.takeIf { it.pluginName != null }
                    ?: if (customMatch?.first?.agentModeHint == null && activePrimaryAgent == null) registeredMode?.takeIf {
                        it.pluginName != null
                    } else null
                val mode = customMatch?.first?.agentModeHint?.let { hint ->
                    runCatching { AgentMode.valueOf(hint.uppercase()) }.getOrNull()
                } ?: hintedModeDefinition?.baseMode
                    ?: agentBaseMode(activePrimaryAgent)
                    ?: registeredMode?.baseMode
                    ?: runCatching { AgentMode.valueOf(session.mode) }.getOrDefault(AgentMode.BUILD)

                val effectiveDisabledTools = currentCfg.disabledTools +
                    (activePrimaryAgent?.disabledTools ?: emptySet()) +
                    (selectedPluginMode?.disabledTools ?: emptySet())
                val effectivePrompt = pluginHost.transformUserChatMessage(sessionId, baseEffectivePrompt)
                val beforeTurnSnapshot = snapshotManager.captureTreeMap(sessionWorkPath)

                val updatedTitle = if (session.title == "Sesión OpenCode") {
                    trimmed.ifBlank { "Consulta multimodal" }.take(42)
                } else {
                    session.title
                }
                dao.updateSession(session.copy(title = updatedTitle, updatedAt = System.currentTimeMillis()))

                dao.insertMessage(
                    MessageEntity(
                        id = UUID.randomUUID().toString(),
                        sessionId = sessionId,
                        role = MessageRole.USER.name,
                        content = trimmed.ifBlank { "(Imagen adjunta)" },
                        attachmentsJson = ToolCallSerialization.encodeAttachments(imagesToSend)
                    )
                )
                localServer.broadcastEvent("session.updated", JSONObject().put("sessionID", sessionId))

                val prefs = providerSettings.value
                val hintedModelSpec = customMatch?.first?.modelHint ?: activePrimaryAgent?.model
                val (provider, modelId) = resolveProviderAndModel(
                    modelSpec = hintedModelSpec,
                    fallbackProviderId = prefs.activeProviderId,
                    fallbackModelId = prefs.activeModelId
                )
                val resolvedModel = ProviderCatalog.resolveModel(
                    providerId = provider.id,
                    modelId = modelId,
                    liveModelsByProvider = _liveModelsByProvider.value,
                    limitOverrides = currentCfg.modelLimitOverrides
                )
                val apiKey = prefs.apiKeys[provider.id]
                val customUrl = prefs.customBaseUrls[provider.id]

                maybeAutoCompactHistory(sessionId, provider, resolvedModel, apiKey, customUrl)

                val history = buildInitialConversation(
                    sessionId = sessionId,
                    mode = mode,
                    latestPrompt = effectivePrompt,
                    latestImages = imagesToSend,
                    projectConfig = currentCfg,
                    projectPathDebian = sessionWorkPath,
                    contextTokens = resolvedModel.contextTokens,
                    maxOutputTokens = resolvedModel.maxOutputTokens,
                    primaryAgentSpec = activePrimaryAgent,
                    modeDefinition = selectedPluginMode
                )
                var totalTokensAdded = 0
                var emptyResponses = 0
                var turnRotationCount = 0
                val maxTurnRotations = 4
                val repeatedFailingCalls = mutableMapOf<String, Int>()

                while (true) {
                    val allowToolsThisTurn = true
                    var completedEvent: AiStreamEvent.Completed? = null
                    var streamError: String? = null
                    var streamRetryCount = 0
                    val activeMcpTools = _discoveredMcpTools.value
                    val activePluginTools = _pluginState.value.tools

                    while (true) {
                        completedEvent = null
                        streamError = null
                        _streamingText.value = ""
                        _streamingReasoningSummary.value = ""
                        _providerReportedTokens.value = null
            _providerInputTokens.value = null
            _providerOutputTokens.value = null
                        _providerLatencyMillis.value = null
                        val providerRequestStartedAt = SystemClock.elapsedRealtime()
                        try {
                            aiRepository.streamTurn(
                                provider = provider,
                                modelId = modelId,
                                apiKey = apiKey,
                                customBaseUrl = customUrl,
                                mode = mode,
                                messages = history,
                                mcpTools = activeMcpTools,
                                pluginTools = activePluginTools,
                                allowSubagents = true,
                                disabledTools = effectiveDisabledTools,
                                contextTokens = resolvedModel.contextTokens,
                                maxOutputTokens = resolvedModel.maxOutputTokens,
                                customSubagents = currentAgentSpecs,
                                sessionId = sessionId,
                                usesResponsesApi = resolvedModel.usesResponsesApi,
                                modelApiBaseUrl = resolvedModel.apiBaseUrl,
                                reasoningEffort = if (resolvedModel.supportsReasoningEffort) {
                                    prefs.reasoningEffortFor(provider.id, modelId)
                                } else ModelReasoningEffort.AUTO,
                                allowTools = allowToolsThisTurn,
                                temperatureOverride = prefs.temperatureFor(provider.id, modelId),
                                maxTokensOverride = prefs.maxTokensFor(provider.id, modelId)
                            ).collect { event ->
                                when (event) {
                                    is AiStreamEvent.TextDelta -> {
                                        _streamingText.value += event.delta
                                        localServer.broadcastEvent("message.part.updated", JSONObject().put("delta", event.delta))
                                    }
                                    is AiStreamEvent.ReasoningSummaryDelta -> _streamingReasoningSummary.value += event.delta
                                    is AiStreamEvent.Completed -> {
                                        completedEvent = event
                                        _providerReportedTokens.value = event.reportedTokens
                                        _providerInputTokens.value = event.reportedInputTokens
                                        _providerOutputTokens.value = event.reportedOutputTokens
                                        if (event.reasoningSummary.isNotBlank()) _streamingReasoningSummary.value = event.reasoningSummary
                                    }
                                    is AiStreamEvent.Error -> streamError = event.message
                                }
                            }
                            _providerLatencyMillis.value = (SystemClock.elapsedRealtime() - providerRequestStartedAt).coerceAtLeast(0L)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (err: Exception) {
                            streamError = err.localizedMessage ?: err.javaClass.simpleName
                        }

                        val error = streamError
                        if (error != null && streamRetryCount < 2 && isRetryableAgentStreamError(error)) {
                            streamRetryCount++
                            _streamingText.value = ""
                            _streamingReasoningSummary.value = ""
                            _activeToolBanner.value = "Fallo temporal del proveedor; reintentando (${streamRetryCount}/2)..."
                            delay(700L * streamRetryCount)
                            continue
                        }
                        break
                    }

                    val errText = streamError
                    if (errText != null) {
                        val latestEgressCfg = providerSettings.value.egressConfig
                        val patterns = egressManager.loadCustomPatterns()
                        val category = LimitPatternMatcher.classifyError(errText, patterns = patterns)
                        val canAutoHandle = latestEgressCfg.autoRotateOnLimit && latestEgressCfg.mode != EgressMode.NONE
                        val rotationCfg = when {
                            egressManager.isEgressBackendReady(latestEgressCfg.mode) -> latestEgressCfg
                            latestEgressCfg.mode == EgressMode.WARP || latestEgressCfg.mode == EgressMode.TOR ->
                                latestEgressCfg.copy(mode = EgressMode.PROXY)
                            else -> latestEgressCfg
                        }
                        val isBackendReady = egressManager.isEgressBackendReady(rotationCfg.mode)
                        var shouldRotateAndContinue = false

                        if (canAutoHandle && isBackendReady && (category == ErrorCategory.ROTATE || category == ErrorCategory.TLS)) {
                            shouldRotateAndContinue = true
                        } else if (canAutoHandle && isBackendReady && category == ErrorCategory.ASK && egressManager.rateLimiter.canAskRateLimit()) {
                            val deferred = CompletableDeferred<Boolean>()
                            _pendingRateLimitRotation.value = PendingRateLimitRotation(
                                errorSummary = errText.take(220),
                                category = category,
                                deferred = deferred
                            )
                            _activeToolBanner.value = "Límite de tasa (429) detectado. Esperando confirmación para rotar IP..."
                            val userChoice = withTimeoutOrNull(60_000L) { deferred.await() } ?: false
                            _pendingRateLimitRotation.value = null
                            egressManager.rateLimiter.markAsked()
                            shouldRotateAndContinue = userChoice
                        }

                        if (!shouldRotateAndContinue) {
                            val partial = _streamingText.value.trim()
                            if (partial.isNotBlank() || _streamingReasoningSummary.value.isNotBlank()) {
                                dao.insertMessage(
                                    MessageEntity(
                                        id = UUID.randomUUID().toString(),
                                        sessionId = sessionId,
                                        role = MessageRole.ASSISTANT.name,
                                        content = partial,
                                        reasoningSummary = _streamingReasoningSummary.value
                                    )
                                )
                            }
                            _agentError.value = streamError
                            break
                        }

                        if (turnRotationCount >= maxTurnRotations || !egressManager.rateLimiter.tryAcquireRotation()) {
                            egressManager.refreshDetection(latestEgressCfg.mode)
                            val stopMsg = "Watcher detenido: límite de rotaciones alcanzado ($turnRotationCount en turno / ${egressManager.rateLimiter.countLast30m()} en 30 min, anti-loop). Error: $streamError"
                            dao.insertMessage(
                                MessageEntity(
                                    id = UUID.randomUUID().toString(),
                                    sessionId = sessionId,
                                    role = MessageRole.SYSTEM.name,
                                    content = stopMsg
                                )
                            )
                            _agentError.value = stopMsg
                            break
                        }

                        turnRotationCount++
                        val partialOutput = _streamingText.value.trim()
                        val fallbackTag = if (rotationCfg.mode != latestEgressCfg.mode) {
                            " (fallback desde ${latestEgressCfg.mode.displayName})"
                        } else ""
                        _activeToolBanner.value = "FreeLimit/TLS (${category.name}) · Rotando IP vía ${rotationCfg.mode.displayName}$fallbackTag..."
                        val outcome = egressManager.huntNewRoute(
                            config = rotationCfg,
                            reason = category.name,
                            probeCallback = if (rotationCfg.probeEnabled) {
                                {
                                    runProbeTurn(
                                        egressCfg = rotationCfg,
                                        fallbackProvider = provider,
                                        fallbackModelId = modelId,
                                        fallbackApiKey = apiKey,
                                        fallbackCustomUrl = customUrl
                                    )
                                }
                            } else null
                        )

                        if (!outcome.success) {
                            if (outcome.newIp == null && outcome.attempts <= 1) {
                                egressManager.rateLimiter.rollbackLastRotation()
                            }
                            egressManager.refreshDetection(latestEgressCfg.mode)
                            val failMsg = "Rotación ${rotationCfg.mode.displayName} fallida (${category.name}): ${outcome.message}\nError: $streamError"
                            dao.insertMessage(
                                MessageEntity(
                                    id = UUID.randomUUID().toString(),
                                    sessionId = sessionId,
                                    role = MessageRole.SYSTEM.name,
                                    content = failMsg
                                )
                            )
                            _agentError.value = failMsg
                            break
                        }
                        egressManager.refreshDetection(rotationCfg.mode)

                        if (partialOutput.isNotBlank() || _streamingReasoningSummary.value.isNotBlank()) {
                            dao.insertMessage(
                                MessageEntity(
                                    id = UUID.randomUUID().toString(),
                                    sessionId = sessionId,
                                    role = MessageRole.ASSISTANT.name,
                                    content = partialOutput,
                                    reasoningSummary = _streamingReasoningSummary.value
                                )
                            )
                            if (partialOutput.isNotBlank()) {
                                history.add(ChatTurnMessage(role = "assistant", content = partialOutput))
                            }
                            val resumePrompt = rotationCfg.resumeMsg.ifBlank { "continue" }
                            dao.insertMessage(
                                MessageEntity(
                                    id = UUID.randomUUID().toString(),
                                    sessionId = sessionId,
                                    role = MessageRole.USER.name,
                                    content = resumePrompt
                                )
                            )
                            history.add(ChatTurnMessage(role = "user", content = resumePrompt))
                        }

                        val sysNote = "⟳ Límite detectado (${category.name}) · Rotación ${rotationCfg.mode.displayName}$fallbackTag: " +
                            "${outcome.prevIp ?: "direct"} → ${outcome.newIp ?: "?"} (${outcome.countryCode ?: "?"}). " +
                            "Reanudando en esta misma sesión..."
                        dao.insertMessage(
                            MessageEntity(
                                id = UUID.randomUUID().toString(),
                                sessionId = sessionId,
                                role = MessageRole.SYSTEM.name,
                                content = sysNote
                            )
                        )
                        _agentError.value = null
                        _streamingText.value = ""
                        _streamingReasoningSummary.value = ""
                        _activeToolBanner.value = "Reanudando en esta sesión con IP ${outcome.newIp ?: ""}..."
                        continue
                    }

                    val effectiveDone = completedEvent ?: if (_streamingText.value.isNotBlank()) {
                        AiStreamEvent.Completed(
                            fullText = _streamingText.value.trim(),
                            toolCalls = emptyList(),
                            estimatedTokens = (_streamingText.value.length / 4).coerceAtLeast(1),
                            reasoningSummary = _streamingReasoningSummary.value
                        )
                    } else null

                    if (effectiveDone == null) {
                        emptyResponses = (emptyResponses + 1).coerceAtMost(10)
                        if (emptyResponses == 1) {
                            history.add(ChatTurnMessage(role = "user", content = "La solicitud anterior no produjo texto ni herramientas. Continúa la tarea y devuelve una respuesta final; si necesitas actuar, usa las herramientas disponibles."))
                        }
                        _activeToolBanner.value = "El proveedor no devolvió contenido; reintentando (${emptyResponses})..."
                        delay((1_000L * emptyResponses.coerceAtMost(10)).coerceAtMost(10_000L))
                        continue
                    }
                    val done = effectiveDone
                    totalTokensAdded += done.estimatedTokens

                    if (done.toolCalls.isEmpty() && done.fullText.isBlank()) {
                        emptyResponses = (emptyResponses + 1).coerceAtMost(10)
                        if (emptyResponses == 1) {
                            history.add(ChatTurnMessage(role = "user", content = "La respuesta quedó vacía después de procesar el turno anterior. Continúa desde los resultados ya disponibles y entrega un resumen final."))
                        }
                        _activeToolBanner.value = "Respuesta vacía; reintentando (${emptyResponses})..."
                        delay((1_000L * emptyResponses.coerceAtMost(10)).coerceAtMost(10_000L))
                        continue
                    }
                    emptyResponses = 0

                    if (done.toolCalls.isEmpty()) {
                        dao.insertMessage(
                            MessageEntity(
                                id = UUID.randomUUID().toString(),
                                sessionId = sessionId,
                                role = MessageRole.ASSISTANT.name,
                                content = done.fullText.ifBlank { "(respuesta vacía)" },
                                reasoningSummary = done.reasoningSummary,
                                isNotice = done.isPlaceholderNotice
                            )
                        )
                        break
                    }

                    val uiToolRecords = mutableListOf<ToolCallUiRecord>()
                    history.add(
                        ChatTurnMessage(
                            role = "assistant",
                            content = done.fullText,
                            toolCalls = done.toolCalls
                        )
                    )

                    val latestPrefs = providerSettings.value
                    val allMcpServers = combinedMcpServers(latestPrefs)

                    for (tc in done.toolCalls) {
                        val modeBlocked = effectiveDisabledTools.any { it.equals(tc.name, ignoreCase = true) } ||
                            (mode == AgentMode.PLAN && (
                                dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode(tc.name, tc.argumentsJson) ||
                                    activePluginTools.any { it.toolName.equals(tc.name, ignoreCase = true) && !it.readOnly } ||
                                    activeMcpTools.any { it.qualifiedName.equals(tc.name, ignoreCase = true) && !it.readOnly }
                                ))
                        val beforeHook = if (modeBlocked) {
                            dev.jin.coder.agent.BeforeToolHookResult()
                        } else {
                            try {
                                pluginHost.runBeforeToolHooks(sessionId, tc.name, tc.argumentsJson)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                dev.jin.coder.agent.BeforeToolHookResult(
                                    blockedReason = "Error en hook plugin antes de ${tc.name}: ${error.localizedMessage ?: error.javaClass.simpleName}. La herramienta no se ejecutó."
                                )
                            }
                        }
                        val effectiveTc = if (!beforeHook.updatedArgsJson.isNullOrBlank()) {
                            tc.copy(argumentsJson = beforeHook.updatedArgsJson)
                        } else tc

                        val callFingerprint = "${effectiveTc.name}:${effectiveTc.argumentsJson.trim()}"
                        val prevFailures = repeatedFailingCalls.getOrDefault(callFingerprint, 0)

                        var toolStartedAtElapsed: Long? = null
                        val outcome: ToolExecutionOutcome = if (prevFailures >= 3) {
                            ToolExecutionOutcome(
                                output = "[Anti-Loop Bloqueado] La herramienta '${effectiveTc.name}' falló repetidamente ($prevFailures veces) con argumentos idénticos. Debes cambiar de estrategia, consultar otros archivos o solicitar aclaración al usuario con 'question'.",
                                isError = true,
                                summaryLabel = "${effectiveTc.name} (anti-loop)"
                            )
                        } else if (effectiveDisabledTools.any { it.equals(effectiveTc.name, ignoreCase = true) }) {
                            ToolExecutionOutcome(
                                output = "La herramienta '${effectiveTc.name}' está deshabilitada por el modo/agente activo.",
                                isError = true,
                                summaryLabel = "${effectiveTc.name} denegada por modo"
                            )
                        } else if (modeBlocked) {
                            ToolExecutionOutcome(
                                output = "La herramienta '${effectiveTc.name}' está deshabilitada por el modo/agente activo.",
                                isError = true,
                                summaryLabel = "${effectiveTc.name} denegada por modo"
                            )
                        } else if (beforeHook.blockedReason != null) {
                            ToolExecutionOutcome(
                                output = beforeHook.blockedReason,
                                isError = true,
                                summaryLabel = "${tc.name} bloqueado (plugin)"
                            )
                        } else {
                            val permAction = toolExecutor.evaluateToolPermission(
                                toolCall = effectiveTc,
                                projectConfig = currentCfg,
                                autoApproveSafeTools = latestPrefs.autoApproveSafeTools,
                                autoApproveBash = latestPrefs.autoApproveBash,
                                trustedReadOnlyToolNames = activePluginTools.filter { it.readOnly }.map { it.toolName }.toSet() +
                                    activeMcpTools.filter { it.readOnly }.map { it.qualifiedName }.toSet()
                            )

                            when (permAction) {
                                ToolPermissionAction.DENY -> ToolExecutionOutcome(
                                    output = "Bloqueado por regla permission='deny' en opencode.json para ${tc.name}.",
                                    isError = true,
                                    summaryLabel = "${tc.name} bloqueado (opencode.json)"
                                )
                                ToolPermissionAction.ASK -> {
                                    val deferred = CompletableDeferred<PermissionDecision>()
                                    _pendingPermission.value = PendingPermissionPrompt(
                                        toolName = effectiveTc.name,
                                        detail = effectiveTc.argumentsJson,
                                        deferred = deferred
                                    )
                                    val decision = deferred.await()
                                    if (decision == PermissionDecision.DENY) {
                                        ToolExecutionOutcome(
                                            output = "Permiso denegado por el usuario para ${effectiveTc.name}.",
                                            isError = true,
                                            summaryLabel = "${effectiveTc.name} denegado"
                                        )
                                    } else {
                                        toolStartedAtElapsed = SystemClock.elapsedRealtime()
                                        runToolSafely {
                                            runSingleToolCall(
                                                sessionId, effectiveTc, provider, modelId, apiKey, customUrl,
                                                allMcpServers, activeMcpTools, activePluginTools, agentAwareCfg, sessionWorkPath
                                            )
                                        }
                                    }
                                }
                                ToolPermissionAction.ALLOW -> {
                                    toolStartedAtElapsed = SystemClock.elapsedRealtime()
                                    runToolSafely {
                                        runSingleToolCall(
                                            sessionId, effectiveTc, provider, modelId, apiKey, customUrl,
                                            allMcpServers, activeMcpTools, activePluginTools, agentAwareCfg, sessionWorkPath
                                        )
                                    }
                                }
                            }
                        }

                        var afterOutput = try {
                            pluginHost.runAfterToolHooks(sessionId, effectiveTc.name, outcome.output)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            "${outcome.output}\n\n[Plugin hook error] ${error.localizedMessage ?: error.javaClass.simpleName}"
                        }
                        if (outcome.isError) {
                            val newCount = prevFailures + 1
                            repeatedFailingCalls[callFingerprint] = newCount
                            if (newCount == 2) {
                                afterOutput = "$afterOutput\n\n[Anti-Loop] Advertencia: Esta llamada a '${effectiveTc.name}' ya falló 2 veces con los mismos argumentos. Si falla nuevamente será bloqueada para evitar bucles. Revisa las rutas o cambia de enfoque."
                            }
                        } else {
                            repeatedFailingCalls.remove(callFingerprint)
                        }

                        pluginHost.emitEvent("tool.executed", JSONObject().put("tool", effectiveTc.name).put("isError", outcome.isError))
                        localServer.broadcastEvent("tool.executed", JSONObject().put("tool", effectiveTc.name))
                        val toolFinishedAtMillis = System.currentTimeMillis()
                        val toolFinishedAtElapsed = SystemClock.elapsedRealtime()
                        val toolDurationMs = toolStartedAtElapsed?.let { (toolFinishedAtElapsed - it).coerceAtLeast(0L) } ?: 0L

                        // Persist toolset updates triggered dynamically by the agent
                        if (effectiveTc.name.equals("enable_toolset", ignoreCase = true) && !outcome.isError) {
                            viewModelScope.launch {
                                preferences.setEnabledToolsets(dev.jin.coder.agent.AgentToolsets.getEnabledToolsets())
                            }
                        }

                        // Lightweight session telemetry for tool success/failure/latency
                        val prevMetric = _toolMetrics.value[effectiveTc.name] ?: ToolMetricEntry(effectiveTc.name)
                        _toolMetrics.value = _toolMetrics.value + (
                            effectiveTc.name to prevMetric.copy(
                                callCount = prevMetric.callCount + 1,
                                errorCount = prevMetric.errorCount + if (outcome.isError) 1 else 0,
                                totalDurationMillis = prevMetric.totalDurationMillis + toolDurationMs
                            )
                        )

                        uiToolRecords.add(
                            ToolCallUiRecord(
                                id = effectiveTc.id,
                                name = effectiveTc.name,
                                summary = outcome.summaryLabel,
                                arguments = effectiveTc.argumentsJson,
                                output = afterOutput,
                                isError = outcome.isError,
                                durationMillis = toolDurationMs,
                                finishedAtMillis = toolFinishedAtMillis,
                                exitCode = if (effectiveTc.name.equals("bash", ignoreCase = true)) {
                                    Regex("\\[exit=(-?\\d+)").find(outcome.output)?.groupValues?.getOrNull(1)?.toIntOrNull()
                                } else null
                            )
                        )

                        history.add(
                            ChatTurnMessage(
                                role = "tool",
                                content = afterOutput,
                                toolCallId = effectiveTc.id,
                                toolName = effectiveTc.name
                            )
                        )
                    }

                    dao.insertMessage(
                        MessageEntity(
                            id = UUID.randomUUID().toString(),
                            sessionId = sessionId,
                            role = MessageRole.ASSISTANT.name,
                            content = done.fullText,
                            toolCallsJson = ToolCallSerialization.encode(uiToolRecords),
                            reasoningSummary = done.reasoningSummary
                        )
                    )
                    maybeAutoCompactHistory(sessionId, provider, resolvedModel, apiKey, customUrl)
                    val refreshedHistory = buildInitialConversation(
                        sessionId = sessionId,
                        mode = mode,
                        latestPrompt = effectivePrompt,
                        latestImages = imagesToSend,
                        projectConfig = currentCfg,
                        projectPathDebian = sessionWorkPath,
                        contextTokens = resolvedModel.contextTokens,
                        maxOutputTokens = resolvedModel.maxOutputTokens,
                        primaryAgentSpec = activePrimaryAgent,
                        modeDefinition = selectedPluginMode
                    )
                    history.clear()
                    history.addAll(refreshedHistory)
                    refreshWorkspaceFiles()
                    _activeToolBanner.value = null
                }

                val afterTurnSnapshot = snapshotManager.captureTreeMap(sessionWorkPath)
                snapshotManager.recordTurnDiffSnapshot(
                    sessionId = sessionId,
                    projectPathDebian = sessionWorkPath,
                    label = trimmed.ifBlank { "Edición del agente" },
                    beforeTree = beforeTurnSnapshot,
                    afterTree = afterTurnSnapshot
                )

                pluginHost.emitEvent("session.idle", JSONObject().put("sessionID", sessionId))
                localServer.broadcastEvent("session.idle", JSONObject().put("sessionID", sessionId))

                dao.getSessionById(sessionId)?.let { latest ->
                    dao.updateSession(
                        latest.copy(
                            tokenEstimate = latest.tokenEstimate + totalTokensAdded,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _agentError.value = e.localizedMessage ?: "Error inesperado en el agente"
            } finally {
                val canDequeueNext = _agentError.value == null &&
                    isActive &&
                    _queuedPrompts.value.isNotEmpty()
                _isGenerating.value = false
                _streamingText.value = ""
                _streamingReasoningSummary.value = ""
                _activeToolBanner.value = null
                _pendingPermission.value = null
                _pendingQuestion.value = null
                _pendingRateLimitRotation.value = null
                if (canDequeueNext) {
                    val nextPrompt = _queuedPrompts.value.first()
                    _queuedPrompts.value = _queuedPrompts.value.drop(1)
                    viewModelScope.launch { sendPrompt(nextPrompt) }
                }
            }
        }
    }

    private suspend fun runProbeTurn(
        egressCfg: EgressConfig,
        fallbackProvider: OpenCodeProvider,
        fallbackModelId: String,
        fallbackApiKey: String?,
        fallbackCustomUrl: String?
    ): ProbeStatus {
        val prefs = providerSettings.value
        val (probeProv, probeModelId) = if (egressCfg.probeModel.isNotBlank()) {
            resolveProviderAndModel(egressCfg.probeModel, fallbackProvider.id, fallbackModelId)
        } else {
            fallbackProvider to fallbackModelId
        }
        val probeModelSpec = ProviderCatalog.resolveModel(
            providerId = probeProv.id,
            modelId = probeModelId,
            liveModelsByProvider = _liveModelsByProvider.value,
            limitOverrides = _projectConfig.value.modelLimitOverrides
        )
        val probeApiKey = prefs.apiKeys[probeProv.id] ?: fallbackApiKey
        val probeCustomUrl = prefs.customBaseUrls[probeProv.id] ?: fallbackCustomUrl
        val patterns = egressManager.loadCustomPatterns()
        var probeErr: String? = null
        var probeText = ""
        val completedWithinTimeout = withTimeoutOrNull(30_000L) {
            aiRepository.streamTurn(
                provider = probeProv,
                modelId = probeModelSpec.id,
                apiKey = probeApiKey,
                customBaseUrl = probeCustomUrl,
                mode = AgentMode.PLAN,
                messages = listOf(ChatTurnMessage(role = "user", content = "reply with the word ok")),
                mcpTools = emptyList(),
                pluginTools = emptyList(),
                allowSubagents = false,
                contextTokens = probeModelSpec.contextTokens,
                maxOutputTokens = 64,
                usesResponsesApi = probeModelSpec.usesResponsesApi,
                modelApiBaseUrl = probeModelSpec.apiBaseUrl
            ).collect { ev ->
                when (ev) {
                    is AiStreamEvent.TextDelta -> probeText += ev.delta
                    is AiStreamEvent.ReasoningSummaryDelta -> Unit
                    is AiStreamEvent.Completed -> if (ev.fullText.isNotBlank()) probeText = ev.fullText
                    is AiStreamEvent.Error -> probeErr = ev.message
                }
            }
            true
        } ?: false
        if (!completedWithinTimeout) return ProbeStatus.BROKEN
        val err = probeErr
        if (err != null) {
            return if (LimitPatternMatcher.isBurnedResponse(err, patterns = patterns)) {
                ProbeStatus.BURNED
            } else {
                ProbeStatus.BROKEN
            }
        }
        return if (probeText.isNotBlank()) ProbeStatus.OK else ProbeStatus.BROKEN
    }

    private suspend fun compactActiveSessionManually() {
        val sessionId = _activeSessionId.value ?: return
        val prefs = providerSettings.value
        val provider = ProviderCatalog.findProvider(prefs.activeProviderId)
        val resolvedModel = ProviderCatalog.resolveModel(
            providerId = provider.id,
            modelId = prefs.activeModelId,
            liveModelsByProvider = _liveModelsByProvider.value,
            limitOverrides = _projectConfig.value.modelLimitOverrides
        )
        _isGenerating.value = true
        _activeToolBanner.value = "Compactando contexto (${resolvedModel.contextWindow})..."
        try {
            performCompaction(
                sessionId = sessionId,
                provider = provider,
                resolvedModel = resolvedModel,
                apiKey = prefs.apiKeys[provider.id],
                customUrl = prefs.customBaseUrls[provider.id],
                force = true
            )
            pluginHost.emitEvent("session.compacted", JSONObject().put("sessionID", sessionId))
            _statusToast.value = "Contexto compactado correctamente"
        } finally {
            _isGenerating.value = false
            _activeToolBanner.value = null
        }
    }

    private suspend fun maybeAutoCompactHistory(
        sessionId: String,
        provider: OpenCodeProvider,
        resolvedModel: OpenCodeModel,
        apiKey: String?,
        customUrl: String?
    ) {
        performCompaction(sessionId, provider, resolvedModel, apiKey, customUrl, force = false)
    }

    private suspend fun performCompaction(
        sessionId: String,
        provider: OpenCodeProvider,
        resolvedModel: OpenCodeModel,
        apiKey: String?,
        customUrl: String?,
        force: Boolean
    ) {
        val allMsgs = dao.getMessagesOnce(sessionId)
        if (allMsgs.size < 4) return

        fun estimateStoredMessageTokens(message: MessageEntity): Int {
            val contentTokens = (message.content.length / 4) + 24
            val toolOutputTokens = if (message.role == MessageRole.ASSISTANT.name && message.toolCallsJson.isNotBlank()) {
                ToolCallSerialization.decode(message.toolCallsJson)
                    .sumOf { ToolCallSerialization.estimateOutputContextTokens(it.output) }
            } else 0
            return contentTokens + toolOutputTokens
        }

        if (!force && !providerSettings.value.autoCompactEnabled) return
        val usableContextTokens = (resolvedModel.contextTokens - resolvedModel.maxOutputTokens).coerceAtLeast(16_000)
        val thresholdRatio = providerSettings.value.autoCompactThresholdPercent.coerceIn(50, 95) / 100.0
        val compactionTriggerTokens = (usableContextTokens * thresholdRatio).toInt()
        val totalEstimatedTokens = allMsgs.sumOf(::estimateStoredMessageTokens)
        if (!force && totalEstimatedTokens < compactionTriggerTokens) return

        // OpenCode default compaction keep buffer: ~15,000 recent tokens
        val keepRecentTokenBudget = 15_000.coerceAtMost(usableContextTokens / 3)
        var keptTokens = 0
        var splitIndex = allMsgs.size
        for (i in allMsgs.indices.reversed()) {
            val est = estimateStoredMessageTokens(allMsgs[i])
            if (keptTokens + est > keepRecentTokenBudget && (allMsgs.size - i) >= 2) break
            keptTokens += est
            splitIndex = i
        }
        val safeSplit = splitIndex.coerceIn(1, (allMsgs.size - 2).coerceAtLeast(1))
        val toSummarize = allMsgs.take(safeSplit)
        val recentKeep = allMsgs.drop(safeSplit)

        val transcript = toSummarize.joinToString("\n") { m ->
            val toolOutput = if (m.role == MessageRole.ASSISTANT.name && m.toolCallsJson.isNotBlank()) {
                ToolCallSerialization.decode(m.toolCallsJson).joinToString("\n") { tool ->
                    "tool ${tool.name} (${if (tool.isError) "error" else "ok"}): ${tool.output.take(900)}"
                }
            } else ""
            "${m.role}: ${m.content.take(900)}\n$toolOutput"
        }.take(24_000)

        var summary = ""
        if (provider.protocol != ProviderProtocol.FIREBASE_PLACEHOLDER) {
            _activeToolBanner.value = "Auto-compactando contexto (${resolvedModel.contextWindow})..."
            aiRepository.streamTurn(
                provider = provider,
                modelId = resolvedModel.id,
                apiKey = apiKey,
                customBaseUrl = customUrl,
                mode = AgentMode.PLAN,
                messages = listOf(
                    ChatTurnMessage(
                        role = "system",
                        content = "Resume de forma técnica y ultra-concisa el progreso de la sesión: archivos creados/modificados, decisiones tomadas y tareas pendientes."
                    ),
                    ChatTurnMessage(role = "user", content = transcript)
                ),
                mcpTools = emptyList(),
                pluginTools = emptyList(),
                allowSubagents = false,
                contextTokens = resolvedModel.contextTokens,
                maxOutputTokens = resolvedModel.maxOutputTokens,
                sessionId = sessionId,
                usesResponsesApi = resolvedModel.usesResponsesApi,
                modelApiBaseUrl = resolvedModel.apiBaseUrl
            ).collect { ev ->
                if (ev is AiStreamEvent.Completed) summary = ev.fullText
            }
        }

        val finalSummary = summary.ifBlank {
            "Resumen automático de ${toSummarize.size} mensajes previos: " +
                toSummarize.takeLast(5).joinToString(" | ") { "${it.role}: ${it.content.take(90)}" }
        }

        dao.clearMessagesForSession(sessionId)
        dao.insertMessage(
            MessageEntity(
                id = UUID.randomUUID().toString(),
                sessionId = sessionId,
                role = MessageRole.SYSTEM.name,
                content = "[Resumen de contexto compactado]\n$finalSummary"
            )
        )
        recentKeep.forEach { dao.insertMessage(it) }
    }

    private suspend fun runToolSafely(block: suspend () -> ToolExecutionOutcome): ToolExecutionOutcome {
        return try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            ToolExecutionOutcome(
                output = "La herramienta falló con una excepción: ${error.localizedMessage ?: error.javaClass.simpleName}. Revisa el error y cambia de estrategia.",
                isError = true,
                summaryLabel = "herramienta falló"
            )
        }
    }

    private fun isRetryableAgentStreamError(message: String): Boolean {
        val normalized = message.lowercase()
        return listOf(
            "timeout", "timed out", "connection reset", "connection refused", "unexpected end",
            "eof", "socket", "network", "temporarily unavailable", "http 500", "http 502",
            "http 503", "http 504", "bad gateway", "gateway timeout"
        ).any(normalized::contains)
    }

    private suspend fun runSingleToolCall(
        sessionId: String,
        tc: ToolCallRequest,
        provider: OpenCodeProvider,
        modelId: String,
        apiKey: String?,
        customBaseUrl: String?,
        allMcpServers: List<McpServerConfig>,
        activeMcpTools: List<McpDiscoveredTool>,
        activePluginTools: List<dev.jin.coder.agent.PluginDiscoveredTool>,
        projectConfig: OpencodeProjectConfigData,
        projectPathDebian: String
    ): ToolExecutionOutcome {
        return when (tc.name) {
            "task" -> subagentExecutor.runSubagent(
                sessionId = sessionId,
                toolCall = tc,
                provider = provider,
                modelId = modelId,
                apiKey = apiKey,
                customBaseUrl = customBaseUrl,
                mcpServers = allMcpServers,
                mcpTools = activeMcpTools,
                pluginTools = activePluginTools,
                projectConfig = projectConfig,
                projectPathDebian = projectPathDebian,
                allApiKeys = providerSettings.value.apiKeys,
                allCustomBaseUrls = providerSettings.value.customBaseUrls,
                onBeforeTool = { subTc ->
                    pluginHost.runBeforeToolHooks(sessionId, subTc.name, subTc.argumentsJson)
                },
                onAuthorizeTool = { subTc, subMode, subDisabled ->
                    if (subDisabled.any { it.equals(subTc.name, ignoreCase = true) } ||
                        (subMode == AgentMode.PLAN && dev.jin.coder.agent.AgentToolsets.isBlockedInPlanMode(subTc.name, subTc.argumentsJson))
                    ) {
                        ToolPermissionAction.DENY
                    } else {
                        val prefs = providerSettings.value
                        val trustedReadOnly = activePluginTools.filter { it.readOnly }.map { it.toolName }.toSet() +
                            activeMcpTools.filter { it.readOnly }.map { it.qualifiedName }.toSet()
                        val action = toolExecutor.evaluateToolPermission(
                            toolCall = subTc,
                            projectConfig = projectConfig,
                            autoApproveSafeTools = prefs.autoApproveSafeTools,
                            autoApproveBash = prefs.autoApproveBash,
                            trustedReadOnlyToolNames = trustedReadOnly
                        )
                        if (action == ToolPermissionAction.ASK) {
                            val deferred = CompletableDeferred<PermissionDecision>()
                            _pendingPermission.value = PendingPermissionPrompt(
                                toolName = "subagent:${subTc.name}",
                                detail = subTc.argumentsJson,
                                deferred = deferred
                            )
                            if (deferred.await() == PermissionDecision.DENY) ToolPermissionAction.DENY else ToolPermissionAction.ALLOW
                        } else {
                            action
                        }
                    }
                },
                onProgressBanner = { banner -> _activeToolBanner.value = banner }
            )
            "question" -> {
                val args = runCatching { JSONObject(tc.argumentsJson) }.getOrDefault(JSONObject())
                val qText = args.optString("question").ifBlank { "¿Cómo deseas continuar?" }
                val optsArr = args.optJSONArray("options") ?: JSONArray()
                val opts = (0 until optsArr.length()).mapNotNull { i ->
                    optsArr.optString(i).takeIf { it.isNotBlank() }
                }.ifEmpty { listOf("Continuar", "Cancelar") }

                val deferred = CompletableDeferred<String>()
                _pendingQuestion.value = PendingAgentQuestion(qText, opts, deferred)
                val userChoice = deferred.await()
                ToolExecutionOutcome(
                    output = "Respuesta del usuario: $userChoice",
                    isError = false,
                    summaryLabel = "question -> $userChoice"
                )
            }
            else -> {
                _activeToolBanner.value = "Ejecutando ${tc.name} en Debian..."
                toolExecutor.executeTool(
                    sessionId = sessionId,
                    toolCall = tc,
                    mcpServers = allMcpServers,
                    mcpTools = activeMcpTools,
                    pluginTools = activePluginTools,
                    projectConfig = projectConfig,
                    projectPathDebian = projectPathDebian
                )
            }
        }
    }

    private suspend fun buildInitialConversation(
        sessionId: String,
        mode: AgentMode,
        latestPrompt: String,
        latestImages: List<String>,
        projectConfig: OpencodeProjectConfigData,
        projectPathDebian: String,
        contextTokens: Int,
        maxOutputTokens: Int,
        primaryAgentSpec: CustomAgentSpec? = null,
        modeDefinition: AgentModeDefinition? = null
    ): MutableList<ChatTurnMessage> {
        val compat = _compatibilityReport.value
        val debianStatus = when (val st = _debianState.value) {
            is DebianInstallState.Installed -> if (st.isFullRootfs) {
                "Debian ${st.release.codename} rootfs completo instalado en ${st.rootfsPath}"
            } else {
                "Workspace Debian inicializado en ${st.workspacePath}"
            }
            else -> "Workspace Debian en ${installer.workspaceDir.absolutePath}"
        }
        val baseSysPrompt = buildString {
            appendLine("Eres OpenCode, un agente experto de ingeniería de software corriendo de forma nativa en Android dentro de un entorno Linux Debian.")
            if (primaryAgentSpec != null) {
                appendLine("Agente primario activo: ${primaryAgentSpec.name} (${primaryAgentSpec.description}).")
            }
            appendLine("Modo activo: ${modeDefinition?.label ?: mode.name}. " + if (mode == AgentMode.PLAN) "Solo puedes analizar y planificar (herramientas de solo lectura)." else "Puedes leer, editar, parchear o eliminar archivos, ejecutar bash en Debian, gestionar tareas con todowrite/todoread, consultar LSP (lsp_diagnostics/lsp_query), buscar en web con websearch, preguntar con question y delegar subtareas con task.")
            modeDefinition?.takeIf { !it.prompt.isBlank() }?.let {
                appendLine("\n--- Instrucciones del modo plugin ${it.id} (${it.pluginName}) ---")
                appendLine(it.prompt)
                if (it.disabledTools.isNotEmpty()) appendLine("Herramientas deshabilitadas por este modo: ${it.disabledTools.joinToString()}.")
            }
            appendLine("Entorno: $debianStatus | Modo ejecución: ${compat.executionModeLabel} | Página kernel: ${compat.pageSizeBytes}B.")
            appendLine("Directorio de trabajo: $projectPathDebian. Usa todowrite para planificar tareas de varios pasos y responde de forma concisa y precisa en el idioma del usuario.")
            append(dev.jin.coder.agent.AgentToolsets.promptHint())
            if (providerSettings.value.customSystemPrompt.isNotBlank()) {
                appendLine("\n--- Instrucciones globales del usuario ---")
                appendLine(providerSettings.value.customSystemPrompt.trim().take(2_500))
            }
            if (providerSettings.value.autoInjectMemory) {
                val memFile = java.io.File(toolExecutor.resolveWorkspaceDirHost(projectPathDebian), ".opencode/memory.md")
                if (memFile.exists() && memFile.isFile) {
                    val memText = runCatching { memFile.readText().trim().take(1_500) }.getOrNull().orEmpty()
                    if (memText.isNotBlank()) {
                        appendLine("\n--- Memoria persistente del proyecto (.opencode/memory.md) ---")
                        appendLine(memText)
                    }
                }
            }
            appendLine("La documentación integrada de la aplicación se consulta bajo demanda con app_docs(topic): overview, plugin_architecture, modes_and_permissions, tools_and_workflows, ui_extensions, providers_and_streaming, sessions_and_storage, networking_and_local_api, testing_and_build. Antes de cambiar arquitectura, plugins, modos, permisos, herramientas o UI, carga el topic relevante; no supongas contratos no documentados.")
            val projectLayout = generateCompactWorkspaceSummary(projectPathDebian)
            if (projectLayout.isNotBlank()) {
                appendLine("\n--- Estructura del proyecto ---")
                appendLine(projectLayout)
            }
            if (primaryAgentSpec != null && primaryAgentSpec.prompt.isNotBlank()) {
                appendLine("\n--- Instrucciones del agente (${primaryAgentSpec.name}) ---")
                appendLine(primaryAgentSpec.prompt)
            }
            if (projectConfig.skills.isNotEmpty()) {
                appendLine("Skills disponibles (cárgalos con la herramienta `skill` cuando apliquen): " +
                    projectConfig.skills.joinToString(", ") { "${it.name} (${it.description})" })
            }
            appendLine("""
                |Compatibilidad PRoot/Android arm64 para Vite y bundlers JS:
                |- Los binarios nativos de `esbuild`, `rollup` y `rolldown` (Vite 8+) pueden provocar `SIGBUS`/`SIGILL` dentro de PRoot/arm64.
                |- Al crear o reparar proyectos Vite/React/Vue/Svelte, usa Vite 6 (`"vite": "^6.4.6"`, `"@vitejs/plugin-react": "^4.7.0"`), crea `vite.config.js` y añade `"overrides": { "esbuild": "npm:esbuild-wasm@^0.25.12", "rollup": "npm:@rollup/wasm-node@^4.71.1" }` en `package.json`.
                |- Si un proyecto existente falla con `SIGBUS` o `SIGILL` al ejecutar `vite`, aplica esos `overrides` (sin recompilar binarios Go), borra `node_modules` y `package-lock.json`, y ejecuta `npm install`. `UV_USE_IO_URING=0` y `/dev/shm` ya están configurados por el runtime.
                |Plugins OpenCode v2: inspecciona primero `opencode.json` y `.opencode/plugins/`; las dependencias npm se declaran en `plugin` y deben instalarse en Debian. El subconjunto disponible incluye hooks documentados en `app_docs(topic=plugin_architecture)`, herramientas, modos BUILD/PLAN, perfiles de agente, prompts, workflows y contribuciones UI declarativas (`ui.sections`/`ui.actions`) renderizadas por Compose. Esta capa no implementa todo el runtime upstream; no asumas que APIs no listadas (por ejemplo `permission.ask`) están conectadas. Consulta también `docs/PLUGINS.md` y no instales ni ejecutes plugins de terceros sin revisar su código y efectos.
            |""".trimMargin())
            if (!projectConfig.agentsInstructions.isNullOrBlank()) {
                appendLine("\n--- Instrucciones del proyecto (AGENTS.md) ---")
                appendLine(projectConfig.agentsInstructions)
            }
        }
        val sysPrompt = pluginHost.transformSystemPrompt(baseSysPrompt)

        val usableBudget = (contextTokens - maxOutputTokens).coerceAtLeast(16_000)
        val sysTokens = (sysPrompt.length / 4) + 128
        var remainingTokens = (usableBudget - sysTokens).coerceAtLeast(8_000)

        val allHistory = dao.getMessagesOnce(sessionId)
        val selectedReversed = mutableListOf<ChatTurnMessage>()
        for (index in allHistory.indices.reversed()) {
            val msg = allHistory[index]
            val isLatestUser = index == allHistory.lastIndex && msg.role == MessageRole.USER.name
            val text = if (isLatestUser) latestPrompt else msg.content
            val imgs = if (isLatestUser) latestImages else ToolCallSerialization.decodeAttachments(msg.attachmentsJson)
            val estTokens = (text.length / 4) + (imgs.size * 512) + 24

            if (msg.role == MessageRole.ASSISTANT.name && msg.toolCallsJson.isNotBlank()) {
                val toolRecords = ToolCallSerialization.decode(msg.toolCallsJson)
                if (toolRecords.isNotEmpty()) {
                    val formattedToolCalls = toolRecords.map {
                        ToolCallRequest(
                            id = it.id,
                            name = it.name,
                            argumentsJson = it.arguments.ifBlank { "{}" }
                        )
                    }
                    val formattedToolMessages = toolRecords.map { rec ->
                        val safeOutput = ToolCallSerialization.outputForContext(rec.output)
                        ChatTurnMessage(
                            role = "tool",
                            content = safeOutput,
                            toolCallId = rec.id,
                            toolName = rec.name
                        )
                    }
                    val turnTokens = estTokens + formattedToolMessages.sumOf { (it.content.length / 4) + 16 }
                    if (!isLatestUser && selectedReversed.isNotEmpty() && turnTokens > remainingTokens) {
                        break
                    }
                    remainingTokens = (remainingTokens - turnTokens).coerceAtLeast(0)

                    // Se agregan en orden inverso para que al hacer .reversed() queden en orden cronológico:
                    // [Assistant(tool_calls), ToolResult1, ToolResult2, ...]
                    for (toolMsg in formattedToolMessages.reversed()) {
                        selectedReversed.add(toolMsg)
                    }
                    selectedReversed.add(
                        ChatTurnMessage(
                            role = "assistant",
                            content = text,
                            toolCalls = formattedToolCalls
                        )
                    )
                    continue
                }
            }

            if (!isLatestUser && selectedReversed.isNotEmpty() && estTokens > remainingTokens) {
                break
            }
            remainingTokens = (remainingTokens - estTokens).coerceAtLeast(0)
            selectedReversed.add(
                ChatTurnMessage(
                    role = when (msg.role) {
                        MessageRole.USER.name -> "user"
                        MessageRole.ASSISTANT.name -> "assistant"
                        else -> "system"
                    },
                    content = text,
                    imageBase64List = imgs
                )
            )
        }

        val result = mutableListOf(ChatTurnMessage(role = "system", content = sysPrompt))
        result.addAll(selectedReversed.reversed())
        return result
    }

    private fun expandFileMentions(input: String, projectPathDebian: String): String {
        val matches = Regex("@([A-Za-z0-9_./-]+)").findAll(input).toList()
        if (matches.isEmpty()) return input
        val appendix = StringBuilder()
        matches.take(3).forEach { m ->
            val path = m.groupValues[1]
            val file = toolExecutor.resolveWorkspaceOrDebianFile(path, projectPathDebian)
            if (file.exists() && file.isFile && file.length() < 64_000) {
                appendix.appendLine("\n--- Contenido adjunto @$path ---")
                appendix.appendLine(file.readText().take(8_000))
            }
        }
        return if (appendix.isEmpty()) input else "$input\n$appendix"
    }

    fun undoLastChange() {
        viewModelScope.launch {
            val sessionId = _activeSessionId.value ?: return@launch
            val snapResult = snapshotManager.undoLastSnapshot(sessionId)
            if (snapResult != null) {
                refreshWorkspaceFiles()
                dao.insertMessage(
                    MessageEntity(
                        id = UUID.randomUUID().toString(),
                        sessionId = sessionId,
                        role = MessageRole.SYSTEM.name,
                        content = "Snapshot revertido (/undo): ${snapResult.label}"
                    )
                )
                _statusToast.value = "Revertido (/undo): ${snapResult.restoredCount} archivos"
                return@launch
            }
            val latest = dao.getLatestActiveDiff(sessionId)
            if (latest == null) {
                _statusToast.value = "No hay cambios recientes para revertir"
                return@launch
            }
            if (toolExecutor.revertDiff(latest)) {
                refreshWorkspaceFiles()
                dao.insertMessage(
                    MessageEntity(
                        id = UUID.randomUUID().toString(),
                        sessionId = sessionId,
                        role = MessageRole.SYSTEM.name,
                        content = "Cambio revertido (/undo) en ${latest.filePath}"
                    )
                )
                _statusToast.value = "Revertido: ${latest.filePath}"
            }
        }
    }

    fun redoLastChange() {
        viewModelScope.launch {
            val sessionId = _activeSessionId.value ?: return@launch
            val snapResult = snapshotManager.redoLastSnapshot(sessionId)
            if (snapResult == null) {
                _statusToast.value = "No hay snapshots revertidos para rehacer (/redo)"
                return@launch
            }
            refreshWorkspaceFiles()
            dao.insertMessage(
                MessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    role = MessageRole.SYSTEM.name,
                    content = "Snapshot reaplicado (/redo): ${snapResult.label}"
                )
            )
            _statusToast.value = "Reaplicado (/redo): ${snapResult.restoredCount} archivos"
        }
    }

    fun revertSpecificDiff(diff: DiffRecordEntity) {
        viewModelScope.launch {
            if (toolExecutor.revertDiff(diff)) {
                refreshWorkspaceFiles()
                _statusToast.value = "Archivo restaurado: ${diff.filePath}"
            }
        }
    }

    fun revertDiffHunk(diff: DiffRecordEntity, hunkIndex: Int) {
        viewModelScope.launch {
            val patched = UnifiedDiffGenerator.revertSingleHunk(diff.unifiedDiff, hunkIndex)
            if (patched == null) {
                _statusToast.value = "No se pudo revertir el bloque #$hunkIndex."
                return@launch
            }
            val targetFile = toolExecutor.resolveWorkspaceOrDebianFile(diff.filePath, activeProjectPathDebian())
            runCatching {
                targetFile.parentFile?.mkdirs()
                targetFile.writeText(patched)
                val updated = UnifiedDiffGenerator.compute(diff.filePath, diff.beforeContent, patched)
                val allReverted = updated.additions == 0 && updated.deletions == 0
                dao.updateDiff(
                    diff.copy(
                        afterContent = patched,
                        unifiedDiff = updated.unifiedDiff,
                        additions = updated.additions,
                        deletions = updated.deletions,
                        reverted = allReverted
                    )
                )
                refreshWorkspaceFiles()
                _statusToast.value = if (allReverted) {
                    "Cambio revertido por completo: ${diff.filePath}"
                } else {
                    "Bloque #${hunkIndex + 1} revertido en ${diff.filePath}"
                }
            }.onFailure { err ->
                _statusToast.value = "Error revirtiendo bloque: ${err.localizedMessage}"
            }
        }
    }

    fun setEditorFontSizeSp(sp: Float) {
        viewModelScope.launch { preferences.setEditorFontSizeSp(sp) }
    }

    fun setTerminalFontSizeSp(sp: Float) {
        viewModelScope.launch { preferences.setTerminalFontSizeSp(sp) }
    }

    fun togglePinnedSession(sessionId: String) {
        viewModelScope.launch { preferences.togglePinnedSession(sessionId) }
    }

    fun toggleArchivedSession(sessionId: String) {
        viewModelScope.launch { preferences.toggleArchivedSession(sessionId) }
    }

    fun saveTerminalAliases(aliases: List<String>) {
        viewModelScope.launch {
            preferences.saveTerminalAliases(aliases)
            _statusToast.value = "Atajos de terminal guardados (${aliases.size})"
        }
    }

    fun openProjectInTerminal(debianPath: String) {
        selectTab(WorkspaceTab.TERMINAL)
        val safePath = debianPath.trim().ifBlank { "/root/workspace" }
        sendTerminalCommand("cd ${DebianToolExecutor.shellQuote(safePath)} && pwd && ls -la")
    }

    fun runProjectScriptInTerminal(debianPath: String, command: String) {
        selectTab(WorkspaceTab.TERMINAL)
        val safePath = debianPath.trim().ifBlank { "/root/workspace" }
        sendTerminalCommand("cd ${DebianToolExecutor.shellQuote(safePath)} && $command")
    }

    fun exportActiveSessionToUri(destUri: android.net.Uri, asJson: Boolean) {
        viewModelScope.launch {
            val sid = _activeSessionId.value ?: return@launch
            val session = dao.getSessionById(sid) ?: return@launch
            val msgs = dao.getMessagesOnce(sid)
            val diffs = dao.getDiffsOnce(sid)
            val payload = if (asJson) {
                org.json.JSONObject().apply {
                    put("id", session.id)
                    put("title", session.title)
                    put("projectPath", session.projectPath)
                    put("providerId", session.providerId)
                    put("modelId", session.modelId)
                    put("messages", org.json.JSONArray().apply {
                        msgs.forEach { m ->
                            put(org.json.JSONObject().apply {
                                put("role", m.role)
                                put("content", m.content)
                                put("createdAt", m.createdAt)
                            })
                        }
                    })
                    put("diffs", org.json.JSONArray().apply {
                        diffs.forEach { d ->
                            put(org.json.JSONObject().apply {
                                put("filePath", d.filePath)
                                put("additions", d.additions)
                                put("deletions", d.deletions)
                                put("reverted", d.reverted)
                            })
                        }
                    })
                }.toString(2)
            } else {
                SessionShareExporter.exportSession(installer, session, msgs, diffs).markdownSummary
            }
            runCatching {
                val out = getApplication<Application>().contentResolver.openOutputStream(destUri)
                    ?: throw IllegalStateException("No se pudo abrir el destino SAF")
                out.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                _statusToast.value = if (asJson) "Conversación exportada (.json)" else "Conversación exportada (.md)"
            }.onFailure { err ->
                _statusToast.value = "Error exportando conversación: ${err.localizedMessage}"
            }
        }
    }

    fun detectScriptsForProject(debianPath: String): List<ProjectQuickScript> =
        ProjectQuickScriptDetector.detect(toolExecutor.resolveWorkspaceDirHost(debianPath))

    fun installDebian(release: DebianRelease) {
        viewModelScope.launch {
            val report = _compatibilityReport.value
            TerminalForegroundService.startOrUpdate(
                getApplication(),
                "Instalando ${release.displayName} (${report.debianArch})..."
            )
            val result = installer.installDebianRootfs(release, report.debianArch) { progress ->
                _debianState.value = progress
            }
            _debianState.value = result
            refreshWorkspaceFiles()
            reloadPlugins()
            if (result is DebianInstallState.Installed) {
                _statusToast.value = "${release.displayName} instalado correctamente"
                if (result.isFullRootfs) {
                    refreshToolchainStatus()
                }
            }
        }
    }

    fun initializeQuickWorkspace() {
        viewModelScope.launch {
            _debianState.value = installer.initializeQuickWorkspace()
            refreshWorkspaceFiles()
            reloadPlugins()
            _statusToast.value = "Workspace /root/workspace listo"
        }
    }

    fun wipeDebian() {
        toolchainJob?.cancel()
        _toolchainState.value = ToolchainInstallState()
        viewModelScope.launch {
            _debianState.value = installer.wipeRootfs()
            refreshWorkspaceFiles()
            reloadPlugins()
            _statusToast.value = "Rootfs Debian eliminado"
        }
    }

    fun refreshToolchainStatus() {
        val current = _debianState.value
        if (current !is DebianInstallState.Installed || !current.isFullRootfs) {
            _toolchainState.value = ToolchainInstallState()
            return
        }
        if (_toolchainState.value.isRunning) return
        viewModelScope.launch {
            _toolchainState.value = _toolchainState.value.copy(isInspecting = true)
            val res = prootManager.executeCommand(
                ToolchainCatalog.buildProbeCommand(),
                timeoutMs = 20_000L
            )
            val detected = ToolchainCatalog.parseProbeOutput(res.stdout)
            _toolchainState.value = _toolchainState.value.copy(
                isInspecting = false,
                installedVersions = detected
            )
        }
    }

    fun saveToolchainSelection(ids: Set<ToolchainItemId>) {
        viewModelScope.launch {
            preferences.saveSelectedToolchainIds(ids.map { it.id }.toSet())
        }
    }

    fun setKeepScreenOnDuringTasks(enabled: Boolean) {
        viewModelScope.launch { preferences.setKeepScreenOnDuringTasks(enabled) }
    }

    fun setNotifyOnTaskCompletion(enabled: Boolean) {
        viewModelScope.launch { preferences.setNotifyOnTaskCompletion(enabled) }
    }

    fun refreshDebianDiskUsage() {
        val current = _debianState.value
        if (current !is DebianInstallState.Installed || !current.isFullRootfs) return
        viewModelScope.launch {
            val res = prootManager.executeCommand(ToolchainCatalog.buildDiskUsageCommand(), timeoutMs = 20_000L)
            _debianDiskUsageText.value = res.stdout.ifBlank { res.stderr }.ifBlank { "Sin datos de espacio." }
        }
    }

    fun cleanDebianCaches() {
        val current = _debianState.value
        if (current !is DebianInstallState.Installed || !current.isFullRootfs) return
        viewModelScope.launch {
            _statusToast.value = "Limpiando caché de apt/npm/pip..."
            val res = prootManager.executeCommand(ToolchainCatalog.buildCacheCleanCommand(), timeoutMs = 60_000L)
            _debianDiskUsageText.value = res.stdout.ifBlank { res.stderr }.ifBlank { "Caché limpiada." }
            _statusToast.value = if (res.exitCode == 0) "Caché de Debian limpiada." else "Limpieza finalizada con avisos."
        }
    }

    fun cancelToolchainInstall() {
        toolchainJob?.cancel()
        toolchainJob = null
        _toolchainState.value = _toolchainState.value.copy(
            isRunning = false,
            currentStepLabel = "Instalación cancelada",
            summaryMessage = "Cancelado por el usuario. Puedes reintentar cuando quieras.",
            isError = true
        )
    }

    fun installSelectedToolchain(selectedIds: Set<ToolchainItemId>) {
        if (selectedIds.isEmpty()) return
        val currentDebian = _debianState.value
        if (currentDebian !is DebianInstallState.Installed || !currentDebian.isFullRootfs) {
            _statusToast.value = "Instala Debian completo primero para usar la toolchain."
            return
        }
        if (_toolchainState.value.isRunning) return

        val ordered = ToolchainCatalog.items.filter { it.id in selectedIds }
        val needsAptUpdate = ordered.any { !it.isNodeLts || _toolchainState.value.installedVersions[ToolchainItemId.BASE] == null }
        val totalSteps = ordered.size + if (needsAptUpdate) 1 else 0

        fun appendLog(line: String) {
            _toolchainState.update { current ->
                val updated = (current.logLines + line).let { if (it.size > 400) it.takeLast(400) else it }
                current.copy(logLines = updated)
            }
        }

        _toolchainState.value = ToolchainInstallState(
            isRunning = true,
            currentStepLabel = "Preparando instalación...",
            completedSteps = 0,
            totalSteps = totalSteps,
            progress = 0f,
            logLines = listOf("[toolchain] Iniciando instalación de ${ordered.size} componente(s): ${ordered.joinToString(", ") { it.title }}"),
            installedVersions = _toolchainState.value.installedVersions,
            stepStatuses = ordered.associate { it.id to "pending" }
        )

        toolchainJob = viewModelScope.launch {
            var completed = 0
            val failed = linkedSetOf<ToolchainItemId>()

            try {
                if (needsAptUpdate) {
                    val label = "Paso ${completed + 1}/$totalSteps · Actualizando índices apt..."
                    _toolchainState.value = _toolchainState.value.copy(
                        currentStepLabel = label,
                        completedSteps = completed,
                        progress = completed.toFloat() / totalSteps.coerceAtLeast(1)
                    )
                    TerminalForegroundService.startOrUpdate(getApplication(), "Toolchain: actualizando apt...")
                    val aptRes = prootManager.executeCommandStreaming(
                        command = ToolchainCatalog.buildAptPrepareCommand(),
                        timeoutMs = 180_000L,
                        isCancelled = { !coroutineContext.isActive },
                        onLine = { line, _ -> appendLog(line) }
                    )
                    if (!coroutineContext.isActive || aptRes.exitCode == 130) {
                        return@launch
                    }
                    if (aptRes.exitCode != 0) {
                        appendLog("[toolchain] Aviso: apt-get update devolvió código ${aptRes.exitCode}. Continuando...")
                    }
                    completed++
                }

                for (spec in ordered) {
                    if (!coroutineContext.isActive) {
                        return@launch
                    }
                    val stepNum = completed + 1
                    _toolchainState.update { cur ->
                        cur.copy(
                            currentStepLabel = "Paso $stepNum/$totalSteps · Instalando ${spec.title}...",
                            completedSteps = completed,
                            progress = completed.toFloat() / totalSteps.coerceAtLeast(1),
                            stepStatuses = cur.stepStatuses + (spec.id to "running")
                        )
                    }
                    TerminalForegroundService.startOrUpdate(
                        getApplication(),
                        "Toolchain ($stepNum/$totalSteps): ${spec.title}..."
                    )
                    val stepTimeout = if (spec.id == ToolchainItemId.RUST || spec.id == ToolchainItemId.GO) 900_000L else 480_000L
                    val res = prootManager.executeCommandStreaming(
                        command = ToolchainCatalog.buildInstallScriptForItem(spec.id),
                        timeoutMs = stepTimeout,
                        isCancelled = { !coroutineContext.isActive },
                        onLine = { line, _ -> appendLog(line) }
                    )
                    if (!coroutineContext.isActive || res.exitCode == 130) {
                        return@launch
                    }
                    if (res.exitCode != 0) {
                        failed.add(spec.id)
                        appendLog("[ERROR] Falló ${spec.title} (exit=${res.exitCode}).")
                        _toolchainState.update { it.copy(stepStatuses = it.stepStatuses + (spec.id to "error")) }
                    } else {
                        _toolchainState.update { it.copy(stepStatuses = it.stepStatuses + (spec.id to "ok")) }
                    }
                    completed++
                }

                appendLog("[toolchain] Verificando versiones instaladas...")
                val probeRes = prootManager.executeCommand(
                    ToolchainCatalog.buildProbeCommand(),
                    timeoutMs = 60_000L
                )
                val detected = ToolchainCatalog.parseProbeOutput(probeRes.stdout)
                if (probeRes.exitCode != 0) {
                    appendLog("[toolchain] Aviso: la verificación devolvió exit=${probeRes.exitCode}.")
                }
                if (detected.isEmpty()) {
                    appendLog("[toolchain] No se detectaron herramientas instaladas.")
                } else {
                    ordered.forEach { spec ->
                        val ver = detected[spec.id]
                        if (ver != null) {
                            appendLog("[toolchain] OK ${spec.title}: $ver")
                        } else if (spec.id in failed) {
                            appendLog("[toolchain] FALLÓ ${spec.title}")
                        }
                    }
                }
                reloadPlugins()

                val summary = if (failed.isEmpty()) {
                    "Toolchain instalada (${ordered.size}/${ordered.size})."
                } else {
                    val names = failed.joinToString(", ") { ToolchainCatalog.byId(it).title }
                    "Instalación parcial: falló $names."
                }
                appendLog("[toolchain] $summary")
                _toolchainState.value = _toolchainState.value.copy(
                    isRunning = false,
                    currentStepLabel = if (failed.isEmpty()) "Completado" else "Completado con errores",
                    completedSteps = totalSteps,
                    totalSteps = totalSteps,
                    progress = 1f,
                    installedVersions = detected,
                    failedTools = failed,
                    summaryMessage = summary,
                    isError = failed.isNotEmpty()
                )
                _statusToast.value = summary
                if (providerSettings.value.notifyOnTaskCompletion) {
                    TerminalForegroundService.notifyTaskCompleted(
                        getApplication(),
                        if (failed.isEmpty()) "Toolchain lista" else "Toolchain con errores",
                        summary
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                cancelToolchainInstall()
                throw e
            } catch (e: Exception) {
                appendLog("[ERROR] ${e.message ?: e::class.java.simpleName}")
                _toolchainState.value = _toolchainState.value.copy(
                    isRunning = false,
                    currentStepLabel = "Error inesperado",
                    failedTools = failed.ifEmpty { selectedIds },
                    summaryMessage = "Error instalando toolchain: ${e.message ?: "fallo desconocido"}",
                    isError = true
                )
            } finally {
                toolchainJob = null
            }
        }
    }

    fun refreshCompatibility() {
        _compatibilityReport.value = DeviceCompatibilityInspector.inspect(getApplication())
    }

    fun startTerminal() {
        viewModelScope.launch { currentTerminalManager().startInteractiveSession() }
    }

    fun sendTerminalCommand(cmd: String) {
        val clean = cmd.trim()
        if (clean.isNotEmpty()) {
            val prev = _terminalCommandHistory.value
            if (prev.lastOrNull() != clean) {
                _terminalCommandHistory.value = (prev + clean).takeLast(50)
            }
        }
        viewModelScope.launch { currentTerminalManager().sendTerminalInput(cmd) }
    }

    fun sendTerminalOutputToChat(snippet: String) {
        val clean = snippet.trim()
        if (clean.isEmpty()) return
        _selectedTab.value = WorkspaceTab.AGENT
        sendPrompt(
            "Analiza esta salida reciente de la terminal Debian y explícame si hay algún error o cómo solucionarlo:\n```\n${clean.take(6_000)}\n```"
        )
    }

    fun sendTerminalControl(ctrlChar: String) {
        viewModelScope.launch { currentTerminalManager().sendControlSignal(ctrlChar) }
    }

    fun resizeTerminal(rows: Int, cols: Int) {
        currentTerminalManager().resizeTerminal(rows, cols)
    }

    fun clearTerminal() {
        currentTerminalManager().clearTerminal()
    }

    fun refreshWorkspaceFiles() {
        val projectPath = activeProjectPathDebian()
        _workspaceFiles.value = toolExecutor.listWorkspaceTree(projectPath)
        _projectConfig.value = toolExecutor.loadProjectConfig(projectPath)
    }

    fun openWorkspaceFile(entry: WorkspaceFileEntry) {
        if (entry.isDirectory) return
        val file = toolExecutor.resolveWorkspaceOrDebianFile(entry.debianPath, activeProjectPathDebian())
        if (file.exists() && file.isFile) {
            val text = runCatching { file.readText().take(256_000) }.getOrDefault("(archivo binario o ilegible)")
            _previewFileContent.value = entry.debianPath to text
        }
    }

    fun saveWorkspaceFile(debianPath: String, newContent: String) {
        viewModelScope.launch {
            val projectPath = activeProjectPathDebian()
            val target = toolExecutor.resolveWorkspaceOrDebianFile(debianPath, projectPath)
            runCatching {
                val before = if (target.exists() && target.isFile) target.readText() else ""
                if (before.length > 256_000) {
                    error("El archivo supera 256 KB y está en modo solo lectura.")
                }
                target.parentFile?.mkdirs()
                target.writeText(newContent)
                if (before != newContent) {
                    val sessionId = _activeSessionId.value
                    if (!sessionId.isNullOrBlank()) {
                        val comp = dev.jin.coder.agent.UnifiedDiffGenerator.compute(debianPath, before, newContent)
                        dao.insertDiff(
                            DiffRecordEntity(
                                id = UUID.randomUUID().toString(),
                                sessionId = sessionId,
                                filePath = debianPath,
                                beforeContent = before,
                                afterContent = newContent,
                                unifiedDiff = comp.unifiedDiff,
                                additions = comp.additions,
                                deletions = comp.deletions
                            )
                        )
                    }
                }
            }.onSuccess {
                refreshWorkspaceFiles()
                _previewFileContent.value = debianPath to newContent
                _statusToast.value = "Guardado: ${target.name}"
            }.onFailure { err ->
                _statusToast.value = "Error guardando archivo: ${err.localizedMessage}"
            }
        }
    }

    fun closeFilePreview() {
        _previewFileContent.value = null
    }

    fun createWorkspaceFile(relativePath: String, content: String = "") {
        val clean = relativePath.trim().trimStart('/')
        if (clean.isBlank()) return
        viewModelScope.launch {
            val projectPath = activeProjectPathDebian()
            val target = toolExecutor.resolveWorkspaceOrDebianFile(clean, projectPath)
            runCatching {
                target.parentFile?.mkdirs()
                target.writeText(content)
            }.onSuccess {
                refreshWorkspaceFiles()
                _previewFileContent.value = "$projectPath/$clean" to content
                _statusToast.value = "Archivo creado: $clean"
            }.onFailure { err ->
                _statusToast.value = "Error creando archivo: ${err.localizedMessage}"
            }
        }
    }

    fun renameWorkspaceFile(debianPath: String, newRelativePath: String) {
        val cleanNew = newRelativePath.trim().trimStart('/')
        if (cleanNew.isBlank()) return
        viewModelScope.launch {
            val projectPath = activeProjectPathDebian()
            val sessionId = _activeSessionId.value ?: return@launch
            val oldRel = debianPath.removePrefix("$projectPath/").trimStart('/')
            val out = toolExecutor.extendedTools.executeMoveOrCopyFile(
                sessionId = sessionId,
                args = JSONObject()
                    .put("source", oldRel)
                    .put("destination", cleanNew)
                    .put("action", "move")
                    .put("overwrite", false),
                projectPathDebian = projectPath
            )
            refreshWorkspaceFiles()
            _statusToast.value = out.output
        }
    }

    fun deleteWorkspaceFile(debianPath: String) {
        viewModelScope.launch {
            val projectPath = activeProjectPathDebian()
            val workspaceHost = toolExecutor.resolveWorkspaceDirHost(projectPath).canonicalFile
            val target = toolExecutor.resolveWorkspaceOrDebianFile(debianPath, projectPath).canonicalFile
            if (!target.path.startsWith(workspaceHost.path + java.io.File.separator) || !target.exists()) {
                _statusToast.value = "No se pudo eliminar: ruta inválida."
                return@launch
            }
            val sessionId = _activeSessionId.value
            runCatching {
                if (target.isFile && target.length() <= 256_000L && !sessionId.isNullOrBlank()) {
                    val before = target.readText()
                    val comp = dev.jin.coder.agent.UnifiedDiffGenerator.compute(debianPath, before, "")
                    dao.insertDiff(
                        DiffRecordEntity(
                            id = UUID.randomUUID().toString(),
                            sessionId = sessionId,
                            filePath = debianPath,
                            beforeContent = before,
                            afterContent = "",
                            unifiedDiff = comp.unifiedDiff,
                            additions = comp.additions,
                            deletions = comp.deletions
                        )
                    )
                }
                if (target.isDirectory) target.deleteRecursively() else target.delete()
            }.onSuccess {
                if (_previewFileContent.value?.first == debianPath) _previewFileContent.value = null
                refreshWorkspaceFiles()
                _statusToast.value = "Eliminado: ${target.name}"
            }.onFailure { err ->
                _statusToast.value = "Error eliminando: ${err.localizedMessage}"
            }
        }
    }

    fun searchInActiveProject(query: String): List<Triple<WorkspaceFileEntry, Int, String>> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val projectPath = activeProjectPathDebian()
        val hits = mutableListOf<Triple<WorkspaceFileEntry, Int, String>>()
        for (entry in _workspaceFiles.value) {
            if (entry.isDirectory || entry.sizeBytes > 256_000L || hits.size >= 60) continue
            val file = toolExecutor.resolveWorkspaceOrDebianFile(entry.debianPath, projectPath)
            if (!file.exists() || !file.isFile) continue
            val text = runCatching { file.readText() }.getOrNull() ?: continue
            if (text.contains('\u0000')) continue
            text.lines().forEachIndexed { idx, line ->
                if (hits.size < 60 && line.contains(q, ignoreCase = true)) {
                    hits.add(Triple(entry, idx + 1, line.trim().take(120)))
                }
            }
        }
        return hits
    }

    fun createManualCheckpoint(label: String) {
        val clean = label.trim().ifBlank { "manual_${System.currentTimeMillis() % 10_000}" }
        viewModelScope.launch {
            val sessionId = _activeSessionId.value ?: return@launch
            snapshotManager.createNamedCheckpoint(sessionId, activeProjectPathDebian(), clean)
            _statusToast.value = "Checkpoint creado: $clean"
        }
    }

    fun restoreManualCheckpoint(label: String) {
        viewModelScope.launch {
            val sessionId = _activeSessionId.value ?: return@launch
            val res = snapshotManager.restoreNamedCheckpoint(sessionId, label)
            refreshWorkspaceFiles()
            _statusToast.value = if (res != null) "Restaurado '${res.label}' (${res.restoredCount} arch.)" else "No se encontró el checkpoint."
        }
    }

    fun deleteManualCheckpoint(snapshotId: String) {
        viewModelScope.launch {
            dao.deleteSnapshotById(snapshotId)
            _statusToast.value = "Checkpoint eliminado"
        }
    }

    fun loadProjectMemoryText(): String {
        val memFile = java.io.File(toolExecutor.resolveWorkspaceDirHost(activeProjectPathDebian()), ".opencode/memory.md")
        return if (memFile.exists()) runCatching { memFile.readText() }.getOrDefault("") else ""
    }

    fun saveProjectMemoryText(content: String) {
        viewModelScope.launch {
            val memFile = java.io.File(toolExecutor.resolveWorkspaceDirHost(activeProjectPathDebian()), ".opencode/memory.md")
            memFile.parentFile?.mkdirs()
            memFile.writeText(content.trimEnd() + "\n")
            refreshProjects()
            _statusToast.value = "Memoria (.opencode/memory.md) guardada"
        }
    }

    fun refreshGitDiffStatus() {
        viewModelScope.launch {
            val projectPath = activeProjectPathDebian()
            val res = prootManager.executeCommand(
                command = "git status -sb 2>&1 && echo '--- GIT DIFF ---' && git diff --stat 2>&1 && git diff 2>&1 | head -n 220",
                workingDirDebian = projectPath,
                timeoutMs = 15_000L
            )
            _gitDiffOutput.value = buildString {
                if (res.stdout.isNotBlank()) appendLine(res.stdout.trim())
                if (res.stderr.isNotBlank()) appendLine(res.stderr.trim())
            }.ifBlank { "(sin repositorio git o sin cambios pendientes)" }
        }
    }

    fun clearGitDiffOutput() {
        _gitDiffOutput.value = null
    }

    private fun executeBangShellCommand(shellCmd: String) {
        viewModelScope.launch {
            val sessionId = _activeSessionId.value ?: createSessionRecord().id
            val sessionWorkPath = activeProjectPathDebian()
            _isGenerating.value = true
            _activeToolBanner.value = "Ejecutando !$shellCmd..."
            try {
                dao.insertMessage(
                    MessageEntity(
                        id = UUID.randomUUID().toString(),
                        sessionId = sessionId,
                        role = MessageRole.USER.name,
                        content = "!$shellCmd"
                    )
                )
                val res = prootManager.executeCommand(shellCmd, workingDirDebian = sessionWorkPath, timeoutMs = 60_000L)
                val outText = buildString {
                    appendLine("```bash")
                    appendLine("$ $shellCmd")
                    if (res.stdout.isNotBlank()) appendLine(res.stdout.trimEnd())
                    if (res.stderr.isNotBlank()) appendLine("[stderr]\n${res.stderr.trimEnd()}")
                    if (res.stdout.isBlank() && res.stderr.isBlank()) appendLine("(sin salida)")
                    appendLine("[exit=${res.exitCode} · ${if (res.executedWithProot) "PRoot" else "Host"} · ${res.durationMs}ms]")
                    append("```")
                }
                dao.insertMessage(
                    MessageEntity(
                        id = UUID.randomUUID().toString(),
                        sessionId = sessionId,
                        role = MessageRole.SYSTEM.name,
                        content = outText
                    )
                )
                refreshWorkspaceFiles()
            } finally {
                _isGenerating.value = false
                _activeToolBanner.value = null
            }
        }
    }

    private fun insertSystemHelpMessage() {
        viewModelScope.launch {
            val sessionId = _activeSessionId.value ?: createSessionRecord().id
            val customList = _projectConfig.value.customCommands
            val text = buildString {
                appendLine("### Comandos y Atajos OpenCode")
                appendLine("- `!comando` — Ejecuta un comando shell directo en Debian sin consumir tokens")
                appendLine("- `@archivo` — Adjunta el contenido de un archivo del proyecto al prompt")
                appendLine("- `/new` `/sessions` `/fork` `/rename <título>` — Gestión de sesiones")
                appendLine("- `/agent [build|plan|<nombre>]` — Cambia modo o agente primario")
                appendLine("- `/undo` `/redo` — Revierte o reaplica snapshots del workspace")
                appendLine("- `/compact` — Resume y compacta el historial de contexto")
                appendLine("- `/share` `/export` — Exporta y comparte la sesión (HTML/JSON/Markdown)")
                appendLine("- `/worktree <rama>` — Crea un Git worktree y sesión aislada")
                appendLine("- `/diffs` `/terminal` `/models` `/debian` `/mcp` `/plugins` — Navegación rápida")
                appendLine("- `/theme [nombre]` — Cambia entre temas visuales OpenCode")
                appendLine("- `/serve` — Inicia/detiene el servidor headless `opencode serve` (:4096)")
                appendLine("- `/warp [install|on|off|rotate|status]` `/rotate` `/egress <warp|tor|proxy|none>` — Rotación WARP anti-FreeLimit")
                appendLine("- `/init` `/status` `/clear` `/help` — Inicialización, estado e historial")
                if (customList.isNotEmpty()) {
                    appendLine("\n**Comandos de proyecto (.opencode/commands):**")
                    customList.forEach { appendLine("- `/${it.name}` — ${it.description}") }
                }
            }.trim()
            dao.insertMessage(
                MessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    role = MessageRole.SYSTEM.name,
                    content = text
                )
            )
        }
    }

    private fun insertWarpStatusMessage() {
        viewModelScope.launch {
            val sessionId = _activeSessionId.value ?: createSessionRecord().id
            val cfg = providerSettings.value.egressConfig
            if (egressState.value.isConnected) {
                egressManager.queryCurrentRouteTrace(cfg)
            }
            val st = egressState.value
            val text = buildString {
                appendLine("### Estado WARP / Egress (`/warp`)")
                appendLine("- **Modo activo:** `${cfg.mode.displayName}` · **Auto-rotar FreeLimit/TLS:** `${cfg.autoRotateOnLimit}`")
                appendLine("- **Backend WARP:** `${st.warpBackend.label}` · **Estado:** `${st.statusMessage}`")
                appendLine("- **IP de salida:** `${st.exitIp ?: "directa"}` (${st.countryCode ?: "?"}) · **WARP trace:** `${st.warpStatus ?: "off"}`")
                appendLine("- **Rotaciones (30 min):** `${st.rotationsInLast30m}/5` · **Probe IP:** `${if (cfg.probeEnabled) "activo" else "inactivo"}`")
                appendLine("- **Comandos:** `/warp install`, `/warp on`, `/warp off`, `/rotate`, `/egress <warp|tor|proxy|none>`")
            }.trim()
            dao.insertMessage(
                MessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    role = MessageRole.SYSTEM.name,
                    content = text
                )
            )
        }
    }

    private fun insertSystemStatusMessage() {
        viewModelScope.launch {
            val sessionId = _activeSessionId.value ?: createSessionRecord().id
            val session = dao.getSessionById(sessionId)
            val prefs = providerSettings.value
            val cfg = _projectConfig.value
            val model = ProviderCatalog.resolveModel(
                providerId = prefs.activeProviderId,
                modelId = prefs.activeModelId,
                liveModelsByProvider = _liveModelsByProvider.value,
                limitOverrides = cfg.modelLimitOverrides
            )
            val estTokens = session?.tokenEstimate ?: 0
            val pct = ((estTokens * 100.0) / model.contextTokens.coerceAtLeast(1)).toInt().coerceIn(0, 100)
            val deb = _debianState.value
            val debLabel = when (deb) {
                is DebianInstallState.Installed -> if (deb.isFullRootfs) "Debian ${deb.release.codename} PRoot completo" else "Workspace rápido"
                else -> "No inicializado"
            }
            val srv = localServer.state.value
            val eg = egressState.value
            val text = buildString {
                appendLine("### Estado de OpenCode (`/status`)")
                appendLine("- **Sesión:** ${session?.title ?: "Sin título"} (`${session?.mode ?: "BUILD"}`)" +
                    (_activePrimaryAgentName.value?.let { " · Agente: `$it`" } ?: ""))
                appendLine("- **Proveedor / Modelo:** `${prefs.activeProviderId}` / `${model.displayName}` (`${model.id}`)")
                appendLine("- **Contexto:** ~$estTokens / ${model.contextWindow} (~$pct%)")
                appendLine("- **Proyecto:** `${session?.projectPath ?: "/root/workspace"}`" +
                    (session?.branchName?.let { " (rama `$it`)" } ?: ""))
                appendLine("- **Debian:** $debLabel (${_compatibilityReport.value.executionModeLabel})")
                appendLine("- **WARP / Egress:** `${eg.mode.displayName}` · `${eg.exitIp ?: "directo"}` (${eg.countryCode ?: "?"}) · rotaciones 30m: `${eg.rotationsInLast30m}/5`")
                appendLine("- **MCP:** ${_discoveredMcpTools.value.size} herramientas · **Plugins:** ${_pluginState.value.plugins.size} · **Agentes custom:** ${availableAgentSpecs(cfg).size} · **Skills:** ${cfg.skills.size}")
                appendLine("- **Servidor HTTP/SSE:** ${if (srv.isRunning) "Activo en ${srv.displayUrl} (${srv.connectedSseClients} SSE)" else "Inactivo"}")
            }.trim()
            dao.insertMessage(
                MessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    role = MessageRole.SYSTEM.name,
                    content = text
                )
            )
        }
    }

    private fun resolveProviderAndModel(
        modelSpec: String?,
        fallbackProviderId: String,
        fallbackModelId: String
    ): Pair<OpenCodeProvider, String> {
        val clean = modelSpec?.trim()?.takeIf { it.isNotBlank() }
            ?: return ProviderCatalog.findProvider(fallbackProviderId) to fallbackModelId
        if ("/" in clean) {
            val rawProv = clean.substringBefore("/").lowercase()
            val rawModel = clean.substringAfter("/")
            val mappedId = when (rawProv) {
                "opencode", "opencode-free", "opencode_free", "opencode_zen" -> "bansos"
                else -> rawProv
            }
            val matched = ProviderCatalog.allProviders().firstOrNull { it.id == mappedId }
            if (matched != null && rawModel.isNotBlank()) {
                return matched to rawModel
            }
        }
        return ProviderCatalog.findProvider(fallbackProviderId) to clean
    }

    private fun buildConfigSummaryJson(): String {
        val cfg = _projectConfig.value
        val obj = JSONObject()
        obj.put("modelOverride", cfg.modelOverride ?: JSONObject.NULL)
        obj.put("disabledTools", JSONArray(cfg.disabledTools.toList()))
        obj.put("agents", JSONArray(availableAgentSpecs(cfg).map { JSONObject().put("name", it.name).put("mode", it.mode).put("description", it.description) }))
        obj.put("commands", JSONArray(cfg.customCommands.map { JSONObject().put("name", it.name).put("description", it.description) }))
        obj.put("skills", JSONArray(cfg.skills.map { JSONObject().put("name", it.name).put("description", it.description) }))
        obj.put("mcpServers", JSONArray(combinedMcpServers(providerSettings.value).map { JSONObject().put("name", it.name).put("enabled", it.enabled) }))
        return obj.toString()
    }

    private fun buildProviderSummaryJson(): String {
        val prefs = providerSettings.value
        val obj = JSONObject()
        obj.put("activeProviderId", prefs.activeProviderId)
        obj.put("activeModelId", prefs.activeModelId)
        obj.put("providers", JSONArray(ProviderCatalog.allProviders().map {
            JSONObject().put("id", it.id).put("name", it.name).put("hasFreeModels", it.hasFreeModels)
        }))
        return obj.toString()
    }

    private fun buildFilesSummaryJson(): String {
        val arr = JSONArray()
        _workspaceFiles.value.forEach { entry ->
            arr.put(
                JSONObject()
                    .put("relativePath", entry.relativePath)
                    .put("debianPath", entry.debianPath)
                    .put("isDirectory", entry.isDirectory)
                    .put("sizeBytes", entry.sizeBytes)
            )
        }
        return arr.toString()
    }

    private fun generateCompactWorkspaceSummary(projectPathDebian: String): String {
        return runCatching {
            val entries = toolExecutor.listWorkspaceTree(projectPathDebian)
            if (entries.isEmpty()) return ""
            val dirs = entries.filter { it.isDirectory }.take(8).map { "${it.relativePath}/" }
            val files = entries.filter { !it.isDirectory }.take(14).map { it.relativePath }
            val combined = (dirs + files).take(18)
            "Archivos detectados en $projectPathDebian:\n" + combined.joinToString("\n") { "  - $it" }
        }.getOrDefault("")
    }

    private fun readWorkspaceFileSafe(path: String): String? {
        val file = toolExecutor.resolveWorkspaceOrDebianFile(path, activeProjectPathDebian())
        if (!file.exists() || !file.isFile) return null
        return runCatching { file.readText().take(60_000) }.getOrNull()
    }
}

data class ProjectQuickScript(
    val label: String,
    val command: String
)

object ProjectQuickScriptDetector {
    fun detect(projectDirHost: java.io.File): List<ProjectQuickScript> {
        if (!projectDirHost.isDirectory) return emptyList()
        val scripts = mutableListOf<ProjectQuickScript>()
        val pkgJson = java.io.File(projectDirHost, "package.json")
        if (pkgJson.isFile) {
            runCatching {
                val obj = org.json.JSONObject(pkgJson.readText())
                obj.optJSONObject("scripts")?.let { s ->
                    val preferred = listOf("dev", "start", "build", "test", "lint")
                    val allKeys = buildList {
                        preferred.forEach { if (s.has(it)) add(it) }
                        val it = s.keys()
                        while (it.hasNext()) {
                            val k = it.next()
                            if (k !in this) add(k)
                        }
                    }
                    allKeys.take(5).forEach { k ->
                        scripts.add(ProjectQuickScript("npm run $k", "npm run $k"))
                    }
                }
            }
        }
        listOf("main.py", "app.py", "manage.py").forEach { py ->
            if (java.io.File(projectDirHost, py).isFile) {
                scripts.add(ProjectQuickScript("python3 $py", "python3 $py"))
            }
        }
        if (java.io.File(projectDirHost, "Cargo.toml").isFile) {
            scripts.add(ProjectQuickScript("cargo test", "cargo test"))
        }
        if (java.io.File(projectDirHost, "go.mod").isFile) {
            scripts.add(ProjectQuickScript("go test ./...", "go test ./..."))
        }
        return scripts.distinctBy { it.command }.take(6)
    }
}
