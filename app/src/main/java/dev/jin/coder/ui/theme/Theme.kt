package dev.jin.coder.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class OpenCodeThemePreset(
    val displayName: String,
    val isAmoled: Boolean = false
) {
    OBSIDIAN("Obsidian"),
    TOKYO_NIGHT("Tokyo Night"),
    CATPPUCCIN_MOCHA("Catppuccin"),
    GRUVBOX_DARK("Gruvbox"),
    NORD("Nord"),
    DRACULA("Dracula"),
    ROSE_PINE("Rosé Pine"),
    AMOLED_MONO("AMOLED Mono", isAmoled = true),
    AMOLED_CYAN("AMOLED Cian", isAmoled = true),
    AMOLED_EMERALD("AMOLED Matrix", isAmoled = true),
    AMOLED_AMBER("AMOLED Ámbar", isAmoled = true),
    AMOLED_CRIMSON("AMOLED Carmesí", isAmoled = true),
    AMOLED_VIOLET("AMOLED Violeta", isAmoled = true),
    AMOLED_LIME("AMOLED Lima", isAmoled = true),
    CUSTOM("Personalizado")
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

private val DraculaPalette = OpenCodePalette(
    bg = Color(0xFF1E1F29),
    sidebar = Color(0xFF171820),
    surface = Color(0xFF262836),
    surfaceElevated = Color(0xFF313447),
    border = Color(0xFF44475A),
    primaryAccent = Color(0xFFBD93F9),
    primaryContainer = Color(0xFF2E2442),
    secondaryAccent = Color(0xFFFF79C6),
    secondaryContainer = Color(0xFF3D1F34)
)

private val RosePinePalette = OpenCodePalette(
    bg = Color(0xFF191724),
    sidebar = Color(0xFF14121D),
    surface = Color(0xFF211E2E),
    surfaceElevated = Color(0xFF2B273B),
    border = Color(0xFF403D52),
    primaryAccent = Color(0xFFEBBCBA),
    primaryContainer = Color(0xFF3B282E),
    secondaryAccent = Color(0xFF9CCFD8),
    secondaryContainer = Color(0xFF1E3138)
)

private val AmoledMonoPalette = OpenCodePalette(
    bg = Color.Black,
    sidebar = Color.Black,
    surface = Color(0xFF0A0A0A),
    surfaceElevated = Color(0xFF141414),
    border = Color(0xFF2E2E2E),
    primaryAccent = Color.White,
    primaryContainer = Color(0xFF1F1F1F),
    secondaryAccent = Color(0xFFB3B3B3),
    secondaryContainer = Color(0xFF1A1A1A)
)

private val AmoledCyanPalette = OpenCodePalette(
    bg = Color.Black,
    sidebar = Color.Black,
    surface = Color(0xFF050B0E),
    surfaceElevated = Color(0xFF0C161C),
    border = Color(0xFF1F3B4A),
    primaryAccent = Color(0xFF00E5FF),
    primaryContainer = Color(0xFF082930),
    secondaryAccent = Color(0xFF59A6FF),
    secondaryContainer = Color(0xFF0A1E33)
)

private val AmoledEmeraldPalette = OpenCodePalette(
    bg = Color.Black,
    sidebar = Color.Black,
    surface = Color(0xFF040C07),
    surfaceElevated = Color(0xFF0A1A11),
    border = Color(0xFF1B3D29),
    primaryAccent = Color(0xFF00E676),
    primaryContainer = Color(0xFF082B19),
    secondaryAccent = Color(0xFF26C6DA),
    secondaryContainer = Color(0xFF072226)
)

private val AmoledAmberPalette = OpenCodePalette(
    bg = Color.Black,
    sidebar = Color.Black,
    surface = Color(0xFF0C0802),
    surfaceElevated = Color(0xFF171105),
    border = Color(0xFF3E2D0F),
    primaryAccent = Color(0xFFFFB300),
    primaryContainer = Color(0xFF2B1E04),
    secondaryAccent = Color(0xFFFF7043),
    secondaryContainer = Color(0xFF2D140B)
)

private val AmoledCrimsonPalette = OpenCodePalette(
    bg = Color.Black,
    sidebar = Color.Black,
    surface = Color(0xFF0E0507),
    surfaceElevated = Color(0xFF1A0A0E),
    border = Color(0xFF4E1B27),
    primaryAccent = Color(0xFFFF5C77),
    primaryContainer = Color(0xFF330D16),
    secondaryAccent = Color(0xFFFF9E80),
    secondaryContainer = Color(0xFF2E1711)
)

private val AmoledVioletPalette = OpenCodePalette(
    bg = Color.Black,
    sidebar = Color.Black,
    surface = Color(0xFF09050F),
    surfaceElevated = Color(0xFF140C21),
    border = Color(0xFF3E245E),
    primaryAccent = Color(0xFFC78BFF),
    primaryContainer = Color(0xFF251238),
    secondaryAccent = Color(0xFFFF77C8),
    secondaryContainer = Color(0xFF2E1025)
)

private val AmoledLimePalette = OpenCodePalette(
    bg = Color.Black,
    sidebar = Color.Black,
    surface = Color(0xFF080B02),
    surfaceElevated = Color(0xFF121805),
    border = Color(0xFF303E0D),
    primaryAccent = Color(0xFFC6FF00),
    primaryContainer = Color(0xFF202B04),
    secondaryAccent = Color(0xFF00E5FF),
    secondaryContainer = Color(0xFF06262C)
)

val LocalOpenCodePalette = staticCompositionLocalOf { ObsidianPalette }
val LocalAmoledHighContrast = staticCompositionLocalOf { false }
val LocalTerminalFollowsTheme = staticCompositionLocalOf { false }

fun isAmoledPreset(presetId: String): Boolean {
    return runCatching { OpenCodeThemePreset.valueOf(presetId).isAmoled }.getOrDefault(false)
}

fun parseHexColorOrFallback(hex: String, fallback: Color): Color {
    return runCatching { Color(android.graphics.Color.parseColor(hex.trim())) }.getOrDefault(fallback)
}

fun paletteFromCustomSpec(spec: dev.jin.coder.data.CustomThemeSpec?): OpenCodePalette {
    val s = spec ?: dev.jin.coder.data.CustomThemeSpec()
    val bg = parseHexColorOrFallback(s.bgHex, ObsidianBg)
    val surface = parseHexColorOrFallback(s.surfaceHex, ObsidianSurface)
    val elevated = parseHexColorOrFallback(s.surfaceElevatedHex, ObsidianSurfaceElevated)
    val border = parseHexColorOrFallback(s.borderHex, ObsidianBorder)
    val primary = parseHexColorOrFallback(s.primaryAccentHex, OpenCodeAmber)
    val secondary = parseHexColorOrFallback(s.secondaryAccentHex, OpenCodePlanBlue)
    return OpenCodePalette(
        bg = bg,
        sidebar = Color(
            red = (bg.red * 0.85f).coerceIn(0f, 1f),
            green = (bg.green * 0.85f).coerceIn(0f, 1f),
            blue = (bg.blue * 0.85f).coerceIn(0f, 1f),
            alpha = 1f
        ),
        surface = surface,
        surfaceElevated = elevated,
        border = border,
        primaryAccent = primary,
        primaryContainer = primary.copy(alpha = 0.18f),
        secondaryAccent = secondary,
        secondaryContainer = secondary.copy(alpha = 0.18f)
    )
}

fun paletteForPreset(
    presetId: String,
    customThemeSpec: dev.jin.coder.data.CustomThemeSpec? = null
): OpenCodePalette {
    return when (runCatching { OpenCodeThemePreset.valueOf(presetId) }.getOrDefault(OpenCodeThemePreset.OBSIDIAN)) {
        OpenCodeThemePreset.OBSIDIAN -> ObsidianPalette
        OpenCodeThemePreset.TOKYO_NIGHT -> TokyoNightPalette
        OpenCodeThemePreset.CATPPUCCIN_MOCHA -> CatppuccinPalette
        OpenCodeThemePreset.GRUVBOX_DARK -> GruvboxPalette
        OpenCodeThemePreset.NORD -> NordPalette
        OpenCodeThemePreset.DRACULA -> DraculaPalette
        OpenCodeThemePreset.ROSE_PINE -> RosePinePalette
        OpenCodeThemePreset.AMOLED_MONO -> AmoledMonoPalette
        OpenCodeThemePreset.AMOLED_CYAN -> AmoledCyanPalette
        OpenCodeThemePreset.AMOLED_EMERALD -> AmoledEmeraldPalette
        OpenCodeThemePreset.AMOLED_AMBER -> AmoledAmberPalette
        OpenCodeThemePreset.AMOLED_CRIMSON -> AmoledCrimsonPalette
        OpenCodeThemePreset.AMOLED_VIOLET -> AmoledVioletPalette
        OpenCodeThemePreset.AMOLED_LIME -> AmoledLimePalette
        OpenCodeThemePreset.CUSTOM -> paletteFromCustomSpec(customThemeSpec)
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
    amoledHighContrast: Boolean = false,
    terminalFollowsTheme: Boolean = false,
    customThemeSpec: dev.jin.coder.data.CustomThemeSpec? = null,
    content: @Composable () -> Unit
) {
    val palette = paletteForPreset(themePresetId, customThemeSpec)
    val boostContrast = amoledHighContrast && isAmoledPreset(themePresetId)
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
        onSurfaceVariant = if (boostContrast) Color(0xFFD5DAE2) else TextSecondary,
        surfaceContainerLowest = palette.bg,
        surfaceContainerLow = palette.sidebar,
        surfaceContainer = palette.surface,
        surfaceContainerHigh = palette.surfaceElevated,
        surfaceContainerHighest = palette.surfaceElevated,
        outline = palette.border,
        outlineVariant = palette.border.copy(alpha = if (boostContrast) 0.85f else 0.55f),
        error = StatusError,
        onError = TextPrimary
    )
    CompositionLocalProvider(
        LocalOpenCodePalette provides palette,
        LocalAmoledHighContrast provides boostContrast,
        LocalTerminalFollowsTheme provides terminalFollowsTheme
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = OpenCodeTypography,
            shapes = OpenCodeShapes,
            content = content
        )
    }
}
