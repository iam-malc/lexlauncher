package com.openlauncher.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import com.openlauncher.app.data.AppFont

val LocalDayMode = staticCompositionLocalOf { false }

@Composable
fun OpenLauncherTheme(
    colors: LexColors = BASE_NIGHT,
    fontBold: Boolean = false,
    textScale: Float  = 1.0f,
    appFont: AppFont  = AppFont.JETBRAINS_MONO,
    isDayMode: Boolean = false,
    content: @Composable () -> Unit
) {
    // Material defaults (TextField, Switch, Slider, ...) read the same role table as everything else
    val c = colors
    val colorScheme = (if (isDayMode) lightColorScheme() else darkColorScheme()).copy(
        primary          = c.accent,
        onPrimary        = c.onAccent,
        secondary        = c.accent.copy(alpha = 0.7f),
        onSecondary      = c.onAccent,
        tertiary         = c.accent.copy(alpha = 0.5f),
        background       = c.bg,
        surface          = c.surface,
        onBackground     = c.fg,
        onSurface        = c.fg,
        surfaceVariant   = c.surfaceDim,
        onSurfaceVariant = c.sub,
        outline          = c.divider,
        error            = c.red,
    )
    CompositionLocalProvider(LocalDayMode provides isDayMode) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography  = launcherTypography(fontBold, textScale, appFont.toFontFamily()),
            content     = content
        )
    }
}
