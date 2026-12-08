package com.phonekeys

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * PhoneKeys' own on‑screen keyboard: QWERTY + symbols, suggestion strip, key previews,
 * shift / caps lock, backspace repeat and glide (swipe) typing.
 *
 * Text goes to [engine], which tracks the current word, suggestions and autocorrect.
 */
class QwertyKeyboardView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    enum class Kind { CHAR, SHIFT, BACKSPACE, SYMBOLS, SYMBOLS2, LETTERS, SPACE, ENTER }

    private class Key(val label: String, val kind: Kind = Kind.CHAR, val weight: Float = 1f) {
        val rect = RectF()
    }

    private enum class Page { LETTERS, SYMBOLS, SYMBOLS2 }

    var engine: TypingEngine? = null
        set(v) {
            field = v
            v?.onStateChanged = { onEngineChanged() }
            onEngineChanged()
        }

    /** In the settings preview the keyboard is drawn but doesn't type. */
    var previewOnly = false

    /** False when the screen behind already paints the theme (one continuous background). */
    var drawBackground = true

    var theme: KeyboardTheme = KeyboardTheme.current(context)
        set(v) { field = v; invalidate() }

    private var page = Page.LETTERS
    private var shift = false
    private var capsLock = false
    private var lastShiftTap = 0L
    private var rows: List<List<Key>> = emptyList()

    private var suggestions: List<String> = emptyList()
    private val suggestionRects = mutableListOf<RectF>()

    private val density = resources.displayMetrics.density
    private val stripHeight get() = if (Prefs.suggestions) 44 * density else 0f
    private val gap = 3f * density
    private val radius = 8f * density

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val stripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    // Touch state
    private var downKey: Key? = null
    private var pressedKey: Key? = null
    private var downX = 0f
    private var downY = 0f
    private var gliding = false
    private val glidePoints = mutableListOf<PointF>()
    private val trailPath = Path()

    private val handler = Handler(Looper.getMainLooper())
    private var repeating = false
    private val repeatBackspace = object : Runnable {
        override fun run() {
            repeating = true
            engine?.backspace()
            feedback()
            handler.postDelayed(this, 55)
        }
    }

    init {
        Prefs.init(context)
        buildRows()
    }

    // ---------- layout ----------

    private var rgbMode = Prefs.rgbMode
    private var rgbColor = Prefs.rgbColor
    private var rgbSpeed = Prefs.rgbSpeed
    private var frameTime = 0L
    private val pressTimes = HashMap<Key, Long>()

    private fun loadRgb() { rgbMode = Prefs.rgbMode; rgbColor = Prefs.rgbColor; rgbSpeed = Prefs.rgbSpeed }

    private fun light(k: Key): Int =
        if (rgbMode == RgbLighting.OFF || width == 0) 0
        else RgbLighting.color(rgbMode, rgbColor, rgbSpeed, k.rect.centerX() / width,
            k.rect.centerY() / height, frameTime, pressTimes[k] ?: 0L)

    fun reloadSettings() {
        loadRgb()
        theme = KeyboardTheme.current(context)
        buildRows()
        layoutKeys()
        onEngineChanged()
        invalidate()
    }

    private fun chars(s: String) = s.map { Key(it.toString()) }

    private fun buildRows() {
        rows = when (page) {
            Page.LETTERS -> listOfNotNull(
                if (Prefs.numberRow) chars("1234567890") else null,
                chars("qwertyuiop"),
                chars("asdfghjkl"),
                listOf(Key("⇧", Kind.SHIFT, 1.5f)) + chars("zxcvbnm") + Key("⌫", Kind.BACKSPACE, 1.5f),
                listOf(Key("?123", Kind.SYMBOLS, 1.5f), Key(","), Key("space", Kind.SPACE, 5f), Key("."),
                    Key("⏎", Kind.ENTER, 1.5f)),
            )
            Page.SYMBOLS -> listOf(
                chars("1234567890"),
                chars("@#\$_&-+()/"),
                listOf(Key("=\\<", Kind.SYMBOLS2, 1.5f)) + chars("*\"':;!?") + Key("⌫", Kind.BACKSPACE, 1.5f),
                listOf(Key("ABC", Kind.LETTERS, 1.5f), Key(","), Key("space", Kind.SPACE, 5f), Key("."),
                    Key("⏎", Kind.ENTER, 1.5f)),
            )
            Page.SYMBOLS2 -> listOf(
                chars("~`|^%=[]{}"),
                chars("<>\\€£¥°•…"),
                listOf(Key("?123", Kind.SYMBOLS, 1.5f)) + chars("©®™✓§¶×") + Key("⌫", Kind.BACKSPACE, 1.5f),
                listOf(Key("ABC", Kind.LETTERS, 1.5f), Key(","), Key("space", Kind.SPACE, 5f), Key("."),
                    Key("⏎", Kind.ENTER, 1.5f)),
            )
        }
        layoutKeys()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutKeys()
    }

    private fun layoutKeys() {
        if (width == 0 || height == 0) return
        val top = stripHeight
        val rowH = (height - top - gap) / rows.size
        // Width of one standard key, based on the widest row (10 keys).
        val unit = (width - gap) / 10f
        rows.forEachIndexed { r, row ->
            val total = row.sumOf { it.weight.toDouble() }.toFloat()
            val rowUnit = if (total > 10f) (width - gap) / total else unit
            var x = (width - total * rowUnit) / 2f + gap / 2f
            val y = top + r * rowH + gap / 2f
            for (k in row) {
                val w = k.weight * rowUnit
                k.rect.set(x + gap / 2f, y + gap / 2f, x + w - gap / 2f, y + rowH - gap / 2f)
                x += w
            }
        }
        // Suggestion strip: three equal cells
        suggestionRects.clear()
        if (stripHeight > 0) {
            val cw = width / 3f
            for (i in 0 until 3) suggestionRects += RectF(i * cw, 0f, (i + 1) * cw, stripHeight)
        }
        textPaint.textSize = min(rowH * 0.42f, 26f * density)
    }

    /** Centre of each letter key on the letters page, for glide decoding. */
    private fun letterCenters(): Map<Char, PointF> {
        if (page != Page.LETTERS) return emptyMap()
        val m = HashMap<Char, PointF>()
        for (row in rows) for (k in row) if (k.kind == Kind.CHAR && k.label[0].isLetter()) {
            m[k.label[0]] = PointF(k.rect.centerX(), k.rect.centerY())
        }
        return m
    }

    // ---------- drawing ----------

    override fun onDraw(canvas: Canvas) {
        val t = theme
        if (drawBackground) {
            val bg = t.backgroundDrawable()
            bg.setBounds(0, 0, width, height)
            bg.draw(canvas)
        }

        drawStrip(canvas, t)

        frameTime = android.os.SystemClock.uptimeMillis()
        pressedKey?.let { pressTimes[it] = frameTime }
        for (row in rows) for (k in row) drawKey(canvas, k, t)
        if (RgbLighting.isAnimated(rgbMode)) postInvalidateOnAnimation()

        if (gliding && Prefs.glideTrail && glidePoints.size > 1) {
            trailPaint.color = t.trail
            trailPaint.strokeWidth = 6f * density
            trailPaint.alpha = 200
            canvas.drawPath(trailPath, trailPaint)
        }

        val p = pressedKey
        if (p != null && !gliding && Prefs.keyPopup && p.kind == Kind.CHAR) drawPopup(canvas, p, t)
    }

    private fun drawStrip(canvas: Canvas, t: KeyboardTheme) {
        if (stripHeight <= 0) return
        if (drawBackground) {
            keyPaint.color = t.strip
            canvas.drawRect(0f, 0f, width.toFloat(), stripHeight, keyPaint)
        }
        stripPaint.textSize = 17f * density
        // Order: [left alt] [best] [right alt], like most phone keyboards.
        val order = listOf(1, 0, 2)
        for (cell in 0 until 3) {
            val idx = order[cell]
            val word = suggestions.getOrNull(idx) ?: continue
            val r = suggestionRects[cell]
            stripPaint.color = t.stripText
            stripPaint.typeface = if (idx == 0) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            stripPaint.alpha = if (idx == 0) 255 else 200
            val shown = if (word.length > 14) word.take(13) + "…" else word
            canvas.drawText(shown, r.centerX(), r.centerY() - (stripPaint.descent() + stripPaint.ascent()) / 2, stripPaint)
            if (cell < 2) {
                keyPaint.color = t.stripText
                keyPaint.alpha = 50
                canvas.drawRect(r.right - density / 2, r.top + 12 * density, r.right + density / 2, r.bottom - 12 * density, keyPaint)
            }
        }
    }

    private fun drawKey(canvas: Canvas, k: Key, t: KeyboardTheme) {
        val special = k.kind != Kind.CHAR && k.kind != Kind.SPACE
        val active = (k.kind == Kind.SHIFT && (shift || capsLock))
        val pressed = pressedKey === k
        var fill = when {
            k.kind == Kind.ENTER -> t.accent
            active -> t.accent
            special -> t.specialKey
            else -> t.key
        }
        if (t.borderless && !active && k.kind != Kind.ENTER) fill = 0
        if (pressed) fill = blend(if (fill == 0) t.specialKey or 0x40000000 else fill, t.keyText, 0.15f)

        if (fill != 0) {
            if (t.keyShadow && !t.borderless) {
                shadowPaint.color = 0x33000000
                canvas.drawRoundRect(k.rect.left, k.rect.top + 1.5f * density, k.rect.right, k.rect.bottom + 1.5f * density, radius, radius, shadowPaint)
            }
            keyPaint.color = fill
            canvas.drawRoundRect(k.rect, radius, radius, keyPaint)
        } else if (t.borderless && k.kind == Kind.SPACE) {
            keyPaint.color = t.keyText
            keyPaint.alpha = 40
            canvas.drawRoundRect(k.rect.left + k.rect.width() * 0.1f, k.rect.centerY() - 1.5f * density,
                k.rect.right - k.rect.width() * 0.1f, k.rect.centerY() + 1.5f * density, radius, radius, keyPaint)
        }
        val lit = light(k)
        RgbLighting.drawKeyLight(canvas, k.rect, radius, lit, density)

        val label = when (k.kind) {
            Kind.CHAR -> if (page == Page.LETTERS && (shift || capsLock)) k.label.uppercase() else k.label
            Kind.SHIFT -> if (capsLock) "⇪" else "⇧"
            Kind.SPACE -> if (t.borderless) "" else "PhoneKeys"
            else -> k.label
        }
        textPaint.color = when {
            k.kind == Kind.ENTER || active -> t.accentText
            special -> RgbLighting.labelColor(lit, t.specialKeyText)
            else -> RgbLighting.labelColor(lit, t.keyText)
        }
        val base = textPaint.textSize
        textPaint.typeface = Typeface.DEFAULT
        if (k.kind == Kind.SPACE) { textPaint.textSize = base * 0.55f; textPaint.alpha = 120 }
        else if (label.length > 2) textPaint.textSize = base * 0.65f
        canvas.drawText(label, k.rect.centerX(), k.rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
        textPaint.textSize = base
        textPaint.alpha = 255
    }

    private fun drawPopup(canvas: Canvas, k: Key, t: KeyboardTheme) {
        val w = k.rect.width() * 1.25f
        val h = k.rect.height() * 1.15f
        val cx = k.rect.centerX().coerceIn(w / 2, width - w / 2)
        val bottom = k.rect.top - 2 * density
        val r = RectF(cx - w / 2, max(0f, bottom - h), cx + w / 2, max(h, bottom))
        shadowPaint.color = 0x44000000
        canvas.drawRoundRect(r.left, r.top + 2 * density, r.right, r.bottom + 2 * density, radius * 1.5f, radius * 1.5f, shadowPaint)
        keyPaint.color = t.popup
        canvas.drawRoundRect(r, radius * 1.5f, radius * 1.5f, keyPaint)
        val label = if (page == Page.LETTERS && (shift || capsLock)) k.label.uppercase() else k.label
        val base = textPaint.textSize
        textPaint.textSize = base * 1.4f
        textPaint.color = t.keyText
        canvas.drawText(label, r.centerX(), r.centerY() - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
        textPaint.textSize = base
    }

    private fun blend(a: Int, b: Int, f: Float): Int {
        fun ch(c: Int, s: Int) = (c shr s) and 0xFF
        fun mix(s: Int) = (ch(a, s) * (1 - f) + ch(b, s) * f).toInt() and 0xFF
        return (max(ch(a, 24), 0x60) shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    // ---------- touch ----------

    private fun keyAt(x: Float, y: Float): Key? {
        var best: Key? = null
        var bestD = Float.MAX_VALUE
        for (row in rows) for (k in row) {
            if (k.rect.contains(x, y)) return k
            // Gaps between keys still count: pick the nearest key.
            val dx = max(0f, max(k.rect.left - x, x - k.rect.right))
            val dy = max(0f, max(k.rect.top - y, y - k.rect.bottom))
            val d = dx * dx + dy * dy
            if (d < bestD) { bestD = d; best = k }
        }
        return if (y >= stripHeight && bestD < (gap * 4) * (gap * 4)) best else null
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (e.y < stripHeight) {
                    val cell = suggestionRects.indexOfFirst { it.contains(e.x, e.y) }
                    if (cell >= 0) pickSuggestionCell(cell)
                    return true
                }
                val k = keyAt(e.x, e.y) ?: return true
                downKey = k; pressedKey = k
                downX = e.x; downY = e.y
                gliding = false
                glidePoints.clear(); glidePoints += PointF(e.x, e.y)
                trailPath.reset(); trailPath.moveTo(e.x, e.y)
                feedback()
                if (k.kind == Kind.BACKSPACE && !previewOnly) {
                    repeating = false
                    handler.postDelayed(repeatBackspace, 420)
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val dk = downKey ?: return true
                glidePoints += PointF(e.x, e.y)
                trailPath.lineTo(e.x, e.y)
                val moved = hypot(e.x - downX, e.y - downY)
                if (!gliding && Prefs.glideTyping && page == Page.LETTERS && dk.kind == Kind.CHAR &&
                    dk.label[0].isLetter() && moved > dk.rect.width() * 0.8f
                ) {
                    gliding = true
                    pressedKey = null
                }
                if (!gliding) {
                    val k = keyAt(e.x, e.y)
                    if (k !== pressedKey && dk.kind == Kind.CHAR) pressedKey = k
                }
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(repeatBackspace)
                if (gliding) finishGlide()
                else {
                    val k = pressedKey
                    if (k != null && !(k.kind == Kind.BACKSPACE && repeating)) press(k)
                }
                downKey = null; pressedKey = null; gliding = false; repeating = false
                glidePoints.clear(); trailPath.reset()
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(repeatBackspace)
                downKey = null; pressedKey = null; gliding = false
                glidePoints.clear(); trailPath.reset()
                invalidate()
            }
        }
        return true
    }

    private fun feedback() {
        if (Prefs.vibrate) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        if (Prefs.sound) context.getSystemService(AudioManager::class.java)
            ?.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, 0.5f)
    }

    private fun press(k: Key) {
        val eng = engine
        when (k.kind) {
            Kind.CHAR -> {
                val s = if (page == Page.LETTERS && (shift || capsLock)) k.label.uppercase() else k.label
                if (!previewOnly) eng?.typeChar(s[0])
                if (shift && !capsLock) shift = false
            }
            Kind.SHIFT -> {
                val now = System.currentTimeMillis()
                when {
                    capsLock -> { capsLock = false; shift = false }
                    shift && now - lastShiftTap < 350 -> { capsLock = true }
                    else -> shift = !shift
                }
                lastShiftTap = now
            }
            Kind.BACKSPACE -> if (!previewOnly) eng?.backspace()
            Kind.SPACE -> if (!previewOnly) eng?.space()
            Kind.ENTER -> if (!previewOnly) eng?.enter()
            Kind.SYMBOLS -> { page = Page.SYMBOLS; buildRows() }
            Kind.SYMBOLS2 -> { page = Page.SYMBOLS2; buildRows() }
            Kind.LETTERS -> { page = Page.LETTERS; buildRows() }
        }
        // Return to letters after typing a space from the symbols page, like phone keyboards do.
        if (k.kind == Kind.SPACE && page != Page.LETTERS) { page = Page.LETTERS; buildRows() }
        invalidate()
    }

    private fun finishGlide() {
        val eng = engine ?: return
        if (previewOnly) return
        val candidates = Dictionary.get(context).decodeGlide(glidePoints, letterCenters(), downKey!!.rect.width())
        if (candidates.isEmpty()) return
        val word = if (shift || capsLock) {
            if (capsLock) candidates[0].uppercase() else candidates[0].replaceFirstChar { it.uppercaseChar() }
        } else candidates[0]
        eng.glide(word, candidates)
        if (shift && !capsLock) shift = false
    }

    private fun pickSuggestionCell(cell: Int) {
        val idx = listOf(1, 0, 2)[cell]
        val word = suggestions.getOrNull(idx) ?: return
        feedback()
        if (!previewOnly) engine?.pickSuggestion(word)
    }

    private fun onEngineChanged() {
        val eng = engine
        suggestions = if (Prefs.suggestions && eng != null) eng.suggestions else emptyList()
        if (eng != null && Prefs.autoCapitalize && page == Page.LETTERS && !capsLock) {
            val want = eng.wantsCapital()
            if (want != shift && eng.wordIsEmpty()) shift = want
        }
        invalidate()
    }

    /** Sample suggestions for the settings preview. */
    fun showSampleSuggestions(list: List<String>) {
        suggestions = list
        invalidate()
    }
}
