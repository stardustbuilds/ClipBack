package app.clipback

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import app.clipback.audio.AudioInput
import app.clipback.audio.Inputs
import app.clipback.core.RingBuffer
import app.clipback.core.SpeechGate
import app.clipback.core.VoiceMath
import app.clipback.store.ClipStore
import app.clipback.voice.PhraseListener
import app.clipback.voice.VoicePrinter
import app.clipback.voice.VoiceVault
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.log10

/**
 * Keeps listening while the app is in the background or the screen is off. Android requires the
 * permanent notification, and shows its own green microphone dot.
 */
class ListenService : Service() {
    private var session: Session? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            STOP -> finish(null)
            RESTART -> if (session != null) {
                session?.stop()
                session = Session(Settings(this)).also { Status.set(Status.Mode.STARTING); Notices.updateListening(this); it.start() }
            } else stopSelf()
            CLIP -> session?.requestClip() ?: if (session == null) stopSelf() else Unit
            else -> begin(resumed = intent == null)
        }
        return if (session != null) START_STICKY else START_NOT_STICKY
    }

    private fun begin(resumed: Boolean) {
        if (session != null) return
        val settings = Settings(this)
        if (resumed && !settings.shouldListen) return stopSelf()
        Notices.channels(this)
        Status.set(Status.Mode.STARTING)
        try {
            val n = Notices.listening(this)
            if (Build.VERSION.SDK_INT >= 30) startForeground(Notices.LISTENING_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(Notices.LISTENING_ID, n)
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) throw SecurityException()
        } catch (_: RuntimeException) {
            // From the background, Android refuses the microphone until the person opens the app.
            Status.set(Status.Mode.OFF)
            if (resumed) Notices.resume(this, "Android stopped it.")
            return stopSelf()
        }
        settings.shouldListen = true
        Notices.clearResume(this)
        session = Session(settings).also { it.start() }
    }

    private fun finish(error: String?) {
        Settings(this).shouldListen = false
        session?.stop()
        session = null
        Status.set(Status.Mode.OFF, error)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        session?.stop()
        session = null
        if (Status.mode != Status.Mode.OFF) Status.set(Status.Mode.OFF)
        super.onDestroy()
    }

    /** One run from Start to Stop. Owns every piece of live audio and wipes all of it at the end. */
    private inner class Session(settings: Settings) {
        private val quality = settings.quality
        private val rate = quality.sampleRate
        private val phrase = settings.phrase
        private val learned = settings.learned
        private val sensitivity = settings.sensitivity
        private val vibrate = settings.vibrate
        private val locked = settings.voiceLock
        private val strictness = settings.lockStrictness
        private val stopAfterMs = settings.autoStopHours * 3_600_000L

        private val window = RingBuffer(rate * Settings.BUFFER_SECONDS)
        private val queue = ArrayBlockingQueue<ShortArray>(80)
        private val store = ClipStore(this@ListenService)
        private val saver = Executors.newSingleThreadExecutor()
        private val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "clipback:listening")
        @Volatile private var running = true
        private val capture = Thread(::captureLoop, "capture")
        private val detect = Thread(::detectLoop, "detect")
        private var lastClip = -10_000L

        fun start() {
            wake.acquire()
            saver.execute { store.tidy() }
            detect.start()
            capture.start()
        }

        fun stop() {
            running = false
            capture.interrupt()
            detect.interrupt()
            saver.shutdown() // Lets a clip that's already triggered finish.
            if (wake.isHeld) wake.release()
        }

        /** Runs on the main thread, so a late update can't bring back a session that has stopped. */
        private fun setMode(m: Status.Mode) {
            if (m == shown) return
            shown = m
            mainExecutor.execute {
                if (session === this && running) { Status.set(m); Notices.updateListening(this@ListenService) }
            }
        }
        private var shown = Status.Mode.STARTING

        fun requestClip() { if (running) saveClip(window.snapshot()) }

        private fun captureLoop() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val began = SystemClock.elapsedRealtime()
            val chunk = ShortArray(rate / 10)
            var input: AudioInput? = null
            var wait = 500L
            var zeros = 0
            var tick = 0
            var loudest = 0.0
            try {
                while (running) {
                    if (stopAfterMs > 0 && SystemClock.elapsedRealtime() - began > stopAfterMs) {
                        startService(Intent(this@ListenService, ListenService::class.java).setAction(STOP))
                        break
                    }
                    if (input == null) {
                        input = Inputs.open(this@ListenService, rate)
                        if (input == null) {
                            Status.pushLevel(0f)
                            setMode(Status.Mode.RETRYING)
                            Thread.sleep(wait)
                            wait = minOf(wait * 2, 15_000)
                            continue
                        }
                        zeros = 0
                    }
                    if (!input.read(chunk)) {
                        input.close()
                        input = null
                        continue
                    }
                    wait = 500
                    window.write(chunk)
                    Status.heldSeconds = window.size / rate
                    if (!queue.offer(chunk.copyOf())) queue.poll()?.fill(0)

                    val level = SpeechGate.rms(chunk)
                    loudest = maxOf(loudest, level)
                    if (++tick % 10 == 0) {
                        Status.pushLevel(if (loudest < 1) 0f else ((20 * log10(loudest / 32768) + 66) / 56).toFloat().coerceIn(0f, 1f))
                        loudest = 0.0
                    }
                    // A real microphone always has a little noise. Pure zeros mean Android muted it.
                    zeros = if (level == 0.0) zeros + 1 else 0
                    if (modelReady) {
                        setMode(if (input.silenced || zeros > 20) Status.Mode.BLOCKED else Status.Mode.LISTENING)
                    }
                }
            } catch (_: InterruptedException) {
            } finally {
                input?.close()
                chunk.fill(0)
                window.wipe()
            }
        }

        @Volatile private var modelReady = false

        private fun detectLoop() {
            var listener: PhraseListener? = null
            var printer: VoicePrinter? = null
            var owner: FloatArray? = null
            var limit = 0f
            try {
                if (locked) {
                    val prints = VoiceVault(this@ListenService).load()
                    if (prints.isEmpty()) return fail("Your voice lock needs to be set up again.")
                    owner = VoiceMath.centroid(prints)
                    limit = VoiceMath.threshold(prints, strictness)
                    printer = VoicePrinter(assets, rate)
                }
                listener = PhraseListener(assets, phrase, learned, sensitivity, rate)
                modelReady = true
                while (running) {
                    val chunk = queue.poll(1, TimeUnit.SECONDS) ?: continue
                    val heard = listener.feed(chunk)
                    chunk.fill(0)
                    if (!heard || Status.hearingItself) continue
                    val clip = window.snapshot()
                    if (owner != null && printer!!.score(listener.phraseAudio(all = true), owner) < limit) {
                        clip.fill(0)
                        Status.otherIgnored()
                    } else saveClip(clip)
                }
            } catch (_: InterruptedException) {
            } catch (_: Throwable) {
                if (running) fail("The speech model couldn't start. Close some apps and try again.")
            } finally {
                listener?.close()
                printer?.close()
                while (true) (queue.poll() ?: break).fill(0)
            }
        }

        private fun fail(message: String) = mainExecutor.execute { if (session === this) finish(message) }

        @Synchronized
        private fun saveClip(pcm: ShortArray) {
            val now = SystemClock.elapsedRealtime()
            // One phrase can be heard twice in a row; don't save the same moment twice.
            if (pcm.isEmpty() || now - lastClip < COOLDOWN_MS) return pcm.fill(0)
            lastClip = now
            val time = System.currentTimeMillis()
            saver.execute {
                try {
                    val saved = store.save(pcm, rate, quality, time)
                    if (vibrate) buzz()
                    Notices.clipSaved(this@ListenService, saved.name, saved.folderFailed)
                    Status.clipSaved()
                } catch (_: Exception) {
                    Notices.clipFailed(this@ListenService)
                } finally {
                    pcm.fill(0)
                }
            }
        }

        private fun buzz() = getSystemService(Vibrator::class.java)
            ?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 40, 70, 40), -1))
    }

    companion object {
        const val START = "app.clipback.START"
        const val STOP = "app.clipback.STOP"
        /** Picks up changed settings. The buffer starts again from empty. */
        const val RESTART = "app.clipback.RESTART"
        const val CLIP = "app.clipback.CLIP"
        private const val COOLDOWN_MS = 2500L

        fun send(c: Context, action: String) {
            val i = Intent(c, ListenService::class.java).setAction(action)
            if (action == START) c.startForegroundService(i) else c.startService(i)
        }
    }
}
