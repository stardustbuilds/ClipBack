package app.clipback.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.clipback.Settings
import app.clipback.audio.Inputs
import app.clipback.core.PhraseMatcher
import app.clipback.core.PhraseText
import app.clipback.core.Sensitivity
import app.clipback.core.SpeechGate

/**
 * Listens while a setup screen is open. Audio stays in RAM: a take becomes words (and, for the voice
 * lock, a voiceprint) and is then wiped. All callbacks arrive on the main thread.
 */
class TeachSession(
    context: Context,
    private val phrase: String,
    private val wantPrint: Boolean,
    private val events: Events,
    /** When set, takes are recognized and scored against this voice exactly as in real listening. */
    private val owner: FloatArray? = null,
) {
    interface Events {
        fun ready()
        fun level(level: Float)
        fun words(text: String)
        fun take(take: Take)
        fun failed(message: String)
    }

    class Take(val words: List<String>, val exact: Boolean, val usable: Boolean, val print: FloatArray?, val score: Float = 0f)

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = true
    private val thread = Thread(::loop, "teach").apply { start() }

    fun stop() { running = false; thread.interrupt() }

    private fun post(f: Events.() -> Unit) { main.post { if (running) events.f() } }

    private fun loop() {
        var listener: PhraseListener? = null
        var printer: VoicePrinter? = null
        val chunk = ShortArray(RATE / 10)
        val input = Inputs.open(app, RATE) ?: return post { failed("The microphone is busy. Close other apps that use it and try again.") }
        try {
            val settings = Settings(app)
            listener = if (owner != null) PhraseListener(app.assets, phrase, settings.learned, settings.sensitivity, RATE)
            else PhraseListener(app.assets, phrase, emptySet(), Sensitivity.STRICT, RATE)
            if (wantPrint) printer = VoicePrinter(app.assets, RATE)
            var heard: List<String>? = null
            listener.onWords = { w -> post { words(w.takeLast(8).joinToString(" ")) } }
            if (owner == null) listener.onUtterance = { heard = it }
            post { ready() }
            while (running) {
                if (!input.read(chunk)) return post { failed("The microphone stopped. Go back and try again.") }
                val level = (SpeechGate.rms(chunk) / 5000).toFloat().coerceIn(0f, 1f)
                post { level(level) }
                if (listener.feed(chunk) && owner != null) {
                    val score = printer!!.score(listener.phraseAudio(all = true), owner)
                    post { take(Take(emptyList(), true, true, null, score)) }
                }
                val words = heard ?: continue
                heard = null
                val exact = PhraseMatcher(phrase, emptyList(), Sensitivity.BALANCED).matches(words)
                val usable = exact || PhraseMatcher.worthLearning(phrase, words.joinToString(" "))
                val print = if (usable && printer != null) {
                    val said = listener.phraseAudio(all = false).single()
                    printer.print(said).also { said.fill(0) }
                } else null
                val target = PhraseText.words(phrase).size
                val trimmed = if (exact) words.takeLast(maxOf(target, 1)) else words
                post { take(Take(trimmed, exact, usable, print)) }
            }
        } catch (_: InterruptedException) {
        } catch (_: Throwable) {
            post { failed("The speech model couldn't start. Close some apps and try again.") }
        } finally {
            input.close()
            chunk.fill(0)
            listener?.close()
            printer?.close()
        }
    }

    private companion object { const val RATE = 16_000 }
}
