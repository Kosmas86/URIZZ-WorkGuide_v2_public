package com.kosmos86.urizzworkguide

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate

object ThemeApplier {
    fun apply(activity: AppCompatActivity) {
        val prefs = activity.getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)

        // 1. Применяем светлую/темную/системную тему
        AppCompatDelegate.setDefaultNightMode(
            when (prefs.getString(AppPrefs.KEY_THEME, "system")) {
                "light" -> AppCompatDelegate.MODE_NIGHT_NO
                "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )

        // 2. Применяем выбранную палитру
        val palette = prefs.getString(AppPrefs.KEY_PALETTE, "indigo")
        val themeResId = when (palette) {
            "ocean" -> R.style.Theme_URIZZ_Ocean
            "warm" -> R.style.Theme_URIZZ_Warm
            "sage" -> R.style.Theme_URIZZ_Sage
            "mono" -> R.style.Theme_URIZZ_Mono
            "coffee" -> R.style.Theme_URIZZ_Coffee
            "terracotta" -> R.style.Theme_URIZZ_Terracotta
            "sandstone" -> R.style.Theme_URIZZ_Sandstone
            else -> R.style.Theme_URIZZ_Indigo
        }
        // Применяем тему к активити
        activity.setTheme(themeResId)
    }
}