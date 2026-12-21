package dev.jin.coder.ui.screens

import androidx.compose.material.icons.filled.Edit
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Http
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jin.coder.agent.OpenCodeServerState
import dev.jin.coder.agent.PluginHostState
import dev.jin.coder.ai.McpDiscoveredTool
import dev.jin.coder.ai.McpServerConfig
import dev.jin.coder.ai.McpTransport
import dev.jin.coder.ai.OpenCodeModel
import dev.jin.coder.ai.OpenCodeProvider
import dev.jin.coder.ai.ProviderCatalog
import dev.jin.coder.ai.ProviderProtocol
import dev.jin.coder.data.ProviderSettingsState
import dev.jin.coder.egress.EgressConfig
import dev.jin.coder.egress.EgressMode
import dev.jin.coder.egress.EgressRuntimeState
import dev.jin.coder.proot.DebianInstallState
import dev.jin.coder.proot.DebianRelease
import dev.jin.coder.proot.ToolchainCatalog
import dev.jin.coder.proot.ToolchainInstallState
import dev.jin.coder.proot.ToolchainItemId
import dev.jin.coder.proot.DeviceCompatibilityReport
import com.example.proot.NativePtyBridge
import dev.jin.coder.ui.GitHubOAuthUiState
import dev.jin.coder.ui.theme.DiffAddedText
import dev.jin.coder.ui.theme.DiffRemovedText
import dev.jin.coder.ui.theme.FreeBadgeContainer
import dev.jin.coder.ui.theme.FreeBadgeGreen
import dev.jin.coder.ui.theme.JetBrainsMonoFamily
import dev.jin.coder.ui.theme.LocalAmoledHighContrast
import dev.jin.coder.ui.theme.LocalOpenCodePalette
import dev.jin.coder.ui.theme.LocalTerminalFollowsTheme
import dev.jin.coder.ui.theme.OpenCodeThemePreset
import dev.jin.coder.ui.theme.StatusError
import dev.jin.coder.ui.theme.StatusSuccess
import dev.jin.coder.ui.theme.StatusWarning
import dev.jin.coder.ui.theme.TextMuted
import dev.jin.coder.ui.theme.TextPrimary
import dev.jin.coder.ui.theme.TextSecondary
import dev.jin.coder.ui.theme.paletteForPreset
import java.util.Locale

private enum class SettingsSection(val label: String, val icon: ImageVector) {
    GENERAL("General", Icons.Default.Tune),
    MODELS("Modelos", Icons.Default.AutoAwesome),
    NETWORK("Red", Icons.Default.Public),
    PLUGINS("Plugins", Icons.Default.Build),
    ADVANCED("Avanzado", Icons.Default.Extension)
}

@Composable
fun DebianSetupPane(
    debianState: DebianInstallState,
    compatReport: DeviceCompatibilityReport,
    onInstallDebian: (DebianRelease) -> Unit,
    onInitQuickWorkspace: () -> Unit,
    onWipeDebian: () -> Unit,
    onOpenTerminal: () -> Unit,
    onRefreshDiagnostics: () -> Unit,
    toolchainState: ToolchainInstallState = ToolchainInstallState(),
    onInstallToolchain: (Set<ToolchainItemId>) -> Unit = {},
    onCancelToolchain: () -> Unit = {},
    onRefreshToolchain: () -> Unit = {},
    persistedToolchainIds: Set<ToolchainItemId> = ToolchainCatalog.defaultSelectedIds,
    onToolchainSelectionChange: (Set<ToolchainItemId>) -> Unit = {},
    debianDiskUsageText: String? = null,
    onRefreshDiskUsage: () -> Unit = {},
    onCleanDebianCaches: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = LocalOpenCodePalette.current
    var showTechDetails by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bg),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Entorno Debian",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary
                )
                Text(
                    text = "Gestiona el rootfs Linux sin root y el diagnóstico del dispositivo.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }

        item {
            SettingsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBox(
                        icon = Icons.Default.Terminal,
                        tint = palette.primaryAccent,
                        container = palette.primaryContainer
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Distribución Linux Debian",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "Rootfs PRoot aislado con /root/workspace",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    when (debianState) {
                        is DebianInstallState.Installed -> StatusPill(
                            text = if (debianState.isFullRootfs) "Completo" else "Rápido",
                            color = StatusSuccess,
                            container = StatusSuccess.copy(alpha = 0.14f)
                        )
                        is DebianInstallState.Downloading,
                        is DebianInstallState.Extracting -> StatusPill(
                            text = "En curso",
                            color = palette.primaryAccent,
                            container = palette.primaryContainer
                        )
                        is DebianInstallState.Error -> StatusPill(
                            text = "Error",
                            color = StatusError,
                            container = StatusError.copy(alpha = 0.14f)
                        )
                        is DebianInstallState.NotInstalled -> StatusPill(
                            text = "Pendiente",
                            color = StatusWarning,
                            container = StatusWarning.copy(alpha = 0.14f)
                        )
                    }
                }

                when (debianState) {
                    is DebianInstallState.NotInstalled -> {
                        Text(
                            text = "Descarga Debian 12 LTS o 13 Trixie desde linuxcontainers.org, o inicia un workspace rápido para probar el agente de inmediato.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    is DebianInstallState.Downloading -> {
                        Text(
                            text = debianState.statusMessage,
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.secondaryAccent
                        )
                        if (debianState.totalBytes > 0) {
                            val pct = (debianState.downloadedBytes.toFloat() / debianState.totalBytes.toFloat()).coerceIn(0f, 1f)
                            LinearProgressIndicator(
                                progress = { pct },
                                color = palette.primaryAccent,
                                trackColor = palette.bg,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(4.dp))
                            )
                            Text(
                                text = "${formatMb(debianState.downloadedBytes)} / ${formatMb(debianState.totalBytes)} (${(pct * 100).toInt()}%)",
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        } else {
                            LinearProgressIndicator(
                                color = palette.primaryAccent,
                                trackColor = palette.bg,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(4.dp))
                            )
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
                            color = palette.primaryAccent
                        )
                        LinearProgressIndicator(
                            color = palette.primaryAccent,
                            trackColor = palette.bg,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(4.dp))
                        )
                        Text(
                            text = debianState.currentEntry,
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    is DebianInstallState.Installed -> {
                        Surface(
                            color = palette.surfaceElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, palette.border.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = StatusSuccess,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (debianState.isFullRootfs) {
                                            "${debianState.release.displayName} listo"
                                        } else {
                                            "Workspace Debian rápido listo"
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        color = StatusSuccess
                                    )
                                }
                                Text(
                                    text = "Tamaño en disco: ${formatMb(debianState.diskUsageBytes)}",
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                                Text(
                                    text = debianState.rootfsPath,
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    is DebianInstallState.Error -> {
                        Surface(
                            color = StatusError.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, StatusError.copy(alpha = 0.4f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = debianState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusError,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }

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
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.primaryAccent,
                                contentColor = palette.bg
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("install_debian_bookworm_button")
                        ) {
                            Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Debian 12 LTS", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }

                        OutlinedButton(
                            onClick = { onInstallDebian(DebianRelease.TRIXIE) },
                            enabled = !isBusy,
                            border = BorderStroke(1.dp, palette.secondaryAccent.copy(alpha = 0.7f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("install_debian_trixie_button")
                        ) {
                            Text(
                                "Debian 13 Trixie",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.secondaryAccent,
                                maxLines = 1
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!isQuickWorkspaceReady) {
                        OutlinedButton(
                            onClick = onInitQuickWorkspace,
                            enabled = !isBusy,
                            border = BorderStroke(1.dp, palette.border),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Workspace rápido", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                        }
                    }
                    OutlinedButton(
                        onClick = onOpenTerminal,
                        border = BorderStroke(
                            1.dp,
                            if (isFullDebianInstalled) palette.primaryAccent else palette.border
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Default.Terminal,
                            contentDescription = null,
                            tint = if (isFullDebianInstalled) palette.primaryAccent else TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Abrir Terminal",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isFullDebianInstalled) palette.primaryAccent else TextPrimary
                        )
                    }
                }

                if (debianState is DebianInstallState.Installed) {
                    TextButton(
                        onClick = onWipeDebian,
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = null,
                            tint = StatusError,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Eliminar rootfs Debian", style = MaterialTheme.typography.labelMedium, color = StatusError)
                    }
                }
            }
        }

        if (debianState is DebianInstallState.Installed && debianState.isFullRootfs) {
            item {
                ToolchainInstallerCard(
                    toolchainState = toolchainState,
                    persistedSelectedIds = persistedToolchainIds,
                    onSelectionChange = onToolchainSelectionChange,
                    onInstallSelected = onInstallToolchain,
                    onCancel = onCancelToolchain,
                    onRefreshStatus = onRefreshToolchain
                )
            }
            item {
                DebianCacheCleanCard(
                    diskUsageText = debianDiskUsageText,
                    onMeasure = onRefreshDiskUsage,
                    onClean = onCleanDebianCaches
                )
            }
        }

        item {
            SettingsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBox(
                        icon = Icons.Default.Memory,
                        tint = palette.secondaryAccent,
                        container = palette.secondaryContainer
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Diagnóstico del dispositivo",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "Android ${compatReport.androidVersion} · ${compatReport.primaryAbi} → ${compatReport.debianArch}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    IconButton(onClick = onRefreshDiagnostics) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "Actualizar diagnóstico",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                HorizontalDivider(color = palette.border.copy(alpha = 0.55f))

                DiagnosticRow("Sistema", "Android ${compatReport.androidVersion} (API ${compatReport.apiLevel})")
                DiagnosticRow("Página kernel", if (compatReport.is16KbPageSize) "16 KB (Android 15/16)" else "4 KB estándar")
                DiagnosticRow(
                    "Motor PRoot",
                    if (compatReport.hasProotBinary) compatReport.prootBinaryFile?.name ?: "Activo" else "Host Shell Bridge"
                )
                DiagnosticRow(
                    "Puente PTY",
                    if (NativePtyBridge.isLoaded) "libopencode_pty.so (forkpty)" else "Pipe fallback"
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showTechDetails = !showTechDetails }
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Security,
                        contentDescription = null,
                        tint = palette.secondaryAccent,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (showTechDetails) "Ocultar detalles técnicos" else "Ver detalles técnicos (W^X, SELinux, rutas)",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.secondaryAccent,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = if (showTechDetails) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = palette.secondaryAccent,
                        modifier = Modifier.size(18.dp)
                    )
                }

                AnimatedVisibility(visible = showTechDetails) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        HorizontalDivider(color = palette.border.copy(alpha = 0.5f))
                        DiagnosticRow(
                            "Política W^X / SELinux",
                            if (compatReport.wXorXEnforced) "Activa (nativeLibraryDir)" else "Legacy"
                        )
                        DiagnosticRow(
                            "Phantom Process Killer",
                            if (compatReport.phantomProcessKillerRisk) "ForegroundService" else "Sin restricción"
                        )
                        Text(
                            text = "nativeLibraryDir: ${compatReport.nativeLibDir}",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                        Text(
                            text = "• Binarios ELF arm64 alineados a 16 KB (0x4000, NDK r28) con useLegacyPackaging = true.\n" +
                                "• Variables automáticas: PROOT_TMP_DIR, PROOT_LOADER, PROOT_LOADER_32, PROOT_NO_SECCOMP=1 y --link2symlink.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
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
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            modifier = Modifier.padding(end = 12.dp)
        )
        Text(
            text = value,
            fontFamily = JetBrainsMonoFamily,
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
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
    testingProviderId: String? = null,
    providerTestResults: Map<String, Pair<Boolean, String>> = emptyMap(),
    onSelectModel: (providerId: String, modelId: String) -> Unit,
    onSaveProviderConfig: (providerId: String, apiKey: String, customUrl: String) -> Unit,
    onRefreshModels: (providerId: String) -> Unit,
    onSaveCustomProvider: (name: String, baseUrl: String, protocol: ProviderProtocol, defaultModelId: String, apiKey: String, requiresApiKey: Boolean, supportsVision: Boolean, supportsReasoningEffort: Boolean, additionalModelsCsv: String, existingId: String?) -> Unit = { _, _, _, _, _, _, _, _, _, _ -> },
    onDeleteCustomProvider: (providerId: String) -> Unit = {},
    onTestProviderConnection: (providerId: String, apiKeyDraft: String, customUrlDraft: String) -> Unit = { _, _, _ -> },
    onUpdateApprovalSettings: (autoSafe: Boolean, autoBash: Boolean) -> Unit,
    onSaveEgressConfig: (EgressConfig) -> Unit = {},
    onInstallWarpClient: () -> Unit = {},
    onConnectOrDisconnectEgress: () -> Unit = {},
    onRotateEgressNow: () -> Unit = {},
    onSelectTheme: (String) -> Unit = {},
    onToggleAmoledHighContrast: (Boolean) -> Unit = {},
    onToggleTerminalFollowsTheme: (Boolean) -> Unit = {},
    onSaveCustomTheme: (dev.jin.coder.data.CustomThemeSpec) -> Unit = {},
    onToggleBiometricLock: (Boolean) -> Unit = {},
    onToggleKeepScreenOn: (Boolean) -> Unit = {},
    onToggleNotifyOnCompletion: (Boolean) -> Unit = {},
    onExportSettingsJson: () -> String = { "{}" },
    onExportEncryptedSettingsJson: (String) -> Result<String> = { Result.failure(IllegalStateException("No disponible")) },
    onImportSettingsJson: (String, String?) -> Unit = { _, _ -> },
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
    val palette = LocalOpenCodePalette.current
    var selectedSection by rememberSaveable { mutableStateOf(SettingsSection.GENERAL) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var freeOnlyFilter by rememberSaveable { mutableStateOf(false) }
    var showAddCustomProviderDialog by rememberSaveable { mutableStateOf(false) }
    var editingCustomProviderId by rememberSaveable { mutableStateOf<String?>(null) }
    val allProviders = remember(settings.customProviders) {
        ProviderCatalog.allProviders(settings.customProviders.map { it.toOpenCodeProvider() })
    }

    val activeProvider = remember(settings.activeProviderId, allProviders) {
        ProviderCatalog.findProvider(settings.activeProviderId, settings.customProviders.map { it.toOpenCodeProvider() })
    }
    val activeModel = remember(settings.activeProviderId, settings.activeModelId, liveModelsByProvider, settings.customProviders) {
        ProviderCatalog.resolveModel(
            providerId = settings.activeProviderId,
            modelId = settings.activeModelId,
            liveModelsByProvider = liveModelsByProvider
        )
    }

    val normalizedQuery = searchQuery.trim().lowercase(Locale.ROOT)
    val isSearching = normalizedQuery.isNotEmpty()

    val orderedProviders = remember(settings.activeProviderId, freeOnlyFilter, normalizedQuery, liveModelsByProvider, allProviders) {
        allProviders
            .filter { provider ->
                if (freeOnlyFilter && !provider.hasFreeModels) return@filter false
                if (normalizedQuery.isEmpty()) return@filter true
                val models = liveModelsByProvider[provider.id] ?: provider.models
                provider.name.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                    provider.id.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                    provider.subtitle.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                    models.any {
                        it.id.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                            it.displayName.lowercase(Locale.ROOT).contains(normalizedQuery)
                    }
            }
            .sortedByDescending { it.id == settings.activeProviderId }
    }

    val showGeneralMatches = isSearching && matchesAny(
        normalizedQuery,
        "general", "permisos", "aprobar", "lectura", "bash", "seguridad", "tema", "apariencia", "color",
        "amoled", "oled", "negro", "contraste", "obsidian", "tokyo", "catppuccin", "gruvbox", "nord",
        "dracula", "rose", "mono", "cian", "matrix", "ambar", "ámbar", "carmesi", "carmesí", "violeta", "lima"
    )
    val showNetworkMatches = isSearching && matchesAny(
        normalizedQuery,
        "red", "warp", "egress", "proxy", "tor", "ip", "rotar", "rotacion", "rotación", "freelimit", "cloudflare", "usque", "pais", "país", "probe"
    )
    val showPluginsMatches = isSearching && matchesAny(
        normalizedQuery,
        "plugin", "plugins", "node", "nodejs", "bun", "hook", "extension", "extensión", "opencode"
    )
    val showServeMatches = isSearching && matchesAny(
        normalizedQuery,
        "serve", "servidor", "api", "http", "sse", "lan", "4096", "headless", "avanzado"
    )
    val showMcpMatches = isSearching && matchesAny(
        normalizedQuery,
        "mcp", "stdio", "herramientas", "tools", "bearer", "token", "endpoint", "avanzado",
        "backup", "exportar", "importar", "json", "respaldo"
    )

    val activeThemeName = remember(settings.themePresetId) {
        runCatching { OpenCodeThemePreset.valueOf(settings.themePresetId).displayName }
            .getOrDefault("Obsidian")
    }
    val enabledMcpCount = mcpServers.count { it.enabled }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bg)
    ) {
        // Compact, calm settings header + search + category pills
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.sidebar)
                .padding(top = 14.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Ajustes",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary
                    )
                    Text(
                        text = "${activeProvider.name} · ${activeModel.displayName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                StatusPill(
                    text = if (activeModel.isFree) "FREE" else activeModel.badge,
                    color = if (activeModel.isFree) FreeBadgeGreen else palette.primaryAccent,
                    container = if (activeModel.isFree) FreeBadgeContainer else palette.primaryContainer
                )
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = {
                    Text(
                        text = "Buscar ajuste, proveedor o modelo...",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Limpiar búsqueda",
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.primaryAccent,
                    unfocusedBorderColor = palette.border,
                    focusedContainerColor = palette.surface,
                    unfocusedContainerColor = palette.surface,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = palette.primaryAccent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .testTag("settings_search_input")
            )

            AnimatedVisibility(
                visible = !isSearching,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SettingsSection.entries.forEach { section ->
                        val badgeText = when (section) {
                            SettingsSection.PLUGINS -> pluginState.plugins.size.takeIf { it > 0 }?.toString()
                            SettingsSection.ADVANCED -> (enabledMcpCount + if (serverState.isRunning) 1 else 0)
                                .takeIf { it > 0 }?.toString()
                            else -> null
                        }
                        val statusDot = when (section) {
                            SettingsSection.NETWORK -> egressState.isConnected
                            else -> false
                        }
                        CategoryTabChip(
                            label = section.label,
                            icon = section.icon,
                            selected = selectedSection == section,
                            badgeText = badgeText,
                            showSuccessDot = statusDot,
                            onClick = { selectedSection = section },
                            modifier = Modifier.testTag("settings_tab_${section.name.lowercase(Locale.ROOT)}")
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = palette.border.copy(alpha = 0.7f))

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(palette.bg),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (isSearching) {
                val hasAnyResult = showGeneralMatches || orderedProviders.isNotEmpty() ||
                    showNetworkMatches || showPluginsMatches || showServeMatches || showMcpMatches

                if (!hasAnyResult) {
                    item {
                        SettingsCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    tint = TextMuted,
                                    modifier = Modifier.size(28.dp)
                                )
                                Text(
                                    text = "Sin resultados para «$searchQuery»",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary
                                )
                                Text(
                                    text = "Prueba con: modelos, bash, tema, warp, plugins, mcp o serve.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                TextButton(onClick = { searchQuery = "" }) {
                                    Text("Limpiar búsqueda", color = palette.primaryAccent)
                                }
                            }
                        }
                    }
                } else {
                    if (showGeneralMatches) {
                        item {
                            SettingsSectionHeader(
                                title = "General",
                                subtitle = "Permisos del agente y apariencia"
                            )
                        }
                        item {
                            PermissionsCard(
                                settings = settings,
                                onUpdateApprovalSettings = onUpdateApprovalSettings
                            )
                        }
                        item {
                            ThemeSelectorCard(
                                activePresetId = settings.themePresetId,
                                amoledHighContrast = settings.amoledHighContrastText,
                                terminalFollowsTheme = settings.terminalFollowsTheme,
                                onSelectTheme = onSelectTheme,
                                onToggleAmoledHighContrast = onToggleAmoledHighContrast,
                                onToggleTerminalFollowsTheme = onToggleTerminalFollowsTheme
                            )
                        }
                        item {
                            CustomThemeEditorCard(
                                initialSpec = settings.customThemeSpec ?: dev.jin.coder.data.CustomThemeSpec(),
                                isActive = settings.themePresetId == "CUSTOM",
                                onSaveAndApply = onSaveCustomTheme
                            )
                        }
                    }

                    if (orderedProviders.isNotEmpty()) {
                        item {
                            SettingsSectionHeader(
                                title = "Proveedores y modelos",
                                subtitle = "${orderedProviders.size} coincidencia(s)"
                            )
                        }
                        items(orderedProviders, key = { "search_${it.id}" }) { provider ->
                            val models = liveModelsByProvider[provider.id] ?: provider.models
                            val matchedModels = models.filter {
                                (!freeOnlyFilter || it.isFree) && (
                                    provider.name.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                                        provider.id.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                                        it.id.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                                        it.displayName.lowercase(Locale.ROOT).contains(normalizedQuery)
                                    )
                            }.ifEmpty { if (freeOnlyFilter) models.filter { it.isFree } else models }
                            ProviderCard(
                                provider = provider,
                                models = matchedModels,
                                activeProviderId = settings.activeProviderId,
                                activeModelId = settings.activeModelId,
                                savedApiKey = settings.apiKeys[provider.id].orEmpty(),
                                savedBaseUrl = settings.customBaseUrls[provider.id].orEmpty(),
                                isRefreshing = refreshingProviderId == provider.id,
                                isTestingConnection = testingProviderId == provider.id,
                                connectionTestResult = providerTestResults[provider.id],
                                startExpanded = true,
                                githubOAuthState = githubOAuthState,
                                onSelectModel = { modelId -> onSelectModel(provider.id, modelId) },
                                onSaveConfig = { key, url -> onSaveProviderConfig(provider.id, key, url) },
                                onRefresh = { onRefreshModels(provider.id) },
                                onTestConnection = { key, url -> onTestProviderConnection(provider.id, key, url) },
                                onEditCustomProvider = if (provider.id != "bansos") ({
                                    editingCustomProviderId = provider.id
                                    showAddCustomProviderDialog = true
                                }) else null,
                                onDeleteCustomProvider = if (provider.id != "bansos") ({ onDeleteCustomProvider(provider.id) }) else null,
                                onStartGithubOAuth = onStartGithubOAuth,
                                onCancelGithubOAuth = onCancelGithubOAuth
                            )
                        }
                    }

                    if (showNetworkMatches) {
                        item {
                            SettingsSectionHeader(title = "Red y WARP")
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
                    }

                    if (showPluginsMatches) {
                        item {
                            SettingsSectionHeader(title = "Plugins")
                        }
                        item {
                            PluginsManagerCard(
                                pluginState = pluginState,
                                onReload = onReloadPlugins,
                                onInstallNode = onInstallNodeForPlugins,
                                onCreateStarter = onCreateStarterPlugin
                            )
                        }
                    }

                    if (showServeMatches) {
                        item {
                            SettingsSectionHeader(title = "Servidor local")
                        }
                        item {
                            LocalServeCard(
                                serverState = serverState,
                                onToggleServer = onToggleServer
                            )
                        }
                    }

                    if (showMcpMatches) {
                        item {
                            SettingsSectionHeader(title = "Servidores MCP")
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
            } else {
                when (selectedSection) {
                    SettingsSection.GENERAL -> {
                        item {
                            ActiveModelSummaryCard(
                                provider = activeProvider,
                                model = activeModel,
                                onChangeModelClick = { selectedSection = SettingsSection.MODELS }
                            )
                        }

                        item {
                            SettingsSectionHeader(
                                title = "Permisos del agente",
                                subtitle = "Controla qué puede ejecutar automáticamente"
                            )
                        }

                        item {
                            PermissionsCard(
                                settings = settings,
                                onUpdateApprovalSettings = onUpdateApprovalSettings
                            )
                        }

                        item {
                            SettingsSectionHeader(
                                title = "Apariencia",
                                subtitle = "Tema activo: $activeThemeName"
                            )
                        }

                        item {
                            ThemeSelectorCard(
                                activePresetId = settings.themePresetId,
                                amoledHighContrast = settings.amoledHighContrastText,
                                terminalFollowsTheme = settings.terminalFollowsTheme,
                                onSelectTheme = onSelectTheme,
                                onToggleAmoledHighContrast = onToggleAmoledHighContrast,
                                onToggleTerminalFollowsTheme = onToggleTerminalFollowsTheme
                            )
                        }

                        item {
                            CustomThemeEditorCard(
                                initialSpec = settings.customThemeSpec ?: dev.jin.coder.data.CustomThemeSpec(),
                                isActive = settings.themePresetId == "CUSTOM",
                                onSaveAndApply = onSaveCustomTheme
                            )
                        }

                        item {
                            SettingsSectionHeader(
                                title = "Más secciones",
                                subtitle = "Accede directo sin desplazarte por todo"
                            )
                        }

                        item {
                            SettingsCard(contentPadding = PaddingValues(vertical = 4.dp)) {
                                SettingsNavRow(
                                    icon = Icons.Default.AutoAwesome,
                                    iconTint = palette.primaryAccent,
                                    iconContainer = palette.primaryContainer,
                                    title = "Modelos y proveedores",
                                    subtitle = "${allProviders.size} proveedor(es) · Activo: ${activeProvider.name}",
                                    onClick = { selectedSection = SettingsSection.MODELS }
                                )
                                HorizontalDivider(
                                    color = palette.border.copy(alpha = 0.45f),
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                                SettingsNavRow(
                                    icon = Icons.Default.Public,
                                    iconTint = if (egressState.isConnected) StatusSuccess else palette.secondaryAccent,
                                    iconContainer = if (egressState.isConnected) StatusSuccess.copy(alpha = 0.14f) else palette.secondaryContainer,
                                    title = "Red y rotación WARP",
                                    subtitle = if (egressState.isConnected && !egressState.exitIp.isNullOrBlank()) {
                                        "${settings.egressConfig.mode.displayName} · ${egressState.exitIp} (${egressState.countryCode ?: "?"})"
                                    } else {
                                        "Modo ${settings.egressConfig.mode.displayName} · Sin túnel activo"
                                    },
                                    badge = if (egressState.isConnected) "ON" else null,
                                    badgeColor = StatusSuccess,
                                    onClick = { selectedSection = SettingsSection.NETWORK }
                                )
                                HorizontalDivider(
                                    color = palette.border.copy(alpha = 0.45f),
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                                SettingsNavRow(
                                    icon = Icons.Default.Build,
                                    iconTint = palette.primaryAccent,
                                    iconContainer = palette.primaryContainer,
                                    title = "Plugins OpenCode",
                                    subtitle = "${pluginState.plugins.size} cargado(s) · Runtime ${pluginState.runtimeLabel}",
                                    badge = pluginState.plugins.size.takeIf { it > 0 }?.toString(),
                                    onClick = { selectedSection = SettingsSection.PLUGINS }
                                )
                                HorizontalDivider(
                                    color = palette.border.copy(alpha = 0.45f),
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                                SettingsNavRow(
                                    icon = Icons.Default.Extension,
                                    iconTint = palette.secondaryAccent,
                                    iconContainer = palette.secondaryContainer,
                                    title = "MCP y API local",
                                    subtitle = "$enabledMcpCount servidor(es) MCP · ${if (serverState.isRunning) "Serve activo" else "Serve detenido"}",
                                    badge = if (serverState.isRunning) "LIVE" else null,
                                    badgeColor = StatusSuccess,
                                    onClick = { selectedSection = SettingsSection.ADVANCED }
                                )
                            }
                        }
                    }

                    SettingsSection.MODELS -> {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SelectablePill(
                                    label = "Todos",
                                    selected = !freeOnlyFilter,
                                    onClick = { freeOnlyFilter = false }
                                )
                                SelectablePill(
                                    label = "Solo gratuitos",
                                    selected = freeOnlyFilter,
                                    selectedColor = FreeBadgeGreen,
                                    selectedContainer = FreeBadgeContainer,
                                    onClick = { freeOnlyFilter = true }
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = "${orderedProviders.size} prov.",
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                        }
                        item {
                            OutlinedButton(
                                onClick = { editingCustomProviderId = null; showAddCustomProviderDialog = true },
                                modifier = Modifier.fillMaxWidth().testTag("add_custom_provider_button"),
                                border = BorderStroke(1.dp, palette.primaryAccent.copy(alpha = 0.55f)),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp), tint = palette.primaryAccent)
                                Spacer(Modifier.width(6.dp))
                                Text("Añadir proveedor personalizado", color = palette.primaryAccent)
                            }
                        }
                        if (showAddCustomProviderDialog) {
                            item {
                                val editingSpec = settings.customProviders.firstOrNull { it.id == editingCustomProviderId }
                                AddCustomProviderDialog(
                                    initialSpec = editingSpec,
                                    onDismiss = {
                                        editingCustomProviderId = null
                                        showAddCustomProviderDialog = false
                                    },
                                    onSave = { name, baseUrl, proto, modelId, key, reqKey, vision, reasoning, extraCsv, existingId ->
                                        onSaveCustomProvider(name, baseUrl, proto, modelId, key, reqKey, vision, reasoning, extraCsv, existingId)
                                        editingCustomProviderId = null
                                        showAddCustomProviderDialog = false
                                    }
                                )
                            }
                        }

                        if (!refreshMessage.isNullOrBlank()) {
                            item {
                                Surface(
                                    color = palette.secondaryContainer.copy(alpha = 0.7f),
                                    border = BorderStroke(1.dp, palette.secondaryAccent.copy(alpha = 0.45f)),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Default.Info,
                                            contentDescription = null,
                                            tint = palette.secondaryAccent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = refreshMessage,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextPrimary
                                        )
                                    }
                                }
                            }
                        }

                        items(orderedProviders, key = { it.id }) { provider ->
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
                                isTestingConnection = testingProviderId == provider.id,
                                connectionTestResult = providerTestResults[provider.id],
                                startExpanded = provider.id == settings.activeProviderId,
                                githubOAuthState = githubOAuthState,
                                onSelectModel = { modelId -> onSelectModel(provider.id, modelId) },
                                onSaveConfig = { key, url -> onSaveProviderConfig(provider.id, key, url) },
                                onRefresh = { onRefreshModels(provider.id) },
                                onTestConnection = { key, url -> onTestProviderConnection(provider.id, key, url) },
                                onEditCustomProvider = if (provider.id != "bansos") ({
                                    editingCustomProviderId = provider.id
                                    showAddCustomProviderDialog = true
                                }) else null,
                                onDeleteCustomProvider = if (provider.id != "bansos") ({ onDeleteCustomProvider(provider.id) }) else null,
                                onStartGithubOAuth = onStartGithubOAuth,
                                onCancelGithubOAuth = onCancelGithubOAuth
                            )
                        }
                    }

                    SettingsSection.NETWORK -> {
                        item {
                            SettingsSectionHeader(
                                title = "Red y rotación de IP",
                                subtitle = "Configura WARP, Tor o proxy para tus solicitudes"
                            )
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
                    }

                    SettingsSection.PLUGINS -> {
                        item {
                            SettingsSectionHeader(
                                title = "Plugins OpenCode",
                                subtitle = "Extensiones JS/TS o JSON dentro de .opencode/plugins"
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
                    }

                    SettingsSection.ADVANCED -> {
                        item {
                            SettingsSectionHeader(
                                title = "API local",
                                subtitle = "Control remoto HTTP/SSE para scripts o clientes"
                            )
                        }
                        item {
                            LocalServeCard(
                                serverState = serverState,
                                onToggleServer = onToggleServer
                            )
                        }
                        item {
                            SettingsSectionHeader(
                                title = "Servidores MCP",
                                subtitle = "Conecta herramientas externas por HTTP/SSE o stdio"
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
                        item {
                            SettingsSectionHeader(
                                title = "Respaldo de configuración",
                                subtitle = "Exporta o importa tus ajustes sin incluir claves ni tokens"
                            )
                        }
                        item {
                            ConfigBackupCard(
                                onExportJson = onExportSettingsJson,
                                onExportEncryptedJson = onExportEncryptedSettingsJson,
                                onImportJson = onImportSettingsJson
                            )
                        }
                        item {
                            AppUpdateCard()
                        }
                        item {
                            SecurityLockCard(
                                enabled = settings.biometricLockEnabled,
                                onToggle = onToggleBiometricLock
                            )
                        }
                        item {
                            SettingsCard {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Mantener pantalla encendida", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                        Text("Durante instalaciones Debian/Toolchain o respuestas largas del agente.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    }
                                    Switch(checked = settings.keepScreenOnDuringTasks, onCheckedChange = onToggleKeepScreenOn)
                                }
                                HorizontalDivider(color = palette.border.copy(alpha = 0.45f))
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Notificar al terminar tareas", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                        Text("Aviso local cuando concluya la Toolchain o una respuesta larga.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                    }
                                    Switch(checked = settings.notifyOnTaskCompletion, onCheckedChange = onToggleNotifyOnCompletion)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun matchesAny(query: String, vararg keywords: String): Boolean {
    return keywords.any { it.contains(query) || query.contains(it) }
}

@Composable
private fun SecurityLockCard(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit
) {
    val palette = LocalOpenCodePalette.current
    Surface(
        color = palette.surface,
        border = BorderStroke(1.dp, palette.border),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Bloqueo biométrico / PIN", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text("Solicita huella, rostro o PIN del dispositivo al abrir JinCoder.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            Switch(checked = enabled, onCheckedChange = onToggle)
        }
    }
}

@Composable
private fun CustomThemeEditorCard(
    initialSpec: dev.jin.coder.data.CustomThemeSpec,
    isActive: Boolean,
    onSaveAndApply: (dev.jin.coder.data.CustomThemeSpec) -> Unit
) {
    val palette = LocalOpenCodePalette.current
    var name by rememberSaveable(initialSpec.name) { mutableStateOf(initialSpec.name) }
    var bgHex by rememberSaveable(initialSpec.bgHex) { mutableStateOf(initialSpec.bgHex) }
    var surfaceHex by rememberSaveable(initialSpec.surfaceHex) { mutableStateOf(initialSpec.surfaceHex) }
    var elevatedHex by rememberSaveable(initialSpec.surfaceElevatedHex) { mutableStateOf(initialSpec.surfaceElevatedHex) }
    var borderHex by rememberSaveable(initialSpec.borderHex) { mutableStateOf(initialSpec.borderHex) }
    var primaryHex by rememberSaveable(initialSpec.primaryAccentHex) { mutableStateOf(initialSpec.primaryAccentHex) }
    var secondaryHex by rememberSaveable(initialSpec.secondaryAccentHex) { mutableStateOf(initialSpec.secondaryAccentHex) }

    val allValid = listOf(bgHex, surfaceHex, elevatedHex, borderHex, primaryHex, secondaryHex).all {
        dev.jin.coder.data.CustomThemeSpec.isValidHex(it)
    }

    Surface(
        color = palette.surface,
        border = BorderStroke(1.dp, if (isActive) palette.primaryAccent else palette.border),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = if (isActive) "Tema personalizado (activo)" else "Crear / editar tema personalizado",
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("Nombre del tema") },
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = bgHex, onValueChange = { bgHex = it }, singleLine = true, label = { Text("Fondo #HEX") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = surfaceHex, onValueChange = { surfaceHex = it }, singleLine = true, label = { Text("Superficie") }, modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = elevatedHex, onValueChange = { elevatedHex = it }, singleLine = true, label = { Text("Elevado") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = borderHex, onValueChange = { borderHex = it }, singleLine = true, label = { Text("Borde") }, modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = primaryHex, onValueChange = { primaryHex = it }, singleLine = true, label = { Text("Acento 1") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = secondaryHex, onValueChange = { secondaryHex = it }, singleLine = true, label = { Text("Acento 2") }, modifier = Modifier.weight(1f))
            }
            if (allValid) {
                Row(modifier = Modifier.fillMaxWidth().height(18.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(bgHex, surfaceHex, elevatedHex, borderHex, primaryHex, secondaryHex).forEach { hex ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .background(dev.jin.coder.ui.theme.parseHexColorOrFallback(hex, palette.bg), RoundedCornerShape(4.dp))
                        )
                    }
                }
            } else {
                Text("Usa formato hexadecimal válido #RRGGBB.", style = MaterialTheme.typography.labelSmall, color = StatusError)
            }
            Button(
                onClick = {
                    onSaveAndApply(
                        dev.jin.coder.data.CustomThemeSpec(
                            name = name.trim().ifBlank { "Mi tema" },
                            bgHex = bgHex.trim(),
                            surfaceHex = surfaceHex.trim(),
                            surfaceElevatedHex = elevatedHex.trim(),
                            borderHex = borderHex.trim(),
                            primaryAccentHex = primaryHex.trim(),
                            secondaryAccentHex = secondaryHex.trim()
                        )
                    )
                },
                enabled = allValid,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = palette.primaryAccent, contentColor = palette.bg)
            ) { Text("Guardar y aplicar tema") }
        }
    }
}

@Composable
private fun AppUpdateCard() {
    val palette = LocalOpenCodePalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var releaseInfo by remember { mutableStateOf<dev.jin.coder.util.AppReleaseInfo?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val currentVersion = dev.jin.coder.BuildConfig.VERSION_NAME

    Surface(
        color = palette.surface,
        border = BorderStroke(1.dp, palette.border),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Acerca de JinCoder v$currentVersion (${dev.jin.coder.BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Text("Consulta si hay una nueva versión publicada en GitHub Releases.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Button(
                onClick = {
                    checking = true
                    errorMsg = null
                    scope.launch {
                        val res = dev.jin.coder.util.AppUpdateChecker.checkLatestRelease(currentVersion)
                        res.onSuccess { releaseInfo = it }
                            .onFailure { errorMsg = it.localizedMessage ?: "No se pudo consultar GitHub Releases." }
                        checking = false
                    }
                },
                enabled = !checking,
                colors = ButtonDefaults.buttonColors(containerColor = palette.primaryAccent, contentColor = palette.bg)
            ) {
                Text(if (checking) "Comprobando…" else "Buscar actualizaciones")
            }
            errorMsg?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = StatusError) }
            releaseInfo?.let { info ->
                Text(
                    text = if (info.isUpdateAvailable) "Disponible: ${info.tagName} (${info.title})" else "Ya tienes la versión más reciente (${info.tagName}).",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (info.isUpdateAvailable) StatusSuccess else TextMuted
                )
                if (info.isUpdateAvailable) {
                    val downloadTarget = info.releaseApkUrl ?: info.htmlUrl
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(downloadTarget))
                                )
                            }
                        },
                        border = BorderStroke(1.dp, palette.secondaryAccent)
                    ) { Text("Descargar release", color = palette.secondaryAccent) }
                }
            }
        }
    }
}

@Composable
private fun ActiveModelSummaryCard(
    provider: OpenCodeProvider,
    model: OpenCodeModel,
    onChangeModelClick: () -> Unit
) {
    val palette = LocalOpenCodePalette.current
    Surface(
        color = palette.primaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, palette.primaryAccent.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconBox(
                icon = Icons.Default.AutoAwesome,
                tint = palette.primaryAccent,
                container = palette.bg.copy(alpha = 0.55f)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "MODELO ACTIVO",
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.primaryAccent
                )
                Text(
                    text = model.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${provider.name} · ${model.contextWindow} ctx · ${ProviderCatalog.formatContextWindow(model.maxOutputTokens)} out",
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                onClick = onChangeModelClick,
                border = BorderStroke(1.dp, palette.primaryAccent.copy(alpha = 0.7f)),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "Cambiar",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.primaryAccent
                )
            }
        }
    }
}

@Composable
private fun PermissionsCard(
    settings: ProviderSettingsState,
    onUpdateApprovalSettings: (autoSafe: Boolean, autoBash: Boolean) -> Unit
) {
    val palette = LocalOpenCodePalette.current
    SettingsCard(contentPadding = PaddingValues(vertical = 4.dp)) {
        SettingsToggleRow(
            icon = Icons.Default.Search,
            title = "Auto-aprobar lectura y búsqueda",
            subtitle = "read_file, list_files, grep_search",
            checked = settings.autoApproveSafeTools,
            onCheckedChange = { onUpdateApprovalSettings(it, settings.autoApproveBash) }
        )
        HorizontalDivider(
            color = palette.border.copy(alpha = 0.45f),
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        SettingsToggleRow(
            icon = Icons.Default.Terminal,
            title = "Auto-aprobar bash en Debian",
            subtitle = "Desactívalo para confirmar cada comando antes de ejecutarlo",
            checked = settings.autoApproveBash,
            onCheckedChange = { onUpdateApprovalSettings(settings.autoApproveSafeTools, it) }
        )
    }
}

@Composable
private fun SettingsSectionHeader(
    title: String,
    subtitle: String? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, start = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = TextPrimary,
            fontWeight = FontWeight.SemiBold
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        }
    }
}

@Composable
private fun SettingsCard(
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalOpenCodePalette.current
    Surface(
        color = palette.surface,
        border = BorderStroke(1.dp, borderColor ?: palette.border),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

@Composable
private fun IconBox(
    icon: ImageVector,
    tint: Color,
    container: Color,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(container)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun StatusPill(
    text: String,
    color: Color,
    container: Color
) {
    Surface(
        color = container,
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = text,
            fontFamily = JetBrainsMonoFamily,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            maxLines = 1
        )
    }
}

@Composable
private fun CategoryTabChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    badgeText: String? = null,
    showSuccessDot: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalOpenCodePalette.current
    Surface(
        color = if (selected) palette.primaryContainer else palette.surface,
        border = BorderStroke(1.dp, if (selected) palette.primaryAccent else palette.border),
        shape = RoundedCornerShape(20.dp),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) palette.primaryAccent else TextSecondary,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) palette.primaryAccent else TextPrimary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1
            )
            if (showSuccessDot) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(StatusSuccess)
                )
            }
            if (!badgeText.isNullOrBlank()) {
                Surface(
                    color = if (selected) palette.primaryAccent.copy(alpha = 0.2f) else palette.surfaceElevated,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = badgeText,
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) palette.primaryAccent else TextSecondary,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectablePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    selectedColor: Color? = null,
    selectedContainer: Color? = null
) {
    val palette = LocalOpenCodePalette.current
    val fg = selectedColor ?: palette.primaryAccent
    val bg = selectedContainer ?: palette.primaryContainer
    Surface(
        color = if (selected) bg else palette.surface,
        border = BorderStroke(1.dp, if (selected) fg else palette.border),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) fg else TextSecondary,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            maxLines = 1
        )
    }
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
) {
    val palette = LocalOpenCodePalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconBox(
            icon = icon,
            tint = if (checked) palette.primaryAccent else TextSecondary,
            container = if (checked) palette.primaryContainer else palette.surfaceElevated
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) TextPrimary else TextMuted,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.bg,
                checkedTrackColor = palette.primaryAccent,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = palette.surfaceElevated,
                uncheckedBorderColor = palette.border
            )
        )
    }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    iconTint: Color,
    iconContainer: Color,
    title: String,
    subtitle: String,
    badge: String? = null,
    badgeColor: Color? = null,
    onClick: () -> Unit
) {
    val palette = LocalOpenCodePalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconBox(icon = icon, tint = iconTint, container = iconContainer)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!badge.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            val color = badgeColor ?: palette.primaryAccent
            StatusPill(
                text = badge,
                color = color,
                container = color.copy(alpha = 0.14f)
            )
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = TextMuted,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun SecretOutlinedField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    accentColor: Color,
    leadingIcon: ImageVector? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalOpenCodePalette.current
    var visible by rememberSaveable { mutableStateOf(false) }

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
        leadingIcon = if (leadingIcon != null) {
            { Icon(leadingIcon, contentDescription = null, modifier = Modifier.size(16.dp)) }
        } else null,
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    imageVector = if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = if (visible) "Ocultar clave" else "Mostrar clave",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        singleLine = true,
        shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = accentColor,
            unfocusedBorderColor = palette.border,
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary,
            cursorColor = accentColor
        ),
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
private fun PluginsManagerCard(
    pluginState: PluginHostState,
    onReload: () -> Unit,
    onInstallNode: () -> Unit,
    onCreateStarter: () -> Unit
) {
    val palette = LocalOpenCodePalette.current
    val contributions = remember(pluginState) {
        buildList {
            if (pluginState.modes.isNotEmpty()) add("Modos" to pluginState.modes.joinToString { it.label })
            if (pluginState.agents.isNotEmpty()) add("Agentes" to pluginState.agents.joinToString { it.name })
            if (pluginState.uiSections.isNotEmpty()) add("Secciones UI" to pluginState.uiSections.joinToString { it.title })
            if (pluginState.uiActions.isNotEmpty()) add("Acciones" to pluginState.uiActions.joinToString { it.label })
            if (pluginState.workflows.isNotEmpty()) add("Flujos" to pluginState.workflows.joinToString { it.label })
            if (pluginState.prompts.isNotEmpty()) add("Prompts" to pluginState.prompts.joinToString { it.label })
        }
    }

    SettingsCard(modifier = Modifier.testTag("plugins_manager_card")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBox(
                icon = Icons.Default.Build,
                tint = palette.primaryAccent,
                container = palette.primaryContainer
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Host de plugins",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Text(
                    text = pluginState.statusMessage,
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            StatusPill(
                text = if (pluginState.runtimeAvailable) pluginState.runtimeLabel else "Sin JS",
                color = if (pluginState.runtimeAvailable) StatusSuccess else StatusWarning,
                container = (if (pluginState.runtimeAvailable) StatusSuccess else StatusWarning).copy(alpha = 0.14f)
            )
        }

        if (pluginState.plugins.isEmpty()) {
            Surface(
                color = palette.surfaceElevated,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "No hay plugins cargados todavía. Crea un plugin de ejemplo o coloca archivos .js/.ts/.json en .opencode/plugins/.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            pluginState.plugins.forEach { p ->
                Surface(
                    color = palette.surfaceElevated,
                    border = BorderStroke(1.dp, palette.border.copy(alpha = 0.7f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = p.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            StatusPill(
                                text = "${p.runtimeType} · ${p.toolCount} tools",
                                color = palette.secondaryAccent,
                                container = palette.secondaryContainer
                            )
                        }
                        if (p.hooks.isNotEmpty()) {
                            Text(
                                text = "Hooks: ${p.hooks.joinToString(", ")}",
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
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
        }

        if (contributions.isNotEmpty()) {
            HorizontalDivider(color = palette.border.copy(alpha = 0.45f))
            contributions.forEach { (label, summary) ->
                DiagnosticRow(label, summary)
            }
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onReload,
                border = BorderStroke(1.dp, palette.border),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Recargar", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
            }
            OutlinedButton(
                onClick = onCreateStarter,
                border = BorderStroke(1.dp, palette.border),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Crear plugin JS", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
            }
            if (!pluginState.runtimeAvailable) {
                Button(
                    onClick = onInstallNode,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primaryAccent,
                        contentColor = palette.bg
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Instalar Node.js", style = MaterialTheme.typography.labelMedium)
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
    val palette = LocalOpenCodePalette.current
    var exposeLan by rememberSaveable { mutableStateOf(false) }

    SettingsCard(
        borderColor = if (serverState.isRunning) StatusSuccess.copy(alpha = 0.65f) else null,
        modifier = Modifier.testTag("local_serve_card")
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBox(
                icon = Icons.Default.Http,
                tint = if (serverState.isRunning) StatusSuccess else palette.secondaryAccent,
                container = if (serverState.isRunning) StatusSuccess.copy(alpha = 0.14f) else palette.secondaryContainer
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "opencode serve",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Text(
                    text = if (serverState.isRunning) {
                        "${serverState.displayUrl} · ${serverState.connectedSseClients} SSE"
                    } else {
                        "API HTTP + SSE (/session, /prompt, /event)"
                    },
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (serverState.isRunning) StatusSuccess else TextSecondary
                )
            }
            StatusPill(
                text = if (serverState.isRunning) "Activo" else "Detenido",
                color = if (serverState.isRunning) StatusSuccess else TextMuted,
                container = if (serverState.isRunning) StatusSuccess.copy(alpha = 0.14f) else palette.surfaceElevated
            )
        }

        if (!serverState.errorMessage.isNullOrBlank()) {
            Text(
                text = serverState.errorMessage,
                style = MaterialTheme.typography.labelSmall,
                color = StatusError
            )
        }

        Surface(
            color = palette.surfaceElevated,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Exponer en red local (0.0.0.0)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = "Activa token Bearer obligatorio y restringe CORS",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusWarning
                    )
                }
                Switch(
                    checked = exposeLan,
                    onCheckedChange = { exposeLan = it },
                    enabled = !serverState.isRunning,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = palette.bg,
                        checkedTrackColor = palette.secondaryAccent,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = palette.surface,
                        uncheckedBorderColor = palette.border
                    )
                )
            }
        }

        val activeToken = serverState.authToken
        if (serverState.isRunning && !activeToken.isNullOrBlank()) {
            val context = LocalContext.current
            var revealToken by rememberSaveable { mutableStateOf(false) }
            var copied by remember { mutableStateOf(false) }
            Surface(
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.55f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (copied) "Token Bearer copiado" else "Token Bearer (LAN)",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (copied) StatusSuccess else StatusWarning
                        )
                        Text(
                            text = if (revealToken) activeToken else "•".repeat(16) + activeToken.takeLast(6),
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { revealToken = !revealToken }) {
                        Icon(
                            imageVector = if (revealToken) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (revealToken) "Ocultar token" else "Mostrar token",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = {
                        copyPlainTextToClipboard(context, activeToken)
                        copied = true
                    }) {
                        Icon(
                            imageVector = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                            contentDescription = "Copiar token Bearer",
                            tint = if (copied) StatusSuccess else palette.secondaryAccent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        Button(
            onClick = { onToggleServer(exposeLan) },
            colors = ButtonDefaults.buttonColors(
                containerColor = if (serverState.isRunning) StatusError else palette.secondaryAccent,
                contentColor = palette.bg
            ),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = if (serverState.isRunning) "Detener opencode serve" else "Iniciar opencode serve (:4096)",
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
private fun ThemeSelectorCard(
    activePresetId: String,
    amoledHighContrast: Boolean = false,
    terminalFollowsTheme: Boolean = false,
    onSelectTheme: (String) -> Unit,
    onToggleAmoledHighContrast: (Boolean) -> Unit = {},
    onToggleTerminalFollowsTheme: (Boolean) -> Unit = {}
) {
    val palette = LocalOpenCodePalette.current
    var filterMode by rememberSaveable { mutableStateOf("ALL") } // ALL, AMOLED, CLASSIC
    val allPresets = OpenCodeThemePreset.entries
    val amoledCount = remember(allPresets) { allPresets.count { it.isAmoled } }
    val classicCount = allPresets.size - amoledCount
    val activePreset = remember(activePresetId, allPresets) {
        allPresets.firstOrNull { it.name == activePresetId } ?: OpenCodeThemePreset.OBSIDIAN
    }
    val visiblePresets = remember(filterMode, allPresets) {
        when (filterMode) {
            "AMOLED" -> allPresets.filter { it.isAmoled }
            "CLASSIC" -> allPresets.filter { !it.isAmoled }
            else -> allPresets
        }
    }

    SettingsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBox(
                icon = Icons.Default.Palette,
                tint = palette.primaryAccent,
                container = palette.primaryContainer
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Tema de interfaz",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
                Text(
                    text = "$amoledCount AMOLED de alto contraste · $classicCount clásicos",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
            StatusPill(
                text = if (activePreset.isAmoled) "AMOLED" else activePreset.displayName,
                color = palette.primaryAccent,
                container = palette.primaryContainer
            )
        }

        // Live preview mini-card showing chat, diff, and terminal in the active theme
        Surface(
            color = palette.bg,
            border = BorderStroke(1.dp, palette.border),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("theme_live_preview")
        ) {
            val secondaryPreviewColor = if (amoledHighContrast && activePreset.isAmoled) {
                Color(0xFFD5DAE2)
            } else {
                TextSecondary
            }
            val terminalOutColor = if (terminalFollowsTheme) {
                palette.primaryAccent
            } else {
                DiffAddedText
            }
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Vista previa · ${activePreset.displayName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryPreviewColor
                    )
                    Text(
                        text = if (activePreset.isAmoled) "#000000" else "DARK",
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.primaryAccent
                    )
                }
                Surface(
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.border),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(palette.primaryAccent)
                        )
                        Text(
                            text = "Agente listo",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = "+12",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = DiffAddedText
                        )
                        Text(
                            text = "-3",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = DiffRemovedText
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "$ ok",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = terminalOutColor
                        )
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SettingsToggleRow(
                icon = Icons.Default.Tune,
                title = "Reforzar contraste en AMOLED",
                subtitle = "Textos secundarios y bordes aún más nítidos sobre negro puro",
                checked = amoledHighContrast,
                onCheckedChange = onToggleAmoledHighContrast,
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 6.dp)
            )
            HorizontalDivider(color = palette.border.copy(alpha = 0.35f))
            SettingsToggleRow(
                icon = Icons.Default.Terminal,
                title = "Terminal con color del tema",
                subtitle = "Usa el acento activo en lugar del verde clásico de consola",
                checked = terminalFollowsTheme,
                onCheckedChange = onToggleTerminalFollowsTheme,
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 6.dp)
            )
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SelectablePill(
                label = "Todos (${allPresets.size})",
                selected = filterMode == "ALL",
                onClick = { filterMode = "ALL" },
                selectedColor = palette.primaryAccent,
                selectedContainer = palette.primaryContainer
            )
            SelectablePill(
                label = "AMOLED ($amoledCount)",
                selected = filterMode == "AMOLED",
                onClick = { filterMode = "AMOLED" },
                selectedColor = palette.primaryAccent,
                selectedContainer = palette.primaryContainer
            )
            SelectablePill(
                label = "Clásicos ($classicCount)",
                selected = filterMode == "CLASSIC",
                onClick = { filterMode = "CLASSIC" },
                selectedColor = palette.secondaryAccent,
                selectedContainer = palette.secondaryContainer
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            visiblePresets.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    pair.forEach { preset ->
                        val selected = preset.name == activePresetId
                        val presetPalette = paletteForPreset(preset.name)
                        Surface(
                            color = presetPalette.bg,
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) presetPalette.primaryAccent else presetPalette.border
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("theme_preset_${preset.name.lowercase(Locale.ROOT)}")
                                .clickable { onSelectTheme(preset.name) }
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(presetPalette.surfaceElevated)
                                                .border(1.dp, presetPalette.border, CircleShape)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(presetPalette.primaryAccent)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(presetPalette.secondaryAccent)
                                        )
                                    }
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "Tema activo",
                                            tint = presetPalette.primaryAccent,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    } else if (preset.isAmoled) {
                                        Text(
                                            text = "OLED",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextMuted
                                        )
                                    }
                                }
                                Text(
                                    text = preset.displayName,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) presetPalette.primaryAccent else TextPrimary,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (pair.size == 1) {
                        Spacer(Modifier.weight(1f))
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
    val palette = LocalOpenCodePalette.current
    var showAddForm by rememberSaveable { mutableStateOf(servers.isEmpty()) }
    var showToolsList by rememberSaveable { mutableStateOf(false) }
    var isStdioMode by rememberSaveable { mutableStateOf(false) }
    var nameInput by rememberSaveable { mutableStateOf("") }
    var urlInput by rememberSaveable { mutableStateOf("") }
    var tokenInput by rememberSaveable { mutableStateOf("") }
    var commandInput by rememberSaveable { mutableStateOf("") }

    SettingsCard(modifier = Modifier.testTag("mcp_servers_card")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBox(
                icon = Icons.Default.Extension,
                tint = palette.secondaryAccent,
                container = palette.secondaryContainer
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Servidores MCP",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Text(
                    text = "${servers.count { it.enabled }} activo(s) · ${discoveredTools.size} tool(s)",
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
            IconButton(onClick = onRefreshTools) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Descubrir tools MCP",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (!statusMessage.isNullOrBlank()) {
            Text(
                text = statusMessage,
                fontFamily = JetBrainsMonoFamily,
                style = MaterialTheme.typography.labelSmall,
                color = palette.secondaryAccent
            )
        }

        if (servers.isNotEmpty()) {
            servers.forEach { srv ->
                Surface(
                    color = palette.surfaceElevated,
                    border = BorderStroke(1.dp, palette.border.copy(alpha = 0.7f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            val badge = if (srv.transport == McpTransport.LOCAL_STDIO) "STDIO" else "HTTP"
                            val subtitle = if (srv.transport == McpTransport.LOCAL_STDIO) {
                                srv.commandArgs.joinToString(" ")
                            } else {
                                srv.url
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = srv.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                StatusPill(
                                    text = badge,
                                    color = if (srv.transport == McpTransport.LOCAL_STDIO) palette.primaryAccent else palette.secondaryAccent,
                                    container = if (srv.transport == McpTransport.LOCAL_STDIO) palette.primaryContainer else palette.secondaryContainer
                                )
                            }
                            Text(
                                text = subtitle,
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = srv.enabled,
                            onCheckedChange = { onToggleServer(srv.name) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = palette.bg,
                                checkedTrackColor = palette.secondaryAccent,
                                uncheckedThumbColor = TextSecondary,
                                uncheckedTrackColor = palette.surface,
                                uncheckedBorderColor = palette.border
                            )
                        )
                        IconButton(onClick = { onRemoveServer(srv.name) }) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Eliminar servidor MCP",
                                tint = StatusError,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        if (discoveredTools.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showToolsList = !showToolsList }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Herramientas MCP activas (${discoveredTools.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = StatusSuccess,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (showToolsList) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = StatusSuccess,
                    modifier = Modifier.size(18.dp)
                )
            }
            AnimatedVisibility(visible = showToolsList) {
                Text(
                    text = discoveredTools.joinToString(", ") { it.qualifiedName },
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusSuccess
                )
            }
        }

        HorizontalDivider(color = palette.border.copy(alpha = 0.45f))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showAddForm = !showAddForm }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (showAddForm) Icons.Default.ExpandLess else Icons.Default.Add,
                contentDescription = null,
                tint = palette.secondaryAccent,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (showAddForm) "Ocultar formulario" else "Agregar servidor MCP",
                style = MaterialTheme.typography.labelMedium,
                color = palette.secondaryAccent,
                modifier = Modifier.weight(1f)
            )
        }

        AnimatedVisibility(visible = showAddForm) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectablePill(
                        label = "HTTP / SSE",
                        selected = !isStdioMode,
                        selectedColor = palette.secondaryAccent,
                        selectedContainer = palette.secondaryContainer,
                        onClick = { isStdioMode = false }
                    )
                    SelectablePill(
                        label = "Local stdio (Debian)",
                        selected = isStdioMode,
                        selectedColor = palette.primaryAccent,
                        selectedContainer = palette.primaryContainer,
                        onClick = { isStdioMode = true }
                    )
                }

                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Nombre (ej: filesystem)", style = MaterialTheme.typography.labelMedium) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.secondaryAccent,
                        unfocusedBorderColor = palette.border,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = palette.secondaryAccent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                if (isStdioMode) {
                    OutlinedTextField(
                        value = commandInput,
                        onValueChange = { commandInput = it },
                        label = { Text("Comando stdio (ej: npx -y @modelcontextprotocol/...)", style = MaterialTheme.typography.labelMedium) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.primaryAccent,
                            unfocusedBorderColor = palette.border,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            cursorColor = palette.primaryAccent
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("URL endpoint (https://...)", style = MaterialTheme.typography.labelMedium) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.secondaryAccent,
                            unfocusedBorderColor = palette.border,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            cursorColor = palette.secondaryAccent
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    SecretOutlinedField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = "Bearer Token (opcional)",
                        accentColor = palette.secondaryAccent,
                        leadingIcon = Icons.Default.Key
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
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.secondaryAccent,
                            contentColor = palette.bg
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("add_mcp_server_button")
                    ) {
                        Text("Agregar MCP", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = onRefreshTools,
                        border = BorderStroke(1.dp, palette.border),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Descubrir tools", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    }
                }
            }
        }
    }
}

@Composable
private fun AddCustomProviderDialog(
    initialSpec: dev.jin.coder.ai.CustomProviderSpec? = null,
    onDismiss: () -> Unit,
    onSave: (String, String, ProviderProtocol, String, String, Boolean, Boolean, Boolean, String, String?) -> Unit
) {
    val palette = LocalOpenCodePalette.current
    val k = initialSpec?.id ?: "new"
    var name by rememberSaveable(k) { mutableStateOf(initialSpec?.name.orEmpty()) }
    var baseUrl by rememberSaveable(k) { mutableStateOf(initialSpec?.baseUrl ?: "https://") }
    var modelId by rememberSaveable(k) { mutableStateOf(initialSpec?.defaultModelId.orEmpty()) }
    var extraModelsCsv by rememberSaveable(k) { mutableStateOf(initialSpec?.additionalModels?.joinToString(", ").orEmpty()) }
    var apiKey by rememberSaveable(k) { mutableStateOf("") }
    var isAnthropic by rememberSaveable(k) { mutableStateOf(initialSpec?.protocol == ProviderProtocol.ANTHROPIC) }
    var requiresKey by rememberSaveable(k) { mutableStateOf(initialSpec?.requiresApiKey ?: true) }
    var supportsVision by rememberSaveable(k) { mutableStateOf(initialSpec?.supportsVision ?: false) }
    var supportsReasoning by rememberSaveable(k) { mutableStateOf(initialSpec?.supportsReasoningEffort ?: false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text(if (initialSpec == null) "Nuevo proveedor personalizado" else "Editar proveedor", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nombre (ej. OpenRouter, Ollama)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("URL base (ej. https://openrouter.ai/api/v1)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = modelId, onValueChange = { modelId = it }, label = { Text("ID de modelo principal") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = extraModelsCsv, onValueChange = { extraModelsCsv = it }, label = { Text("Modelos extra (separados por coma)") }, singleLine = false, maxLines = 3, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectablePill(label = "OpenAI compat.", selected = !isAnthropic, onClick = { isAnthropic = false })
                    SelectablePill(label = "Anthropic", selected = isAnthropic, onClick = { isAnthropic = true })
                }
                OutlinedTextField(value = apiKey, onValueChange = { apiKey = it }, label = { Text(if (initialSpec != null) "Nueva API Key (vacío = conservar)" else if (requiresKey) "API Key" else "API Key (opcional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Requiere API Key", color = TextSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    Switch(checked = requiresKey, onCheckedChange = { requiresKey = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Soporta visión (imágenes)", color = TextSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    Switch(checked = supportsVision, onCheckedChange = { supportsVision = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Soporta esfuerzo razonamiento", color = TextSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    Switch(checked = supportsReasoning, onCheckedChange = { supportsReasoning = it })
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && baseUrl.isNotBlank() && modelId.isNotBlank(),
                onClick = {
                    onSave(
                        name,
                        baseUrl,
                        if (isAnthropic) ProviderProtocol.ANTHROPIC else ProviderProtocol.OPENAI_COMPATIBLE,
                        modelId,
                        apiKey,
                        requiresKey,
                        supportsVision,
                        supportsReasoning,
                        extraModelsCsv,
                        initialSpec?.id
                    )
                }
            ) { Text("Guardar") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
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
    isTestingConnection: Boolean = false,
    connectionTestResult: Pair<Boolean, String>? = null,
    startExpanded: Boolean,
    githubOAuthState: GitHubOAuthUiState,
    onSelectModel: (String) -> Unit,
    onSaveConfig: (String, String) -> Unit,
    onRefresh: () -> Unit,
    onTestConnection: (String, String) -> Unit = { _, _ -> },
    onEditCustomProvider: (() -> Unit)? = null,
    onDeleteCustomProvider: (() -> Unit)? = null,
    onStartGithubOAuth: () -> Unit,
    onCancelGithubOAuth: () -> Unit
) {
    val palette = LocalOpenCodePalette.current
    var expanded by rememberSaveable(provider.id) { mutableStateOf(startExpanded) }
    var showAllModels by rememberSaveable(provider.id) { mutableStateOf(false) }
    var showCredentials by rememberSaveable(provider.id) {
        mutableStateOf(provider.requiresApiKey && savedApiKey.isBlank())
    }
    var apiKeyInput by rememberSaveable(provider.id, savedApiKey) { mutableStateOf(savedApiKey) }
    var baseUrlInput by rememberSaveable(provider.id, savedBaseUrl) { mutableStateOf(savedBaseUrl) }

    val isProviderActive = provider.id == activeProviderId
    val hasConfiguredKey = savedApiKey.isNotBlank()
    val context = LocalContext.current

    SettingsCard(
        borderColor = if (isProviderActive) palette.primaryAccent else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            isProviderActive -> palette.primaryAccent
                            hasConfiguredKey -> StatusSuccess
                            else -> palette.border
                        }
                    )
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = provider.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (provider.hasFreeModels) {
                        StatusPill(
                            text = "FREE",
                            color = FreeBadgeGreen,
                            container = FreeBadgeContainer
                        )
                    }
                    if (hasConfiguredKey) {
                        StatusPill(
                            text = "KEY",
                            color = StatusSuccess,
                            container = StatusSuccess.copy(alpha = 0.14f)
                        )
                    }
                }
                Text(
                    text = "${provider.subtitle} · ${models.size} modelo(s)",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (expanded) "Contraer proveedor" else "Expandir proveedor",
                tint = TextSecondary
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HorizontalDivider(color = palette.border.copy(alpha = 0.45f))

                if (provider.protocol == ProviderProtocol.GITHUB_COPILOT) {
                    Surface(
                        color = palette.surfaceElevated,
                        border = BorderStroke(1.dp, palette.secondaryAccent.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "GitHub Device Flow OAuth",
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.secondaryAccent
                            )
                            when (githubOAuthState) {
                                is GitHubOAuthUiState.WaitingUserCode -> {
                                    Text(
                                        text = "Código: ${githubOAuthState.challenge.userCode}",
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = palette.primaryAccent
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = {
                                                val intent = Intent(
                                                    Intent.ACTION_VIEW,
                                                    Uri.parse(githubOAuthState.challenge.verificationUri)
                                                )
                                                context.startActivity(intent)
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = palette.secondaryAccent,
                                                contentColor = palette.bg
                                            ),
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            Text("Abrir GitHub", style = MaterialTheme.typography.labelMedium)
                                        }
                                        OutlinedButton(
                                            onClick = onCancelGithubOAuth,
                                            border = BorderStroke(1.dp, palette.border),
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            Text("Cancelar", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                                        }
                                    }
                                }
                                is GitHubOAuthUiState.Authorized -> {
                                    Text(
                                        text = "Token OAuth vinculado correctamente.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StatusSuccess
                                    )
                                }
                                is GitHubOAuthUiState.Error -> {
                                    Text(
                                        text = githubOAuthState.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StatusError
                                    )
                                    Button(
                                        onClick = onStartGithubOAuth,
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text("Reintentar OAuth GitHub", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                is GitHubOAuthUiState.Idle -> {
                                    Button(
                                        onClick = onStartGithubOAuth,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = palette.secondaryAccent,
                                            contentColor = palette.bg
                                        ),
                                        shape = RoundedCornerShape(10.dp)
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
                        color = palette.primaryContainer.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, palette.primaryAccent.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Info,
                                contentDescription = null,
                                tint = palette.primaryAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Firebase AI Logic no está habilitado. Al seleccionar Gemini integrado se muestran respuestas de demostración; usa Bansos, OpenCode Zen, OpenRouter (:free) u Ollama para inferencia real.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                        }
                    }
                }

                if (provider.modelsEndpointPath != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Modelos",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onRefresh,
                            enabled = !isRefreshing,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = null,
                                tint = palette.secondaryAccent,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (isRefreshing) "Actualizando..." else "Actualizar lista",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.secondaryAccent
                            )
                        }
                    }
                }

                val visibleModels = if (showAllModels) models else models.take(16)
                visibleModels.forEach { model ->
                    val selected = isProviderActive && model.id == activeModelId
                    Surface(
                        color = if (selected) palette.primaryContainer else palette.surfaceElevated,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (selected) palette.primaryAccent else palette.border.copy(alpha = 0.6f)
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectModel(model.id) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = model.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextPrimary,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "Modelo activo",
                                            tint = palette.primaryAccent,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "${model.id} · ${model.contextWindow} ctx · ${ProviderCatalog.formatContextWindow(model.maxOutputTokens)} out",
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                StatusPill(
                                    text = model.badge,
                                    color = if (model.isFree) FreeBadgeGreen else TextSecondary,
                                    container = if (model.isFree) FreeBadgeContainer else palette.bg
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    if (model.supportsVision) {
                                        StatusPill(text = "👁 Visión", color = palette.secondaryAccent, container = palette.secondaryContainer)
                                    }
                                    if (model.supportsReasoningEffort) {
                                        StatusPill(text = "⚡ Razon.", color = palette.primaryAccent, container = palette.primaryContainer)
                                    }
                                    if (model.usesResponsesApi) {
                                        StatusPill(text = "Resp.", color = TextSecondary, container = palette.bg)
                                    }
                                }
                            }
                        }
                    }
                }

                if (models.size > 16) {
                    TextButton(
                        onClick = { showAllModels = !showAllModels },
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text(
                            text = if (showAllModels) "Mostrar menos" else "Ver todos (${models.size})",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.secondaryAccent
                        )
                    }
                }

                if (onEditCustomProvider != null || onDeleteCustomProvider != null) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        if (onEditCustomProvider != null) {
                            TextButton(onClick = onEditCustomProvider) {
                                Icon(Icons.Default.Edit, contentDescription = null, tint = palette.secondaryAccent, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Editar", color = palette.secondaryAccent, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        if (onDeleteCustomProvider != null) {
                            TextButton(onClick = onDeleteCustomProvider) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = StatusError, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Eliminar proveedor", color = StatusError, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                if (provider.protocol != ProviderProtocol.FIREBASE_PLACEHOLDER) {
                    HorizontalDivider(color = palette.border.copy(alpha = 0.45f))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showCredentials = !showCredentials }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Key,
                            contentDescription = null,
                            tint = if (hasConfiguredKey) StatusSuccess else TextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (hasConfiguredKey) "Credenciales configuradas" else "Credenciales y URL base",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (hasConfiguredKey) StatusSuccess else TextSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = if (showCredentials) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    AnimatedVisibility(visible = showCredentials) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SecretOutlinedField(
                                value = apiKeyInput,
                                onValueChange = { apiKeyInput = it },
                                label = if (provider.requiresApiKey) "API Key (${provider.name})" else "API Key (opcional)",
                                accentColor = palette.primaryAccent,
                                leadingIcon = Icons.Default.Key
                            )

                            OutlinedTextField(
                                value = baseUrlInput,
                                onValueChange = { baseUrlInput = it },
                                label = { Text("Base URL (defecto: ${provider.defaultBaseUrl})", style = MaterialTheme.typography.labelMedium) },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = palette.secondaryAccent,
                                    unfocusedBorderColor = palette.border,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary,
                                    cursorColor = palette.secondaryAccent
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )

                            if (connectionTestResult != null) {
                                val (ok, msg) = connectionTestResult
                                StatusPill(
                                    text = msg,
                                    color = if (ok) StatusSuccess else StatusError,
                                    container = (if (ok) StatusSuccess else StatusError).copy(alpha = 0.14f)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { onTestConnection(apiKeyInput, baseUrlInput) },
                                    enabled = !isTestingConnection,
                                    border = BorderStroke(1.dp, palette.secondaryAccent.copy(alpha = 0.7f)),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("test_provider_${provider.id}_button")
                                ) {
                                    Text(
                                        text = if (isTestingConnection) "Probando..." else "Probar conexión",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = palette.secondaryAccent
                                    )
                                }
                                Button(
                                    onClick = { onSaveConfig(apiKeyInput, baseUrlInput) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = palette.surfaceElevated,
                                        contentColor = TextPrimary
                                    ),
                                    border = BorderStroke(1.dp, palette.border),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Guardar", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfigBackupCard(
    onExportJson: () -> String,
    onExportEncryptedJson: (String) -> Result<String>,
    onImportJson: (String, String?) -> Unit
) {
    val palette = LocalOpenCodePalette.current
    val context = LocalContext.current
    var exportedNotice by remember { mutableStateOf(false) }
    var showEncryptExportDialog by rememberSaveable { mutableStateOf(false) }
    var encryptPassword by rememberSaveable { mutableStateOf("") }
    var encryptError by rememberSaveable { mutableStateOf<String?>(null) }
    var showImportDialog by rememberSaveable { mutableStateOf(false) }
    var importInput by rememberSaveable { mutableStateOf("") }
    var importPassword by rememberSaveable { mutableStateOf("") }

    if (showEncryptExportDialog) {
        AlertDialog(
            onDismissRequest = { showEncryptExportDialog = false; encryptPassword = ""; encryptError = null },
            containerColor = palette.surface,
            title = { Text("Exportar respaldo cifrado (con API keys)", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Cifra tus proveedores y API keys con PBKDF2-SHA256 + AES-256-GCM.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    OutlinedTextField(
                        value = encryptPassword,
                        onValueChange = { encryptPassword = it; encryptError = null },
                        singleLine = true,
                        label = { Text("Contraseña (mín. 4 caracteres)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!encryptError.isNullOrBlank()) {
                        Text(encryptError.orEmpty(), color = StatusError, style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = encryptPassword.length >= 4,
                    onClick = {
                        val res = onExportEncryptedJson(encryptPassword)
                        res.onSuccess { cipherJson ->
                            copyPlainTextToClipboard(context, cipherJson)
                            exportedNotice = true
                            encryptPassword = ""
                            showEncryptExportDialog = false
                        }.onFailure { err ->
                            encryptError = err.localizedMessage ?: "Error cifrando respaldo"
                        }
                    }
                ) { Text("Cifrar y copiar") }
            },
            dismissButton = {
                TextButton(onClick = { showEncryptExportDialog = false; encryptPassword = "" }) { Text("Cancelar") }
            }
        )
    }

    if (showImportDialog) {
        val isEncrypted = dev.jin.coder.data.SettingsCryptoBackup.isEncryptedEnvelope(importInput)
        val previewSummary = remember(importInput) {
            if (importInput.isBlank()) "" else dev.jin.coder.data.SettingsCryptoBackup.summarizeConfigJson(importInput)
        }
        AlertDialog(
            onDismissRequest = { showImportDialog = false; importPassword = "" },
            containerColor = palette.surface,
            title = { Text("Importar configuración JSON", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = importInput,
                        onValueChange = { importInput = it },
                        minLines = 4,
                        maxLines = 9,
                        label = { Text("Pega el JSON exportado (plano o cifrado)") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.primaryAccent,
                            unfocusedBorderColor = palette.border,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            cursorColor = palette.primaryAccent
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (previewSummary.isNotBlank()) {
                        Text("Vista previa: $previewSummary", style = MaterialTheme.typography.labelSmall, color = palette.secondaryAccent)
                    }
                    if (isEncrypted) {
                        OutlinedTextField(
                            value = importPassword,
                            onValueChange = { importPassword = it },
                            singleLine = true,
                            label = { Text("Contraseña para descifrar") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onImportJson(importInput, importPassword.takeIf { isEncrypted })
                        importInput = ""
                        importPassword = ""
                        showImportDialog = false
                    },
                    enabled = importInput.isNotBlank() && (!isEncrypted || importPassword.isNotBlank()),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primaryAccent,
                        contentColor = palette.bg
                    )
                ) {
                    Text("Confirmar importación")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false; importPassword = "" }) {
                    Text("Cancelar", color = TextSecondary)
                }
            }
        )
    }

    SettingsCard(modifier = Modifier.testTag("config_backup_card")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBox(
                icon = Icons.Default.Tune,
                tint = palette.primaryAccent,
                container = palette.primaryContainer
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Exportar / importar ajustes",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
                Text(
                    text = "Exportación plana sin claves, o cifrada con contraseña (PBKDF2 + AES-256-GCM) incluyendo API keys",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val json = onExportJson()
                    copyPlainTextToClipboard(context, json)
                    exportedNotice = true
                },
                border = BorderStroke(1.dp, palette.border),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = if (exportedNotice) Icons.Default.Check else Icons.Default.ContentCopy,
                    contentDescription = null,
                    tint = if (exportedNotice) StatusSuccess else palette.primaryAccent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (exportedNotice) "Copiado" else "Copiar JSON",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (exportedNotice) StatusSuccess else TextPrimary
                )
            }
            Button(
                onClick = { showImportDialog = true },
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.primaryAccent,
                    contentColor = palette.bg
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("Importar JSON", style = MaterialTheme.typography.labelMedium)
            }
        }
        TextButton(onClick = { showEncryptExportDialog = true }) {
            Text("Exportar cifrado (con API keys)...", style = MaterialTheme.typography.labelMedium, color = palette.secondaryAccent)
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
    val palette = LocalOpenCodePalette.current
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    var portInput by rememberSaveable(config.warpProxyPort) { mutableStateOf(config.warpProxyPort.toString()) }
    var countryInput by rememberSaveable(config.targetCountry) { mutableStateOf(config.targetCountry) }
    var prefixInput by rememberSaveable(config.targetPrefix) { mutableStateOf(config.targetPrefix) }
    var resumeInput by rememberSaveable(config.resumeMsg) { mutableStateOf(config.resumeMsg) }
    var probeModelInput by rememberSaveable(config.probeModel) { mutableStateOf(config.probeModel) }

    val borderColor = when {
        egressState.isRotating || egressState.isInstalling -> palette.primaryAccent
        egressState.isConnected -> StatusSuccess.copy(alpha = 0.65f)
        else -> palette.border
    }

    SettingsCard(
        borderColor = borderColor,
        modifier = Modifier.testTag("warp_rotation_card")
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBox(
                icon = Icons.Default.Public,
                tint = if (egressState.isConnected) StatusSuccess else palette.primaryAccent,
                container = if (egressState.isConnected) StatusSuccess.copy(alpha = 0.14f) else palette.primaryContainer
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Rotación FreeLimit (WARP / Egress)",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Text(
                    text = "${egressState.warpBackend.label} · ${egressState.rotationsInLast30m}/5 rotaciones (30m)",
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
            if (egressState.isConnected && !egressState.exitIp.isNullOrBlank()) {
                StatusPill(
                    text = "${egressState.exitIp} (${egressState.countryCode ?: "?"})",
                    color = FreeBadgeGreen,
                    container = FreeBadgeContainer
                )
            }
        }

        Surface(
            color = palette.surfaceElevated,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = egressState.statusMessage,
                fontFamily = JetBrainsMonoFamily,
                style = MaterialTheme.typography.labelSmall,
                color = when {
                    egressState.isConnected -> StatusSuccess
                    egressState.isRotating || egressState.isInstalling -> palette.primaryAccent
                    else -> TextSecondary
                },
                modifier = Modifier.padding(10.dp)
            )
        }

        if (egressState.isRotating || egressState.isInstalling) {
            LinearProgressIndicator(
                color = palette.primaryAccent,
                trackColor = palette.bg,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp))
            )
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            EgressMode.entries.forEach { modeOption ->
                SelectablePill(
                    label = modeOption.displayName,
                    selected = config.mode == modeOption,
                    onClick = { onSaveConfig(config.copy(mode = modeOption)) }
                )
            }
        }

        HorizontalDivider(color = palette.border.copy(alpha = 0.45f))

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SettingsToggleRow(
                icon = Icons.Default.Sync,
                title = "Auto-rotar ante FreeLimit / TLS",
                subtitle = "Rota IP y reanuda en la misma sesión",
                checked = config.autoRotateOnLimit,
                onCheckedChange = { onSaveConfig(config.copy(autoRotateOnLimit = it)) },
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp)
            )
            HorizontalDivider(color = palette.border.copy(alpha = 0.35f))
            SettingsToggleRow(
                icon = Icons.Default.Security,
                title = "Probe IP antes de reanudar",
                subtitle = "Descarta IPs quemadas antes de reenviar",
                checked = config.probeEnabled,
                onCheckedChange = { onSaveConfig(config.copy(probeEnabled = it)) },
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp)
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
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primaryAccent,
                        contentColor = palette.bg
                    ),
                    shape = RoundedCornerShape(10.dp),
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
                        contentColor = palette.bg
                    ),
                    shape = RoundedCornerShape(10.dp),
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
                border = BorderStroke(1.dp, palette.secondaryAccent.copy(alpha = 0.7f)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("warp_rotate_now_button")
            ) {
                Icon(Icons.Default.Sync, contentDescription = null, tint = palette.secondaryAccent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Rotar IP ahora", style = MaterialTheme.typography.labelMedium, color = palette.secondaryAccent)
            }

            if (egressState.isInstalled && config.mode == EgressMode.WARP) {
                OutlinedButton(
                    onClick = onInstallWarp,
                    enabled = !egressState.isInstalling && !egressState.isRotating,
                    border = BorderStroke(1.dp, palette.border),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Reinstalar usque", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                }
            }
        }

        HorizontalDivider(color = palette.border.copy(alpha = 0.45f))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showAdvanced = !showAdvanced }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Opciones avanzadas (puerto, país, prefijo, resume)",
                style = MaterialTheme.typography.labelMedium,
                color = palette.secondaryAccent,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = if (showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (showAdvanced) "Ocultar opciones WARP" else "Mostrar opciones WARP",
                tint = palette.secondaryAccent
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
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.primaryAccent,
                            unfocusedBorderColor = palette.border,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            cursorColor = palette.primaryAccent
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = countryInput,
                        onValueChange = { countryInput = it.take(4).uppercase(Locale.ROOT) },
                        label = { Text("País ISO (ej: US)", style = MaterialTheme.typography.labelSmall) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.primaryAccent,
                            unfocusedBorderColor = palette.border,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            cursorColor = palette.primaryAccent
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = prefixInput,
                    onValueChange = { prefixInput = it },
                    label = { Text("Prefijo IP objetivo (ej: 104.28.)", style = MaterialTheme.typography.labelSmall) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.primaryAccent,
                        unfocusedBorderColor = palette.border,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = palette.primaryAccent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = resumeInput,
                    onValueChange = { resumeInput = it },
                    label = { Text("Mensaje de reanudación tras corte mid-stream", style = MaterialTheme.typography.labelSmall) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.secondaryAccent,
                        unfocusedBorderColor = palette.border,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = palette.secondaryAccent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = probeModelInput,
                    onValueChange = { probeModelInput = it },
                    label = { Text("Modelo Probe opcional (ej: opencode/big-pickle)", style = MaterialTheme.typography.labelSmall) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.secondaryAccent,
                        unfocusedBorderColor = palette.border,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = palette.secondaryAccent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        onSaveConfig(
                            config.copy(
                                warpProxyPort = (portInput.toIntOrNull() ?: 40000).coerceIn(1024, 65535),
                                targetCountry = countryInput.trim().uppercase(Locale.ROOT),
                                targetPrefix = prefixInput.trim(),
                                resumeMsg = resumeInput.trim().ifBlank { "continue" },
                                probeModel = probeModelInput.trim()
                            )
                        )
                    },
                    border = BorderStroke(1.dp, palette.primaryAccent),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(
                        text = "Guardar ajustes WARP",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.primaryAccent
                    )
                }
            }
        }
    }
}

private fun formatMb(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}

@Composable
private fun ToolchainInstallerCard(
    toolchainState: ToolchainInstallState,
    persistedSelectedIds: Set<ToolchainItemId>,
    onSelectionChange: (Set<ToolchainItemId>) -> Unit,
    onInstallSelected: (Set<ToolchainItemId>) -> Unit,
    onCancel: () -> Unit,
    onRefreshStatus: () -> Unit
) {
    val palette = LocalOpenCodePalette.current
    val context = LocalContext.current
    val logScrollState = rememberScrollState()
    var selectedIds by remember(persistedSelectedIds) { mutableStateOf(persistedSelectedIds) }
    fun updateSelection(next: Set<ToolchainItemId>) {
        selectedIds = next
        onSelectionChange(next)
    }
    var showLogs by rememberSaveable { mutableStateOf(true) }

    androidx.compose.runtime.LaunchedEffect(toolchainState.logLines.size) {
        if (toolchainState.logLines.isNotEmpty()) {
            showLogs = true
            logScrollState.scrollTo(logScrollState.maxValue)
        }
    }

    val allInstalledCount = ToolchainCatalog.items.count { toolchainState.installedVersions.containsKey(it.id) }
    val statusBadge = when {
        toolchainState.isRunning -> Triple("Instalando", palette.primaryAccent, palette.primaryContainer)
        toolchainState.isInspecting -> Triple("Revisando", palette.secondaryAccent, palette.secondaryContainer)
        toolchainState.isError -> Triple("Con errores", StatusError, StatusError.copy(alpha = 0.14f))
        allInstalledCount == ToolchainCatalog.items.size -> Triple("Completa", StatusSuccess, StatusSuccess.copy(alpha = 0.14f))
        allInstalledCount > 0 -> Triple("$allInstalledCount/${ToolchainCatalog.items.size}", StatusSuccess, StatusSuccess.copy(alpha = 0.14f))
        else -> Triple("Pendiente", StatusWarning, StatusWarning.copy(alpha = 0.14f))
    }

    SettingsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBox(
                icon = Icons.Default.Build,
                tint = palette.primaryAccent,
                container = palette.primaryContainer
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Toolchain de proyectos",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Text(
                    text = "Selecciona las herramientas a instalar o actualizar (Node usa la última LTS oficial).",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            StatusPill(
                text = statusBadge.first,
                color = statusBadge.second,
                container = statusBadge.third
            )
        }

        // Quick actions row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = { updateSelection(ToolchainCatalog.allIds) },
                enabled = !toolchainState.isRunning,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text("Todas", style = MaterialTheme.typography.labelSmall, color = palette.primaryAccent)
            }
            TextButton(
                onClick = { updateSelection(ToolchainCatalog.defaultSelectedIds) },
                enabled = !toolchainState.isRunning,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text("Esenciales", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
            TextButton(
                onClick = { updateSelection(emptySet()) },
                enabled = !toolchainState.isRunning,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text("Ninguna", style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
            Spacer(Modifier.weight(1f))
            IconButton(
                onClick = onRefreshStatus,
                enabled = !toolchainState.isRunning && !toolchainState.isInspecting,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Comprobar herramientas instaladas",
                    tint = TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // Checkboxes for every tool
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolchainCatalog.items.forEach { spec ->
                val checked = spec.id in selectedIds
                val installedVer = toolchainState.installedVersions[spec.id]
                val failed = spec.id in toolchainState.failedTools
                Surface(
                    color = if (checked) palette.surfaceElevated else palette.bg.copy(alpha = 0.55f),
                    border = BorderStroke(
                        1.dp,
                        when {
                            failed -> StatusError.copy(alpha = 0.55f)
                            checked -> palette.primaryAccent.copy(alpha = 0.45f)
                            else -> palette.border.copy(alpha = 0.6f)
                        }
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !toolchainState.isRunning) {
                                updateSelection(if (checked) selectedIds - spec.id else selectedIds + spec.id)
                            }
                            .padding(end = 10.dp, top = 2.dp, bottom = 2.dp)
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { isChecked ->
                                if (!toolchainState.isRunning) {
                                    updateSelection(if (isChecked) selectedIds + spec.id else selectedIds - spec.id)
                                }
                            },
                            enabled = !toolchainState.isRunning,
                            colors = CheckboxDefaults.colors(
                                checkedColor = palette.primaryAccent,
                                checkmarkColor = palette.bg,
                                uncheckedColor = TextMuted
                            )
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = spec.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextPrimary,
                                    maxLines = 1
                                )
                                if (installedVer != null) {
                                    StatusPill(
                                        text = if (installedVer == "OK") "Lista" else installedVer,
                                        color = StatusSuccess,
                                        container = StatusSuccess.copy(alpha = 0.14f)
                                    )
                                } else if (failed) {
                                    StatusPill(
                                        text = "Error",
                                        color = StatusError,
                                        container = StatusError.copy(alpha = 0.14f)
                                    )
                                }
                            }
                            Text(
                                text = spec.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = spec.sizeHint,
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                }
            }
        }

        // Primary install / cancel / retry action buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (toolchainState.isRunning) {
                OutlinedButton(
                    onClick = onCancel,
                    border = BorderStroke(1.dp, StatusError.copy(alpha = 0.7f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cancel_toolchain_button")
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = null,
                        tint = StatusError,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Cancelar instalación",
                        style = MaterialTheme.typography.labelMedium,
                        color = StatusError
                    )
                }
            } else {
                Button(
                    onClick = { onInstallSelected(selectedIds) },
                    enabled = selectedIds.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primaryAccent,
                        contentColor = palette.bg
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("install_toolchain_button")
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Instalar Toolchain (${selectedIds.size})",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }

                if (toolchainState.failedTools.isNotEmpty()) {
                    OutlinedButton(
                        onClick = {
                            updateSelection(toolchainState.failedTools)
                            onInstallSelected(toolchainState.failedTools)
                        },
                        border = BorderStroke(1.dp, StatusError.copy(alpha = 0.7f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            "Reintentar (${toolchainState.failedTools.size})",
                            style = MaterialTheme.typography.labelMedium,
                            color = StatusError,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Live progress & log card
        if (toolchainState.isRunning || toolchainState.logLines.isNotEmpty() || toolchainState.summaryMessage != null) {
            Surface(
                color = palette.bg,
                border = BorderStroke(
                    1.dp,
                    when {
                        toolchainState.isError && !toolchainState.isRunning -> StatusError.copy(alpha = 0.5f)
                        !toolchainState.isRunning && toolchainState.summaryMessage != null -> StatusSuccess.copy(alpha = 0.5f)
                        else -> palette.border
                    }
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (!toolchainState.isRunning && toolchainState.summaryMessage != null) {
                            Icon(
                                imageVector = if (toolchainState.isError) Icons.Default.Close else Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = if (toolchainState.isError) StatusError else StatusSuccess,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            text = toolchainState.currentStepLabel.ifBlank {
                                toolchainState.summaryMessage ?: "Progreso"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = when {
                                toolchainState.isError && !toolchainState.isRunning -> StatusError
                                !toolchainState.isRunning && toolchainState.summaryMessage != null -> StatusSuccess
                                else -> TextPrimary
                            },
                            modifier = Modifier.weight(1f)
                        )
                        if (toolchainState.totalSteps > 0) {
                            Text(
                                text = "${(toolchainState.progress.coerceIn(0f, 1f) * 100).toInt()}%",
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.secondaryAccent
                            )
                        }
                    }

                    if (toolchainState.isRunning) {
                        if (toolchainState.totalSteps > 0 && toolchainState.progress > 0f) {
                            LinearProgressIndicator(
                                progress = { toolchainState.progress.coerceIn(0f, 1f) },
                                color = palette.primaryAccent,
                                trackColor = palette.surfaceElevated,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            LinearProgressIndicator(
                                color = palette.primaryAccent,
                                trackColor = palette.surfaceElevated,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    toolchainState.summaryMessage?.let { summary ->
                        if (!toolchainState.isRunning && summary != toolchainState.currentStepLabel) {
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (toolchainState.isError) StatusError else StatusSuccess
                            )
                        }
                    }

                    if (toolchainState.stepStatuses.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ToolchainCatalog.items.forEach { sp ->
                                val st = toolchainState.stepStatuses[sp.id] ?: return@forEach
                                val (sym, col) = when (st) {
                                    "ok" -> "✓" to StatusSuccess
                                    "error" -> "✗" to StatusError
                                    "running" -> "…" to palette.primaryAccent
                                    else -> "·" to TextMuted
                                }
                                StatusPill(
                                    text = "$sym ${sp.id.id}",
                                    color = col,
                                    container = col.copy(alpha = 0.14f)
                                )
                            }
                        }
                    }

                    if (toolchainState.logLines.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Salida en vivo (${toolchainState.logLines.size} líneas)",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { showLogs = !showLogs }
                            )
                            IconButton(
                                onClick = {
                                    copyPlainTextToClipboard(
                                        context,
                                        toolchainState.logLines.joinToString("\n")
                                    )
                                },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Copiar log",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            IconButton(
                                onClick = { showLogs = !showLogs },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(
                                    imageVector = if (showLogs) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null,
                                    tint = TextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        if (showLogs) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 100.dp, max = 210.dp)
                                    .background(palette.sidebar, RoundedCornerShape(8.dp))
                                    .padding(8.dp)
                                    .verticalScroll(logScrollState)
                            ) {
                                Text(
                                    text = toolchainState.logLines.joinToString("\n"),
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DebianCacheCleanCard(
    diskUsageText: String?,
    onMeasure: () -> Unit,
    onClean: () -> Unit
) {
    val palette = LocalOpenCodePalette.current
    var showConfirm by rememberSaveable { mutableStateOf(false) }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            containerColor = palette.surface,
            title = { Text("Limpiar caché de Debian", color = TextPrimary) },
            text = {
                Text(
                    "Se eliminarán los índices/paquetes cacheados de apt, npm y pip. Tus proyectos en /root/workspace y herramientas instaladas NO se borran.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text("Cancelar", color = TextSecondary) }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirm = false
                        onClean()
                    }
                ) {
                    Text("Limpiar caché", color = palette.primaryAccent)
                }
            }
        )
    }

    SettingsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBox(
                icon = Icons.Default.DeleteOutline,
                tint = palette.secondaryAccent,
                container = palette.secondaryContainer
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Espacio y limpieza de caché", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text("Mide el disco y limpia cachés de apt, npm y pip sin tocar tus proyectos.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
        if (!diskUsageText.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.sidebar, RoundedCornerShape(8.dp))
                    .padding(8.dp)
            ) {
                Text(
                    text = diskUsageText,
                    fontFamily = JetBrainsMonoFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onMeasure,
                border = BorderStroke(1.dp, palette.border),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("Medir espacio", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
            }
            Button(
                onClick = { showConfirm = true },
                colors = ButtonDefaults.buttonColors(containerColor = palette.secondaryAccent, contentColor = palette.bg),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("Limpiar caché", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
