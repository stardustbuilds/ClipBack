package app.clipback.voice

import android.content.res.AssetManager
import app.clipback.core.PhraseMatcher
import app.clipback.core.PhraseText
import app.clipback.core.PhraseWindow
import app.clipback.core.RingBuffer
import app.clipback.core.Sensitivity
import app.clipback.core.SpeechGate
import app.clipback.core.VoiceMath
import app.clipback.core.WordPieces
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig

/**
 * Listens for the phrase. Runs a small speech model on the phone; the words it hears live in memory
 * for a few seconds, are compared with the phrase, and are dropped. They are never logged or saved.
 */
class PhraseListener(
    assets: AssetManager,
    private val phrase: String,
    learned: Set<String>,
    sensitivity: Sensitivity,
    private val sampleRate: Int,
) {
    /** Called when a stretch of speech ends, with the words heard. Used only by the teaching screens. */
    var onUtterance: ((List<String>) -> Unit)? = null
    var onWords: ((List<String>) -> Unit)? = null

    private val matcher = PhraseMatcher(phrase, learned, sensitivity)
    private val gate = SpeechGate()
    /** The last few seconds, so the voice lock can check who spoke. RAM only, wiped on [close]. */
    private val recent = RingBuffer(sampleRate * 4)
    private val recognizer: OnlineRecognizer
    private var stream: com.k2fsa.sherpa.onnx.OnlineStream
    private var carried = emptyList<String>()
    private var lastText = ""
    private var closed = false

    init {
        val pieces = assets.open("$DIR/tokens.txt").bufferedReader().useLines { WordPieces(it) }
        recognizer = OnlineRecognizer(
            assets,
            OnlineRecognizerConfig(
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig("$DIR/encoder.onnx", "$DIR/decoder.onnx", "$DIR/joiner.onnx"),
                    tokens = "$DIR/tokens.txt",
                    numThreads = 1,
                    modelType = "zipformer2",
                    debug = false,
                ),
                endpointConfig = EndpointConfig(
                    EndpointRule(false, 2.4f, 0f), EndpointRule(true, 1.2f, 0f), EndpointRule(false, 0f, 20f),
                ),
                decodingMethod = "modified_beam_search",
            ),
        )
        stream = recognizer.createStream(pieces.hints(phrase, BOOST))
    }

    /** Feeds live audio. Returns true when the phrase has just been heard. */
    @Synchronized
    fun feed(chunk: ShortArray): Boolean {
        if (closed) return false
        for (part in gate.process(chunk, sampleRate)) {
            recent.write(part)
            stream.acceptWaveform(FloatArray(part.size) { part[it] / 32768f }, sampleRate)
            while (recognizer.isReady(stream)) recognizer.decode(stream)
            val text = recognizer.getResult(stream).text
            if (text != lastText) {
                lastText = text
                val words = PhraseText.words(text)
                onWords?.invoke(words)
                if (onUtterance == null && matcher.matches(carried + words)) {
                    forget()
                    return true
                }
            }
            if (recognizer.isEndpoint(stream)) {
                val words = PhraseText.words(text)
                forget()
                carried = words.takeLast(6)
                if (words.isNotEmpty()) onUtterance?.invoke(words)
            }
        }
        return false
    }

    private fun forget() {
        recognizer.reset(stream)
        carried = emptyList()
        lastText = ""
    }

    /**
     * The last few seconds cut down to the phrase, as 16-bit audio at [sampleRate]. The first item
     * is the best guess; [all] adds the others from [PhraseWindow.candidates].
     */
    @Synchronized
    fun phraseAudio(all: Boolean): List<ShortArray> {
        val held = recent.snapshot()
        val seconds = PhraseWindow.seconds(PhraseText.words(phrase).sumOf { it.length })
        val spans = if (all) PhraseWindow.candidates(held, sampleRate, seconds) else listOf(PhraseWindow.locate(held, sampleRate, seconds))
        return spans.map { held.copyOfRange(it.first, it.last + 1) }.also { held.fill(0) }
    }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        recent.wipe()
        gate.wipe()
        stream.release()
        recognizer.release()
    }

    companion object {
        private const val DIR = "model"
        private const val BOOST = 2.5f
    }
}

/** Turns a second or two of speech into a voiceprint, on the phone. */
class VoicePrinter(assets: AssetManager, private val sampleRate: Int) {
    private val model = SpeakerEmbeddingExtractor(assets, SpeakerEmbeddingExtractorConfig("model/voice.onnx", 2, false, "cpu"))

    @Synchronized
    fun print(audio: ShortArray): FloatArray? {
        val s = model.createStream()
        try {
            s.acceptWaveform(FloatArray(audio.size) { audio[it] / 32768f }, sampleRate)
            s.inputFinished()
            return if (model.isReady(s)) VoiceMath.normalize(model.compute(s)) else null
        } finally {
            s.release()
        }
    }

    /** Best score of any of [takes] against [owner], wiping the audio afterwards. */
    fun score(takes: List<ShortArray>, owner: FloatArray): Float {
        try {
            return takes.maxOfOrNull { t -> print(t)?.let { VoiceMath.similarity(it, owner) } ?: -1f } ?: -1f
        } finally {
            takes.forEach { it.fill(0) }
        }
    }

    @Synchronized fun close() = model.release()
}
