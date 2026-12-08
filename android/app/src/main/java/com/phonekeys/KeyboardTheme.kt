package com.phonekeys

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build

/** Colours for the keyboard screen and the built‑in keyboard. */
data class KeyboardTheme(
    val id: String,
    val name: String,
    /** One colour = flat background; two = vertical gradient (top → bottom). */
    val background: IntArray,
    val key: Int,
    val keyText: Int,
    val specialKey: Int,
    val specialKeyText: Int,
    val accent: Int,
    val accentText: Int,
    val strip: Int,
    val stripText: Int,
    val popup: Int,
    val trail: Int,
    /** Borderless: letter keys have no background, only the label. */
    val borderless: Boolean = false,
    val keyShadow: Boolean = false,
) {
    val isDark: Boolean get() = luminance(background.first()) < 0.5

    /** Colour for cards, text fields and list items on the app's own screens. */
    val surface: Int get() =
        if ((key ushr 24) >= 0xC0) key else (keyText and 0x00FFFFFF) or 0x1F000000

    /** Secondary text. */
    val muted: Int get() = (keyText and 0x00FFFFFF) or 0xA6000000.toInt()

    fun rounded(color: Int, radiusDp: Float, context: Context, stroke: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = radiusDp * context.resources.displayMetrics.density
            setColor(color)
            if (stroke != 0) setStroke((2 * context.resources.displayMetrics.density).toInt(), stroke)
        }

    fun backgroundDrawable(): Drawable =
        if (background.size == 1) GradientDrawable().apply { setColor(background[0]) }
        else GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, background)

    /** Rounded key drawable for Android Buttons: normal / selected (accent) states with a ripple. */
    fun buttonBackground(context: Context, special: Boolean = true): Drawable {
        val r = 10f * context.resources.displayMetrics.density
        fun shape(c: Int) = GradientDrawable().apply { cornerRadius = r; setColor(c) }
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_selected), shape(accent))
            addState(intArrayOf(), shape(if (special) specialKey else key))
        }
        return RippleDrawable(ColorStateList.valueOf((accent and 0x00FFFFFF) or 0x55000000), states, null)
    }

    fun buttonTextColors(): ColorStateList = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf()),
        intArrayOf(accentText, specialKeyText)
    )

    companion object {
        private fun luminance(c: Int): Double {
            val r = (c shr 16 and 0xFF) / 255.0
            val g = (c shr 8 and 0xFF) / 255.0
            val b = (c and 0xFF) / 255.0
            return 0.2126 * r + 0.7152 * g + 0.0722 * b
        }

        private fun c(hex: Long) = hex.toInt()

        private val builtIn = listOf(
            KeyboardTheme(
                "dark", "Dark", intArrayOf(c(0xFF1B1C20)),
                key = c(0xFF3A3B41), keyText = c(0xFFF1F1F4),
                specialKey = c(0xFF2A2B30), specialKeyText = c(0xFFD7D8DE),
                accent = c(0xFF8AB4F8), accentText = c(0xFF0B1A33),
                strip = c(0xFF1B1C20), stripText = c(0xFFE3E3E8),
                popup = c(0xFF55565D), trail = c(0xFF8AB4F8), keyShadow = true,
            ),
            KeyboardTheme(
                "light", "Light", intArrayOf(c(0xFFE8EAED)),
                key = c(0xFFFFFFFF), keyText = c(0xFF202124),
                specialKey = c(0xFFD0D3D8), specialKeyText = c(0xFF3C4043),
                accent = c(0xFF1A73E8), accentText = c(0xFFFFFFFF),
                strip = c(0xFFE8EAED), stripText = c(0xFF202124),
                popup = c(0xFFFFFFFF), trail = c(0xFF1A73E8), keyShadow = true,
            ),
            KeyboardTheme(
                "borderless_dark", "Borderless dark", intArrayOf(c(0xFF121212)),
                key = c(0x00000000), keyText = c(0xFFFFFFFF),
                specialKey = c(0x00000000), specialKeyText = c(0xFFBDBDBD),
                accent = c(0xFF80CBC4), accentText = c(0xFF00201D),
                strip = c(0xFF121212), stripText = c(0xFFEEEEEE),
                popup = c(0xFF333333), trail = c(0xFF80CBC4), borderless = true,
            ),
            KeyboardTheme(
                "borderless_light", "Borderless light", intArrayOf(c(0xFFFAFAFA)),
                key = c(0x00000000), keyText = c(0xFF212121),
                specialKey = c(0x00000000), specialKeyText = c(0xFF616161),
                accent = c(0xFF00897B), accentText = c(0xFFFFFFFF),
                strip = c(0xFFFAFAFA), stripText = c(0xFF212121),
                popup = c(0xFFFFFFFF), trail = c(0xFF00897B), borderless = true,
            ),
            KeyboardTheme(
                "midnight", "Midnight blue", intArrayOf(c(0xFF0D1B2A)),
                key = c(0xFF1B3047), keyText = c(0xFFE0ECFA),
                specialKey = c(0xFF14263A), specialKeyText = c(0xFF9DB7D3),
                accent = c(0xFF4FC3F7), accentText = c(0xFF002233),
                strip = c(0xFF0D1B2A), stripText = c(0xFFE0ECFA),
                popup = c(0xFF27425F), trail = c(0xFF4FC3F7),
            ),
            KeyboardTheme(
                "ocean", "Ocean", intArrayOf(c(0xFF0F2027), c(0xFF2C5364)),
                key = c(0x33FFFFFF), keyText = c(0xFFFFFFFF),
                specialKey = c(0x1FFFFFFF), specialKeyText = c(0xFFD8F1F7),
                accent = c(0xFF5EEAD4), accentText = c(0xFF04302A),
                strip = c(0x00000000), stripText = c(0xFFFFFFFF),
                popup = c(0xFF3D6E80), trail = c(0xFF5EEAD4),
            ),
            KeyboardTheme(
                "sunset", "Sunset", intArrayOf(c(0xFFFF7E5F), c(0xFF8E2DE2)),
                key = c(0x40FFFFFF), keyText = c(0xFFFFFFFF),
                specialKey = c(0x26FFFFFF), specialKeyText = c(0xFFFFF0F5),
                accent = c(0xFFFFE082), accentText = c(0xFF3E2700),
                strip = c(0x00000000), stripText = c(0xFFFFFFFF),
                popup = c(0xFFB04A9A), trail = c(0xFFFFE082),
            ),
            KeyboardTheme(
                "forest", "Forest", intArrayOf(c(0xFF1E2B22)),
                key = c(0xFF2F4436), keyText = c(0xFFE6F2E8),
                specialKey = c(0xFF26362C), specialKeyText = c(0xFFB5CDB9),
                accent = c(0xFF9CCC65), accentText = c(0xFF162400),
                strip = c(0xFF1E2B22), stripText = c(0xFFE6F2E8),
                popup = c(0xFF3F5A48), trail = c(0xFF9CCC65),
            ),
            KeyboardTheme(
                "blossom", "Blossom", intArrayOf(c(0xFFFCE4EC)),
                key = c(0xFFFFFFFF), keyText = c(0xFF4A1A2C),
                specialKey = c(0xFFF8BBD0), specialKeyText = c(0xFF6D2840),
                accent = c(0xFFD81B60), accentText = c(0xFFFFFFFF),
                strip = c(0xFFFCE4EC), stripText = c(0xFF4A1A2C),
                popup = c(0xFFFFFFFF), trail = c(0xFFD81B60), keyShadow = true,
            ),
            KeyboardTheme(
                "terminal", "Terminal", intArrayOf(c(0xFF000000)),
                key = c(0xFF0A1A0A), keyText = c(0xFF33FF66),
                specialKey = c(0xFF061006), specialKeyText = c(0xFF1FAF44),
                accent = c(0xFF33FF66), accentText = c(0xFF000000),
                strip = c(0xFF000000), stripText = c(0xFF33FF66),
                popup = c(0xFF123312), trail = c(0xFF33FF66),
            ),
        )

        /** Material You colours from the wallpaper (Android 12+). */
        private fun dynamic(context: Context): KeyboardTheme? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
            fun col(id: Int) = context.getColor(id)
            return KeyboardTheme(
                "dynamic", "Wallpaper colours", intArrayOf(col(android.R.color.system_neutral1_900)),
                key = col(android.R.color.system_neutral2_700), keyText = col(android.R.color.system_neutral1_50),
                specialKey = col(android.R.color.system_neutral2_800), specialKeyText = col(android.R.color.system_accent1_100),
                accent = col(android.R.color.system_accent1_200), accentText = col(android.R.color.system_accent1_900),
                strip = col(android.R.color.system_neutral1_900), stripText = col(android.R.color.system_neutral1_50),
                popup = col(android.R.color.system_neutral2_600), trail = col(android.R.color.system_accent1_200),
            )
        }

        fun all(context: Context): List<KeyboardTheme> = listOfNotNull(dynamic(context)) + builtIn

        fun current(context: Context): KeyboardTheme {
            Prefs.init(context)
            val id = Prefs.themeId
            return all(context).firstOrNull { it.id == id } ?: builtIn.first()
        }
    }
}
