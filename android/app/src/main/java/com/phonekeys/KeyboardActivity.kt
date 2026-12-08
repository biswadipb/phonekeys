package com.phonekeys

import android.app.Activity
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class KeyboardActivity : Activity(), KeyCaptureView.Listener {

    private lateinit var capture: KeyCaptureView

    /** Modifier name → its toggle button. Modifiers apply to the next key, then release. */
    private val modButtons = linkedMapOf<String, Button>()
    /** Modifiers that were long‑pressed stay on until tapped again. */
    private val lockedMods = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_keyboard)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        findViewById<TextView>(R.id.title).text = "⌨️  ${Connection.serverName}"
        findViewById<Button>(R.id.disconnect).setOnClickListener {
            Connection.disconnect()
            finish()
        }

        capture = findViewById(R.id.capture)
        capture.listener = this

        buildKeys(findViewById(R.id.keys))

        Connection.onDisconnected = {
            Toast.makeText(this, "Disconnected from Mac", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        if (!Connection.isConnected) { finish(); return }
        capture.postDelayed({ capture.showKeyboard() }, 250)
    }

    override fun onDestroy() {
        super.onDestroy()
        Connection.onDisconnected = null
        if (isFinishing) Connection.disconnect()
    }

    // --- KeyCaptureView.Listener ---

    override fun onText(text: String) {
        val mods = activeMods()
        if (mods.isNotEmpty() && text.codePointCount(0, text.length) == 1 && text != "\n") {
            // e.g. ⌘ + c → Cmd‑C on the Mac
            Connection.sendKey(text, mods)
            releaseMods()
        } else {
            Connection.sendText(text)
        }
    }

    override fun onKey(key: String) = pressKey(key)

    private fun pressKey(key: String) {
        Connection.sendKey(key, activeMods())
        releaseMods()
    }

    private fun activeMods(): List<String> = modButtons.filter { it.value.isSelected }.keys.toList()

    private fun releaseMods() {
        for ((name, btn) in modButtons) if (name !in lockedMods) btn.isSelected = false
    }

    // --- UI ---

    private fun buildKeys(container: LinearLayout) {
        // Row 1: modifiers
        val modRow = row(container)
        listOf("cmd" to "⌘ cmd", "alt" to "⌥ opt", "ctrl" to "⌃ ctrl", "shift" to "⇧ shift").forEach { (name, label) ->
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

        // Row 2: editing + arrows
        val navRow = row(container)
        listOf("escape" to "esc", "tab" to "tab", "left" to "←", "up" to "↑", "down" to "↓",
            "right" to "→", "backspace" to "⌫", "return" to "⏎").forEach { (key, label) ->
            keyButton(navRow, label) { pressKey(key) }
        }

        // Row 3: shortcuts and extra keys, scrollable
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        container.addView(scroll)
        val extra = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        scroll.addView(extra)

        val shortcuts = listOf(
            Triple("Copy", "c", listOf("cmd")),
            Triple("Paste", "v", listOf("cmd")),
            Triple("Cut", "x", listOf("cmd")),
            Triple("Undo", "z", listOf("cmd")),
            Triple("Select all", "a", listOf("cmd")),
            Triple("Spotlight", "space", listOf("cmd")),
            Triple("App switch", "tab", listOf("cmd")),
            Triple("Close", "w", listOf("cmd")),
            Triple("New tab", "t", listOf("cmd")),
        )
        for ((label, key, mods) in shortcuts) {
            keyButton(extra, label, fixedWidth = true) {
                Connection.sendKey(key, (mods + activeMods()).distinct())
                releaseMods()
            }
        }
        listOf("home" to "home", "end" to "end", "pageup" to "pg up", "pagedown" to "pg dn",
            "forwarddelete" to "del ⌦").forEach { (key, label) ->
            keyButton(extra, label, fixedWidth = true) { pressKey(key) }
        }
        for (i in 1..12) keyButton(extra, "F$i", fixedWidth = true) { pressKey("f$i") }
    }

    private fun row(container: LinearLayout): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            container.addView(this, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }

    private fun keyButton(
        parent: LinearLayout, label: String, fixedWidth: Boolean = false, onClick: (View) -> Unit
    ): Button {
        val b = Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(getColor(R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setBackgroundResource(R.drawable.key_bg)
            gravity = Gravity.CENTER
            minWidth = 0
            minimumWidth = 0
            stateListAnimator = null
            setPadding(dp(12), 0, dp(12), 0)
            // Keep focus (and the soft keyboard) on the capture pad.
            isFocusable = false
            setOnClickListener { v ->
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick(v)
            }
        }
        val lp = if (fixedWidth) LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(46))
        else LinearLayout.LayoutParams(0, dp(46), 1f)
        lp.setMargins(dp(3), dp(3), dp(3), dp(3))
        parent.addView(b, lp)
        return b
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
