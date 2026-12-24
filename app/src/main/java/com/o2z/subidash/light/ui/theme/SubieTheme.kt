package com.o2z.subidash.light.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.toArgb
import com.o2z.subidash.light.ui.C
import com.o2z.subidash.light.ui.Palette

/**
 * The TestUI theme: a Material 3 wrapper over the app content, active while the TestUI palette is
 * chosen. The scheme is a plain [darkColorScheme] built from [SubieColors] — the dynamic (wallpaper)
 * palette is never consulted, so the telemetry screens keep their exact colours on every device and
 * Android version. The other palettes are passed through untouched, so switching to TestUI (and back)
 * changes nothing outside the theme layer.
 */
@Composable
fun SubieTheme(content: @Composable () -> Unit) {
    if (C.palette.id != Palette.TESTUI.id) {
        content()
        return
    }
    MaterialTheme(
        colorScheme = SubieColorScheme,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
    ) {
        TestUiSystemBars()
        content()
    }
}

/** The Material 3 colours, mapped from the SubieScope tokens. */
private val SubieColorScheme = darkColorScheme(
    primary = SubieColors.AccentBlueBright,
    onPrimary = SubieColors.White,
    primaryContainer = SubieColors.AccentBlueDark,
    onPrimaryContainer = SubieColors.TextPrimary,
    secondary = SubieColors.AccentBlue,
    onSecondary = SubieColors.White,
    secondaryContainer = SubieColors.AccentBlueDark,
    onSecondaryContainer = SubieColors.TextPrimary,
    tertiary = SubieColors.AccentGreen,
    onTertiary = SubieColors.Background,
    tertiaryContainer = SubieColors.AccentGreenDark,
    onTertiaryContainer = SubieColors.AccentGreen,
    background = SubieColors.Background,
    onBackground = SubieColors.TextPrimary,
    surface = SubieColors.SurfaceCard,
    onSurface = SubieColors.TextPrimary,
    surfaceVariant = SubieColors.SurfaceButtonSecondary,
    onSurfaceVariant = SubieColors.TextSecondary,
    surfaceContainerLowest = SubieColors.Background,
    surfaceContainerLow = SubieColors.SurfaceCard,
    surfaceContainer = SubieColors.SurfaceCard,
    surfaceContainerHigh = SubieColors.SurfaceCardElevated,
    surfaceContainerHighest = SubieColors.SurfaceCardElevated,
    surfaceDim = SubieColors.Background,
    surfaceBright = SubieColors.SurfaceCardElevated,
    inverseSurface = SubieColors.TextPrimary,
    inverseOnSurface = SubieColors.Background,
    inversePrimary = SubieColors.AccentBlue,
    outline = SubieColors.BorderSubtle,
    outlineVariant = SubieColors.AccentBlueTrack,
    error = SubieColors.AccentRedSoft,
    onError = SubieColors.Background,
    errorContainer = SubieColors.AccentRedBg,
    onErrorContainer = SubieColors.AccentRedSoft,
    scrim = SubieColors.Background,
)

/** The status and the navigation bar take the theme's own colours ([SubieColors.Background] / [SubieColors.SurfaceNavBar]). */
@Suppress("DEPRECATION") // the bar colour setters are ignored from API 35 on; harmless on the older units this app runs on
@Composable
private fun TestUiSystemBars() {
    val view = LocalView.current
    SideEffect {
        if (view.isInEditMode) return@SideEffect
        val window = view.context.findHostWindow() ?: return@SideEffect
        runCatching {
            window.statusBarColor = SubieColors.Background.toArgb()
            window.navigationBarColor = SubieColors.SurfaceNavBar.toArgb()
            val insets = androidx.core.view.WindowCompat.getInsetsController(window, view)
            insets.isAppearanceLightStatusBars = false // light icons on the dark bars
            insets.isAppearanceLightNavigationBars = false
        }
    }
}

/** The activity that hosts this view, if there is one, through the context wrappers. */
private fun android.content.Context.findHostWindow(): android.view.Window? {
    var ctx: android.content.Context = this
    while (ctx is android.content.ContextWrapper) {
        if (ctx is android.app.Activity) return ctx.window
        ctx = ctx.baseContext
    }
    return null
}
