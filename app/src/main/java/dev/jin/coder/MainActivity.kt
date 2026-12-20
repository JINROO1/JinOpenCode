package dev.jin.coder

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.jin.coder.ui.OpenCodeViewModel
import dev.jin.coder.ui.WorkspaceTab
import dev.jin.coder.ui.screens.OpenCodeWorkspaceShell
import dev.jin.coder.ui.theme.LocalOpenCodePalette
import dev.jin.coder.ui.theme.OpenCodeTheme
import dev.jin.coder.ui.theme.TextPrimary
import dev.jin.coder.ui.theme.TextSecondary

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dev.jin.coder.util.LocalCrashReporter.install(this)
        val shortcutAction = intent?.getStringExtra("jincoder_shortcut")
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            val openCodeViewModel: OpenCodeViewModel = viewModel()
            val settings by openCodeViewModel.providerSettings.collectAsStateWithLifecycle()
            val isGenerating by openCodeViewModel.isGenerating.collectAsStateWithLifecycle()
            val debianState by openCodeViewModel.debianState.collectAsStateWithLifecycle()
            val toolchainState by openCodeViewModel.toolchainState.collectAsStateWithLifecycle()
            val hasLongTask = isGenerating ||
                toolchainState.isRunning ||
                debianState is dev.jin.coder.proot.DebianInstallState.Downloading ||
                debianState is dev.jin.coder.proot.DebianInstallState.Extracting
            androidx.compose.runtime.DisposableEffect(settings.keepScreenOnDuringTasks, hasLongTask) {
                val shouldKeepOn = settings.keepScreenOnDuringTasks && hasLongTask
                if (shouldKeepOn) {
                    window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                onDispose {
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
            var unlocked by rememberSaveable { mutableStateOf(false) }

            val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            val canUseDeviceAuth = keyguardManager?.isDeviceSecure == true
            val authLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) { result ->
                if (result.resultCode == Activity.RESULT_OK) {
                    unlocked = true
                }
            }

            LaunchedEffect(shortcutAction) {
                when (shortcutAction) {
                    "terminal" -> openCodeViewModel.selectTab(WorkspaceTab.TERMINAL)
                    "new_project" -> openCodeViewModel.returnToProjectHub()
                    "last_session" -> openCodeViewModel.selectTab(WorkspaceTab.AGENT)
                }
            }

            OpenCodeTheme(
                themePresetId = settings.themePresetId,
                amoledHighContrast = settings.amoledHighContrastText,
                terminalFollowsTheme = settings.terminalFollowsTheme,
                customThemeSpec = settings.customThemeSpec
            ) {
                if (settings.biometricLockEnabled && canUseDeviceAuth && !unlocked) {
                    val palette = LocalOpenCodePalette.current
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(palette.bg)
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("JinCoder bloqueado", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                        Spacer(Modifier.height(8.dp))
                        Text("Verifica tu identidad para continuar.", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                        Spacer(Modifier.height(20.dp))
                        Button(onClick = {
                            @Suppress("DEPRECATION")
                            val authIntent = keyguardManager?.createConfirmDeviceCredentialIntent("Desbloquear JinCoder", "Usa biometría o PIN del dispositivo")
                            if (authIntent != null) authLauncher.launch(authIntent) else unlocked = true
                        }) { Text("Desbloquear") }
                    }
                } else {
                    OpenCodeWorkspaceShell(viewModel = openCodeViewModel)
                }
            }
        }
    }
}
