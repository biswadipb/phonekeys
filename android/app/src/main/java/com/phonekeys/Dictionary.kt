package com.phonekeys

import android.content.Context
import android.graphics.PointF
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.min

/**
 * English word list (assets/words.txt, most common first) plus words the user taught it.
 * Powers completions, autocorrect and glide typing. Everything runs on the phone.
 */
class Dictionary private constructor(context: Context) {

    /** Display form of each word (keeps "I", "I'm", "Monday"…), in frequency order. */
    private val words = ArrayList<String>()
    /** lowercase → rank (0 = most common). */
    private val rank = HashMap<String, Int>()
    private val byFirstLetter = HashMap<Char, MutableList<String>>()

    init {
        Prefs.init(context)
        context.assets.open("words.txt").bufferedReader().useLines { lines ->
            lines.map { it.trim() }.filter { it.isNotEmpty() }.forEach { add(it) }
        }
        Prefs.learnedWords.forEach { add(it) }
    }

    private fun add(w: String) {
        val lower = w.lowercase()
        if (rank.containsKey(lower)) return
        rank[lower] = words.size
        words += w
        byFirstLetter.getOrPut(lower[0]) { ArrayList() } += w
    }

    fun contains(w: String) = rank.containsKey(w.lowercase())

    /** Remember a word so it's suggested and no longer "corrected". */
    fun learn(w: String) {
        if (w.length < 2 || contains(w) || !w.all { TypingEngine.isWordChar(it) }) return
        add(w)
        Prefs.learnedWords = Prefs.learnedWords + w
    }

    /** Match the case of what the user typed (Hello → Hello, HELLO → HELLO). */
    private fun matchCase(candidate: String, typed: String): String = when {
        typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> candidate.uppercase()
        typed.firstOrNull()?.isUpperCase() == true -> candidate.replaceFirstChar { it.uppercaseChar() }
        else -> candidate
    }

    /** Best guesses for a partly typed word: exact word, corrections, then completions. */
    fun suggest(typed: String, n: Int): List<String> {
        val lower = typed.lowercase()
        val out = LinkedHashSet<String>()
        rank[lower]?.let { out += words[it] }
        corrections(lower, 3).forEach { out += it }
        completions(lower, n + 2).forEach { out += it }
        // Put corrections ahead of rare completions, but an exact match always first.
        return out.take(n).map { matchCase(it, typed) }
    }

    /** The word autocorrect should replace [typed] with, or null to leave it alone. */
    fun autocorrect(typed: String): String? {
        val lower = typed.lowercase()
        if (lower.length < 2 && lower != "i") return null
        if (rank.containsKey(lower)) {
            // Fix capitalisation of words like "i", "i'm", "monday".
            val proper = words[rank.getValue(lower)]
            return if (proper != lower && typed == lower) proper else null
        }
        if (typed.any { it.isDigit() }) return null
        val fix = corrections(lower, 1).firstOrNull() ?: return null
        return matchCase(fix, typed)
    }

    private fun completions(prefix: String, n: Int): List<String> {
        if (prefix.isEmpty()) return emptyList()
        val list = byFirstLetter[prefix[0]] ?: return emptyList()
        return list.asSequence()
            .filter { it.length > prefix.length && it.lowercase().startsWith(prefix) }
            .take(n).toList()
    }

    private fun corrections(w: String, n: Int): List<String> {
        if (w.length < 2) return emptyList()
        val maxD = if (w.length <= 4) 1 else 2
        val scored = ArrayList<Pair<String, Double>>()
        for (cand in words) {
            val c = cand.lowercase()
            if (abs(c.length - w.length) > maxD) continue
            val d = distance(w, c, maxD)
            if (d > maxD) continue
            // Same first letter is a strong hint; frequency breaks ties.
            val score = d + (if (c[0] != w[0]) 0.6 else 0.0) + ln(rank.getValue(c) + 2.0) * 0.12
            scored += cand to score
        }
        return scored.sortedBy { it.second }.take(n).map { it.first }
    }

    /** Damerau–Levenshtein distance with keyboard‑neighbour substitutions counting as 0.6. */
    private fun distance(a: String, b: String, cap: Int): Double {
        val m = a.length; val n = b.length
        val d = Array(m + 1) { DoubleArray(n + 1) }
        for (i in 0..m) d[i][0] = i.toDouble()
        for (j in 0..n) d[0][j] = j.toDouble()
        for (i in 1..m) {
            var rowMin = Double.MAX_VALUE
            for (j in 1..n) {
                val sub = if (a[i - 1] == b[j - 1]) 0.0 else if (neighbours(a[i - 1], b[j - 1])) 0.7 else 1.0
                // Missing or extra doubled letters ("helo" → "hello") are very common typos: cheap.
                val ins = if (j > 1 && b[j - 1] == b[j - 2]) 0.4 else 1.0
                val del = if (i > 1 && a[i - 1] == a[i - 2]) 0.4 else 1.0
                var v = min(min(d[i - 1][j] + del, d[i][j - 1] + ins), d[i - 1][j - 1] + sub)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = min(v, d[i - 2][j - 2] + 0.8)
                d[i][j] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > cap + 0.5) return cap + 1.0
        }
        return d[m][n]
    }

    // ---------- glide typing ----------

    /**
     * Turn a swipe path into likely words: compare the path's shape against the ideal
     * key‑to‑key path of every word that starts and ends near the right keys.
     */
    fun decodeGlide(path: List<PointF>, keys: Map<Char, PointF>, keyWidth: Float): List<String> {
        if (path.size < 2 || keys.isEmpty()) return emptyList()
        val user = resample(path, SAMPLES)
        val starts = nearbyKeys(path.first(), keys, keyWidth * 1.1f)
        val ends = nearbyKeys(path.last(), keys, keyWidth * 1.1f)
        val userLen = length(path)

        val scored = ArrayList<Pair<String, Double>>()
        for (s in starts) {
            val list = byFirstLetter[s] ?: continue
            for (w in list) {
                val lw = w.lowercase().filter { it.isLetter() }
                if (lw.length < 2 || lw.last() !in ends) continue
                if (lw.any { it !in keys }) continue
                val pts = ArrayList<PointF>()
                for (ch in lw) {
                    val p = keys.getValue(ch)
                    if (pts.isEmpty() || pts.last() != p) pts += p
                }
                if (pts.size < 2) continue
                // Every letter's key should be close to the path somewhere.
                if (!pts.all { k -> user.any { u -> hypot(u.x - k.x, u.y - k.y) < keyWidth * 1.05f } }) continue
                val ideal = resample(pts, SAMPLES)
                var sum = 0.0
                for (i in 0 until SAMPLES) sum += hypot(user[i].x - ideal[i].x, user[i].y - ideal[i].y)
                val shape = sum / SAMPLES / keyWidth
                val lenRatio = (userLen + 1) / (length(pts) + 1)
                val score = shape + abs(ln(lenRatio)) * 0.6 + ln(rank.getValue(w.lowercase()) + 2.0) * 0.06
                scored += w to score
            }
        }
        return scored.sortedBy { it.second }.take(4).map { it.first }
    }

    private fun nearbyKeys(p: PointF, keys: Map<Char, PointF>, radius: Float): Set<Char> {
        val near = keys.filter { hypot(it.value.x - p.x, it.value.y - p.y) < radius }.keys
        return near.ifEmpty { setOf(keys.minByOrNull { hypot(it.value.x - p.x, it.value.y - p.y) }!!.key) }
    }

    private fun length(pts: List<PointF>): Float {
        var l = 0f
        for (i in 1 until pts.size) l += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        return l
    }

    private fun resample(pts: List<PointF>, n: Int): List<PointF> {
        val total = length(pts)
        if (total == 0f) return List(n) { PointF(pts[0].x, pts[0].y) }
        val step = total / (n - 1)
        val out = ArrayList<PointF>(n)
        out += PointF(pts[0].x, pts[0].y)
        var acc = 0f
        var i = 1
        var prev = PointF(pts[0].x, pts[0].y)
        while (i < pts.size && out.size < n) {
            val cur = pts[i]
            val d = hypot(cur.x - prev.x, cur.y - prev.y)
            if (acc + d >= step && d > 0) {
                val t = (step - acc) / d
                val np = PointF(prev.x + t * (cur.x - prev.x), prev.y + t * (cur.y - prev.y))
                out += np
                prev = np
                acc = 0f
            } else {
                acc += d
                prev = PointF(cur.x, cur.y)
                i++
            }
        }
        while (out.size < n) out += PointF(pts.last().x, pts.last().y)
        return out
    }

    companion object {
        private const val SAMPLES = 32

        private val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        private val pos: Map<Char, Pair<Int, Int>> = buildMap {
            rows.forEachIndexed { r, row -> row.forEachIndexed { c, ch -> put(ch, r to c) } }
        }

        private fun neighbours(a: Char, b: Char): Boolean {
            val pa = pos[a] ?: return false
            val pb = pos[b] ?: return false
            return abs(pa.first - pb.first) <= 1 && abs(pa.second - pb.second) <= 1
        }

        @Volatile private var instance: Dictionary? = null

        fun get(context: Context): Dictionary =
            instance ?: synchronized(this) {
                instance ?: Dictionary(context.applicationContext).also { instance = it }
            }
    }
}
