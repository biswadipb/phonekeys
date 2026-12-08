package com.phonekeys

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.sin

/** RGB "backlight" effects for the built‑in keyboards, like a gaming keyboard. */
object RgbLighting {
    const val OFF = "off"
    const val STATIC = "static"        // one solid colour
    const val RAINBOW = "rainbow"      // fixed rainbow across the keys
    const val WAVE = "wave"            // rainbow scrolling across the keys
    const val SPECTRUM = "spectrum"    // whole keyboard cycles through colours
    const val BREATHING = "breathing"  // chosen colour fades in and out
    const val REACTIVE = "reactive"    // keys light up when pressed, then fade

    val effects = listOf(
        OFF to "Off", STATIC to "Solid", RAINBOW to "Rainbow", WAVE to "Rainbow wave",
        SPECTRUM to "Colour cycle", BREATHING to "Breathing", REACTIVE to "Reactive",
    )

    val colors = intArrayOf(
        0xFFFF1744.toInt(), 0xFFFF9100.toInt(), 0xFFFFEA00.toInt(), 0xFF00E676.toInt(),
        0xFF00E5FF.toInt(), 0xFF2979FF.toInt(), 0xFFD500F9.toInt(), 0xFFFFFFFF.toInt(),
    )

    fun isAnimated(mode: String) = mode == WAVE || mode == SPECTRUM || mode == BREATHING || mode == REACTIVE

    /**
     * Light colour for a key centred at ([x], [y]) (0–1 across the keyboard) at time [now] ms,
     * or 0 for no light. [pressedAt] is when the key was last pressed (reactive mode).
     */
    fun color(mode: String, base: Int, speed: Int, x: Float, y: Float, now: Long, pressedAt: Long = 0L): Int {
        val s = 0.5f + speed * 0.5f   // speed 1..5 → 1x..3x
        val hsv = floatArrayOf(0f, 1f, 1f)
        return when (mode) {
            STATIC -> base
            RAINBOW -> { hsv[0] = ((x * 300f + y * 40f) % 360f); Color.HSVToColor(hsv) }
            WAVE -> {
                hsv[0] = (((x * 300f + y * 40f - now * 0.09f * s) % 360f) + 360f) % 360f
                Color.HSVToColor(hsv)
            }
            SPECTRUM -> { hsv[0] = (now * 0.04f * s) % 360f; Color.HSVToColor(hsv) }
            BREATHING -> {
                val a = 0.12f + 0.88f * (0.5f + 0.5f * sin(now * 0.0025 * s).toFloat())
                withAlpha(base, a)
            }
            REACTIVE -> {
                val age = now - pressedAt
                val fade = 900f / s
                if (pressedAt == 0L || age > fade) 0 else withAlpha(base, 1f - age / fade)
            }
            else -> 0
        }
    }

    private fun withAlpha(c: Int, a: Float) = (c and 0x00FFFFFF) or ((a.coerceIn(0f, 1f) * 255).toInt() shl 24)

    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val wash = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Draw the light around and under one key: soft halo, coloured wash, bright edge. */
    fun drawKeyLight(canvas: Canvas, r: RectF, radius: Float, color: Int, density: Float) {
        if (color == 0) return
        val alpha = color ushr 24
        val rgb = color and 0x00FFFFFF
        wash.color = rgb or ((alpha * 0x26 / 255) shl 24)
        canvas.drawRoundRect(r, radius, radius, wash)
        glow.color = rgb or ((alpha * 0x40 / 255) shl 24)
        glow.strokeWidth = 4f * density
        canvas.drawRoundRect(r, radius, radius, glow)
        glow.color = rgb or ((alpha * 0xE6 / 255) shl 24)
        glow.strokeWidth = 1.4f * density
        canvas.drawRoundRect(r, radius, radius, glow)
    }

    /** Label colour: lit legends take the light colour, otherwise keep [normal]. */
    fun labelColor(light: Int, normal: Int): Int =
        if (light == 0 || !Prefs.rgbLabels) normal
        else if ((light ushr 24) < 0x60) normal else mix(light or (0xFF shl 24), normal, 0.4f)

    /** Blend [a] toward [b] by [f] so lit labels stay readable on any key colour. */
    private fun mix(a: Int, b: Int, f: Float): Int {
        fun ch(s: Int) = (((a shr s) and 0xFF) * (1 - f) + ((b shr s) and 0xFF) * f).toInt() shl s
        return (0xFF shl 24) or ch(16) or ch(8) or ch(0)
    }
}
