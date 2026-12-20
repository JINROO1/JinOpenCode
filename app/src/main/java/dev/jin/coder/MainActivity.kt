package dev.jin.coder

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.jin.coder.ui.OpenCodeViewModel
import dev.jin.coder.ui.screens.OpenCodeWorkspaceShell
import dev.jin.coder.ui.theme.OpenCodeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dev.jin.coder.util.LocalCrashReporter.install(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            val openCodeViewModel: OpenCodeViewModel = viewModel()
            val settings by openCodeViewModel.providerSettings.collectAsStateWithLifecycle()
            OpenCodeTheme(
                themePresetId = settings.themePresetId,
                amoledHighContrast = settings.amoledHighContrastText,
                terminalFollowsTheme = settings.terminalFollowsTheme
            ) {
                OpenCodeWorkspaceShell(viewModel = openCodeViewModel)
            }
        }
    }
}
