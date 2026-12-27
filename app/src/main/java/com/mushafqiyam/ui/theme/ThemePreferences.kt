package com.mushafqiyam.ui.theme

import android.content.Context
import android.content.res.Configuration

enum class AppThemeMode(val storageValue: String) {
    LIGHT("light"),
    SEPIA("sepia"),
    DARK("dark");

    companion object {
        fun resolveDefaultMode(isSystemDark: Boolean): AppThemeMode {
            return if (isSystemDark) DARK else LIGHT
        }

        fun fromStorage(value: String?, isSystemDark: Boolean = false): AppThemeMode {
            return when (value) {
                LIGHT.storageValue -> LIGHT
                SEPIA.storageValue -> SEPIA
                DARK.storageValue -> DARK
                else -> resolveDefaultMode(isSystemDark)
            }
        }
    }
}

object ThemePreferences {
    private const val PREFS_NAME = "mushaf_prefs"
    private const val KEY_THEME_MODE = "app_theme_mode"

    fun loadThemeMode(context: Context): AppThemeMode {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val isSystemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val raw = prefs.getString(KEY_THEME_MODE, null)
        return AppThemeMode.fromStorage(raw, isSystemDark = isSystemDark)
    }

    fun saveThemeMode(context: Context, mode: AppThemeMode) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_THEME_MODE, mode.storageValue).apply()
    }
}
