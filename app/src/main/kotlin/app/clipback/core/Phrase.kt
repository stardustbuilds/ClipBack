package app.clipback.core

/** Turns typed or heard text into plain lower-case words, so the two can be compared. */
object PhraseText {
    private val ones = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    )
    private val tens = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")

    fun words(text: String): List<String> {
        val out = ArrayList<String>()
        val plain = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").lowercase(java.util.Locale.ROOT)
            .replace(Regex("[\u2019\u2018']"), "")
        for (w in Regex("[a-z]+|[0-9]+").findAll(plain).map { it.value }) {
            if (w[0].isDigit()) out += number(w) else out += w
        }
        return out
    }

    private fun number(digits: String): List<String> {
        val n = if (digits.length <= 2) digits.toInt() else return digits.map { ones[it - '0'] }
        return when {
            n < 20 -> listOf(ones[n])
            n % 10 == 0 -> listOf(tens[n / 10])
            else -> listOf(tens[n / 10], ones[n % 10])
        }
    }

    /** Null when the phrase can be used, otherwise what to tell the person. */
    fun problem(text: String): String? {
        val w = words(text)
        val letters = w.sumOf { it.length }
        return when {
            text.isBlank() -> "Type a phrase first."
            text.any { it.isLetter() && it.code > 0x24F } -> "The speech model only knows English, so use English letters."
            letters < 5 -> "That's too short. It would go off by accident all the time."
            w.size > 8 || letters > 48 -> "That's too long. Keep it to 8 words or fewer."
            else -> null
        }
    }

    enum class Strength { SHORT, OK, STRONG }

    /** Longer phrases are heard more reliably. */
    fun strength(text: String): Strength {
        val n = words(text).sumOf { it.length }
        return if (n < 11) Strength.SHORT else if (n < 15) Strength.OK else Strength.STRONG
    }
}

enum class Sensitivity { STRICT, BALANCED, RELAXED }

/** Decides whether the words heard so far contain the trigger phrase, forgiving small mishearings. */
class PhraseMatcher(phrase: String, learned: Collection<String> = emptyList(), sensitivity: Sensitivity) {
    private val target = PhraseText.words(phrase).joinToString("")
    private val allowed = tolerance(target.length, sensitivity)
    private val variants = learned.map { PhraseText.words(it).joinToString("") }
        .filter { it.length >= 5 && it != target }.toSet()

    fun matches(heard: List<String>): Boolean {
        if (target.isEmpty()) return false
        val recent = heard.takeLast(WINDOW)
        if (bestDistance(target, recent, allowed) <= allowed) return true
        return variants.any { bestDistance(it, recent, 0) == 0 }
    }

    companion object {
        private const val WINDOW = 14

        fun tolerance(letters: Int, s: Sensitivity): Int = when (s) {
            Sensitivity.STRICT -> 0
            Sensitivity.BALANCED -> (letters * 0.30).toInt()
            Sensitivity.RELAXED -> (letters * 0.36).toInt()
        }

        /** Smallest edit distance between [target] and any run of whole words, or [cap] + 1. */
        fun bestDistance(target: String, words: List<String>, cap: Int): Int {
            var best = cap + 1
            for (i in words.indices) {
                val run = StringBuilder()
                for (j in i until words.size) {
                    run.append(words[j])
                    if (run.length > target.length + cap) break
                    if (run.length < target.length - cap) continue
                    best = minOf(best, distance(target, run))
                    if (best == 0) return 0
                }
            }
            return best
        }

        fun distance(a: CharSequence, b: CharSequence): Int {
            var prev = IntArray(b.length + 1) { it }
            var cur = IntArray(b.length + 1)
            for (i in 1..a.length) {
                cur[0] = i
                for (j in 1..b.length) {
                    cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                }
                val t = prev; prev = cur; cur = t
            }
            return prev[b.length]
        }

        /** Whether something heard while teaching is close enough to the phrase to be worth learning. */
        fun worthLearning(phrase: String, heard: String): Boolean {
            val a = PhraseText.words(phrase).joinToString("")
            val w = PhraseText.words(heard)
            val b = w.joinToString("")
            if (b.length < 6 || w.size < 2 && b.length < 8) return false
            return distance(a, b) <= maxOf(3, (a.length * 0.5).toInt())
        }
    }
}

/**
 * Splits a phrase into the speech model's own word pieces, so the model can be nudged towards it.
 * The model's vocabulary lists pieces in the order they were learned, which is also merge order.
 */
class WordPieces(tokenLines: Sequence<String>) {
    private val rank = HashMap<String, Int>()

    init {
        for (l in tokenLines) {
            val cut = l.lastIndexOf(' ')
            if (cut > 0) l.substring(cut + 1).toIntOrNull()?.let { rank[l.substring(0, cut)] = it }
        }
    }

    fun split(words: List<String>): List<String>? {
        val out = ArrayList<String>()
        for (w in words) {
            if (rank.containsKey(MARK + w)) { out += MARK + w; continue }
            val t = ArrayList<String>().apply { add(MARK); w.forEach { add(it.toString()) } }
            while (true) {
                var at = -1
                var bestRank = Int.MAX_VALUE
                for (i in 0 until t.size - 1) {
                    val r = rank[t[i] + t[i + 1]] ?: continue
                    if (r < bestRank) { bestRank = r; at = i }
                }
                if (at < 0) break
                t[at] = t[at] + t.removeAt(at + 1)
            }
            if (t.any { it !in rank }) return null
            out += t
        }
        return out
    }

    /** Hint string for the engine: each way of capitalising the first words, separated by "/". */
    fun hints(phrase: String, boost: Float): String {
        val words = PhraseText.words(phrase)
        val n = minOf(3, words.size)
        return (0 until (1 shl n)).mapNotNull { mask ->
            split(words.mapIndexed { i, w ->
                if (i < n && mask shr i and 1 == 1) w.replaceFirstChar { it.uppercaseChar() } else w
            })
        }.distinct().filter { it.first().startsWith(MARK) }
            .joinToString("/") { it.joinToString(" ") + " :$boost" }
    }

    private companion object { const val MARK = "\u2581" }
}
