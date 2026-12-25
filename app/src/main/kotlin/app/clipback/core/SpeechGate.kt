package app.clipback.core

import kotlin.math.sqrt

/**
 * Saves battery by keeping the speech model asleep while the room is quiet.
 *
 * It is deliberately biased towards "open": it closes only when the sound is both close to the
 * room's own noise floor and quiet in absolute terms, and it stays open for a while after the last
 * sound so that the model can finish the word it is working on. While closed it keeps a short
 * pre-roll, handed over on opening so the first syllable isn't lost.
 */
class SpeechGate(
    private val hangoverMs: Int = 2500,
    private val prerollMs: Int = 700,
    private val quietRms: Double = 160.0,
    private val floorFactor: Double = 1.8,
) {
    private var floor = 60.0
    private var sinceSoundMs = 0
    private val preroll = ArrayDeque<ShortArray>()
    private var prerollHeldMs = 0

    var isOpen = true
        private set

    /** Returns the audio to hand to the model now: nothing while closed, pre-roll first on opening. */
    fun process(chunk: ShortArray, sampleRate: Int): List<ShortArray> {
        val ms = chunk.size * 1000 / sampleRate
        val level = rms(chunk)
        // Falls quickly to a new minimum, creeps up slowly.
        floor = if (level < floor) floor * 0.7 + level * 0.3 else minOf(floor * 1.005 + 0.05, 2000.0)
        val sound = level > quietRms || level > maxOf(floor * floorFactor, 12.0)

        sinceSoundMs = if (sound) 0 else sinceSoundMs + ms
        if (sinceSoundMs <= hangoverMs) {
            val out = if (isOpen) listOf(chunk) else preroll.toList() + listOf(chunk)
            isOpen = true
            preroll.clear()
            prerollHeldMs = 0
            return out
        }
        isOpen = false
        preroll.addLast(chunk)
        prerollHeldMs += ms
        while (prerollHeldMs - preroll.first().size * 1000 / sampleRate >= prerollMs) {
            val old = preroll.removeFirst()
            prerollHeldMs -= old.size * 1000 / sampleRate
            old.fill(0)
        }
        return emptyList()
    }

    fun wipe() {
        preroll.forEach { it.fill(0) }
        preroll.clear()
        prerollHeldMs = 0
    }

    companion object {
        fun rms(x: ShortArray): Double {
            if (x.isEmpty()) return 0.0
            var sum = 0.0
            for (s in x) sum += s.toDouble() * s
            return sqrt(sum / x.size)
        }
    }
}
