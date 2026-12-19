package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Http
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.IconButton
import androidx.compose.ui.platform.LocalContext
import com.example.agent.OpenCodeServerState
import com.example.agent.PluginHostState
import com.example.ai.McpDiscoveredTool
import com.example.ai.McpServerConfig
import com.example.ai.McpTransport
import com.example.ai.OpenCodeModel
import com.example.ai.OpenCodeProvider
import com.example.ai.ProviderCatalog
import com.example.ai.ProviderProtocol
import com.example.data.ProviderSettingsState
import com.example.egress.EgressConfig
import com.example.egress.EgressMode
import com.example.egress.EgressRuntimeState
import com.example.proot.DebianInstallState
import com.example.proot.DebianRelease
import com.example.proot.DeviceCompatibilityReport
import com.example.proot.NativePtyBridge
import com.example.ui.GitHubOAuthUiState
import com.example.ui.theme.FreeBadgeContainer
import com.example.ui.theme.FreeBadgeGreen
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalOpenCodePalette
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.OpenCodeAmber
import com.example.ui.theme.OpenCodeAmberContainer
import com.example.ui.theme.OpenCodePlanBlue
import com.example.ui.theme.OpenCodeThemePreset
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

@Composable
fun DebianSetupPane(
    debianState: DebianInstallState,
    compatReport: DeviceCompatibilityReport,
    onInstallDebian: (DebianRelease) -> Unit,
    onInitQuickWorkspace: () -> Unit,
    onWipeDebian: () -> Unit,
    onOpenTerminal: () -> Unit,
    onRefreshDiagnostics: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Surface(
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Memory,
                            contentDescription = null,
                            tint = OpenCodeAmber,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Diagnóstico Android 14 / 15 / 16 & PRoot",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = onRefreshDiagnostics,
                            border = BorderStroke(1.dp, ObsidianBorder),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Actualizar diagnóstico", modifier = Modifier.size(16.dp))
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    DiagnosticRow("Sistema Android", "Android ${compatReport.androidVersion} (API ${compatReport.apiLevel})")
                    DiagnosticRow("Arquitectura ABI", "${compatReport.primaryAbi} → Debian ${compatReport.debianArch}")
                    DiagnosticRow(
                        "Tamaño de página kernel",
                        if (compatReport.is16KbPageSize) "16 KB (Android 15/16)" else "4 KB estándar"
                    )
                    DiagnosticRow(
                        "Política W^X / SELinux",
                        if (compatReport.wXorXEnforced) "Activa (ejecución vía nativeLibraryDir)" else "Legacy"
                    )
                    DiagnosticRow(
                        "Phantom Process Killer",
                        if (compatReport.phantomProcessKillerRisk) "Protegido vía ForegroundService" else "Sin restricción"
                    )
                    DiagnosticRow(
                        "Motor PRoot nativo",
                        if (compatReport.hasProotBinary) {
                            "Compilado (${compatReport.prootBinaryFile?.name})"
                        } else {
                            "Host Shell Bridge activo"
                        }
                    )
                    DiagnosticRow(
                        "Puente PTY nativo",
                        if (NativePtyBridge.isLoaded) "libopencode_pty.so activo (forkpty)" else "Pipe fallback"
                    )

                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "nativeLibraryDir: ${compatReport.nativeLibDir}",
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }
        }

        item {
            Surface(
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Distribución Linux Debian (PRoot Rootfs)",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Descarga e instala el rootfs oficial `.tar.xz` desde linuxcontainers.org dentro del almacenamiento privado de la app con soporte `--link2symlink`, `/etc/resolv.conf` y `/root/workspace`.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )

                    Spacer(Modifier.height(14.dp))

                    when (debianState) {
                        is DebianInstallState.NotInstalled -> {
                            Text("Estado: No instalado", style = MaterialTheme.typography.labelLarge, color = StatusWarning)
                        }
                        is DebianInstallState.Downloading -> {
                            Text(debianState.statusMessage, style = MaterialTheme.typography.labelMedium, color = OpenCodePlanBlue)
                            Spacer(Modifier.height(8.dp))
                            if (debianState.totalBytes > 0) {
                                val pct = (debianState.downloadedBytes.toFloat() / debianState.totalBytes.toFloat()).coerceIn(0f, 1f)
                                LinearProgressIndicator(
                                    progress = { pct },
                                    color = OpenCodeAmber,
                                    trackColor = ObsidianBg,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "${formatMb(debianState.downloadedBytes)} / ${formatMb(debianState.totalBytes)} (${(pct * 100).toInt()}%)",
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            } else {
                                LinearProgressIndicator(
                                    color = OpenCodeAmber,
                                    trackColor = ObsidianBg,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "${formatMb(debianState.downloadedBytes)} descargados",
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                        }
                        is DebianInstallState.Extracting -> {
                            Text(
                                text = "Extrayendo ${debianState.release.displayName}: ${debianState.filesExtracted} entradas",
                                style = MaterialTheme.typography.labelMedium,
                                color = OpenCodeAmber
                            )
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                color = OpenCodeAmber,
                                trackColor = ObsidianBg,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = debianState.currentEntry,
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                maxLines = 1
                            )
                        }
                        is DebianInstallState.Installed -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = StatusSuccess, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (debianState.isFullRootfs) {
                                        "${debianState.release.displayName} (Rootfs completo)"
                                    } else {
                                        "Workspace Debian rápido listo (${formatMb(debianState.diskUsageBytes)})"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = StatusSuccess
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Rootfs: ${debianState.rootfsPath}\nTamaño en disco: ${formatMb(debianState.diskUsageBytes)}",
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        is DebianInstallState.Error -> {
                            Text(
                                text = debianState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusError
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    val isBusy = debianState is DebianInstallState.Downloading || debianState is DebianInstallState.Extracting
                    val isFullDebianInstalled = debianState is DebianInstallState.Installed && debianState.isFullRootfs
                    val isQuickWorkspaceReady = debianState is DebianInstallState.Installed

                    if (!isFullDebianInstalled) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { onInstallDebian(DebianRelease.BOOKWORM) },
                                enabled = !isBusy,
                                colors = ButtonDefaults.buttonColors(containerColor = OpenCodeAmber, contentColor = ObsidianBg),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("install_debian_bookworm_button")
                            ) {
                                Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Debian 12 LTS", style = MaterialTheme.typography.labelMedium)
                            }

                            OutlinedButton(
                                onClick = { onInstallDebian(DebianRelease.TRIXIE) },
                                enabled = !isBusy,
                                border = BorderStroke(1.dp, OpenCodePlanBlue.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("install_debian_trixie_button")
                            ) {
                                Text("Debian 13 Trixie", style = MaterialTheme.typography.labelMedium, color = OpenCodePlanBlue)
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!isQuickWorkspaceReady) {
                            OutlinedButton(
                                onClick = onInitQuickWorkspace,
                                enabled = !isBusy,
                                border = BorderStroke(1.dp, ObsidianBorder),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Workspace rápido", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                            }
                        }
                        OutlinedButton(
                            onClick = onOpenTerminal,
                            border = BorderStroke(1.dp, if (isFullDebianInstalled) OpenCodeAmber else ObsidianBorder),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Default.Terminal,
                                contentDescription = null,
                                tint = if (isFullDebianInstalled) OpenCodeAmber else TextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "Abrir Terminal",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isFullDebianInstalled) OpenCodeAmber else TextPrimary
                            )
                        }
                    }

                    if (debianState is DebianInstallState.Installed) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onWipeDebian,
                            border = BorderStroke(1.dp, StatusError.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = StatusError, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Eliminar rootfs Debian", style = MaterialTheme.typography.labelMedium, color = StatusError)
                        }
                    }
                }
            }
        }

        item {
            Surface(
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Security, contentDescription = null, tint = OpenCodePlanBlue, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Compatibilidad técnica Android 14 / 15 / 16",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "• W^X & SELinux: Incluye `libproot.so`, `libproot-loader.so`, `libproot-loader32.so` y `libopencode_pty.so` compilados con alineación ELF de 16 KB (`0x4000`, NDK r28) dentro de `jniLibs/<abi>/` con `useLegacyPackaging = true`.\n" +
                            "• Variables aplicadas automáticamente: `PROOT_TMP_DIR`, `PROOT_LOADER`, `PROOT_LOADER_32`, `PROOT_NO_SECCOMP=1`, `--link2symlink` y DNS `/etc/resolv.conf`.\n" +
                            "• Terminal PTY interactivo real vía `forkpty` + redimensionamiento dinámico y soporte `AGENTS.md` / `opencode.json` en `/root/workspace`.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        Text(
            text = value,
            fontFamily = JetBrainsMonoFamily,
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary
        )
    }
}

@Composable
fun ProvidersSettingsPane(
    settings: ProviderSettingsState,
    liveModelsByProvider: Map<String, List<OpenCodeModel>>,
    refreshingProviderId: String?,
    refreshMessage: String?,
    mcpServers: List<McpServerConfig> = settings.mcpServers,
    discoveredMcpTools: List<McpDiscoveredTool> = emptyList(),
    mcpStatusMessage: String? = null,
    pluginState: PluginHostState = PluginHostState(),
    serverState: OpenCodeServerState = OpenCodeServerState(),
    githubOAuthState: GitHubOAuthUiState = GitHubOAuthUiState.Idle,
    egressState: EgressRuntimeState = EgressRuntimeState(),
    onSelectModel: (providerId: String, modelId: String) -> Unit,
    onSaveProviderConfig: (providerId: String, apiKey: String, customUrl: String) -> Unit,
    onRefreshModels: (providerId: String) -> Unit,
    onUpdateApprovalSettings: (autoSafe: Boolean, autoBash: Boolean) -> Unit,
    onSaveEgressConfig: (EgressConfig) -> Unit = {},
    onInstallWarpClient: () -> Unit = {},
    onConnectOrDisconnectEgress: () -> Unit = {},
    onRotateEgressNow: () -> Unit = {},
    onSelectTheme: (String) -> Unit = {},
    onReloadPlugins: () -> Unit = {},
    onInstallNodeForPlugins: () -> Unit = {},
    onCreateStarterPlugin: () -> Unit = {},
    onToggleServer: (exposeLan: Boolean) -> Unit = {},
    onStartGithubOAuth: () -> Unit = {},
    onCancelGithubOAuth: () -> Unit = {},
    onAddMcpServer: (name: String, url: String, token: String) -> Unit = { _, _, _ -> },
    onAddLocalStdioMcpServer: (name: String, commandLine: String) -> Unit = { _, _ -> },
    onToggleMcpServer: (name: String) -> Unit = {},
    onRemoveMcpServer: (name: String) -> Unit = {},
    onRefreshMcpTools: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var freeOnlyFilter by rememberSaveable { mutableStateOf(false) }
    val palette = LocalOpenCodePalette.current

    val providers = ProviderCatalog.defaultProviders.filter {
        !freeOnlyFilter || it.hasFreeModels
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Surface(
                color = ObsidianSurface,
                border = BorderStroke(1.dp, ObsidianBorder),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Priorizar modelos gratuitos", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text("OpenCode Zen Free, OpenRouter :free, Groq, Ollama", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        Switch(
                            checked = freeOnlyFilter,
                            onCheckedChange = { freeOnlyFilter = it }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-aprobar lectura y búsqueda", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                            Text("read_file, list_files, grep_search", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                        Switch(
                            checked = settings.autoApproveSafeTools,
                            onCheckedChange = { onUpdateApprovalSettings(it, settings.autoApproveBash) }
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-aprobar bash en Debian", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                            Text("Si está desactivado, pide permiso antes de cada comando", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                        Switch(
                            checked = settings.autoApproveBash,
                            onCheckedChange = { onUpdateApprovalSettings(settings.autoApproveSafeTools, it) }
                        )
                    }
                }
            }
        }

        item {
            WarpEgressCard(
                config = settings.egressConfig,
                egressState = egressState,
                onSaveConfig = onSaveEgressConfig,
                onInstallWarp = onInstallWarpClient,
                onConnectOrDisconnect = onConnectOrDisconnectEgress,
                onRotateNow = onRotateEgressNow
            )
        }

        if (!refreshMessage.isNullOrBlank()) {
            item {
                Surface(
                    color = ObsidianSurfaceElevated,
                    border = BorderStroke(1.dp, OpenCodePlanBlue.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = refreshMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = OpenCodePlanBlue,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        items(providers, key = { it.id }) { provider ->
            val models = liveModelsByProvider[provider.id] ?: provider.models
            val visibleModels = if (freeOnlyFilter) models.filter { it.isFree } else models
            ProviderCard(
                provider = provider,
                models = visibleModels,
                activeProviderId = settings.activeProviderId,
                activeModelId = settings.activeModelId,
                savedApiKey = settings.apiKeys[provider.id].orEmpty(),
                savedBaseUrl = settings.customBaseUrls[provider.id].orEmpty(),
                isRefreshing = refreshingProviderId == provider.id,
                githubOAuthState = githubOAuthState,
                onSelectModel = { modelId -> onSelectModel(provider.id, modelId) },
                onSaveConfig = { key, url -> onSaveProviderConfig(provider.id, key, url) },
                onRefresh = { onRefreshModels(provider.id) },
                onStartGithubOAuth = onStartGithubOAuth,
                onCancelGithubOAuth = onCancelGithubOAuth
            )
        }

        item {
            PluginsManagerCard(
                pluginState = pluginState,
                onReload = onReloadPlugins,
                onInstallNode = onInstallNodeForPlugins,
                onCreateStarter = onCreateStarterPlugin
            )
        }

        item {
            LocalServeCard(
                serverState = serverState,
                onToggleServer = onToggleServer
            )
        }

        item {
            ThemeSelectorCard(
                activePresetId = settings.themePresetId,
                onSelectTheme = onSelectTheme
            )
        }

        item {
            McpServersManagerCard(
                servers = mcpServers,
                discoveredTools = discoveredMcpTools,
                statusMessage = mcpStatusMessage,
                onAddServer = onAddMcpServer,
                onAddLocalStdioServer = onAddLocalStdioMcpServer,
                onToggleServer = onToggleMcpServer,
                onRemoveServer = onRemoveMcpServer,
                onRefreshTools = onRefreshMcpTools
            )
        }
    }
}

@Composable
private fun PluginsManagerCard(
    pluginState: PluginHostState,
    onReload: () -> Unit,
    onInstallNode: () -> Unit,
    onCreateStarter: () -> Unit
) {
    Surface(
        color = ObsidianSurface,
        border = BorderStroke(1.dp, ObsidianBorder),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("plugins_manager_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Build, contentDescription = null, tint = OpenCodeAmber, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Plugins OpenCode (.opencode/plugins)", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text(
                        text = "Runtime JS/TS: ${pluginState.runtimeLabel} · ${pluginState.statusMessage}",
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (pluginState.runtimeAvailable) StatusSuccess else TextSecondary
                    )
                }
            }

            pluginState.plugins.forEach { p ->
                Surface(
                    color = ObsidianSurfaceElevated,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "${p.name} [${p.runtimeType}] · ${p.toolCount} tools",
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary
                        )
                        if (p.hooks.isNotEmpty()) {
                            Text(
                                text = "Hooks: ${p.hooks.joinToString(", ")}",
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = OpenCodePlanBlue
                            )
                        }
                        if (!p.error.isNullOrBlank()) {
                            Text(
                                text = p.error,
                                style = MaterialTheme.typography.labelSmall,
                                color = StatusWarning
                            )
                        }
                    }
                }
            }

            if (pluginState.modes.isNotEmpty()) {
                Text(
                    text = "Modos añadidos al selector: ${pluginState.modes.joinToString { it.label }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = OpenCodePlanBlue
                )
            }
            if (pluginState.agents.isNotEmpty()) {
                Text(
                    text = "Agentes aportados por plugins: ${pluginState.agents.joinToString { it.name }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = OpenCodePlanBlue
                )
            }
            if (pluginState.uiSections.isNotEmpty()) {
                Text(
                    text = "Secciones nuevas en Extensiones: ${pluginState.uiSections.joinToString { it.title }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = OpenCodePlanBlue
                )
            }
            if (pluginState.uiActions.isNotEmpty()) {
                Text(
                    text = "Acciones UI en la paleta: ${pluginState.uiActions.joinToString { it.label }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = OpenCodePlanBlue
                )
            }
            if (pluginState.workflows.isNotEmpty()) {
                Text(
                    text = "Flujos en la paleta: ${pluginState.workflows.joinToString { it.label }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = OpenCodePlanBlue
                )
            }
            if (pluginState.prompts.isNotEmpty()) {
                Text(
                    text = "Prompts reutilizables: ${pluginState.prompts.joinToString { it.label }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = OpenCodePlanBlue
                )
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = onReload, border = BorderStroke(1.dp, ObsidianBorder)) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Recargar", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(onClick = onCreateStarter, border = BorderStroke(1.dp, ObsidianBorder)) {
                    Text("Crear plugin JS", style = MaterialTheme.typography.labelMedium)
                }
                if (!pluginState.runtimeAvailable) {
                    Button(
                        onClick = onInstallNode,
                        colors = ButtonDefaults.buttonColors(containerColor = OpenCodeAmber, contentColor = ObsidianBg)
                    ) {
                        Text("Instalar Node.js", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalServeCard(
    serverState: OpenCodeServerState,
    onToggleServer: (exposeLan: Boolean) -> Unit
) {
    var exposeLan by rememberSaveable { mutableStateOf(false) }

    Surface(
        color = ObsidianSurface,
        border = BorderStroke(1.dp, if (serverState.isRunning) StatusSuccess.copy(alpha = 0.7f) else ObsidianBorder),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("local_serve_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Http, contentDescription = null, tint = OpenCodePlanBlue, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Servidor Headless (`opencode serve`)", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text(
                        text = if (serverState.isRunning) {
                            "Activo en ${serverState.displayUrl} · ${serverState.connectedSseClients} cliente(s) SSE"
                        } else {
                            "API HTTP + SSE (/session, /prompt, /event) detenida"
                        },
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (serverState.isRunning) StatusSuccess else TextSecondary
                    )
                }
            }

            if (!serverState.errorMessage.isNullOrBlank()) {
                Text(serverState.errorMessage, style = MaterialTheme.typography.labelSmall, color = StatusError)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Exponer en red local LAN (0.0.0.0)", style = MaterialTheme.typography.bodySmall, color = TextSecondary, modifier = Modifier.weight(1f))
                Switch(checked = exposeLan, onCheckedChange = { exposeLan = it }, enabled = !serverState.isRunning)
            }

            Button(
                onClick = { onToggleServer(exposeLan) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (serverState.isRunning) StatusError else OpenCodePlanBlue,
                    contentColor = ObsidianBg
                )
            ) {
                Text(if (serverState.isRunning) "Detener opencode serve" else "Iniciar opencode serve (:4096)", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun ThemeSelectorCard(
    activePresetId: String,
    onSelectTheme: (String) -> Unit
) {
    Surface(
        color = ObsidianSurface,
        border = BorderStroke(1.dp, ObsidianBorder),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Palette, contentDescription = null, tint = OpenCodeAmber, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Tema de interfaz OpenCode", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OpenCodeThemePreset.entries.forEach { preset ->
                    val selected = preset.name == activePresetId
                    OutlinedButton(
                        onClick = { onSelectTheme(preset.name) },
                        border = BorderStroke(1.dp, if (selected) OpenCodeAmber else ObsidianBorder)
                    ) {
                        Text(
                            text = preset.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) OpenCodeAmber else TextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun McpServersManagerCard(
    servers: List<McpServerConfig>,
    discoveredTools: List<McpDiscoveredTool>,
    statusMessage: String?,
    onAddServer: (name: String, url: String, token: String) -> Unit,
    onAddLocalStdioServer: (name: String, commandLine: String) -> Unit,
    onToggleServer: (name: String) -> Unit,
    onRemoveServer: (name: String) -> Unit,
    onRefreshTools: () -> Unit
) {
    var isStdioMode by rememberSaveable { mutableStateOf(false) }
    var nameInput by rememberSaveable { mutableStateOf("") }
    var urlInput by rememberSaveable { mutableStateOf("") }
    var tokenInput by rememberSaveable { mutableStateOf("") }
    var commandInput by rememberSaveable { mutableStateOf("") }

    Surface(
        color = ObsidianSurface,
        border = BorderStroke(1.dp, ObsidianBorder),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("mcp_servers_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Extension, contentDescription = null, tint = OpenCodePlanBlue, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Servidores MCP (HTTP/SSE y stdio Debian)", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text("Conecta endpoints HTTP/SSE o procesos locales stdio en PRoot / opencode.json", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }

            if (!statusMessage.isNullOrBlank()) {
                Text(
                    text = statusMessage,
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = OpenCodePlanBlue
                )
            }

            servers.forEach { srv ->
                Surface(
                    color = ObsidianSurfaceElevated,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val badge = if (srv.transport == McpTransport.LOCAL_STDIO) "STDIO" else "HTTP"
                            val subtitle = if (srv.transport == McpTransport.LOCAL_STDIO) {
                                srv.commandArgs.joinToString(" ")
                            } else {
                                srv.url
                            }
                            Text("${srv.name} [$badge]", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                            Text(subtitle, fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                        Switch(checked = srv.enabled, onCheckedChange = { onToggleServer(srv.name) })
                        IconButton(onClick = { onRemoveServer(srv.name) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Eliminar servidor MCP", tint = StatusError, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            if (discoveredTools.isNotEmpty()) {
                Text(
                    text = "Herramientas MCP activas (${discoveredTools.size}): " +
                        discoveredTools.joinToString(", ") { it.qualifiedName },
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusSuccess
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { isStdioMode = false },
                    border = BorderStroke(1.dp, if (!isStdioMode) OpenCodePlanBlue else ObsidianBorder)
                ) {
                    Text("HTTP / SSE", style = MaterialTheme.typography.labelMedium, color = if (!isStdioMode) OpenCodePlanBlue else TextSecondary)
                }
                OutlinedButton(
                    onClick = { isStdioMode = true },
                    border = BorderStroke(1.dp, if (isStdioMode) OpenCodeAmber else ObsidianBorder)
                ) {
                    Text("Local stdio (Debian)", style = MaterialTheme.typography.labelMedium, color = if (isStdioMode) OpenCodeAmber else TextSecondary)
                }
            }

            OutlinedTextField(
                value = nameInput,
                onValueChange = { nameInput = it },
                label = { Text("Nombre servidor MCP (ej: filesystem)", style = MaterialTheme.typography.labelMedium) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = OpenCodePlanBlue,
                    unfocusedBorderColor = ObsidianBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                ),
                modifier = Modifier.fillMaxWidth()
            )

            if (isStdioMode) {
                OutlinedTextField(
                    value = commandInput,
                    onValueChange = { commandInput = it },
                    label = { Text("Comando stdio (ej: npx -y @modelcontextprotocol/server-everything)", style = MaterialTheme.typography.labelMedium) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OpenCodeAmber,
                        unfocusedBorderColor = ObsidianBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text("URL endpoint MCP (https://...)", style = MaterialTheme.typography.labelMedium) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OpenCodePlanBlue,
                        unfocusedBorderColor = ObsidianBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    label = { Text("Bearer Token (opcional)", style = MaterialTheme.typography.labelMedium) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OpenCodePlanBlue,
                        unfocusedBorderColor = ObsidianBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        if (isStdioMode) {
                            onAddLocalStdioServer(nameInput, commandInput)
                            commandInput = ""
                        } else {
                            onAddServer(nameInput, urlInput, tokenInput)
                            urlInput = ""
                            tokenInput = ""
                        }
                        nameInput = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OpenCodePlanBlue, contentColor = ObsidianBg),
                    modifier = Modifier.testTag("add_mcp_server_button")
                ) {
                    Text("Agregar MCP", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onRefreshTools,
                    border = BorderStroke(1.dp, ObsidianBorder)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Descubrir tools", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun ProviderCard(
    provider: OpenCodeProvider,
    models: List<OpenCodeModel>,
    activeProviderId: String,
    activeModelId: String,
    savedApiKey: String,
    savedBaseUrl: String,
    isRefreshing: Boolean,
    githubOAuthState: GitHubOAuthUiState,
    onSelectModel: (String) -> Unit,
    onSaveConfig: (String, String) -> Unit,
    onRefresh: () -> Unit,
    onStartGithubOAuth: () -> Unit,
    onCancelGithubOAuth: () -> Unit
) {
    var expanded by rememberSaveable(provider.id) { mutableStateOf(provider.id == activeProviderId || provider.id == "opencode_zen") }
    var apiKeyInput by rememberSaveable(provider.id, savedApiKey) { mutableStateOf(savedApiKey) }
    var baseUrlInput by rememberSaveable(provider.id, savedBaseUrl) { mutableStateOf(savedBaseUrl) }

    val isProviderActive = provider.id == activeProviderId
    val context = LocalContext.current

    Surface(
        color = ObsidianSurface,
        border = BorderStroke(1.dp, if (isProviderActive) OpenCodeAmber else ObsidianBorder),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(provider.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        if (provider.hasFreeModels) {
                            Spacer(Modifier.width(8.dp))
                            Surface(color = FreeBadgeContainer, shape = RoundedCornerShape(4.dp)) {
                                Text(
                                    text = "FREE TIER",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = FreeBadgeGreen,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(provider.subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Contraer proveedor" else "Expandir proveedor",
                    tint = TextSecondary
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (provider.protocol == ProviderProtocol.GITHUB_COPILOT) {
                        Surface(
                            color = ObsidianSurfaceElevated,
                            border = BorderStroke(1.dp, OpenCodePlanBlue.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("GitHub Device Flow OAuth", style = MaterialTheme.typography.labelLarge, color = OpenCodePlanBlue)
                                when (githubOAuthState) {
                                    is GitHubOAuthUiState.WaitingUserCode -> {
                                        Text(
                                            text = "Código de dispositivo: ${githubOAuthState.challenge.userCode}",
                                            fontFamily = JetBrainsMonoFamily,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = OpenCodeAmber
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = {
                                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(githubOAuthState.challenge.verificationUri))
                                                    context.startActivity(intent)
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = OpenCodePlanBlue, contentColor = ObsidianBg)
                                            ) {
                                                Text("Abrir GitHub", style = MaterialTheme.typography.labelMedium)
                                            }
                                            OutlinedButton(onClick = onCancelGithubOAuth, border = BorderStroke(1.dp, ObsidianBorder)) {
                                                Text("Cancelar", style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                    is GitHubOAuthUiState.Authorized -> {
                                        Text("Token OAuth vinculado correctamente.", style = MaterialTheme.typography.bodySmall, color = StatusSuccess)
                                    }
                                    is GitHubOAuthUiState.Error -> {
                                        Text(githubOAuthState.message, style = MaterialTheme.typography.bodySmall, color = StatusError)
                                        Button(onClick = onStartGithubOAuth) {
                                            Text("Reintentar OAuth GitHub", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                    is GitHubOAuthUiState.Idle -> {
                                        Button(
                                            onClick = onStartGithubOAuth,
                                            colors = ButtonDefaults.buttonColors(containerColor = OpenCodePlanBlue, contentColor = ObsidianBg)
                                        ) {
                                            Text("Iniciar sesión con GitHub OAuth", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (provider.protocol == ProviderProtocol.FIREBASE_PLACEHOLDER) {
                        Surface(
                            color = OpenCodeAmberContainer,
                            border = BorderStroke(1.dp, OpenCodeAmber.copy(alpha = 0.5f)),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Info, contentDescription = null, tint = OpenCodeAmber, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Firebase AI Logic no está habilitado. Al seleccionar Gemini integrado se mostrarán respuestas de demostración; usa OpenCode Zen, OpenRouter (:free) u Ollama para inferencia real inmediata.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary
                                )
                            }
                        }
                    }

                    if (provider.modelsEndpointPath != null) {
                        OutlinedButton(
                            onClick = onRefresh,
                            enabled = !isRefreshing,
                            border = BorderStroke(1.dp, ObsidianBorder)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isRefreshing) "Consultando /models..." else "Actualizar catálogo en vivo",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }

                    models.take(16).forEach { model ->
                        val selected = isProviderActive && model.id == activeModelId
                        Surface(
                            color = if (selected) OpenCodeAmberContainer else ObsidianSurfaceElevated,
                            border = BorderStroke(1.dp, if (selected) OpenCodeAmber else ObsidianBorder),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectModel(model.id) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = model.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextPrimary,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                    Text(
                                        text = "${model.id} · ${model.contextWindow} ctx · ${ProviderCatalog.formatContextWindow(model.maxOutputTokens)} out",
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted
                                    )
                                }
                                Surface(
                                    color = if (model.isFree) FreeBadgeContainer else ObsidianBg,
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        text = model.badge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (model.isFree) FreeBadgeGreen else TextSecondary,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (provider.protocol != ProviderProtocol.FIREBASE_PLACEHOLDER) {
                        OutlinedTextField(
                            value = apiKeyInput,
                            onValueChange = { apiKeyInput = it },
                            label = {
                                Text(
                                    if (provider.requiresApiKey) "API Key (${provider.name})" else "API Key (opcional)",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            leadingIcon = { Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OpenCodeAmber,
                                unfocusedBorderColor = ObsidianBorder,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = baseUrlInput,
                            onValueChange = { baseUrlInput = it },
                            label = { Text("Base URL (defecto: ${provider.defaultBaseUrl})", style = MaterialTheme.typography.labelMedium) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OpenCodePlanBlue,
                                unfocusedBorderColor = ObsidianBorder,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Button(
                            onClick = { onSaveConfig(apiKeyInput, baseUrlInput) },
                            colors = ButtonDefaults.buttonColors(containerColor = ObsidianSurfaceElevated, contentColor = TextPrimary),
                            border = BorderStroke(1.dp, ObsidianBorder),
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text("Guardar credenciales", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WarpEgressCard(
    config: EgressConfig,
    egressState: EgressRuntimeState,
    onSaveConfig: (EgressConfig) -> Unit,
    onInstallWarp: () -> Unit,
    onConnectOrDisconnect: () -> Unit,
    onRotateNow: () -> Unit
) {
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    var portInput by rememberSaveable(config.warpProxyPort) { mutableStateOf(config.warpProxyPort.toString()) }
    var countryInput by rememberSaveable(config.targetCountry) { mutableStateOf(config.targetCountry) }
    var prefixInput by rememberSaveable(config.targetPrefix) { mutableStateOf(config.targetPrefix) }
    var resumeInput by rememberSaveable(config.resumeMsg) { mutableStateOf(config.resumeMsg) }
    var probeModelInput by rememberSaveable(config.probeModel) { mutableStateOf(config.probeModel) }

    val borderColor = when {
        egressState.isRotating || egressState.isInstalling -> OpenCodeAmber
        egressState.isConnected -> StatusSuccess.copy(alpha = 0.7f)
        else -> ObsidianBorder
    }

    Surface(
        color = ObsidianSurface,
        border = BorderStroke(1.dp, borderColor),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("warp_rotation_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Public,
                    contentDescription = "Rotación IP Cloudflare WARP",
                    tint = if (egressState.isConnected) StatusSuccess else OpenCodeAmber,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Rotación Automática FreeLimit (WARP / Egress)",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                    Text(
                        text = "Backend: ${egressState.warpBackend.label} · Rotaciones 30m: ${egressState.rotationsInLast30m}/5",
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
                if (egressState.isConnected && !egressState.exitIp.isNullOrBlank()) {
                    Surface(color = FreeBadgeContainer, shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = "${egressState.exitIp} (${egressState.countryCode ?: "?"})",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = FreeBadgeGreen,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Text(
                text = egressState.statusMessage,
                fontFamily = JetBrainsMonoFamily,
                style = MaterialTheme.typography.labelSmall,
                color = when {
                    egressState.isConnected -> StatusSuccess
                    egressState.isRotating || egressState.isInstalling -> OpenCodeAmber
                    else -> TextSecondary
                }
            )

            if (egressState.isRotating || egressState.isInstalling) {
                LinearProgressIndicator(
                    color = OpenCodeAmber,
                    trackColor = ObsidianBg,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EgressMode.entries.forEach { modeOption ->
                    val selected = config.mode == modeOption
                    OutlinedButton(
                        onClick = { onSaveConfig(config.copy(mode = modeOption)) },
                        border = BorderStroke(1.dp, if (selected) OpenCodeAmber else ObsidianBorder)
                    ) {
                        Text(
                            text = modeOption.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) OpenCodeAmber else TextSecondary
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-rotar al detectar FreeLimit / TLS",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = "Rota IP con WARP y reanuda en la misma sesión de chat",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
                Switch(
                    checked = config.autoRotateOnLimit,
                    onCheckedChange = { onSaveConfig(config.copy(autoRotateOnLimit = it)) }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Probe IP antes de reanudar",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = "Descarta IPs ya quemadas antes de reenviar la petición",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
                Switch(
                    checked = config.probeEnabled,
                    onCheckedChange = { onSaveConfig(config.copy(probeEnabled = it)) }
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!egressState.isInstalled && config.mode == EgressMode.WARP) {
                    Button(
                        onClick = onInstallWarp,
                        enabled = !egressState.isInstalling && !egressState.isRotating,
                        colors = ButtonDefaults.buttonColors(containerColor = OpenCodeAmber, contentColor = ObsidianBg),
                        modifier = Modifier.testTag("warp_install_button")
                    ) {
                        Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Instalar WARP (usque)", style = MaterialTheme.typography.labelMedium)
                    }
                } else {
                    Button(
                        onClick = onConnectOrDisconnect,
                        enabled = !egressState.isInstalling && !egressState.isRotating && config.mode != EgressMode.NONE,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (egressState.isConnected) StatusError else StatusSuccess,
                            contentColor = ObsidianBg
                        ),
                        modifier = Modifier.testTag("warp_connect_button")
                    ) {
                        Text(
                            text = if (egressState.isConnected) "Desconectar ${config.mode.displayName}" else "Conectar ${config.mode.displayName}",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                OutlinedButton(
                    onClick = onRotateNow,
                    enabled = !egressState.isInstalling && !egressState.isRotating && config.mode != EgressMode.NONE,
                    border = BorderStroke(1.dp, OpenCodePlanBlue.copy(alpha = 0.7f)),
                    modifier = Modifier.testTag("warp_rotate_now_button")
                ) {
                    Icon(Icons.Default.Sync, contentDescription = null, tint = OpenCodePlanBlue, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Rotar IP ahora", style = MaterialTheme.typography.labelMedium, color = OpenCodePlanBlue)
                }

                if (egressState.isInstalled && config.mode == EgressMode.WARP) {
                    OutlinedButton(
                        onClick = onInstallWarp,
                        enabled = !egressState.isInstalling && !egressState.isRotating,
                        border = BorderStroke(1.dp, ObsidianBorder)
                    ) {
                        Text("Reinstalar usque", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showAdvanced = !showAdvanced }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Opciones avanzadas de rotación (país, prefijo, puerto, resume)",
                    style = MaterialTheme.typography.labelMedium,
                    color = OpenCodePlanBlue,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (showAdvanced) "Ocultar opciones WARP" else "Mostrar opciones WARP",
                    tint = OpenCodePlanBlue
                )
            }

            AnimatedVisibility(visible = showAdvanced) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = portInput,
                            onValueChange = { portInput = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Puerto WARP", style = MaterialTheme.typography.labelSmall) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OpenCodeAmber,
                                unfocusedBorderColor = ObsidianBorder,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = countryInput,
                            onValueChange = { countryInput = it.take(4).uppercase() },
                            label = { Text("País ISO (ej: US)", style = MaterialTheme.typography.labelSmall) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OpenCodeAmber,
                                unfocusedBorderColor = ObsidianBorder,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = prefixInput,
                        onValueChange = { prefixInput = it },
                        label = { Text("Prefijo IP objetivo (ej: 104.28.)", style = MaterialTheme.typography.labelSmall) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = OpenCodeAmber,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = resumeInput,
                        onValueChange = { resumeInput = it },
                        label = { Text("Mensaje de reanudación tras corte mid-stream", style = MaterialTheme.typography.labelSmall) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = OpenCodePlanBlue,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = probeModelInput,
                        onValueChange = { probeModelInput = it },
                        label = { Text("Modelo Probe opcional (ej: opencode/big-pickle)", style = MaterialTheme.typography.labelSmall) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = OpenCodePlanBlue,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            onSaveConfig(
                                config.copy(
                                    warpProxyPort = (portInput.toIntOrNull() ?: 40000).coerceIn(1024, 65535),
                                    targetCountry = countryInput.trim().uppercase(),
                                    targetPrefix = prefixInput.trim(),
                                    resumeMsg = resumeInput.trim().ifBlank { "continue" },
                                    probeModel = probeModelInput.trim()
                                )
                            )
                        },
                        border = BorderStroke(1.dp, OpenCodeAmber),
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("Guardar ajustes WARP", style = MaterialTheme.typography.labelMedium, color = OpenCodeAmber)
                    }
                }
            }
        }
    }
}

private fun formatMb(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}
