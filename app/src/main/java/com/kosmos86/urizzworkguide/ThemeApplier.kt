package com.kosmos86.urizzworkguide

import android.app.Activity
import android.content.Context
import androidx.core.content.ContextCompat

enum class AppPalette(
    val key: String,
    val title: String,
    val lightStyleRes: Int,
    val darkStyleRes: Int
) {
    GOLD("gold", "Золотая", R.style.Theme_URIZZ_Light_Gold, R.style.Theme_URIZZ_Dark_Gold),
    SKY("sky", "Небесная", R.style.Theme_URIZZ_Light_Sky, R.style.Theme_URIZZ_Dark_Sky),
    LIME("lime", "Лаймовая", R.style.Theme_URIZZ_Light_Lime, 0),
    CORAL("coral", "Коралловая", R.style.Theme_URIZZ_Light_Coral, R.style.Theme_URIZZ_Dark_Coral),
    LAVENDER("lavender", "Лавандовая", R.style.Theme_URIZZ_Light_Lavender, R.style.Theme_URIZZ_Dark_Lavender),
    MONO("mono", "Монохром", 0, R.style.Theme_URIZZ_Dark_Mono);

    companion object {
        val lightList: List<AppPalette> = listOf(GOLD, SKY, LIME, CORAL, LAVENDER)
        val darkList: List<AppPalette> = listOf(GOLD, MONO, CORAL, SKY, LAVENDER)

        fun fromKey(key: String?): AppPalette =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: GOLD

        fun listFor(isDark: Boolean): List<AppPalette> =
            if (isDark) darkList else lightList
    }
}

object ThemeApplier {

    private const val PREFS_NAME = "urizz_prefs"
    private const val KEY_DARK = "theme_dark"
    private const val KEY_PALETTE = "theme_palette"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isDarkMode(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DARK, false)

    fun getPalette(context: Context): AppPalette =
        AppPalette.fromKey(prefs(context).getString(KEY_PALETTE, AppPalette.GOLD.key))

    /**
     * Вызывать в onCreate() ДО super.onCreate() и ДО setContentView().
     * Никакого AppCompatDelegate: каждый стиль — либо светлый, либо тёмный.
     */
    fun apply(activity: Activity) {
        val dark = isDarkMode(activity)
        val palette = getPalette(activity)
        val styleRes = if (dark) palette.darkStyleRes else palette.lightStyleRes
        val fallback = if (dark) R.style.Theme_URIZZ_Dark_Gold
        else R.style.Theme_URIZZ_Light_Gold
        activity.setTheme(if (styleRes != 0) styleRes else fallback)
    }

    fun setDarkMode(activity: Activity, dark: Boolean) {
        prefs(activity).edit().putBoolean(KEY_DARK, dark).apply()
        val palette = getPalette(activity)
        if (!AppPalette.listFor(dark).contains(palette)) {
            prefs(activity).edit().putString(KEY_PALETTE, AppPalette.GOLD.key).apply()
        }
        activity.recreate()
    }

    fun setPalette(activity: Activity, palette: AppPalette) {
        prefs(activity).edit().putString(KEY_PALETTE, palette.key).apply()
        activity.recreate()
    }

    /** Цвета для свотча: [surface, surfaceVariant, bg, primary]. */
    fun swatchColors(context: Context, palette: AppPalette): IntArray {
        val dark = isDarkMode(context)
        val prefix = if (dark) "${palette.key}_dark" else "${palette.key}_light"
        val res = context.resources
        val pkg = context.packageName
        fun c(name: String): Int {
            val id = res.getIdentifier("${prefix}_$name", "color", pkg)
            return if (id != 0) ContextCompat.getColor(context, id) else 0
        }
        return intArrayOf(
            c("surface"),
            c("surface_variant"),
            c("bg"),
            c("primary")
        )
    }
}