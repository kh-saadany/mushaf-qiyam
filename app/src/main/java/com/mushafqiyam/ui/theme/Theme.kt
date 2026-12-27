package com.mushafqiyam.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

val LocalMushafColors = staticCompositionLocalOf { LightMushafExtraColors }

@Composable
fun MushafQiyamTheme(
    themeMode: AppThemeMode = AppThemeMode.LIGHT,
    content: @Composable () -> Unit
) {
    val isDark = themeMode == AppThemeMode.DARK
    val colorScheme = when (themeMode) {
        AppThemeMode.DARK -> DarkOliveColorScheme
        AppThemeMode.SEPIA -> SepiaOliveColorScheme
        AppThemeMode.LIGHT -> LightOliveColorScheme
    }
    val extraColors = when (themeMode) {
        AppThemeMode.DARK -> DarkMushafExtraColors
        AppThemeMode.SEPIA -> SepiaMushafExtraColors
        AppThemeMode.LIGHT -> LightMushafExtraColors
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            try {
                WindowCompat.getInsetsController(activity.window, view).apply {
                    isAppearanceLightStatusBars = !isDark
                    isAppearanceLightNavigationBars = !isDark
                }
            } catch (_: Throwable) {}
        }
    }

    CompositionLocalProvider(LocalMushafColors provides extraColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MushafTypography,
            shapes = MushafShapes,
            content = content
        )
    }
}
