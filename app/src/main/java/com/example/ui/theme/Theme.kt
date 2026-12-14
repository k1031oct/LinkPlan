package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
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

@Immutable
data class LinkPlanColors(
    val calendarAccent: Color,
    val calendarContainer: Color,
    val taskAccent: Color,
    val taskContainer: Color,
    val noteAccent: Color,
    val noteContainer: Color,
    val mapAccent: Color,
    val mapContainer: Color,
    val gwsSynced: Color,
    val gwsSyncedContainer: Color,
    val noteIvory: Color,
    val noteAmber: Color,
    val noteTeal: Color,
    val noteIndigo: Color,
    val noteCoral: Color
)

private val LightLinkPlanColors = LinkPlanColors(
    calendarAccent = CalendarCobalt,
    calendarContainer = CalendarCobaltSoft,
    taskAccent = TaskEmerald,
    taskContainer = TaskEmeraldSoft,
    noteAccent = NoteOchre,
    noteContainer = NoteOchreSoft,
    mapAccent = MapTerracotta,
    mapContainer = MapTerracottaSoft,
    gwsSynced = TaskEmerald,
    gwsSyncedContainer = TaskEmeraldSoft,
    noteIvory = NoteTintIvoryLight,
    noteAmber = NoteTintAmberLight,
    noteTeal = NoteTintTealLight,
    noteIndigo = NoteTintIndigoLight,
    noteCoral = NoteTintCoralLight
)

private val DarkLinkPlanColors = LinkPlanColors(
    calendarAccent = CalendarCobaltDark,
    calendarContainer = CalendarCobaltContainerDark,
    taskAccent = TaskEmeraldDark,
    taskContainer = TaskEmeraldContainerDark,
    noteAccent = NoteOchreDark,
    noteContainer = NoteOchreContainerDark,
    mapAccent = MapTerracottaDark,
    mapContainer = MapTerracottaContainerDark,
    gwsSynced = TaskEmeraldDark,
    gwsSyncedContainer = TaskEmeraldContainerDark,
    noteIvory = NoteTintIvoryDark,
    noteAmber = NoteTintAmberDark,
    noteTeal = NoteTintTealDark,
    noteIndigo = NoteTintIndigoDark,
    noteCoral = NoteTintCoralDark
)

val LocalLinkPlanColors = staticCompositionLocalOf { LightLinkPlanColors }

private val LightColorScheme = lightColorScheme(
    primary = InkIndigo,
    onPrimary = PurePaper,
    primaryContainer = CalendarCobaltSoft,
    onPrimaryContainer = InkIndigo,
    secondary = TaskEmerald,
    onSecondary = PurePaper,
    secondaryContainer = TaskEmeraldSoft,
    onSecondaryContainer = Color(0xFF074233),
    tertiary = MapTerracotta,
    onTertiary = PurePaper,
    tertiaryContainer = MapTerracottaSoft,
    onTertiaryContainer = Color(0xFF6B1E14),
    background = WarmIvory,
    onBackground = CharcoalInk,
    surface = PurePaper,
    onSurface = CharcoalInk,
    surfaceVariant = WarmSand,
    onSurfaceVariant = SlateMuted,
    outline = Color(0xFFC5BCB0),
    outlineVariant = WarmHairline,
    error = Color(0xFFC62828),
    onError = PurePaper
)

private val DarkColorScheme = darkColorScheme(
    primary = CalendarCobaltDark,
    onPrimary = Color(0xFF0A1B3D),
    primaryContainer = CalendarCobaltContainerDark,
    onPrimaryContainer = Color(0xFFDCE8FF),
    secondary = TaskEmeraldDark,
    onSecondary = Color(0xFF042B21),
    secondaryContainer = TaskEmeraldContainerDark,
    onSecondaryContainer = Color(0xFFC5F5E7),
    tertiary = MapTerracottaDark,
    onTertiary = Color(0xFF3E100A),
    tertiaryContainer = MapTerracottaContainerDark,
    onTertiaryContainer = Color(0xFFFFDDD8),
    background = ObsidianBg,
    onBackground = IvoryText,
    surface = ObsidianSurface,
    onSurface = IvoryText,
    surfaceVariant = ObsidianElevated,
    onSurfaceVariant = MistMuted,
    outline = Color(0xFF44546F),
    outlineVariant = ObsidianOutline,
    error = Color(0xFFFF8A80),
    onError = Color(0xFF3F0C09)
)

val LinkPlanShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun LinkPlanTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val semanticColors = if (darkTheme) DarkLinkPlanColors else LightLinkPlanColors

    CompositionLocalProvider(LocalLinkPlanColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = LinkPlanShapes,
            content = content
        )
    }
}
