import app.clipback.core.*
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.random.Random

/** Plain checks that run on a desktop JVM: no phone and no test library needed. */
var passed = 0
fun check(name: String, ok: Boolean) { if (!ok) { println("FAIL  $name"); kotlin.system.exitProcess(1) }; passed++; println("ok    $name") }

fun ShortArray.at(second: Double, rate: Int) = this[(second * rate).toInt()]

fun main(args: Array<String>) {
    // Rolling buffer
    val rate = 48_000
    val ring = RingBuffer(rate * 20)
    check("empty buffer gives an empty clip", ring.snapshot().isEmpty())
    fun sampleAt(n: Long) = (n * 7919 % 65521 - 32760).toShort()
    var n = 0L
    fun feed(count: Int) { val c = ShortArray(count) { sampleAt(n + it) }; ring.write(c); n += count }
    repeat(50) { feed(4800) }
    check("5 s after starting it holds exactly 5 s", ring.snapshot().size == rate * 5)
    repeat(100_000) { feed(4800) } // 2 h 47 min of audio
    val snap = ring.snapshot()
    check("after ~2.8 hours it still holds exactly 20 s", snap.size == rate * 20)
    check("they are the most recent 20 s, in order, sample for sample", snap.indices.all { snap[it] == sampleAt(n - snap.size + it) })
    val before = snap.copyOf(); repeat(300) { feed(4800) }
    check("a clip isn't changed by audio that arrives after it", snap.contentEquals(before))
    val rnd = Random(4); val small = RingBuffer(997); val all = ArrayList<Short>()
    repeat(4000) { val c = ShortArray(rnd.nextInt(0, 2500)) { rnd.nextInt().toShort() }; small.write(c); c.forEach { all += it }
        if (it % 50 == 0 && small.snapshot().toList() != all.takeLast(997)) check("odd-sized writes", false) }
    check("odd-sized writes never lose or reorder a sample", true)
    ring.wipe(); val f = RingBuffer::class.java.getDeclaredField("data").apply { isAccessible = true }
    check("wipe leaves only zeros behind", ring.size == 0 && (f.get(ring) as ShortArray).all { it == 0.toShort() })
    val shared = RingBuffer(rate); var torn = false
    val w = Thread { var v = 0; while (!Thread.interrupted()) { v = (v + 1) % 30000; shared.write(ShortArray(480) { v.toShort() }) } }.apply { start() }
    repeat(1500) { val s = shared.snapshot(); var i = 480 - (s.size % 480).let { r -> if (r == 0) 480 else r }
        while (i + 480 <= s.size) { if (s[i] != s[i + 479]) torn = true; i += 480 } }
    w.interrupt(); w.join(); check("snapshots taken while recording are never torn", !torn)

    // WAV
    val out = ByteArrayOutputStream(); Wav.write(out, shortArrayOf(1, -2, 300), 48_000); val b = out.toByteArray()
    val ais = javax.sound.sampled.AudioSystem.getAudioInputStream(b.inputStream())
    check("WAV files are valid", ais.format.sampleRate == 48000f && ais.format.channels == 1 && ais.frameLength == 3L && b.size == 50)

    // Phrase text and matching
    check("typed text is normalized", PhraseText.words("Hey buddy, clip THAT!") == listOf("hey", "buddy", "clip", "that"))
    check("numbers and accents are handled", PhraseText.words("Café 42") == listOf("cafe", "forty", "two"))
    check("unusable phrases are explained", PhraseText.problem("") != null && PhraseText.problem("ok") != null && PhraseText.problem("保存して") != null && PhraseText.problem("clip that") == null)
    fun m(p: String, h: String, s: Sensitivity = Sensitivity.BALANCED, l: Set<String> = emptySet()) = PhraseMatcher(p, l, s).matches(PhraseText.words(h))
    check("exact phrase inside a sentence", m("Clip that!", "oh wow okay clip that please", Sensitivity.STRICT))
    check("strict rejects a near miss, balanced accepts it", !m("clip that", "flip that", Sensitivity.STRICT) && m("clip that", "flip that"))
    check("long phrase survives a misheard name", m("Hey buddy, clip that", "hey buddie clip that") && m("Hey buddy, clip that", "hey body clip that", Sensitivity.RELAXED))
    check("ordinary talk is ignored", listOf("what about that", "look at that", "i think the clip was good", "put that down", "that that that").none { m("clip that", it, Sensitivity.RELAXED) })
    check("learned mishearing is accepted only once learned", !m("banana rocket", "and then a rocket") && m("banana rocket", "and then a rocket", l = setOf("and then a rocket")))
    check("teaching rejects unrelated speech", !PhraseMatcher.worthLearning("clip that", "what time is it") && !PhraseMatcher.worthLearning("clip that", "that") && PhraseMatcher.worthLearning("clip that", "click that"))
    val wp = WordPieces(File(args[0]).readLines().asSequence())
    check("word pieces match the model's own spelling", wp.split(listOf("hey", "phone")) == listOf("▁he", "y", "▁p", "h", "one") && wp.split(listOf("this")) == listOf("▁this"))
    val vocab = File(args[0]).readLines().map { it.substringBeforeLast(' ') }.toSet()
    check("hints use only pieces the model knows", listOf("Clip that", "Hey buddy, clip that!", "Zxqv 99 jazz", "it's o'clock").all { p -> wp.hints(p, 2.5f).split("/").all { h -> h.startsWith("▁") && h.substringBeforeLast(" :").split(" ").all { it in vocab } } })

    // Quiet-room gate
    val r16 = 16_000; val rr = java.util.Random(1)
    fun noise(rms: Double) = ShortArray(1600) { (rr.nextGaussian() * rms).toInt().toShort() }
    val gate = SpeechGate(); var asleep = 0
    repeat(600) { if (gate.process(noise(25.0), r16).isEmpty()) asleep++ }
    check("model sleeps in a quiet room (${asleep / 6}% of a minute)", asleep > 560)
    val opened = gate.process(noise(900.0), r16)
    check("wakes on the first sound and hands over at least 0.7 s of lead-in", opened.sumOf { it.size } >= r16 * 0.7 + 1600 && gate.isOpen)
    var dropped = false; repeat(100) { if (gate.process(noise(900.0), r16).isEmpty()) dropped = true }
    check("never sleeps while there is sound", !dropped)

    // File names
    val taken = HashSet<String>(); repeat(3) { taken += ClipName.make(0, "m4a") { it in taken } }
    check("clips in the same second get different names", taken.size == 3)
    check("odd names are made safe", ClipName.clean("../a/b:c", "m4a") == "a b c.m4a" || ClipName.clean("../a/b:c", "m4a")!!.none { it in "/\\:" } && ClipName.clean(" / ", "m4a") == null)

    // Voiceprints
    val base = VoiceMath.normalize(FloatArray(256) { rr.nextGaussian().toFloat() })
    fun near(k: Float) = VoiceMath.normalize(FloatArray(256) { base[it] + rr.nextGaussian().toFloat() * k / 16 })
    val good = List(4) { near(0.6f) }; val stranger = VoiceMath.normalize(FloatArray(256) { rr.nextGaussian().toFloat() })
    check("a bad take is spotted, good ones aren't", VoiceMath.outlier(good + stranger, 0.3f) == 4 && VoiceMath.outlier(good, 0.3f) == null)
    val tone = ShortArray(r16 * 4) { if (it in r16 until r16 * 2) (8000 * kotlin.math.sin(it * 0.1)).toInt().toShort() else (rr.nextGaussian() * 30).toInt().toShort() }
    val loc = PhraseWindow.locate(tone, r16, 1.0)
    check("voice check looks at the phrase, not the silence after it", loc.last in (r16 * 1.95).toInt()..(r16 * 2.2).toInt())
    check("the cut-off follows how consistent the owner's own takes are", VoiceMath.threshold(good, LockStrictness.STRICT) > VoiceMath.threshold(good, LockStrictness.LENIENT) &&
        good.all { VoiceMath.similarity(it, VoiceMath.centroid(good)) > VoiceMath.threshold(good, LockStrictness.STRICT) } && VoiceMath.similarity(stranger, VoiceMath.centroid(good)) < VoiceMath.threshold(good, LockStrictness.LENIENT))
    println("\n$passed checks passed")
}
