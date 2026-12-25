package app.clipback.core

import kotlin.math.sqrt

enum class LockStrictness { LENIENT, BALANCED, STRICT }

/** Comparing voiceprints. A voiceprint is a list of numbers; audio can't be rebuilt from it. */
object VoiceMath {
    fun normalize(v: FloatArray): FloatArray {
        val n = sqrt(v.fold(0.0) { s, x -> s + x.toDouble() * x })
        return if (n < 1e-9) v.copyOf() else FloatArray(v.size) { (v[it] / n).toFloat() }
    }

    fun similarity(a: FloatArray, b: FloatArray): Float {
        var s = 0.0
        for (i in a.indices) s += a[i].toDouble() * b[i]
        return s.toFloat()
    }

    fun centroid(prints: List<FloatArray>): FloatArray {
        val sum = FloatArray(prints[0].size)
        for (p in prints) for (i in sum.indices) sum[i] += p[i]
        return normalize(sum)
    }

    /** How alike this person's own takes are: the yardstick for deciding whether a new one is theirs. */
    fun selfSimilarity(prints: List<FloatArray>): Float {
        if (prints.size < 2) return 0.7f
        return prints.indices.map { i -> similarity(prints[i], centroid(prints.filterIndexed { j, _ -> j != i })) }.average().toFloat()
    }

    /**
     * The score a voice must reach. It's a share of [selfSimilarity] rather than one fixed number,
     * because the same phrase scores higher for everybody than ordinary speech does. The shares come
     * from tests on 40 real speakers and 30 synthetic voices.
     */
    fun threshold(prints: List<FloatArray>, s: LockStrictness): Float = maxOf(
        0.22f,
        selfSimilarity(prints) * when (s) {
            LockStrictness.LENIENT -> 0.50f
            LockStrictness.BALANCED -> 0.62f
            LockStrictness.STRICT -> 0.75f
        },
    )

    /**
     * How well each sample agrees with the others, used to spot a bad take (a cough, a TV, another
     * person) before it weakens the voiceprint.
     */
    fun outlier(prints: List<FloatArray>, limit: Float): Int? {
        if (prints.size < 3) return null
        val scores = prints.indices.map { i -> similarity(prints[i], centroid(prints.filterIndexed { j, _ -> j != i })) }
        val worst = scores.indices.minBy { scores[it] }
        return if (scores[worst] < limit) worst else null
    }
}

/** Picks the stretches of recent audio most likely to be the phrase itself. */
object PhraseWindow {
    /** Rough time it takes to say a phrase, in seconds. */
    fun seconds(letters: Int) = (letters * 0.07 + 0.35).coerceIn(0.9, 2.2)

    /**
     * Start and end sample of the speech that ends [audio]: trailing quiet is dropped, then a
     * phrase's length is taken back from there.
     */
    fun locate(audio: ShortArray, sampleRate: Int, seconds: Double): IntRange {
        val step = sampleRate / 50
        val frames = audio.size / step
        if (frames < 5) return audio.indices
        val level = DoubleArray(frames) { f ->
            var s = 0.0
            for (i in f * step until (f + 1) * step) s += audio[i].toDouble() * audio[i]
            sqrt(s / step)
        }
        val sorted = level.sortedArray()
        val quiet = sorted[frames / 10]
        val loud = sorted[frames * 95 / 100]
        val cut = quiet + (loud - quiet) * 0.15
        var end = frames - 1
        while (end > 0 && !(level[end] > cut && level[end - 1] > cut)) end--
        val endSample = minOf(audio.size, (end + 5) * step)
        val start = maxOf(0, endSample - (seconds * sampleRate).toInt())
        return start until endSample
    }

    /**
     * In noise, the end of the phrase is hard to see. The phrase is recognized a fairly steady time
     * after it's said, so these guesses go by the clock as well. The best match counts.
     */
    fun candidates(audio: ShortArray, sampleRate: Int, seconds: Double): List<IntRange> =
        listOf(locate(audio, sampleRate, seconds)) + listOf(0.4, 0.65, 0.9).map { ago ->
            val end = (audio.size - (ago * sampleRate).toInt()).coerceIn(0, audio.size)
            maxOf(0, end - (seconds * sampleRate).toInt()) until end
        }.filter { !it.isEmpty() }
}
