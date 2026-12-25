package app.clipback.audio

object Inputs {
    fun open(@Suppress("UNUSED_PARAMETER") context: android.content.Context, sampleRate: Int): AudioInput? = MicInput.open(sampleRate)
}
