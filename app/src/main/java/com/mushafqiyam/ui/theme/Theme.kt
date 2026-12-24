package com.mushafqiyam.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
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
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val effectiveMode = when (themeMode) {
        AppThemeMode.SYSTEM -> if (systemDark) AppThemeMode.DARK else AppThemeMode.LIGHT
        else -> themeMode
    }

    val isDark = effectiveMode == AppThemeMode.DARK
    val colorScheme = when (effectiveMode) {
        AppThemeMode.DARK -> DarkOliveColorScheme
        AppThemeMode.SEPIA -> SepiaOliveColorScheme
        else -> LightOliveColorScheme
    }
    val extraColors = when (effectiveMode) {
        AppThemeMode.DARK -> DarkMushafExtraColors
        AppThemeMode.SEPIA -> SepiaMushafExtraColors
        else -> LightMushafExtraColors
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
