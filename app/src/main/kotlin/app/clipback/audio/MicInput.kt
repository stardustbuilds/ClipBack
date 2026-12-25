package app.clipback.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import java.util.concurrent.Executor

class MicInput private constructor(private val rec: AudioRecord) : AudioInput {
    @Volatile override var silenced = false
        private set

    private val watcher = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
            silenced = configs.any { it.clientAudioSessionId == rec.audioSessionId && it.isClientSilenced }
        }
    }

    override fun read(buffer: ShortArray): Boolean {
        var at = 0
        while (at < buffer.size) {
            val n = rec.read(buffer, at, buffer.size - at, AudioRecord.READ_BLOCKING)
            if (n <= 0) return false
            at += n
        }
        return true
    }

    override fun close() {
        runCatching { rec.unregisterAudioRecordingCallback(watcher) }
        runCatching { rec.stop() }
        runCatching { rec.release() }
    }

    companion object {
        /** Null when the mic can't be opened right now. The caller has already checked permission. */
        @SuppressLint("MissingPermission")
        fun open(sampleRate: Int): MicInput? {
            val min = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) return null
            // Two seconds of slack, so a busy moment on the phone doesn't drop audio.
            val size = maxOf(min, sampleRate * 2 * 2)
            for (source in intArrayOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)) {
                val rec = try {
                    AudioRecord(source, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
                } catch (_: IllegalArgumentException) { continue }
                if (rec.state == AudioRecord.STATE_INITIALIZED) {
                    val mic = MicInput(rec)
                    rec.registerAudioRecordingCallback(Executor { it.run() }, mic.watcher)
                    runCatching { rec.startRecording() }
                    if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) return mic
                    mic.close()
                } else rec.release()
            }
            return null
        }
    }
}
