package com.darkpad.editor

import android.graphics.Color

enum class AppTheme(val key: String, val label: String) {
    OLED("oled", "Pure OLED Black"),
    DARK("dark", "Material Dark"),
    LIGHT("light", "Light Mode");

    companion object {
        fun fromKey(key: String?): AppTheme = entries.find { it.key == key } ?: OLED
    }
}

data class ThemePalette(
    val bg: Int,
    val surface: Int,
    val surfaceAlt: Int,
    val text: Int,
    val mutedText: Int,
    val divider: Int,
    val accent: Int,
    val isLight: Boolean
)

object ThemeManager {
    fun styleRes(theme: AppTheme): Int = when (theme) {
        AppTheme.OLED -> R.style.Theme_DarkPad_Oled
        AppTheme.DARK -> R.style.Theme_DarkPad_Dark
        AppTheme.LIGHT -> R.style.Theme_DarkPad_Light
    }

    fun palette(theme: AppTheme): ThemePalette = when (theme) {
        AppTheme.OLED -> ThemePalette(
            bg = Color.parseColor("#000000"),
            surface = Color.parseColor("#0A0C10"),
            surfaceAlt = Color.parseColor("#12151C"),
            text = Color.parseColor("#E6EDF3"),
            mutedText = Color.parseColor("#6E7681"),
            divider = Color.parseColor("#21262D"),
            accent = Color.parseColor("#58A6FF"),
            isLight = false
        )
        AppTheme.DARK -> ThemePalette(
            bg = Color.parseColor("#121212"),
            surface = Color.parseColor("#1E1E1E"),
            surfaceAlt = Color.parseColor("#27272A"),
            text = Color.parseColor("#E4E4E7"),
            mutedText = Color.parseColor("#8A8A93"),
            divider = Color.parseColor("#2E2E32"),
            accent = Color.parseColor("#60A5FA"),
            isLight = false
        )
        AppTheme.LIGHT -> ThemePalette(
            bg = Color.parseColor("#FFFFFF"),
            surface = Color.parseColor("#F3F4F6"),
            surfaceAlt = Color.parseColor("#E5E7EB"),
            text = Color.parseColor("#1F2328"),
            mutedText = Color.parseColor("#6E7781"),
            divider = Color.parseColor("#D0D7DE"),
            accent = Color.parseColor("#2563EB"),
            isLight = true
        )
    }
}
