package com.kosmos86.urizzworkguide

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate

// Применяет тему из настроек до отрисовки активити.
// Вызывать первой строкой onCreate(), до setContentView.
object ThemeApplier {
    fun apply(activity: AppCompatActivity) {
        val prefs = activity.getSharedPreferences(
            AppPrefs.PREFS_NAME, Context.MODE_PRIVATE
        )
        AppCompatDelegate.setDefaultNightMode(
            when (prefs.getString(AppPrefs.KEY_THEME, "system")) {
                "light" -> AppCompatDelegate.MODE_NIGHT_NO
                "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }
}
