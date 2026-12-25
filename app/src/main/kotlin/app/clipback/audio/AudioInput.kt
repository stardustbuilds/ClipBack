package app.clipback.audio

/** Where live audio comes from. The app ships with [MicInput] only. */
interface AudioInput {
    /** Blocks until [buffer] is full. Returns false when the source has failed. */
    fun read(buffer: ShortArray): Boolean
    /** True while Android is feeding this app silence because something else has the mic. */
    val silenced: Boolean
    fun close()
}
