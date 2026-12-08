package com.phonekeys

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.InputType
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager

/**
 * A view that receives everything the on‑screen keyboard (Gboard, Samsung, SwiftKey…) types
 * and turns it into text / key events, without keeping any text locally.
 */
class KeyCaptureView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    interface Listener {
        fun onText(text: String)
        fun onKey(key: String)
    }

    var listener: Listener? = null

    /** False while the built‑in QWERTY keyboard is used: the pad then only shows what's typed. */
    var imeEnabled = true
        set(v) { field = v; invalidate() }

    private fun sp(v: Float) =
        android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    /** Last few characters typed, shown as feedback in the middle of the pad. */
    private val echo = StringBuilder()

    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9AA0AE.toInt()
        textAlign = Paint.Align.CENTER
        textSize = sp(15f)
    }
    private val echoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFECEEF3.toInt()
        textAlign = Paint.Align.CENTER
        textSize = sp(26f)
    }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onCheckIsTextEditor() = imeEnabled

    fun applyTheme(t: KeyboardTheme) {
        echoPaint.color = t.keyText
        hintPaint.color = (t.keyText and 0x00FFFFFF) or 0x99000000.toInt()
        invalidate()
    }

    /** Show text typed by the built‑in keyboard. */
    fun echoText(t: String) {
        echo.append(t.replace('\n', '⏎'))
        trimEcho()
    }

    fun echoBackspace() {
        if (echo.isNotEmpty()) {
            echo.setLength(echo.length - Character.charCount(echo.codePointBefore(echo.length)))
            invalidate()
        }
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        // "Visible password" turns off autocorrect/prediction in most keyboards, so every
        // keypress arrives immediately instead of being held back as a composing word.
        Prefs.init(context)
        outAttrs.inputType = if (Prefs.phoneImeSuggestions) {
            // Let the keyboard app predict and autocorrect. Corrections arrive as composing text,
            // which CaptureConnection mirrors with backspaces.
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        } else {
            InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            EditorInfo.IME_FLAG_NO_FULLSCREEN or
            EditorInfo.IME_ACTION_NONE
        outAttrs.initialSelStart = 0
        outAttrs.initialSelEnd = 0
        return CaptureConnection()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP && imeEnabled) {
            showKeyboard()
            performClick()
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    fun showKeyboard() {
        requestFocus()
        val imm = context.getSystemService(InputMethodManager::class.java)
        imm.restartInput(this)
        imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
    }

    // Hardware keys and keys the IME sends as raw KeyEvents.
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val named = when (keyCode) {
            KeyEvent.KEYCODE_DEL -> "backspace"
            KeyEvent.KEYCODE_FORWARD_DEL -> "forwarddelete"
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> "return"
            KeyEvent.KEYCODE_TAB -> "tab"
            KeyEvent.KEYCODE_ESCAPE -> "escape"
            KeyEvent.KEYCODE_DPAD_LEFT -> "left"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
            KeyEvent.KEYCODE_DPAD_UP -> "up"
            KeyEvent.KEYCODE_DPAD_DOWN -> "down"
            KeyEvent.KEYCODE_MOVE_HOME -> "home"
            KeyEvent.KEYCODE_MOVE_END -> "end"
            KeyEvent.KEYCODE_PAGE_UP -> "pageup"
            KeyEvent.KEYCODE_PAGE_DOWN -> "pagedown"
            else -> null
        }
        if (named != null) { key(named); return true }

        val ch = event.unicodeChar
        if (ch != 0) { text(String(Character.toChars(ch))); return true }
        return super.onKeyDown(keyCode, event)
    }

    private fun text(t: String) {
        if (t.isEmpty()) return
        listener?.onText(t)
        echo.append(t.replace('\n', '⏎'))
        trimEcho()
    }

    private fun key(k: String) {
        listener?.onKey(k)
        if (k == "backspace" && echo.isNotEmpty()) {
            echo.setLength(echo.length - Character.charCount(echo.codePointBefore(echo.length)))
            invalidate()
        }
    }

    private fun trimEcho() {
        if (echo.length > 18) echo.delete(0, echo.length - 18)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        if (echo.isNotEmpty()) {
            canvas.drawText(echo.toString(), cx, cy, echoPaint)
            if (imeEnabled) canvas.drawText("Tap to show keyboard", cx, cy + echoPaint.textSize * 1.4f, hintPaint)
        } else if (imeEnabled) {
            canvas.drawText("Tap here and start typing", cx, cy, hintPaint)
            canvas.drawText("Keys go straight to your computer", cx, cy + hintPaint.textSize * 1.5f, hintPaint)
        } else if (height > hintPaint.textSize * 3) {
            canvas.drawText("Type below — it goes straight to your computer", cx, cy, hintPaint)
        }
    }

    /**
     * Translates IME calls into keystrokes. Some keyboards still "compose" a word before
     * committing it; we mirror that on the Mac by diffing the composing text as it changes.
     */
    private inner class CaptureConnection : BaseInputConnection(this@KeyCaptureView, false) {
        private var composing = ""

        private fun replaceComposing(newText: String) {
            val old = composing
            var prefix = 0
            while (prefix < old.length && prefix < newText.length && old[prefix] == newText[prefix]) prefix++
            // Don't split a surrogate pair.
            if (prefix > 0 && Character.isHighSurrogate(old[prefix - 1])) prefix--
            val toDelete = old.codePointCount(prefix, old.length)
            repeat(toDelete) { key("backspace") }
            if (newText.length > prefix) text(newText.substring(prefix))
        }

        override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
            replaceComposing(text.toString())
            composing = ""
            return true
        }

        override fun setComposingText(text: CharSequence, newCursorPosition: Int): Boolean {
            replaceComposing(text.toString())
            composing = text.toString()
            return true
        }

        override fun finishComposingText(): Boolean {
            composing = ""
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            repeat(beforeLength.coerceAtMost(200)) { key("backspace") }
            repeat(afterLength.coerceAtMost(200)) { key("forwarddelete") }
            return true
        }

        override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean =
            deleteSurroundingText(beforeLength, afterLength)

        override fun performEditorAction(actionCode: Int): Boolean {
            key("return")
            return true
        }

        // Nothing is stored locally, so report an empty field. Keyboards then send
        // backspace as a KEYCODE_DEL event, which onKeyDown handles.
        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence = ""
        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence = ""
    }
}
