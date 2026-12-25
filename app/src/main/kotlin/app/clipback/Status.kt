package app.clipback

import android.os.Handler
import android.os.Looper

/** What the listener is doing, shared between the service and the screens. In memory only. */
object Status {
    enum class Mode { OFF, STARTING, LISTENING, BLOCKED, RETRYING }

    @Volatile var mode = Mode.OFF
        private set
    @Volatile var startedAt = 0L
        private set
    /** Loudness of each of the last seconds, 0..1, newest last. Drives the ring on the Home screen. */
    val levels = FloatArray(Settings.BUFFER_SECONDS)
    @Volatile var heldSeconds = 0
    @Volatile var clipsSaved = 0
        private set
    /** Times the voice lock heard the phrase from someone else since listening started. */
    @Volatile var othersIgnored = 0
        private set
    @Volatile var error: String? = null
        private set

    /**
     * Set while a clip plays through the speaker. A clip usually contains the phrase, so without
     * this, playing one back would save another.
     */
    @Volatile var playing = false
        set(v) { if (field && !v) playedUntil = android.os.SystemClock.elapsedRealtime(); field = v }
    @Volatile private var playedUntil = -10_000L
    val hearingItself get() = playing || android.os.SystemClock.elapsedRealtime() - playedUntil < 3000

    private val main = Handler(Looper.getMainLooper())
    private val watchers = LinkedHashSet<() -> Unit>()

    fun set(m: Mode, error: String? = null) {
        if (m == Mode.OFF) { synchronized(levels) { levels.fill(0f) }; heldSeconds = 0; startedAt = 0 }
        if (m == Mode.STARTING) othersIgnored = 0
        if (m == Mode.LISTENING && startedAt == 0L) startedAt = System.currentTimeMillis()
        mode = m
        this.error = error
        changed()
    }

    fun pushLevel(level: Float) = synchronized(levels) {
        System.arraycopy(levels, 1, levels, 0, levels.size - 1)
        levels[levels.size - 1] = level
    }

    fun clipSaved() { clipsSaved++; changed() }

    fun otherIgnored() { othersIgnored++; changed() }

    fun changed() { main.post { watchers.toList().forEach { it() } } }
    fun watch(w: () -> Unit) { watchers += w }
    fun unwatch(w: () -> Unit) { watchers -= w }
}
