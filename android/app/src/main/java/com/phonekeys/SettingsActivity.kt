package com.phonekeys

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Keyboard settings: typing mode, theme, size, glide typing, suggestions and autocorrect. */
class SettingsActivity : Activity() {

    private lateinit var preview: QwertyKeyboardView
    private lateinit var laptopPreview: LaptopKeyboardView
    private val rgbChips = LinkedHashMap<String, TextView>()
    private val rgbDots = LinkedHashMap<Int, View>()
    private lateinit var rgbColorRow: LinearLayout
    private lateinit var rgbSpeedLabel: TextView
    private lateinit var rgbSpeedBar: SeekBar

    private fun refreshRgb() {
        if (rgbChips.isEmpty() || !::rgbSpeedBar.isInitialized) return
        val t = KeyboardTheme.current(this)
        val mode = Prefs.rgbMode
        for ((id, chip) in rgbChips) {
            chip.background = t.rounded(if (id == mode) t.accent else t.surface, 18f, this)
            chip.setTextColor(if (id == mode) t.accentText else t.keyText)
        }
        for ((c, dot) in rgbDots) dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(c)
            if (c == Prefs.rgbColor) setStroke(px(3), t.keyText) else setStroke(px(1), t.muted)
        }
        val usesColor = mode == RgbLighting.STATIC || mode == RgbLighting.BREATHING || mode == RgbLighting.REACTIVE
        rgbColorRow.visibility = if (usesColor) View.VISIBLE else View.GONE
        val animated = RgbLighting.isAnimated(mode)
        rgbSpeedLabel.visibility = if (animated) View.VISIBLE else View.GONE
        rgbSpeedBar.visibility = if (animated) View.VISIBLE else View.GONE
    }
    private lateinit var outer: LinearLayout
    private lateinit var list: LinearLayout
    /** Where section() and toggle() add rows: the main list, or the collapsed "More settings". */
    private lateinit var target: LinearLayout
    private lateinit var more: LinearLayout
    private val modeCards = mutableMapOf<String, LinearLayout>()
    private val themeCards = mutableMapOf<String, View>()
    private val osCards = mutableMapOf<String, View>()
    private val dp get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)

        outer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20), px(20), px(20), px(28))
        }
        scroll.addView(list)
        target = list
        more = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        outer.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        preview = QwertyKeyboardView(this).apply { previewOnly = true }
        outer.addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, previewHeight()))
        laptopPreview = LaptopKeyboardView(this).apply { previewOnly = true }
        outer.addView(laptopPreview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
            (resources.displayMetrics.widthPixels * 0.42f).toInt()))
        setContentView(outer)
        outer.padForSystemBars()

        // Header
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply {
            text = "Settings"
            setTextColor(getColor(R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            paint.isFakeBoldText = true
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(Button(this).apply {
            text = "Done"
            isAllCaps = false
            setTextColor(getColor(R.color.text))
            setBackgroundResource(R.drawable.key_bg)
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, px(40)))
        list.addView(header)

        // Typing mode
        section("TYPING MODE")
        val modes = LinearLayout(this)
        modes.addView(modeCard(Prefs.MODE_QWERTY, "▦", "Full‑screen QWERTY",
            "Built‑in, with glide typing"), weighted())
        modes.addView(View(this), LinearLayout.LayoutParams(px(10), 1))
        modes.addView(modeCard(Prefs.MODE_LAPTOP, "▭", "Laptop",
            "Full layout, sideways"), weighted())
        modes.addView(View(this), LinearLayout.LayoutParams(px(10), 1))
        modes.addView(modeCard(Prefs.MODE_PHONE, "▯", "Phone keyboard",
            "Your usual keyboard app"), weighted())
        list.addView(modes, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        refreshModes()

        // Computer
        section("COMPUTER")
        val oses = LinearLayout(this)
        listOf("mac" to "⌘  Mac", "windows" to "⊞  Windows", "linux" to "❯_  Linux").forEachIndexed { i, (id, label) ->
            if (i > 0) oses.addView(View(this), LinearLayout.LayoutParams(px(8), 1))
            val b = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                setTextColor(getColor(R.color.text))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(0, px(12), 0, px(12))
                setOnClickListener { Prefs.computerOs = id; refreshOs(); refreshPreview() }
            }
            osCards[id] = b
            oses.addView(b, weighted())
        }
        list.addView(oses, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        refreshOs()

        // Theme
        section("THEME")
        val themeScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val themes = LinearLayout(this)
        for (t in KeyboardTheme.all(this)) {
            val card = themeCard(t)
            themeCards[t.id] = card
            themes.addView(card, LinearLayout.LayoutParams(px(112), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = px(10)
            })
        }
        themeScroll.addView(themes)
        list.addView(themeScroll)
        refreshThemes()

        // RGB lighting
        section("RGB LIGHTING")
        val fxScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val fx = LinearLayout(this)
        for ((id, name) in RgbLighting.effects) {
            val chip = TextView(this).apply {
                text = name
                setTextColor(getColor(R.color.text))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(px(16), px(10), px(16), px(10))
                setOnClickListener { Prefs.rgbMode = id; refreshRgb(); refreshPreview() }
            }
            rgbChips[id] = chip
            fx.addView(chip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = px(8) })
        }
        fxScroll.addView(fx)
        list.addView(fxScroll)
        rgbColorRow = LinearLayout(this).apply { setPadding(0, px(12), 0, px(4)) }
        for (c in RgbLighting.colors) {
            val dot = View(this).apply {
                tag = Themer.SKIP
                setOnClickListener { Prefs.rgbColor = c; refreshRgb(); refreshPreview() }
            }
            rgbDots[c] = dot
            rgbColorRow.addView(dot, LinearLayout.LayoutParams(px(34), px(34)).apply { marginEnd = px(10) })
        }
        list.addView(rgbColorRow)

        // Size
        section("KEYBOARD SIZE")
        val sizeLabel = TextView(this).apply {
            setTextColor(getColor(R.color.muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }
        fun showSize() { sizeLabel.text = "Height: ${Prefs.keyboardHeightPct}% of the screen" }
        showSize()
        list.addView(sizeLabel)
        list.addView(SeekBar(this).apply {
            max = Prefs.MAX_HEIGHT - Prefs.MIN_HEIGHT
            progress = Prefs.keyboardHeightPct - Prefs.MIN_HEIGHT
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                    Prefs.keyboardHeightPct = p + Prefs.MIN_HEIGHT
                    showSize()
                    preview.layoutParams = preview.layoutParams.apply { height = previewHeight() }
                }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(44)))

        // Typing: just the things people change
        section("TYPING")
        toggle("Glide typing", "Slide across letters to type a word", { Prefs.glideTyping }) { Prefs.glideTyping = it }
        toggle("Suggestions & autocorrect", null, { Prefs.suggestions && Prefs.autocorrect }) {
            Prefs.suggestions = it; Prefs.autocorrect = it
        }
        toggle("Vibrate on keypress", null, { Prefs.vibrate }) { Prefs.vibrate = it }
        toggle("Keep screen on", null, { Prefs.keepScreenOn }) { Prefs.keepScreenOn = it; ScreenOn.apply(this) }

        list.addView(Button(this).apply {
            text = "Try the keyboard"
            isAllCaps = false
            setTextColor(0xFFFFFFFF.toInt())
            tag = "accent"
            backgroundTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.accent))
            setOnClickListener {
                startActivity(Intent(context, KeyboardActivity::class.java).putExtra(KeyboardActivity.EXTRA_DEMO, true))
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(52)).apply { topMargin = px(24) })

        // Everything else, folded away
        val moreToggle = TextView(this).apply {
            text = "More settings  ▾"
            setTextColor(getColor(R.color.accent))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(0, px(22), 0, px(6))
            setOnClickListener {
                val show = more.visibility != View.VISIBLE
                more.visibility = if (show) View.VISIBLE else View.GONE
                text = if (show) "Fewer settings  ▴" else "More settings  ▾"
            }
        }
        list.addView(moreToggle)
        list.addView(more)
        target = more

        section("LIGHTING")
        rgbSpeedLabel = TextView(this).apply {
            text = "Effect speed"
            setTextColor(getColor(R.color.muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, px(8), 0, 0)
        }
        target.addView(rgbSpeedLabel)
        rgbSpeedBar = SeekBar(this).apply {
            max = 4
            progress = Prefs.rgbSpeed - 1
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                    Prefs.rgbSpeed = p + 1; refreshPreview()
                }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        }
        target.addView(rgbSpeedBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(44)))
        toggle("Light up key labels", null, { Prefs.rgbLabels }) { Prefs.rgbLabels = it }

        section("TYPING")
        toggle("Show glide trail", null, { Prefs.glideTrail }) { Prefs.glideTrail = it }
        toggle("Auto‑capitalisation", null, { Prefs.autoCapitalize }) { Prefs.autoCapitalize = it }
        toggle("Double‑space types “. ”", null, { Prefs.doubleSpacePeriod }) { Prefs.doubleSpacePeriod = it }
        toggle("Phone keyboard: predictions", "Let Gboard/Samsung suggest words in phone‑keyboard mode",
            { Prefs.phoneImeSuggestions }) { Prefs.phoneImeSuggestions = it }

        section("KEYBOARD")
        toggle("Number row", null, { Prefs.numberRow }) { Prefs.numberRow = it }
        toggle("Key preview popup", null, { Prefs.keyPopup }) { Prefs.keyPopup = it }
        toggle("Sound on keypress", null, { Prefs.sound }) { Prefs.sound = it }
        toggle("Shortcut rows", "⌘ ⌥ ⌃ ⇧, arrows, Copy/Paste and F‑keys above the keyboard", { Prefs.macRows }) { Prefs.macRows = it }
        toggle("Full screen", "Hide the status and navigation bars", { Prefs.hideSystemBars }) { Prefs.hideSystemBars = it }
        more.addView(Button(this).apply {
            text = "Forget learned words"
            isAllCaps = false
            setTextColor(getColor(R.color.text))
            setBackgroundResource(R.drawable.key_bg)
            setOnClickListener {
                Prefs.learnedWords = emptySet()
                Toast.makeText(context, "Learned words cleared (takes effect after restarting the app)", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, px(42)).apply { topMargin = px(12) })
        target = list
        refreshRgb()

        refreshPreview()
    }

    // ---------- building blocks ----------

    private fun px(v: Int) = (v * dp).toInt()
    private fun weighted() = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    private fun previewHeight() =
        (resources.displayMetrics.heightPixels * Prefs.keyboardHeightPct / 100 * 0.62f).toInt()

    private fun section(title: String) {
        target.addView(TextView(this).apply {
            text = title
            letterSpacing = 0.1f
            setTextColor(getColor(R.color.muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, px(26), 0, px(10))
        })
    }

    private fun card(selected: Boolean): GradientDrawable {
        val t = KeyboardTheme.current(this)
        return t.rounded(t.surface, 14f, this, if (selected) t.accent else 0x00000000)
    }

    override fun onResume() {
        super.onResume()
        ScreenOn.apply(this)
        retheme()
    }

    /** Re‑colour the whole screen in the chosen theme. */
    private fun retheme() {
        Themer.apply(this, outer)
        refreshModes(); refreshOs(); refreshThemes(); refreshRgb()
        refreshPreview()
    }

    private fun modeCard(mode: String, icon: String, title: String, desc: String): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14), px(14), px(14), px(14))
            setOnClickListener { Prefs.typingMode = mode; refreshModes(); refreshPreview() }
        }
        c.addView(TextView(this).apply { text = icon; setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f) })
        c.addView(TextView(this).apply {
            text = title
            setTextColor(getColor(R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            paint.isFakeBoldText = true
            minLines = 2
            setPadding(0, px(6), 0, px(4))
        })
        c.addView(TextView(this).apply {
            text = desc
            setTextColor(getColor(R.color.muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            minLines = 2
        })
        modeCards[mode] = c
        return c
    }

    private fun refreshOs() {
        for ((id, c) in osCards) c.background = card(id == Prefs.computerOs)
    }

    private fun refreshModes() {
        for ((m, c) in modeCards) c.background = card(m == Prefs.typingMode)
    }

    private fun themeCard(t: KeyboardTheme): View {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(6), px(6), px(6), px(8))
            setOnClickListener {
                Prefs.themeId = t.id
                retheme()
            }
        }
        c.addView(ThemeSwatch(this, t), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(70)))
        c.addView(TextView(this).apply {
            text = t.name
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, px(6), 0, 0)
            maxLines = 1
        })
        return c
    }

    private fun refreshThemes() {
        for ((id, c) in themeCards) c.background = card(id == Prefs.themeId)
    }

    private fun toggle(title: String, desc: String?, get: () -> Boolean, set: (Boolean) -> Unit) {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(8), 0, px(8))
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply {
            text = title
            setTextColor(getColor(R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        })
        if (desc != null) texts.addView(TextView(this).apply {
            text = desc
            setTextColor(getColor(R.color.muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        })
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(this).apply {
            isChecked = get()
            setOnCheckedChangeListener { _, v -> set(v); refreshPreview() }
        }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        target.addView(row)
    }

    private fun refreshPreview() {
        val laptopMode = Prefs.typingMode == Prefs.MODE_LAPTOP
        preview.visibility = if (laptopMode) View.GONE else View.VISIBLE
        laptopPreview.visibility = if (laptopMode) View.VISIBLE else View.GONE
        laptopPreview.reloadSettings()
        preview.reloadSettings()
        preview.showSampleSuggestions(listOf("keyboard", "keyboards", "key"))
    }

    /** Small drawing of a keyboard in a theme's colours. */
    private class ThemeSwatch(context: Context, private val t: KeyboardTheme) : View(context) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()
        override fun onDraw(canvas: Canvas) {
            val d = resources.displayMetrics.density
            val bg = t.backgroundDrawable()
            if (bg is GradientDrawable) bg.cornerRadius = 10 * d
            bg.setBounds(0, 0, width, height)
            bg.draw(canvas)
            val rowsKeys = intArrayOf(10, 9, 7)
            val pad = 6 * d
            val rowH = (height - pad * 2) / 4f
            for (row in 0 until 4) {
                val n = if (row < 3) rowsKeys[row] else 3
                val kw = (width - pad * 2) / 10f
                val total = if (row < 3) n * kw else width - pad * 2
                var x = (width - total) / 2f
                for (i in 0 until n) {
                    val w = if (row == 3) (if (i == 1) total * 0.6f else total * 0.2f) else kw
                    r.set(x + 1.2f * d, pad + row * rowH + 1.2f * d, x + w - 1.2f * d, pad + (row + 1) * rowH - 1.2f * d)
                    p.color = when {
                        row == 3 && i == 2 -> t.accent
                        row == 3 -> if (t.borderless) (t.keyText and 0x00FFFFFF) or 0x22000000 else t.specialKey
                        t.borderless -> (t.keyText and 0x00FFFFFF) or 0x33000000
                        else -> t.key
                    }
                    if (t.borderless && row < 3) canvas.drawCircle(r.centerX(), r.centerY(), 1.4f * d, p)
                    else canvas.drawRoundRect(r, 2 * d, 2 * d, p)
                    x += w
                }
            }
        }
    }
}
