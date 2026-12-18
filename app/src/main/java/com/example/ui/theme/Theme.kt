package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.model.AppThemeId
import com.example.model.HomeTimedEventHighlight
import com.example.model.ThemeMode
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@Immutable
data class LinkPlanColors(
    val calendarAccent: Color,
    val onCalendarAccent: Color,
    val calendarContainer: Color,
    val taskAccent: Color,
    val onTaskAccent: Color,
    val taskContainer: Color,
    val noteAccent: Color,
    val onNoteAccent: Color,
    val noteContainer: Color,
    val mapAccent: Color,
    val onMapAccent: Color,
    val mapContainer: Color,
    val gwsSynced: Color,
    val gwsSyncedContainer: Color,
    val timelineEvenBand: Color,
    val timelineOddBand: Color,
    val noteIvory: Color,
    val noteAmber: Color,
    val noteTeal: Color,
    val noteIndigo: Color,
    val noteCoral: Color
) {
    fun eventChipPalette(colorKey: String): Pair<Color, Color> = when (colorKey.uppercase()) {
        "EMERALD" -> taskAccent to onTaskAccent
        "OCHRE" -> noteAccent to onNoteAccent
        "TERRACOTTA" -> mapAccent to onMapAccent
        else -> calendarAccent to onCalendarAccent
    }

    fun eventBlockPalette(colorKey: String): Pair<Color, Color> = when (colorKey.uppercase()) {
        "EMERALD" -> taskContainer to taskAccent
        "OCHRE" -> noteContainer to noteAccent
        "TERRACOTTA" -> mapContainer to mapAccent
        else -> calendarContainer to calendarAccent
    }
}

@Immutable
data class ThemeSwatchPreview(
    val themeId: AppThemeId,
    val background: Color,
    val surface: Color,
    val primary: Color,
    val secondary: Color,
    val ink: Color
)

// Semantic palettes — Light & Dark
private val PaperLightSemantic = LinkPlanColors(
    calendarAccent = PaperLightCalendarAccent,
    onCalendarAccent = PureWhite,
    calendarContainer = PaperLightCalendarContainer,
    taskAccent = PaperLightTaskAccent,
    onTaskAccent = PureWhite,
    taskContainer = PaperLightTaskContainer,
    noteAccent = PaperLightNoteAccent,
    onNoteAccent = PureWhite,
    noteContainer = PaperLightNoteContainer,
    mapAccent = PaperLightMapAccent,
    onMapAccent = PureWhite,
    mapContainer = PaperLightMapContainer,
    gwsSynced = PaperLightTaskAccent,
    gwsSyncedContainer = PaperLightTaskContainer,
    timelineEvenBand = Color(0xFFF4F2EC),
    timelineOddBand = PaperLightBg,
    noteIvory = NoteTintIvoryLight,
    noteAmber = NoteTintAmberLight,
    noteTeal = NoteTintTealLight,
    noteIndigo = NoteTintIndigoLight,
    noteCoral = NoteTintCoralLight
)

private val PaperDarkSemantic = LinkPlanColors(
    calendarAccent = PaperDarkCalendarAccent,
    onCalendarAccent = PaperDarkOnPrimary,
    calendarContainer = PaperDarkCalendarContainer,
    taskAccent = PaperDarkTaskAccent,
    onTaskAccent = Color(0xFF04261D),
    taskContainer = PaperDarkTaskContainer,
    noteAccent = PaperDarkNoteAccent,
    onNoteAccent = Color(0xFF2B1A03),
    noteContainer = PaperDarkNoteContainer,
    mapAccent = PaperDarkMapAccent,
    onMapAccent = Color(0xFF330C07),
    mapContainer = PaperDarkMapContainer,
    gwsSynced = PaperDarkTaskAccent,
    gwsSyncedContainer = PaperDarkTaskContainer,
    timelineEvenBand = Color(0xFF151922),
    timelineOddBand = PaperDarkBg,
    noteIvory = NoteTintIvoryDark,
    noteAmber = NoteTintAmberDark,
    noteTeal = NoteTintTealDark,
    noteIndigo = NoteTintIndigoDark,
    noteCoral = NoteTintCoralDark
)

private val ForestLightSemantic = LinkPlanColors(
    calendarAccent = ForestLightCalendarAccent,
    onCalendarAccent = PureWhite,
    calendarContainer = ForestLightCalendarContainer,
    taskAccent = ForestLightTaskAccent,
    onTaskAccent = PureWhite,
    taskContainer = ForestLightTaskContainer,
    noteAccent = ForestLightNoteAccent,
    onNoteAccent = PureWhite,
    noteContainer = ForestLightNoteContainer,
    mapAccent = ForestLightMapAccent,
    onMapAccent = PureWhite,
    mapContainer = ForestLightMapContainer,
    gwsSynced = ForestLightCalendarAccent,
    gwsSyncedContainer = ForestLightCalendarContainer,
    timelineEvenBand = Color(0xFFECF2EC),
    timelineOddBand = ForestLightBg,
    noteIvory = Color(0xFFFBFCFB),
    noteAmber = Color(0xFFF6EEDB),
    noteTeal = Color(0xFFE2F1EC),
    noteIndigo = Color(0xFFE3EEF4),
    noteCoral = Color(0xFFF8E7E3)
)

private val ForestDarkSemantic = LinkPlanColors(
    calendarAccent = ForestDarkCalendarAccent,
    onCalendarAccent = ForestDarkOnPrimary,
    calendarContainer = ForestDarkCalendarContainer,
    taskAccent = ForestDarkTaskAccent,
    onTaskAccent = Color(0xFF05242E),
    taskContainer = ForestDarkTaskContainer,
    noteAccent = ForestDarkNoteAccent,
    onNoteAccent = Color(0xFF291B04),
    noteContainer = ForestDarkNoteContainer,
    mapAccent = ForestDarkMapAccent,
    onMapAccent = Color(0xFF340D07),
    mapContainer = ForestDarkMapContainer,
    gwsSynced = ForestDarkCalendarAccent,
    gwsSyncedContainer = ForestDarkCalendarContainer,
    timelineEvenBand = Color(0xFF131D19),
    timelineOddBand = ForestDarkBg,
    noteIvory = Color(0xFF16211C),
    noteAmber = Color(0xFF282316),
    noteTeal = Color(0xFF122823),
    noteIndigo = Color(0xFF16242C),
    noteCoral = Color(0xFF2B1C19)
)

private val TerraLightSemantic = LinkPlanColors(
    calendarAccent = TerraLightCalendarAccent,
    onCalendarAccent = PureWhite,
    calendarContainer = TerraLightCalendarContainer,
    taskAccent = TerraLightTaskAccent,
    onTaskAccent = PureWhite,
    taskContainer = TerraLightTaskContainer,
    noteAccent = TerraLightNoteAccent,
    onNoteAccent = PureWhite,
    noteContainer = TerraLightNoteContainer,
    mapAccent = TerraLightMapAccent,
    onMapAccent = PureWhite,
    mapContainer = TerraLightMapContainer,
    gwsSynced = TerraLightTaskAccent,
    gwsSyncedContainer = TerraLightTaskContainer,
    timelineEvenBand = Color(0xFFF4EAE0),
    timelineOddBand = TerraLightBg,
    noteIvory = Color(0xFFFFFCF9),
    noteAmber = Color(0xFFF9EED7),
    noteTeal = Color(0xFFE3F2EC),
    noteIndigo = Color(0xFFE6EDF8),
    noteCoral = Color(0xFFFAE6DF)
)

private val TerraDarkSemantic = LinkPlanColors(
    calendarAccent = TerraDarkCalendarAccent,
    onCalendarAccent = TerraDarkOnPrimary,
    calendarContainer = TerraDarkCalendarContainer,
    taskAccent = TerraDarkTaskAccent,
    onTaskAccent = Color(0xFF05261D),
    taskContainer = TerraDarkTaskContainer,
    noteAccent = TerraDarkNoteAccent,
    onNoteAccent = Color(0xFF2B1B04),
    noteContainer = TerraDarkNoteContainer,
    mapAccent = TerraDarkMapAccent,
    onMapAccent = Color(0xFF091B38),
    mapContainer = TerraDarkMapContainer,
    gwsSynced = TerraDarkTaskAccent,
    gwsSyncedContainer = TerraDarkTaskContainer,
    timelineEvenBand = Color(0xFF1D1613),
    timelineOddBand = TerraDarkBg,
    noteIvory = Color(0xFF221A17),
    noteAmber = Color(0xFF2D2216),
    noteTeal = Color(0xFF142823),
    noteIndigo = Color(0xFF182334),
    noteCoral = Color(0xFF311B18)
)

private val CobaltLightSemantic = LinkPlanColors(
    calendarAccent = CobaltLightCalendarAccent,
    onCalendarAccent = PureWhite,
    calendarContainer = CobaltLightCalendarContainer,
    taskAccent = CobaltLightTaskAccent,
    onTaskAccent = PureWhite,
    taskContainer = CobaltLightTaskContainer,
    noteAccent = CobaltLightNoteAccent,
    onNoteAccent = PureWhite,
    noteContainer = CobaltLightNoteContainer,
    mapAccent = CobaltLightMapAccent,
    onMapAccent = PureWhite,
    mapContainer = CobaltLightMapContainer,
    gwsSynced = CobaltLightTaskAccent,
    gwsSyncedContainer = CobaltLightTaskContainer,
    timelineEvenBand = Color(0xFFEDF2FA),
    timelineOddBand = CobaltLightBg,
    noteIvory = NoteTintIvoryLight,
    noteAmber = NoteTintAmberLight,
    noteTeal = NoteTintTealLight,
    noteIndigo = NoteTintIndigoLight,
    noteCoral = NoteTintCoralLight
)

private val CobaltDarkSemantic = LinkPlanColors(
    calendarAccent = CobaltDarkCalendarAccent,
    onCalendarAccent = CobaltDarkOnPrimary,
    calendarContainer = CobaltDarkCalendarContainer,
    taskAccent = CobaltDarkTaskAccent,
    onTaskAccent = Color(0xFF032620),
    taskContainer = CobaltDarkTaskContainer,
    noteAccent = CobaltDarkNoteAccent,
    onNoteAccent = Color(0xFF2B1A02),
    noteContainer = CobaltDarkNoteContainer,
    mapAccent = CobaltDarkMapAccent,
    onMapAccent = Color(0xFF34090E),
    mapContainer = CobaltDarkMapContainer,
    gwsSynced = CobaltDarkTaskAccent,
    gwsSyncedContainer = CobaltDarkTaskContainer,
    timelineEvenBand = Color(0xFF101827),
    timelineOddBand = CobaltDarkBg,
    noteIvory = NoteTintIvoryDark,
    noteAmber = NoteTintAmberDark,
    noteTeal = NoteTintTealDark,
    noteIndigo = NoteTintIndigoDark,
    noteCoral = NoteTintCoralDark
)

private val SlateLightSemantic = LinkPlanColors(
    calendarAccent = SlateLightCalendarAccent,
    onCalendarAccent = PureWhite,
    calendarContainer = SlateLightCalendarContainer,
    taskAccent = SlateLightTaskAccent,
    onTaskAccent = PureWhite,
    taskContainer = SlateLightTaskContainer,
    noteAccent = SlateLightNoteAccent,
    onNoteAccent = PureWhite,
    noteContainer = SlateLightNoteContainer,
    mapAccent = SlateLightMapAccent,
    onMapAccent = PureWhite,
    mapContainer = SlateLightMapContainer,
    gwsSynced = SlateLightTaskAccent,
    gwsSyncedContainer = SlateLightTaskContainer,
    timelineEvenBand = Color(0xFFECEEF1),
    timelineOddBand = SlateLightBg,
    noteIvory = NoteTintIvoryLight,
    noteAmber = NoteTintAmberLight,
    noteTeal = NoteTintTealLight,
    noteIndigo = NoteTintIndigoLight,
    noteCoral = NoteTintCoralLight
)

private val SlateDarkSemantic = LinkPlanColors(
    calendarAccent = SlateDarkCalendarAccent,
    onCalendarAccent = SlateDarkOnPrimary,
    calendarContainer = SlateDarkCalendarContainer,
    taskAccent = SlateDarkTaskAccent,
    onTaskAccent = Color(0xFF05241C),
    taskContainer = SlateDarkTaskContainer,
    noteAccent = SlateDarkNoteAccent,
    onNoteAccent = Color(0xFF281A04),
    noteContainer = SlateDarkNoteContainer,
    mapAccent = SlateDarkMapAccent,
    onMapAccent = Color(0xFF340B07),
    mapContainer = SlateDarkMapContainer,
    gwsSynced = SlateDarkTaskAccent,
    gwsSyncedContainer = SlateDarkTaskContainer,
    timelineEvenBand = Color(0xFF13161C),
    timelineOddBand = SlateDarkBg,
    noteIvory = NoteTintIvoryDark,
    noteAmber = NoteTintAmberDark,
    noteTeal = NoteTintTealDark,
    noteIndigo = NoteTintIndigoDark,
    noteCoral = NoteTintCoralDark
)

val LocalLinkPlanColors = staticCompositionLocalOf { PaperLightSemantic }
val LocalIsDarkTheme = staticCompositionLocalOf { false }

// ColorSchemes — Light & Dark
private val PaperLightScheme = lightColorScheme(
    primary = PaperLightPrimary,
    onPrimary = PureWhite,
    primaryContainer = PaperLightPrimaryContainer,
    onPrimaryContainer = PaperLightPrimary,
    secondary = PaperLightTaskAccent,
    onSecondary = PureWhite,
    secondaryContainer = PaperLightTaskContainer,
    onSecondaryContainer = Color(0xFF073E31),
    tertiary = PaperLightMapAccent,
    onTertiary = PureWhite,
    tertiaryContainer = PaperLightMapContainer,
    onTertiaryContainer = Color(0xFF631C12),
    background = PaperLightBg,
    onBackground = PaperLightInk,
    surface = PaperLightSurface,
    onSurface = PaperLightInk,
    surfaceVariant = PaperLightSurfaceVariant,
    onSurfaceVariant = PaperLightMuted,
    outline = Color(0xFFC8C2B8),
    outlineVariant = Color(0xFFE5E0D8),
    error = Color(0xFFB82020),
    onError = PureWhite,
    errorContainer = Color(0xFFFADAD8),
    onErrorContainer = Color(0xFF5C0B0B)
)

private val PaperDarkScheme = darkColorScheme(
    primary = PaperDarkPrimary,
    onPrimary = PaperDarkOnPrimary,
    primaryContainer = PaperDarkPrimaryContainer,
    onPrimaryContainer = Color(0xFFDCE8FF),
    secondary = PaperDarkTaskAccent,
    onSecondary = Color(0xFF04261D),
    secondaryContainer = PaperDarkTaskContainer,
    onSecondaryContainer = Color(0xFFC4F3E5),
    tertiary = PaperDarkMapAccent,
    onTertiary = Color(0xFF330C07),
    tertiaryContainer = PaperDarkMapContainer,
    onTertiaryContainer = Color(0xFFFFDDD8),
    background = PaperDarkBg,
    onBackground = PaperDarkInk,
    surface = PaperDarkSurface,
    onSurface = PaperDarkInk,
    surfaceVariant = PaperDarkSurfaceVariant,
    onSurfaceVariant = PaperDarkMuted,
    outline = Color(0xFF424C61),
    outlineVariant = Color(0xFF283040),
    error = Color(0xFFFF867C),
    onError = Color(0xFF3B0907),
    errorContainer = Color(0xFF4D1A18),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val ForestLightScheme = lightColorScheme(
    primary = ForestLightPrimary,
    onPrimary = PureWhite,
    primaryContainer = ForestLightPrimaryContainer,
    onPrimaryContainer = ForestLightInk,
    secondary = ForestLightTaskAccent,
    onSecondary = PureWhite,
    secondaryContainer = ForestLightTaskContainer,
    onSecondaryContainer = Color(0xFF103847),
    tertiary = ForestLightMapAccent,
    onTertiary = PureWhite,
    tertiaryContainer = ForestLightMapContainer,
    onTertiaryContainer = Color(0xFF5A1E13),
    background = ForestLightBg,
    onBackground = ForestLightInk,
    surface = ForestLightSurface,
    onSurface = ForestLightInk,
    surfaceVariant = ForestLightSurfaceVariant,
    onSurfaceVariant = ForestLightMuted,
    outline = Color(0xFFB5C5B8),
    outlineVariant = Color(0xFFD9E3DA),
    error = Color(0xFFB82626),
    onError = PureWhite,
    errorContainer = Color(0xFFF8DADA),
    onErrorContainer = Color(0xFF5B0D0D)
)

private val ForestDarkScheme = darkColorScheme(
    primary = ForestDarkPrimary,
    onPrimary = ForestDarkOnPrimary,
    primaryContainer = ForestDarkPrimaryContainer,
    onPrimaryContainer = Color(0xFFC9F2DE),
    secondary = ForestDarkTaskAccent,
    onSecondary = Color(0xFF05242E),
    secondaryContainer = ForestDarkTaskContainer,
    onSecondaryContainer = Color(0xFFC8ECF8),
    tertiary = ForestDarkMapAccent,
    onTertiary = Color(0xFF340D07),
    tertiaryContainer = ForestDarkMapContainer,
    onTertiaryContainer = Color(0xFFFBDAD3),
    background = ForestDarkBg,
    onBackground = ForestDarkInk,
    surface = ForestDarkSurface,
    onSurface = ForestDarkInk,
    surfaceVariant = ForestDarkSurfaceVariant,
    onSurfaceVariant = ForestDarkMuted,
    outline = Color(0xFF394D43),
    outlineVariant = Color(0xFF24332C),
    error = Color(0xFFFF867C),
    onError = Color(0xFF3B0907),
    errorContainer = Color(0xFF4D1A18),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val TerraLightScheme = lightColorScheme(
    primary = TerraLightPrimary,
    onPrimary = PureWhite,
    primaryContainer = TerraLightPrimaryContainer,
    onPrimaryContainer = Color(0xFF5E190C),
    secondary = TerraLightTaskAccent,
    onSecondary = PureWhite,
    secondaryContainer = TerraLightTaskContainer,
    onSecondaryContainer = Color(0xFF0E3D30),
    tertiary = TerraLightMapAccent,
    onTertiary = PureWhite,
    tertiaryContainer = TerraLightMapContainer,
    onTertiaryContainer = Color(0xFF132745),
    background = TerraLightBg,
    onBackground = TerraLightInk,
    surface = TerraLightSurface,
    onSurface = TerraLightInk,
    surfaceVariant = TerraLightSurfaceVariant,
    onSurfaceVariant = TerraLightMuted,
    outline = Color(0xFFCBB9AC),
    outlineVariant = Color(0xFFE6D9CE),
    error = Color(0xFFB82020),
    onError = PureWhite,
    errorContainer = Color(0xFFFAD8D4),
    onErrorContainer = Color(0xFF5D0C0B)
)

private val TerraDarkScheme = darkColorScheme(
    primary = TerraDarkPrimary,
    onPrimary = TerraDarkOnPrimary,
    primaryContainer = TerraDarkPrimaryContainer,
    onPrimaryContainer = Color(0xFFFFDDD5),
    secondary = TerraDarkTaskAccent,
    onSecondary = Color(0xFF05261D),
    secondaryContainer = TerraDarkTaskContainer,
    onSecondaryContainer = Color(0xFFC6F2E4),
    tertiary = TerraDarkMapAccent,
    onTertiary = Color(0xFF091B38),
    tertiaryContainer = TerraDarkMapContainer,
    onTertiaryContainer = Color(0xFFD7E6FF),
    background = TerraDarkBg,
    onBackground = TerraDarkInk,
    surface = TerraDarkSurface,
    onSurface = TerraDarkInk,
    surfaceVariant = TerraDarkSurfaceVariant,
    onSurfaceVariant = TerraDarkMuted,
    outline = Color(0xFF53423B),
    outlineVariant = Color(0xFF362A25),
    error = Color(0xFFFF867C),
    onError = Color(0xFF3B0907),
    errorContainer = Color(0xFF4D1A18),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val CobaltLightScheme = lightColorScheme(
    primary = CobaltLightPrimary,
    onPrimary = PureWhite,
    primaryContainer = CobaltLightPrimaryContainer,
    onPrimaryContainer = Color(0xFF092A5E),
    secondary = CobaltLightTaskAccent,
    onSecondary = PureWhite,
    secondaryContainer = CobaltLightTaskContainer,
    onSecondaryContainer = Color(0xFF073E36),
    tertiary = CobaltLightMapAccent,
    onTertiary = PureWhite,
    tertiaryContainer = CobaltLightMapContainer,
    onTertiaryContainer = Color(0xFF5E121B),
    background = CobaltLightBg,
    onBackground = CobaltLightInk,
    surface = CobaltLightSurface,
    onSurface = CobaltLightInk,
    surfaceVariant = CobaltLightSurfaceVariant,
    onSurfaceVariant = CobaltLightMuted,
    outline = Color(0xFFB7C4D8),
    outlineVariant = Color(0xFFD9E2EF),
    error = Color(0xFFB82020),
    onError = PureWhite,
    errorContainer = Color(0xFFFADAD8),
    onErrorContainer = Color(0xFF5C0B0B)
)

private val CobaltDarkScheme = darkColorScheme(
    primary = CobaltDarkPrimary,
    onPrimary = CobaltDarkOnPrimary,
    primaryContainer = CobaltDarkPrimaryContainer,
    onPrimaryContainer = Color(0xFFD5E6FF),
    secondary = CobaltDarkTaskAccent,
    onSecondary = Color(0xFF032620),
    secondaryContainer = CobaltDarkTaskContainer,
    onSecondaryContainer = Color(0xFFC3F5EB),
    tertiary = CobaltDarkMapAccent,
    onTertiary = Color(0xFF34090E),
    tertiaryContainer = CobaltDarkMapContainer,
    onTertiaryContainer = Color(0xFFFFD8DD),
    background = CobaltDarkBg,
    onBackground = CobaltDarkInk,
    surface = CobaltDarkSurface,
    onSurface = CobaltDarkInk,
    surfaceVariant = CobaltDarkSurfaceVariant,
    onSurfaceVariant = CobaltDarkMuted,
    outline = Color(0xFF384B6E),
    outlineVariant = Color(0xFF22304A),
    error = Color(0xFFFF867C),
    onError = Color(0xFF3B0907),
    errorContainer = Color(0xFF4D1A18),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val SlateLightScheme = lightColorScheme(
    primary = SlateLightPrimary,
    onPrimary = PureWhite,
    primaryContainer = SlateLightPrimaryContainer,
    onPrimaryContainer = SlateLightInk,
    secondary = SlateLightTaskAccent,
    onSecondary = PureWhite,
    secondaryContainer = SlateLightTaskContainer,
    onSecondaryContainer = Color(0xFF0B382C),
    tertiary = SlateLightMapAccent,
    onTertiary = PureWhite,
    tertiaryContainer = SlateLightMapContainer,
    onTertiaryContainer = Color(0xFF5C1510),
    background = SlateLightBg,
    onBackground = SlateLightInk,
    surface = SlateLightSurface,
    onSurface = SlateLightInk,
    surfaceVariant = SlateLightSurfaceVariant,
    onSurfaceVariant = SlateLightMuted,
    outline = Color(0xFFC2C6CC),
    outlineVariant = Color(0xFFDEE1E6),
    error = Color(0xFFB82020),
    onError = PureWhite,
    errorContainer = Color(0xFFFADAD8),
    onErrorContainer = Color(0xFF5C0B0B)
)

private val SlateDarkScheme = darkColorScheme(
    primary = SlateDarkPrimary,
    onPrimary = SlateDarkOnPrimary,
    primaryContainer = SlateDarkPrimaryContainer,
    onPrimaryContainer = SlateDarkInk,
    secondary = SlateDarkTaskAccent,
    onSecondary = Color(0xFF05241C),
    secondaryContainer = SlateDarkTaskContainer,
    onSecondaryContainer = Color(0xFFC6F4E7),
    tertiary = SlateDarkMapAccent,
    onTertiary = Color(0xFF340B07),
    tertiaryContainer = SlateDarkMapContainer,
    onTertiaryContainer = Color(0xFFFFDCD8),
    background = SlateDarkBg,
    onBackground = SlateDarkInk,
    surface = SlateDarkSurface,
    onSurface = SlateDarkInk,
    surfaceVariant = SlateDarkSurfaceVariant,
    onSurfaceVariant = SlateDarkMuted,
    outline = Color(0xFF444B57),
    outlineVariant = Color(0xFF282D36),
    error = Color(0xFFFF867C),
    onError = Color(0xFF3B0907),
    errorContainer = Color(0xFF4D1A18),
    onErrorContainer = Color(0xFFFFDAD6)
)

val LinkPlanShapes = Shapes(
    extraSmall = RoundedCornerShape(0.dp),
    small = RoundedCornerShape(0.dp),
    medium = RoundedCornerShape(0.dp),
    large = RoundedCornerShape(0.dp),
    extraLarge = RoundedCornerShape(0.dp)
)

fun resolveDarkTheme(themeMode: ThemeMode, systemDark: Boolean): Boolean = when (themeMode) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

fun themeColorSchemeFor(themeId: AppThemeId, isDark: Boolean): ColorScheme = when (themeId) {
    AppThemeId.PAPER -> if (isDark) PaperDarkScheme else PaperLightScheme
    AppThemeId.FOREST -> if (isDark) ForestDarkScheme else ForestLightScheme
    AppThemeId.TERRACOTTA -> if (isDark) TerraDarkScheme else TerraLightScheme
    AppThemeId.COBALT -> if (isDark) CobaltDarkScheme else CobaltLightScheme
    AppThemeId.SLATE -> if (isDark) SlateDarkScheme else SlateLightScheme
}

fun themeSemanticColorsFor(themeId: AppThemeId, isDark: Boolean): LinkPlanColors = when (themeId) {
    AppThemeId.PAPER -> if (isDark) PaperDarkSemantic else PaperLightSemantic
    AppThemeId.FOREST -> if (isDark) ForestDarkSemantic else ForestLightSemantic
    AppThemeId.TERRACOTTA -> if (isDark) TerraDarkSemantic else TerraLightSemantic
    AppThemeId.COBALT -> if (isDark) CobaltDarkSemantic else CobaltLightSemantic
    AppThemeId.SLATE -> if (isDark) SlateDarkSemantic else SlateLightSemantic
}

fun themeSwatchPreviewFor(themeId: AppThemeId, isDark: Boolean): ThemeSwatchPreview {
    val scheme = themeColorSchemeFor(themeId, isDark)
    val semantic = themeSemanticColorsFor(themeId, isDark)
    return ThemeSwatchPreview(
        themeId = themeId,
        background = scheme.background,
        surface = scheme.surfaceVariant,
        primary = scheme.primary,
        secondary = semantic.taskAccent,
        ink = scheme.onBackground
    )
}

/**
 * Adjusts an external Google Calendar `#RRGGBB` color so it stays recognizable
 * yet crisp and legible on either light or dark surfaces.
 */
fun adjustCalendarColorForSurface(
    hex: String?,
    isDark: Boolean,
    fallback: Color
): Color {
    val clean = hex?.trim()?.removePrefix("#") ?: return fallback
    if (clean.length != 6 && clean.length != 8) return fallback
    val rgbHex = if (clean.length == 8) clean.substring(2) else clean
    val parsed = rgbHex.toLongOrNull(16) ?: return fallback
    val r = ((parsed shr 16) and 0xFF) / 255f
    val g = ((parsed shr 8) and 0xFF) / 255f
    val b = (parsed and 0xFF) / 255f

    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val delta = maxC - minC
    var l = (maxC + minC) / 2f
    var s = if (delta == 0f) 0f else delta / (1f - abs(2f * l - 1f))
    val h = when {
        delta == 0f -> 0f
        maxC == r -> 60f * (((g - b) / delta) % 6f)
        maxC == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }

    if (isDark) {
        l = l.coerceIn(0.60f, 0.78f)
        if (s > 0.05f) s = s.coerceIn(0.45f, 0.85f)
    } else {
        l = l.coerceIn(0.30f, 0.48f)
        if (s > 0.05f) s = s.coerceIn(0.45f, 0.88f)
    }

    val c = (1f - abs(2f * l - 1f)) * s
    val x = c * (1f - abs((h / 60f) % 2f - 1f))
    val m = l - c / 2f
    val (rp, gp, bp) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(
        red = (rp + m).coerceIn(0f, 1f),
        green = (gp + m).coerceIn(0f, 1f),
        blue = (bp + m).coerceIn(0f, 1f),
        alpha = 1f
    )
}

@Immutable
data class HomeEventRowVisualPalette(
    val containerColor: Color,
    val indicatorBarColor: Color,
    val indicatorBarWidthDp: Int,
    val timeTextColor: Color,
    val titleTextColor: Color,
    val attachmentTextColor: Color,
    val statusBadgeLabel: String?,
    val statusBadgeContainerColor: Color,
    val statusBadgeContentColor: Color
)

/**
 * Derives borderless rectangular row colors for Home timed events from existing theme tokens so
 * `ONGOING`, `NEXT_UPCOMING`, and default/all-day rows stay distinct across all 5 themes × Light/Dark.
 */
fun resolveHomeEventRowPalette(
    highlight: HomeTimedEventHighlight,
    isAllDay: Boolean,
    calendarColorHex: String?,
    isDark: Boolean,
    colorScheme: ColorScheme,
    semanticColors: LinkPlanColors
): HomeEventRowVisualPalette = when (highlight) {
    HomeTimedEventHighlight.NEXT_UPCOMING -> HomeEventRowVisualPalette(
        containerColor = colorScheme.primary,
        indicatorBarColor = colorScheme.onPrimary,
        indicatorBarWidthDp = 4,
        timeTextColor = colorScheme.onPrimary,
        titleTextColor = colorScheme.onPrimary,
        attachmentTextColor = colorScheme.onPrimary.copy(alpha = 0.86f),
        statusBadgeLabel = "次",
        statusBadgeContainerColor = colorScheme.primaryContainer,
        statusBadgeContentColor = colorScheme.onPrimaryContainer
    )
    HomeTimedEventHighlight.ONGOING -> HomeEventRowVisualPalette(
        containerColor = colorScheme.secondaryContainer,
        indicatorBarColor = colorScheme.secondary,
        indicatorBarWidthDp = 4,
        timeTextColor = colorScheme.onSecondaryContainer,
        titleTextColor = colorScheme.onSecondaryContainer,
        attachmentTextColor = colorScheme.onSecondaryContainer.copy(alpha = 0.82f),
        statusBadgeLabel = "実行中",
        statusBadgeContainerColor = colorScheme.secondary,
        statusBadgeContentColor = colorScheme.onSecondary
    )
    HomeTimedEventHighlight.NONE -> {
        val accent = adjustCalendarColorForSurface(
            hex = calendarColorHex,
            isDark = isDark,
            fallback = semanticColors.calendarAccent
        )
        HomeEventRowVisualPalette(
            containerColor = if (isAllDay) {
                accent.copy(alpha = if (isDark) 0.16f else 0.10f)
            } else {
                colorScheme.surface
            },
            indicatorBarColor = accent,
            indicatorBarWidthDp = 3,
            timeTextColor = accent,
            titleTextColor = colorScheme.onSurface,
            attachmentTextColor = colorScheme.onSurfaceVariant,
            statusBadgeLabel = null,
            statusBadgeContainerColor = Color.Transparent,
            statusBadgeContentColor = Color.Transparent
        )
    }
}

@Composable
fun LinkPlanTheme(
    appTheme: AppThemeId = AppThemeId.PAPER,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = resolveDarkTheme(themeMode, systemDark)
    val colorScheme = themeColorSchemeFor(appTheme, isDark)
    val semanticColors = themeSemanticColorsFor(appTheme, isDark)

    CompositionLocalProvider(
        LocalLinkPlanColors provides semanticColors,
        LocalIsDarkTheme provides isDark
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = LinkPlanShapes,
            content = content
        )
    }
}
