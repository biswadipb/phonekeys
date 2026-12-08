package com.phonekeys

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.widget.PopupMenu
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * The typing screen. Two modes:
 *  - Phone keyboard: the phone's own keyboard app (Gboard, Samsung…) types into the pad.
 *  - QWERTY: PhoneKeys' built‑in full‑screen keyboard with glide typing and suggestions.
 */
class KeyboardActivity : Activity(), KeyCaptureView.Listener {

    private lateinit var root: LinearLayout
    private lateinit var capture: KeyCaptureView
    private lateinit var qwerty: QwertyKeyboardView
    private lateinit var laptop: LaptopKeyboardView
    private lateinit var echo: TextView
    private val echoText = StringBuilder()
    private lateinit var keysContainer: LinearLayout
    private lateinit var title: TextView
    private lateinit var modeButton: Button
    private lateinit var engine: TypingEngine
    private val allButtons = mutableListOf<Button>()

    /** Modifier name → its toggle button. Modifiers apply to the next key, then release. */
    private val modButtons = linkedMapOf<String, Button>()
    /** Modifiers that were long‑pressed stay on until tapped again. */
    private val lockedMods = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        setContentView(R.layout.activity_keyboard)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        root = findViewById(R.id.root)
        root.padForSystemBars { Prefs.typingMode == Prefs.MODE_LAPTOP }
        title = findViewById(R.id.title)
        title.text = if (intent.getBooleanExtra(EXTRA_DEMO, false)) "Demo — not connected" else Connection.serverName
        capture = findViewById(R.id.capture)
        capture.listener = this
        qwerty = findViewById(R.id.qwerty)
        qwerty.drawBackground = false
        laptop = findViewById(R.id.laptop)
        laptop.drawBackground = false
        echo = findViewById(R.id.echo)
        laptop.output = object : LaptopKeyboardView.Output {
            override fun text(s: String) {
                Connection.sendText(s)
                showEcho(s)
            }
            override fun key(name: String, mods: List<String>) {
                Connection.sendKey(name, mods)
                if (mods.isEmpty() && name == "backspace") showEcho(null)
                else if (mods.isEmpty() && name == "return") showEcho("⏎ ")
            }
        }
        keysContainer = findViewById(R.id.keys)
        modeButton = findViewById(R.id.mode)

        val disconnect = findViewById<Button>(R.id.disconnect)
        disconnect.setOnClickListener { Connection.disconnect(); finish() }
        val settings = findViewById<Button>(R.id.settings)
        settings.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        modeButton.setOnClickListener { v ->
            val menu = PopupMenu(this, v)
            menu.menu.add(0, 1, 0, "▦  Full‑screen QWERTY")
            menu.menu.add(0, 2, 1, "▭  Laptop (landscape)")
            menu.menu.add(0, 3, 2, "▯  Phone keyboard")
            menu.setOnMenuItemClickListener {
                Prefs.typingMode = when (it.itemId) {
                    1 -> Prefs.MODE_QWERTY
                    2 -> Prefs.MODE_LAPTOP
                    else -> Prefs.MODE_PHONE
                }
                applyMode()
                true
            }
            menu.show()
        }
        allButtons += listOf(disconnect, settings, modeButton)

        engine = TypingEngine(Dictionary.get(this), object : TypingEngine.Sink {
            override fun text(s: String) {
                capture.echoText(s)
                onText(s)
            }
            override fun key(name: String) {
                if (name == "backspace") capture.echoBackspace() else if (name == "return") capture.echoText("\n")
                sendKeyWithMods(name)
            }
        })
        qwerty.engine = engine

        buildKeys(keysContainer)

        Connection.onDisconnected = {
            Toast.makeText(this, "Disconnected", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        ScreenOn.apply(this)
        if (!Connection.isConnected && !intent.getBooleanExtra(EXTRA_DEMO, false)) { finish(); return }
        // Settings may have changed while we were away.
        if (builtForOs != Prefs.computerOs) {
            keysContainer.removeAllViews(); modButtons.clear(); lockedMods.clear()
            allButtons.retainAll(listOf(findViewById(R.id.disconnect), findViewById(R.id.settings), modeButton))
            buildKeys(keysContainer)
        }
        qwerty.reloadSettings()
        laptop.reloadSettings()
        applyTheme()
        applyMode()
    }

    override fun onDestroy() {
        super.onDestroy()
        Connection.onDisconnected = null
        if (isFinishing) Connection.disconnect()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applySystemBars()
    }

    // --- Modes ---

    private fun applyMode() {
        val mode = Prefs.typingMode
        val qwertyMode = mode == Prefs.MODE_QWERTY
        val laptopMode = mode == Prefs.MODE_LAPTOP
        val imm = getSystemService(InputMethodManager::class.java)
        modeButton.text = when (mode) {
            Prefs.MODE_LAPTOP -> "▭ Laptop ▾"
            Prefs.MODE_PHONE -> "▯ Phone ▾"
            else -> "▦ QWERTY ▾"
        }
        keysContainer.visibility = if (Prefs.macRows && !laptopMode) View.VISIBLE else View.GONE
        capture.visibility = if (laptopMode) View.GONE else View.VISIBLE
        laptop.visibility = if (laptopMode) View.VISIBLE else View.GONE
        // Laptop mode is just the keyboard: no title, buttons or echo. Close with volume up + down.
        findViewById<View>(R.id.top_bar).visibility = if (laptopMode) View.GONE else View.VISIBLE
        echo.visibility = View.GONE
        if (laptopMode && !closeHintShown) {
            closeHintShown = true
            Toast.makeText(this, "Press volume up + volume down together to close", Toast.LENGTH_LONG).show()
        }
        requestedOrientation = if (laptopMode) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

        if (laptopMode) {
            imm.hideSoftInputFromWindow(capture.windowToken, 0)
            capture.imeEnabled = false
            qwerty.visibility = View.GONE
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        } else if (qwertyMode) {
            capture.imeEnabled = false
            imm.hideSoftInputFromWindow(capture.windowToken, 0)
            capture.clearFocus()
            qwerty.visibility = View.VISIBLE
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            sizeKeyboard()
        } else {
            capture.imeEnabled = true
            qwerty.visibility = View.GONE
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            imm.restartInput(capture)
            capture.postDelayed({ capture.showKeyboard() }, 250)
        }
        // Laptop mode draws under the camera cutout too, so the keyboard uses every pixel.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = when {
                !laptopMode -> WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else -> WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        root.requestApplyInsets()
        applySystemBars()
    }

    private var closeHintShown = false
    private val volumeDown = HashMap<Int, Long>()   // volume key → when it went down

    /**
     * Laptop mode has no buttons, so volume up + volume down pressed together closes the app.
     * (Android doesn't let apps read the power button.) Volume keys don't change the volume here.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (Prefs.typingMode != Prefs.MODE_LAPTOP ||
            (code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN)) {
            return super.dispatchKeyEvent(event)
        }
        val now = event.eventTime
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) {
                volumeDown[code] = now
                val other = if (code == KeyEvent.KEYCODE_VOLUME_UP) KeyEvent.KEYCODE_VOLUME_DOWN else KeyEvent.KEYCODE_VOLUME_UP
                // "Together": the other one is still held, or was pressed within the last 0.6 s.
                val t = volumeDown[other]
                if (t != null && now - t < 600) closeApp()
            }
            KeyEvent.ACTION_UP -> volumeDown.remove(code)?.let { downAt ->
                // Keep a short memory of the release so a slightly staggered press still counts.
                if (now - downAt < 600) volumeDown[code] = now
                window.decorView.postDelayed({ volumeDown.remove(code) }, 600)
            }
        }
        return true
    }

    private fun closeApp() {
        Connection.disconnect()
        finishAffinity()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (Prefs.typingMode == Prefs.MODE_QWERTY) sizeKeyboard()
    }

    /** Last few characters typed in laptop mode, shown in the top bar. null = backspace. */
    private fun showEcho(s: String?) {
        if (s == null) { if (echoText.isNotEmpty()) echoText.setLength(echoText.length - 1) }
        else echoText.append(s.replace('\n', '⏎'))
        if (echoText.length > 60) echoText.delete(0, echoText.length - 60)
        echo.text = echoText
    }

    /** Built‑in keyboard height = chosen percentage of the screen. */
    private fun sizeKeyboard() {
        val screenH = resources.displayMetrics.heightPixels
        val h = screenH * Prefs.keyboardHeightPct / 100
        val lp = qwerty.layoutParams
        if (lp.height != h) { lp.height = h; qwerty.layoutParams = lp }
    }

    private fun applySystemBars() {
        val hide = Prefs.typingMode == Prefs.MODE_LAPTOP ||
            (Prefs.typingMode != Prefs.MODE_PHONE && Prefs.hideSystemBars)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val c = window.insetsController ?: return
            if (hide) {
                c.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else c.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (hide)
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            else 0
        }
    }

    private fun applyTheme() {
        val t = KeyboardTheme.current(this)
        root.background = t.backgroundDrawable()
        window.statusBarColor = t.background.first()
        window.navigationBarColor = t.background.last()
        title.setTextColor(t.keyText)
        echo.setTextColor(t.keyText)
        capture.background = GradientDrawable().apply {
            cornerRadius = 16 * resources.displayMetrics.density
            setColor((t.keyText and 0x00FFFFFF) or 0x14000000)
        }
        capture.applyTheme(t)
        for (b in allButtons + modButtons.values) {
            b.background = t.buttonBackground(this)
            b.setTextColor(t.buttonTextColors())
        }
        qwerty.theme = t
        laptop.theme = t
    }

    // --- KeyCaptureView.Listener (phone keyboard mode) and engine output ---

    override fun onText(text: String) {
        val mods = activeMods()
        if (mods.isNotEmpty() && text.codePointCount(0, text.length) == 1 && text != "\n") {
            // e.g. ⌘ + c → Cmd‑C on the computer
            Connection.sendKey(text, mods)
            releaseMods()
            engine.reset()
        } else {
            Connection.sendText(text)
        }
    }

    override fun onKey(key: String) = sendKeyWithMods(key)

    private fun sendKeyWithMods(key: String) {
        val mods = activeMods()
        Connection.sendKey(key, mods)
        if (mods.isNotEmpty()) engine.reset()
        releaseMods()
    }

    /** Keys from the extra rows (arrows, esc, shortcuts…) move the cursor, so word tracking restarts. */
    private fun extraKey(key: String, extraMods: List<String> = emptyList()) {
        Connection.sendKey(key, (extraMods + activeMods()).distinct())
        releaseMods()
        engine.reset()
    }

    private fun activeMods(): List<String> = modButtons.filter { it.value.isSelected }.keys.toList()

    private fun releaseMods() {
        for ((name, btn) in modButtons) if (name !in lockedMods) btn.isSelected = false
    }

    // --- Extra rows: modifiers, navigation, shortcuts ---

    private var builtForOs = ""

    private fun buildKeys(container: LinearLayout) {
        builtForOs = Prefs.computerOs
        val mac = Prefs.computerOs == "mac"
        val modRow = row(container)
        val modKeys = if (mac) listOf("cmd" to "⌘ cmd", "alt" to "⌥ opt", "ctrl" to "⌃ ctrl", "shift" to "⇧ shift")
        else listOf("ctrl" to "ctrl", "alt" to "alt", "shift" to "⇧ shift",
            "super" to if (Prefs.computerOs == "windows") "⊞ win" else "❖ super")
        modKeys.forEach { (name, label) ->
            val b = keyButton(modRow, label) { v ->
                lockedMods.remove(name)
                v.isSelected = !v.isSelected
            }
            b.setOnLongClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                v.isSelected = true
                lockedMods.add(name)
                Toast.makeText(this, "$label locked — tap to release", Toast.LENGTH_SHORT).show()
                true
            }
            modButtons[name] = b
        }

        val navRow = row(container)
        listOf("escape" to "esc", "tab" to "tab", "left" to "←", "up" to "↑", "down" to "↓",
            "right" to "→", "backspace" to "⌫", "return" to "⏎").forEach { (key, label) ->
            keyButton(navRow, label) { extraKey(key) }
        }

        val scroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        container.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val extra = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        scroll.addView(extra)

        val p = if (mac) "cmd" else "ctrl"
        val shortcuts = listOf(
            Triple("Copy", "c", listOf(p)), Triple("Paste", "v", listOf(p)),
            Triple("Cut", "x", listOf(p)), Triple("Undo", "z", listOf(p)),
            Triple("Select all", "a", listOf(p)),
            if (mac) Triple("Spotlight", "space", listOf("cmd"))
            else Triple(if (Prefs.computerOs == "windows") "Start" else "Activities", "super", emptyList()),
            Triple("App switch", "tab", listOf(if (mac) "cmd" else "alt")),
            Triple("Close", "w", listOf(p)), Triple("New tab", "t", listOf(p)),
        )
        for ((label, key, mods) in shortcuts) keyButton(extra, label, fixedWidth = true) { extraKey(key, mods) }
        listOf("home" to "home", "end" to "end", "pageup" to "pg up", "pagedown" to "pg dn",
            "forwarddelete" to "del ⌦").forEach { (key, label) ->
            keyButton(extra, label, fixedWidth = true) { extraKey(key) }
        }
        for (i in 1..12) keyButton(extra, "F$i", fixedWidth = true) { extraKey("f$i") }
    }

    private fun row(container: LinearLayout): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            container.addView(this, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }

    private fun keyButton(
        parent: LinearLayout, label: String, fixedWidth: Boolean = false, onClick: (View) -> Unit
    ): Button {
        val b = Button(this).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            stateListAnimator = null
            setPadding(dp(10), 0, dp(10), 0)
            isFocusable = false
            setOnClickListener { v ->
                if (Prefs.vibrate) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick(v)
            }
        }
        val lp = if (fixedWidth) LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(40))
        else LinearLayout.LayoutParams(0, dp(40), 1f)
        lp.setMargins(dp(2), dp(2), dp(2), dp(2))
        parent.addView(b, lp)
        allButtons += b
        return b
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        /** Opens the keyboard without a connection (used for screenshots and trying the layout). */
        const val EXTRA_DEMO = "demo"
    }
}
