package com.tracesama.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val TraceDarkScheme = darkColorScheme(
    primary = TraceColors.Amber,
    onPrimary = TraceColors.InkOnAccent,
    primaryContainer = TraceColors.AmberContainer,
    onPrimaryContainer = TraceColors.AmberBright,
    secondary = TraceColors.Emerald,
    onSecondary = TraceColors.InkOnAccent,
    secondaryContainer = TraceColors.EmeraldContainer,
    onSecondaryContainer = TraceColors.EmeraldBright,
    tertiary = TraceColors.Cyan,
    onTertiary = TraceColors.InkOnAccent,
    tertiaryContainer = TraceColors.CyanContainer,
    onTertiaryContainer = TraceColors.Cyan,
    background = TraceColors.Canvas,
    onBackground = TraceColors.InkPrimary,
    surface = TraceColors.Surface,
    onSurface = TraceColors.InkPrimary,
    surfaceVariant = TraceColors.SurfaceElevated,
    onSurfaceVariant = TraceColors.InkSecondary,
    outline = TraceColors.Hairline,
    outlineVariant = TraceColors.HairlineStrong,
    error = TraceColors.Crimson,
    onError = TraceColors.InkPrimary,
    errorContainer = TraceColors.CrimsonContainer,
    onErrorContainer = TraceColors.CrimsonBright,
)

@Composable
fun TraceSamaTheme(
    forceReducedMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    ProvideMotionContext(forceReducedMotion = forceReducedMotion) {
        MaterialTheme(
            colorScheme = TraceDarkScheme,
            typography = TraceType.MaterialTypography,
            shapes = TraceShapes.MaterialShapes,
            content = content,
        )
    }
}
