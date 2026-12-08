package com.phonekeys

/**
 * Word‑level typing logic for the built‑in keyboard. It knows what the current word is,
 * so it can offer suggestions, autocorrect on space, undo a correction with backspace,
 * auto‑capitalise sentences and turn a double space into ". ".
 *
 * Output goes to [sink]; nothing is stored on the phone apart from the current word.
 */
class TypingEngine(private val dict: Dictionary, private val sink: Sink) {

    interface Sink {
        fun text(s: String)
        fun key(name: String)
    }

    /** Called whenever suggestions or capitalisation state change. */
    var onStateChanged: (() -> Unit)? = null

    var suggestions: List<String> = emptyList()
        private set

    private val word = StringBuilder()
    /** Last few characters sent, to decide on auto‑caps and spacing. */
    private val history = StringBuilder()
    private var afterGlide = false
    private var glideAlternatives: List<String> = emptyList()
    /** (what the user typed, what we replaced it with) — undone by an immediate backspace. */
    private var lastCorrection: Pair<String, String>? = null
    private var lastSpaceAt = 0L

    fun wordIsEmpty() = word.isEmpty()

    fun wantsCapital(): Boolean {
        if (!Prefs.autoCapitalize) return false
        val h = history.toString()
        if (h.isEmpty()) return true
        val trimmed = h.trimEnd(' ')
        if (trimmed.isEmpty()) return true
        return h.endsWith(" ") && trimmed.last() in ".!?" || h.endsWith("\n")
    }

    /** Forget context, e.g. after a shortcut or arrow key moved the cursor on the computer. */
    fun reset() {
        word.clear(); history.clear(); afterGlide = false
        glideAlternatives = emptyList(); lastCorrection = null
        update()
    }

    fun typeChar(c: Char) {
        lastCorrection = null
        if (isWordChar(c)) {
            if (afterGlide) send(" ")
            afterGlide = false
            glideAlternatives = emptyList()
            word.append(c)
            send(c.toString())
        } else {
            // Punctuation ends the word. Correct it first, and glue the mark to the word.
            if (c in ".,!?;:" && word.isNotEmpty() && !afterGlide) autocorrectCurrent()
            afterGlide = false
            glideAlternatives = emptyList()
            word.clear()
            send(c.toString())
        }
        update()
    }

    fun space() {
        val now = System.currentTimeMillis()
        val h = history.toString()
        if (Prefs.doubleSpacePeriod && word.isEmpty() && !afterGlide && now - lastSpaceAt < 700 &&
            h.endsWith(" ") && h.length >= 2 && h[h.length - 2].isLetterOrDigit()
        ) {
            sink.key("backspace"); history.setLength(history.length - 1)
            send(". ")
            lastSpaceAt = 0
            update()
            return
        }
        if (!afterGlide && word.isNotEmpty()) autocorrectCurrent()
        afterGlide = false
        glideAlternatives = emptyList()
        word.clear()
        send(" ")
        lastSpaceAt = now
        update()
    }

    fun enter() {
        afterGlide = false
        glideAlternatives = emptyList()
        lastCorrection = null
        word.clear()
        sink.key("return")
        history.append('\n'); trimHistory()
        update()
    }

    fun backspace() {
        val corr = lastCorrection
        if (corr != null && history.endsWith(corr.second + " ")) {
            // Undo the autocorrection and remember the word the user really meant.
            repeat(corr.second.codePointCount(0, corr.second.length) + 1) { sink.key("backspace") }
            history.setLength(history.length - corr.second.length - 1)
            send(corr.first + " ")
            dict.learn(corr.first)
            lastCorrection = null
            update()
            return
        }
        lastCorrection = null
        if (afterGlide && word.isNotEmpty()) {
            // Like phone keyboards: backspace right after a glided word deletes the whole word.
            repeat(word.codePointCount(0, word.length)) { sink.key("backspace") }
            history.setLength(maxOf(0, history.length - word.length))
            word.clear()
            afterGlide = false
            glideAlternatives = emptyList()
            update()
            return
        }
        sink.key("backspace")
        if (word.isNotEmpty()) word.setLength(word.length - 1)
        if (history.isNotEmpty()) history.setLength(history.length - 1)
        update()
    }

    fun glide(chosen: String, candidates: List<String>) {
        lastCorrection = null
        val h = history.toString()
        if (afterGlide || (h.isNotEmpty() && !h.last().isWhitespace() && h.last() !in "([{\"'")) send(" ")
        word.clear(); word.append(chosen)
        send(chosen)
        afterGlide = true
        val cap = chosen.firstOrNull()?.isUpperCase() == true
        glideAlternatives = candidates.map { if (cap) it.replaceFirstChar { c -> c.uppercaseChar() } else it }
            .let { listOf(chosen) + it.filter { w -> w != chosen } }
        update()
    }

    fun pickSuggestion(picked: String) {
        // The "literal" suggestion is shown in quotes.
        val s = picked.removePrefix("\u201C").removeSuffix("\u201D")
        lastCorrection = null
        if (afterGlide) {
            replaceWord(s)
            glideAlternatives = listOf(s) + glideAlternatives.filter { it != s }
            dict.learn(s)
            update()
            return
        }
        if (word.isNotEmpty()) replaceWord(s)
        else send(s)
        dict.learn(s)
        word.clear()
        send(" ")
        update()
    }

    // ---------- internals ----------

    private fun replaceWord(s: String) {
        repeat(word.codePointCount(0, word.length)) { sink.key("backspace") }
        history.setLength(maxOf(0, history.length - word.length))
        send(s)
        word.clear(); word.append(s)
    }

    private fun autocorrectCurrent() {
        if (!Prefs.autocorrect) return
        val typed = word.toString()
        val fix = dict.autocorrect(typed) ?: return
        if (fix == typed) return
        replaceWord(fix)
        lastCorrection = typed to fix
    }

    private fun send(s: String) {
        sink.text(s)
        history.append(s); trimHistory()
    }

    private fun trimHistory() {
        if (history.length > 64) history.delete(0, history.length - 64)
    }

    private fun update() {
        suggestions = when {
            afterGlide && glideAlternatives.isNotEmpty() -> glideAlternatives.take(3)
            word.isNotEmpty() -> {
                val typed = word.toString()
                val list = dict.suggest(typed, 3)
                val best = list.firstOrNull()
                if (best == null) listOf(typed)
                else if (best.equals(typed, ignoreCase = true)) list
                // centre = best guess, left = exactly what was typed, right = next guess
                else listOf(best, "“$typed”") + list.drop(1).take(1)
            }
            else -> emptyList()
        }
        onStateChanged?.invoke()
    }

    companion object {
        fun isWordChar(c: Char) = c.isLetterOrDigit() || c == '\''
    }
}
