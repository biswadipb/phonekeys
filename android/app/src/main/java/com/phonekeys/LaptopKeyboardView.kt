package com.phonekeys

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.min

/**
 * A full laptop keyboard for landscape: function row, number row with shifted symbols,
 * modifiers and inverted‑T arrows, laid out like a MacBook (or a PC laptop for Windows/Linux).
 *
 * Multi‑touch like real keys: hold ⌘ with one finger and tap C with another. Tapping a
 * modifier on its own latches it for the next key. Keys fire on press, and backspace /
 * arrows repeat while held.
 */
class LaptopKeyboardView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    interface Output {
        /** Printable text with no command modifiers. */
        fun text(s: String)
        /** A key (character or named key) with modifiers. */
        fun key(name: String, mods: List<String>)
    }

    var output: Output? = null
    var previewOnly = false
    var drawBackground = true

    var theme: KeyboardTheme = KeyboardTheme.current(context)
        set(v) { field = v; invalidate() }

    private enum class Kind { CHAR, NAMED, MOD, CAPS, FN, SPACE }

    private class Key(
        val kind: Kind,
        /** For CHAR: the unshifted character. For NAMED: protocol key name. For MOD: modifier name. */
        val code: String,
        val label: String,
        val shiftLabel: String? = null,
        val sub: String? = null,
        val weight: Float = 1f,
        /** 1/2: up/down arrows sharing one slot (top/bottom half). 3: own slot, bottom half (◀ ▶ on a Mac). */
        val half: Int = 0,
        /** Where the printed label sits, like real keycaps: -1 left, 0 centre, 1 right. */
        val align: Int = 0,
    ) { val rect = RectF() }

    private fun Key.at(a: Int, half: Int = this.half) = Key(kind, code, label, shiftLabel, sub, weight, half, a)

    private var rows: List<List<Key>> = emptyList()
    private var builtFor = ""

    private val held = HashMap<Int, Key>()           // pointerId → key being pressed
    private val heldMods = LinkedHashSet<String>()     // modifiers physically held down
    private val usedWhileHeld = HashSet<String>()      // modifiers that were combined with a key
    private val latched = LinkedHashSet<String>()      // tapped modifiers waiting for the next key
    private var capsLock = false

    private val density = resources.displayMetrics.density
    private val gap get() = 3f * density
    private val radius get() = 6f * density

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    private val handler = Handler(Looper.getMainLooper())
    private var repeatKey: Key? = null
    private val repeater = object : Runnable {
        override fun run() {
            repeatKey?.let { fire(it); handler.postDelayed(this, 50) }
        }
    }

    init { Prefs.init(context); build() }

    private var rgbMode = Prefs.rgbMode
    private var rgbColor = Prefs.rgbColor
    private var rgbSpeed = Prefs.rgbSpeed
    private val pressTimes = HashMap<Key, Long>()

    fun reloadSettings() {
        rgbMode = Prefs.rgbMode; rgbColor = Prefs.rgbColor; rgbSpeed = Prefs.rgbSpeed
        theme = KeyboardTheme.current(context)
        if (builtFor != Prefs.computerOs) build()
        layoutKeys()
        invalidate()
    }

    // ---------- layout ----------

    private fun c(ch: String, shifted: String? = null, w: Float = 1f) =
        Key(Kind.CHAR, ch, ch.uppercase(), shifted, weight = w)

    private fun n(code: String, label: String, w: Float = 1f, sub: String? = null) =
        Key(Kind.NAMED, code, label, sub = sub, weight = w)

    private fun m(code: String, label: String, sub: String?, w: Float) = Key(Kind.MOD, code, label, sub = sub, weight = w)

    private fun build() {
        builtFor = Prefs.computerOs
        val mac = builtFor == "mac"
        // Mac keycaps: words sit in the bottom corner nearest the outside edge, symbols above them;
        // modifiers lean toward the space bar. PC keycaps keep the familiar words.
        val fRow = listOf(n("escape", "esc", 1.5f).at(if (mac) -1 else 0)) + (1..12).map { n("f$it", "F$it") } +
            n("forwarddelete", if (mac) "⌦" else "del", 1.5f)
        val numRow = listOf(c("`", "~")) +
            "1234567890".zip("!@#$%^&*()").map { (a, b) -> c(a.toString(), b.toString()) } +
            listOf(c("-", "_"), c("=", "+"),
                if (mac) n("backspace", "delete", 2f).at(1) else n("backspace", "backspace", 2f, "⌫").at(1))
        val qRow = listOf(n("tab", "tab", 1.5f, "⇥").at(-1)) + "qwertyuiop".map { c(it.toString()) } +
            listOf(c("[", "{"), c("]", "}"), c("\\", "|", 1.5f))
        val aRow = listOf(Key(Kind.CAPS, "caps", "caps lock", weight = 1.75f, align = -1)) + "asdfghjkl".map { c(it.toString()) } +
            listOf(c(";", ":"), c("'", "\""),
                if (mac) n("return", "return", 2.25f).at(1) else n("return", "enter", 2.25f, "⏎").at(1))
        val zRow = listOf(m("shift", "shift", "⇧", 2.25f).at(-1)) + "zxcvbnm".map { c(it.toString()) } +
            listOf(c(",", "<"), c(".", ">"), c("/", "?"), m("shift", "shift", "⇧", 2.75f).at(1))
        val side = if (mac) 3 else 0
        val arrows = listOf(
            n("left", "◀").at(0, side), n("up", "▲").at(0, 1), n("down", "▼").at(0, 2), n("right", "▶").at(0, side),
        )
        val bottom = if (mac) listOf(
            Key(Kind.FN, "fn", "fn", weight = 1f),
            m("ctrl", "control", "⌃", 1f).at(1), m("alt", "option", "⌥", 1f).at(1), m("cmd", "command", "⌘", 1.25f).at(1),
            Key(Kind.SPACE, "space", "", weight = 5.5f),
            m("cmd", "command", "⌘", 1.25f).at(-1), m("alt", "option", "⌥", 1f).at(-1),
        ) + arrows else listOf(
            Key(Kind.FN, "fn", "fn", weight = 1f),
            m("ctrl", "ctrl", null, 1f), m("super", if (builtFor == "windows") "⊞" else "❖", null, 1f),
            m("alt", "alt", null, 1.25f), Key(Kind.SPACE, "space", "", weight = 5.5f),
            m("alt", "alt", null, 1.25f), m("ctrl", "ctrl", null, 1f),
        ) + arrows
        rows = listOf(fRow, numRow, qRow, aRow, zRow, bottom)
        layoutKeys()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = layoutKeys()

    private fun layoutKeys() {
        if (width == 0 || height == 0) return
        // Function row is shorter, like on a MacBook.
        val heights = floatArrayOf(0.62f, 1f, 1f, 1f, 1f, 1f)
        val unitH = (height - gap) / heights.sum()
        var y = gap / 2
        rows.forEachIndexed { r, row ->
            val rowH = unitH * heights[r]
            val total = row.filter { it.half != 2 }.sumOf { it.weight.toDouble() }.toFloat()
            val unitW = (width - gap) / total
            var x = gap / 2
            for (k in row) {
                if (k.half == 2) {
                    // shares the slot of the key before it (up arrow), bottom half
                    val prev = row[row.indexOf(k) - 1]
                    k.rect.set(prev.rect.left, y + rowH / 2 + gap / 4, prev.rect.right, y + rowH - gap / 2)
                    continue
                }
                val w = k.weight * unitW
                if (k.half == 1) k.rect.set(x + gap / 2, y + gap / 2, x + w - gap / 2, y + rowH / 2 - gap / 4)
                else if (k.half == 3) k.rect.set(x + gap / 2, y + rowH / 2 + gap / 4, x + w - gap / 2, y + rowH - gap / 2)
                else k.rect.set(x + gap / 2, y + gap / 2, x + w - gap / 2, y + rowH - gap / 2)
                x += w
            }
            y += rowH
        }
        text.textSize = min(unitH * 0.36f, 22f * density)
    }

    // ---------- drawing ----------

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    /** The ◎ glyph drawn with lines, so it matches the theme instead of being a colour emoji. */
    private fun drawGlobe(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        line.color = color
        line.strokeWidth = 1.2f * density
        canvas.drawCircle(cx, cy, r, line)
        canvas.drawOval(cx - r * 0.45f, cy - r, cx + r * 0.45f, cy + r, line)
        canvas.drawLine(cx - r, cy, cx + r, cy, line)
        canvas.drawLine(cx, cy - r, cx, cy + r, line)
    }

    override fun onDraw(canvas: Canvas) {
        val t = theme
        if (drawBackground) {
            val bg = t.backgroundDrawable()
            bg.setBounds(0, 0, width, height)
            bg.draw(canvas)
        }
        val active = heldMods + latched
        val base = text.textSize
        val now = android.os.SystemClock.uptimeMillis()
        for (row in rows) for (k in row) {
            val pressed = held.values.any { it === k }
            if (pressed) pressTimes[k] = now
            val on = (k.kind == Kind.MOD && k.code in active) || (k.kind == Kind.FN && "fn" in active) ||
                (k.kind == Kind.CAPS && capsLock)
            val special = k.kind != Kind.CHAR && k.kind != Kind.SPACE
            var color = when {
                on && k.kind != Kind.CAPS -> t.accent
                special -> t.specialKey
                else -> t.key
            }
            if (t.borderless && !(on && k.kind != Kind.CAPS)) color = (t.keyText and 0x00FFFFFF) or 0x14000000
            if (pressed) color = (t.keyText and 0x00FFFFFF) or 0x55000000
            if (t.keyShadow && !t.borderless) {
                fill.color = 0x33000000
                canvas.drawRoundRect(k.rect.left, k.rect.top + density, k.rect.right, k.rect.bottom + density, radius, radius, fill)
            }
            fill.color = color
            canvas.drawRoundRect(k.rect, radius, radius, fill)
            val lit = if (rgbMode == RgbLighting.OFF || width == 0) 0 else RgbLighting.color(
                rgbMode, rgbColor, rgbSpeed, k.rect.centerX() / width, k.rect.centerY() / height, now, pressTimes[k] ?: 0L)
            RgbLighting.drawKeyLight(canvas, k.rect, radius, lit, density)

            val fg = when {
                on && k.kind != Kind.CAPS -> t.accentText
                special -> RgbLighting.labelColor(lit, t.specialKeyText)
                else -> RgbLighting.labelColor(lit, t.keyText)
            }
            text.color = fg
            val pad = 7 * density
            val cx = k.rect.centerX()
            val cy = k.rect.centerY()
            when {
                // Number/symbol keys: shifted symbol above, base below — like printed keycaps.
                k.kind == Kind.CHAR && k.shiftLabel != null -> {
                    text.textSize = base * 0.72f
                    canvas.drawText(k.shiftLabel, cx, cy - k.rect.height() * 0.08f, text)
                    canvas.drawText(k.label, cx, cy + k.rect.height() * 0.3f, text)
                }
                k.kind == Kind.CHAR -> {
                    text.textSize = base
                    canvas.drawText(k.label, cx, cy - (text.descent() + text.ascent()) / 2, text)
                }
                k.kind == Kind.FN && builtFor == "mac" -> {
                    // MacBook fn key: "fn" top‑right, globe bottom‑left
                    text.textSize = base * 0.5f
                    text.textAlign = Paint.Align.RIGHT
                    canvas.drawText("fn", k.rect.right - pad, k.rect.top + text.textSize + 4 * density, text)
                    text.textAlign = Paint.Align.CENTER
                    drawGlobe(canvas, k.rect.left + pad + base * 0.3f, k.rect.bottom - pad - base * 0.3f, base * 0.3f, fg)
                }
                k.align != 0 || k.sub != null -> {
                    // Keycap with words in a corner (and an optional symbol above them)
                    text.textAlign = when (k.align) { -1 -> Paint.Align.LEFT; 1 -> Paint.Align.RIGHT; else -> Paint.Align.CENTER }
                    val x = when (k.align) { -1 -> k.rect.left + pad; 1 -> k.rect.right - pad; else -> cx }
                    if (k.sub != null) {
                        text.textSize = base * 0.6f
                        canvas.drawText(k.sub, x, k.rect.top + text.textSize + 4 * density, text)
                    }
                    text.textSize = base * 0.5f
                    canvas.drawText(k.label, x, k.rect.bottom - pad, text)
                    text.textAlign = Paint.Align.CENTER
                }
                else -> {
                    text.textSize = if (k.label.length > 3 || k.half > 0) base * 0.52f else base * 0.62f
                    canvas.drawText(k.label, cx, cy - (text.descent() + text.ascent()) / 2, text)
                }
            }
            if (k.kind == Kind.CAPS) {
                // Caps lock light
                fill.color = if (capsLock) 0xFF34C759.toInt() else (t.keyText and 0x00FFFFFF) or 0x33000000
                canvas.drawCircle(k.rect.left + 9 * density, k.rect.top + 9 * density, 3 * density, fill)
                text.color = fg
            }
            text.textSize = base
        }
        if (RgbLighting.isAnimated(rgbMode)) postInvalidateOnAnimation()
    }

    // ---------- touch (multi‑touch) ----------

    private fun keyAt(x: Float, y: Float): Key? {
        for (row in rows) for (k in row) if (k.rect.contains(x, y)) return k
        // Gaps count as the nearest key.
        var best: Key? = null
        var bestD = Float.MAX_VALUE
        for (row in rows) for (k in row) {
            val dx = maxOf(0f, k.rect.left - x, x - k.rect.right)
            val dy = maxOf(0f, k.rect.top - y, y - k.rect.bottom)
            val d = dx * dx + dy * dy
            if (d < bestD) { bestD = d; best = k }
        }
        return if (bestD < (gap * 3) * (gap * 3)) best else null
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val i = e.actionIndex
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val k = keyAt(e.getX(i), e.getY(i)) ?: return true
                held[e.getPointerId(i)] = k
                feedback()
                down(k)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                held.remove(e.getPointerId(i))?.let { up(it) }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                held.values.toList().forEach { up(it) }
                held.clear()
                invalidate()
            }
        }
        return true
    }

    private fun modName(k: Key) = if (k.kind == Kind.FN) "fn" else k.code

    private fun down(k: Key) {
        when (k.kind) {
            Kind.MOD, Kind.FN -> {
                val m = modName(k)
                heldMods += m
                usedWhileHeld -= m
            }
            Kind.CAPS -> capsLock = !capsLock
            else -> {
                fire(k)
                if (k.kind == Kind.NAMED && k.code in REPEATING) {
                    repeatKey = k
                    handler.postDelayed(repeater, 400)
                }
            }
        }
    }

    private fun up(k: Key) {
        if (k === repeatKey) { handler.removeCallbacks(repeater); repeatKey = null }
        if (k.kind == Kind.MOD || k.kind == Kind.FN) {
            val m = modName(k)
            // Another finger may still hold the same modifier (e.g. both shifts).
            if (held.values.any { modName(it) == m && (it.kind == Kind.MOD || it.kind == Kind.FN) }) return
            heldMods -= m
            if (m !in usedWhileHeld) {
                // Tapped on its own: latch it for the next key (tap again to cancel).
                if (!latched.remove(m)) latched += m
            }
            usedWhileHeld -= m
        }
    }

    private fun fire(k: Key) {
        val mods = LinkedHashSet<String>().apply { addAll(heldMods); addAll(latched) }
        usedWhileHeld += heldMods
        val fn = mods.remove("fn")
        val shift = "shift" in mods

        if (!previewOnly) {
            val out = output
            when (k.kind) {
                Kind.SPACE -> if (mods.isEmpty()) out?.text(" ") else out?.key("space", mods.toList())
                Kind.NAMED -> {
                    var name = k.code
                    if (fn) name = FN_LAYER[name] ?: name
                    out?.key(name, mods.toList())
                }
                Kind.CHAR -> {
                    val commandish = mods.any { it != "shift" }
                    if (commandish) {
                        out?.key(k.code, mods.toList())
                    } else {
                        val upper = if (k.code[0].isLetter()) shift xor capsLock else shift
                        val s = if (upper) (k.shiftLabel ?: k.code.uppercase()) else k.code
                        out?.text(s)
                    }
                }
                else -> {}
            }
        }
        latched.clear()
        invalidate()
    }

    private fun feedback() {
        if (Prefs.vibrate) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        if (Prefs.sound) context.getSystemService(AudioManager::class.java)
            ?.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, 0.5f)
    }

    companion object {
        private val REPEATING = setOf("backspace", "forwarddelete", "left", "right", "up", "down")
        /** fn + key, as on a Mac: fn+← = Home, fn+↑ = Page Up, fn+delete = forward delete. */
        private val FN_LAYER = mapOf(
            "left" to "home", "right" to "end", "up" to "pageup", "down" to "pagedown",
            "backspace" to "forwarddelete",
        )
    }
}
