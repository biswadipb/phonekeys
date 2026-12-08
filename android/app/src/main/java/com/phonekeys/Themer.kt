package com.phonekeys

import android.app.Activity
import android.content.res.ColorStateList
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.EditText
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/**
 * Paints the chosen keyboard theme over a whole screen: background, system bars,
 * text, fields, buttons, switches and sliders.
 *
 * Each view's role is worked out once from its original styling (or an android:tag of
 * "key", "field", "accent") and remembered, so the theme can be re‑applied live.
 */
object Themer {
    private enum class Text { PRIMARY, MUTED, ON_ACCENT, ERROR, OTHER , LINK }
    private enum class Bg { KEY, FIELD, ACCENT, NONE }
    private class Role(val text: Text, val bg: Bg)

    fun apply(activity: Activity, root: View, t: KeyboardTheme = KeyboardTheme.current(activity)) {
        activity.window.setBackgroundDrawable(t.backgroundDrawable())
        @Suppress("DEPRECATION")
        run {
            activity.window.statusBarColor = t.background.first()
            activity.window.navigationBarColor = t.background.last()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            activity.window.insetsController?.setSystemBarsAppearance(if (t.isDark) 0 else light, light)
        }
        walk(activity, root, t)
    }

    private fun walk(a: Activity, v: View, t: KeyboardTheme) {
        if (v.getTag(R.id.theme_role) == SKIP) return
        if (v is TextView) style(a, v, t)
        if (v is SeekBar) {
            v.progressTintList = ColorStateList.valueOf(t.accent)
            v.thumbTintList = ColorStateList.valueOf(t.accent)
            v.progressBackgroundTintList = ColorStateList.valueOf(t.muted)
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) walk(a, v.getChildAt(i), t)
    }

    private fun roleOf(a: Activity, v: TextView): Role {
        (v.getTag(R.id.theme_role) as? Role)?.let { return it }
        val c = v.currentTextColor
        val text = when (c) {
            a.getColor(R.color.text) -> Text.PRIMARY
            a.getColor(R.color.muted) -> Text.MUTED
            a.getColor(R.color.accent) -> if (v is Button) Text.PRIMARY else Text.LINK
            0xFFFFFFFF.toInt() -> if (v is Button) Text.ON_ACCENT else Text.PRIMARY
            0xFFFF6B6B.toInt() -> Text.ERROR
            else -> if (v is Button || v is EditText) Text.PRIMARY else Text.OTHER
        }
        val bg = when (v.tag) {
            "key" -> Bg.KEY
            "field" -> Bg.FIELD
            "accent" -> Bg.ACCENT
            else -> if (v is Button && v !is Switch) Bg.KEY else Bg.NONE
        }
        return Role(text, bg).also { v.setTag(R.id.theme_role, it) }
    }

    private fun style(a: Activity, v: TextView, t: KeyboardTheme) {
        val r = roleOf(a, v)
        when (r.text) {
            Text.PRIMARY -> v.setTextColor(t.keyText)
            Text.MUTED -> v.setTextColor(t.muted)
            Text.ON_ACCENT -> v.setTextColor(t.accentText)
            Text.LINK -> v.setTextColor(t.accent)
            Text.ERROR, Text.OTHER -> {}
        }
        if (v is EditText) {
            v.setHintTextColor(t.muted)
            v.backgroundTintList = null
        }
        when (r.bg) {
            Bg.KEY -> { v.background = t.buttonBackground(a); v.backgroundTintList = null }
            Bg.FIELD -> {
                val pad = intArrayOf(v.paddingLeft, v.paddingTop, v.paddingRight, v.paddingBottom)
                v.background = t.rounded(t.surface, 12f, a)
                v.setPadding(pad[0], pad[1], pad[2], pad[3])
            }
            Bg.ACCENT -> {
                v.background = t.rounded(t.accent, 14f, a)
                v.backgroundTintList = null
                v.setTextColor(t.accentText)
            }
            Bg.NONE -> {}
        }
        if (v is Switch) {
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            v.thumbTintList = ColorStateList(states, intArrayOf(t.accent, t.keyText))
            v.trackTintList = ColorStateList(states, intArrayOf((t.accent and 0x00FFFFFF) or 0x80000000.toInt(), t.muted))
        }
    }

    /** Mark a view so the themer leaves it (and its children) alone. */
    const val SKIP = "theme_skip"
}
