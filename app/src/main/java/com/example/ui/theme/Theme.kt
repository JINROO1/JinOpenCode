package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class OpenCodeThemePreset(val displayName: String) {
    OBSIDIAN("Obsidian"),
    TOKYO_NIGHT("Tokyo Night"),
    CATPPUCCIN_MOCHA("Catppuccin"),
    GRUVBOX_DARK("Gruvbox"),
    NORD("Nord")
}

data class OpenCodePalette(
    val bg: Color,
    val sidebar: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val border: Color,
    val primaryAccent: Color,
    val primaryContainer: Color,
    val secondaryAccent: Color,
    val secondaryContainer: Color
)

private val ObsidianPalette = OpenCodePalette(
    bg = ObsidianBg,
    sidebar = ObsidianSidebar,
    surface = ObsidianSurface,
    surfaceElevated = ObsidianSurfaceElevated,
    border = ObsidianBorder,
    primaryAccent = OpenCodeAmber,
    primaryContainer = OpenCodeAmberContainer,
    secondaryAccent = OpenCodePlanBlue,
    secondaryContainer = OpenCodePlanContainer
)

private val TokyoNightPalette = OpenCodePalette(
    bg = Color(0xFF1A1B26),
    sidebar = Color(0xFF16161E),
    surface = Color(0xFF24283B),
    surfaceElevated = Color(0xFF292E42),
    border = Color(0xFF3B4261),
    primaryAccent = Color(0xFF7AA2F7),
    primaryContainer = Color(0xFF1E2A4A),
    secondaryAccent = Color(0xFFBB9AF7),
    secondaryContainer = Color(0xFF2B2344)
)

private val CatppuccinPalette = OpenCodePalette(
    bg = Color(0xFF1E1E2E),
    sidebar = Color(0xFF181825),
    surface = Color(0xFF26263A),
    surfaceElevated = Color(0xFF313244),
    border = Color(0xFF45475A),
    primaryAccent = Color(0xFFFAB387),
    primaryContainer = Color(0xFF3A2822),
    secondaryAccent = Color(0xFF89B4FA),
    secondaryContainer = Color(0xFF1E2C47)
)

private val GruvboxPalette = OpenCodePalette(
    bg = Color(0xFF1D2021),
    sidebar = Color(0xFF17191A),
    surface = Color(0xFF282828),
    surfaceElevated = Color(0xFF3C3836),
    border = Color(0xFF504945),
    primaryAccent = Color(0xFFFE8019),
    primaryContainer = Color(0xFF3B2412),
    secondaryAccent = Color(0xFF83A598),
    secondaryContainer = Color(0xFF1E2E2B)
)

private val NordPalette = OpenCodePalette(
    bg = Color(0xFF242933),
    sidebar = Color(0xFF1E222A),
    surface = Color(0xFF2E3440),
    surfaceElevated = Color(0xFF3B4252),
    border = Color(0xFF4C566A),
    primaryAccent = Color(0xFF88C0D0),
    primaryContainer = Color(0xFF1F333D),
    secondaryAccent = Color(0xFFA3BE8C),
    secondaryContainer = Color(0xFF263324)
)

val LocalOpenCodePalette = staticCompositionLocalOf { ObsidianPalette }

fun paletteForPreset(presetId: String): OpenCodePalette {
    return when (runCatching { OpenCodeThemePreset.valueOf(presetId) }.getOrDefault(OpenCodeThemePreset.OBSIDIAN)) {
        OpenCodeThemePreset.OBSIDIAN -> ObsidianPalette
        OpenCodeThemePreset.TOKYO_NIGHT -> TokyoNightPalette
        OpenCodeThemePreset.CATPPUCCIN_MOCHA -> CatppuccinPalette
        OpenCodeThemePreset.GRUVBOX_DARK -> GruvboxPalette
        OpenCodeThemePreset.NORD -> NordPalette
    }
}

val OpenCodeShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp)
)

@Composable
fun OpenCodeTheme(
    themePresetId: String = "OBSIDIAN",
    content: @Composable () -> Unit
) {
    val palette = paletteForPreset(themePresetId)
    val scheme = darkColorScheme(
        primary = palette.primaryAccent,
        onPrimary = palette.bg,
        primaryContainer = palette.primaryContainer,
        onPrimaryContainer = palette.primaryAccent,
        secondary = palette.secondaryAccent,
        onSecondary = palette.bg,
        secondaryContainer = palette.secondaryContainer,
        onSecondaryContainer = palette.secondaryAccent,
        tertiary = OpenCodePurple,
        onTertiary = palette.bg,
        background = palette.bg,
        onBackground = TextPrimary,
        surface = palette.surface,
        onSurface = TextPrimary,
        surfaceVariant = palette.surfaceElevated,
        onSurfaceVariant = TextSecondary,
        surfaceContainerLowest = palette.bg,
        surfaceContainerLow = palette.sidebar,
        surfaceContainer = palette.surface,
        surfaceContainerHigh = palette.surfaceElevated,
        surfaceContainerHighest = ObsidianSurfaceHighlight,
        outline = palette.border,
        outlineVariant = ObsidianBorderSubtle,
        error = StatusError,
        onError = TextPrimary
    )
    CompositionLocalProvider(LocalOpenCodePalette provides palette) {
        MaterialTheme(
            colorScheme = scheme,
            typography = OpenCodeTypography,
            shapes = OpenCodeShapes,
            content = content
        )
    }
}
