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
 * The alternate dark theme: a Material 3 wrapper over the app content, active while its palette is
 * chosen. The scheme uses the palette's fixed dark surfaces and the driver's selected accent — the
 * dynamic (wallpaper) palette is never consulted. The other palettes are passed through untouched.
 */
@Composable
fun SubieTheme(content: @Composable () -> Unit) {
    if (C.palette.id != Palette.TESTUI.id) {
        content()
        return
    }
    MaterialTheme(
        colorScheme = subieColorScheme(),
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
    ) {
        TestUiSystemBars()
        content()
    }
}

/** Material 3 colours follow the same user-selected accent as the rest of the interface. */
@Composable
private fun subieColorScheme() = darkColorScheme(
    primary = C.Violet,
    onPrimary = SubieColors.White,
    primaryContainer = C.Purple,
    onPrimaryContainer = C.Text,
    secondary = C.theme.second,
    onSecondary = SubieColors.White,
    secondaryContainer = C.Purple,
    onSecondaryContainer = C.Text,
    tertiary = C.Green,
    onTertiary = C.Bg,
    tertiaryContainer = SubieColors.AccentGreenDark,
    onTertiaryContainer = SubieColors.AccentGreen,
    background = C.Bg,
    onBackground = C.Text,
    surface = C.Card,
    onSurface = C.Text,
    surfaceVariant = C.CardHi,
    onSurfaceVariant = C.Sub,
    surfaceContainerLowest = C.Bg,
    surfaceContainerLow = C.Card,
    surfaceContainer = C.Card,
    surfaceContainerHigh = C.CardHi,
    surfaceContainerHighest = C.CardHi,
    surfaceDim = C.Bg,
    surfaceBright = C.CardHi,
    inverseSurface = C.Text,
    inverseOnSurface = C.Bg,
    inversePrimary = C.theme.second,
    outline = C.Border,
    outlineVariant = C.Track,
    error = C.Red,
    onError = C.Bg,
    errorContainer = C.Red.copy(alpha = 0.18f),
    onErrorContainer = C.Red,
    scrim = C.Bg,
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
