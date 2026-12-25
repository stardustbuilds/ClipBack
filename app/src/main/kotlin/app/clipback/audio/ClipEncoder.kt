package app.clipback.audio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import app.clipback.core.Wav
import java.io.File
import java.nio.ByteOrder

/** Turns one triggered snapshot into a finished file. */
object ClipEncoder {
    fun wav(pcm: ShortArray, sampleRate: Int, file: File) =
        file.outputStream().use { Wav.write(it, pcm, sampleRate); it.fd.sync() }

    fun aac(pcm: ShortArray, sampleRate: Int, bitRate: Int, file: File) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        var muxer: MediaMuxer? = null
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val info = MediaCodec.BufferInfo()
            var track = -1
            var fed = 0
            var inputDone = false
            var idle = 0
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val time = fed * 1_000_000L / sampleRate
                        val buf = codec.getInputBuffer(i)!!.apply { clear(); order(ByteOrder.LITTLE_ENDIAN) }
                        val n = minOf(buf.remaining() / 2, pcm.size - fed)
                        if (n > 0) {
                            buf.asShortBuffer().put(pcm, fed, n)
                            codec.queueInputBuffer(i, 0, n * 2, time, 0)
                            fed += n
                        } else {
                            codec.queueInputBuffer(i, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                } else if (o >= 0) {
                    idle = 0
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (info.size > 0 && !config && track >= 0) muxer.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                } else if (inputDone && ++idle > 500) error("AAC encoder stalled")
            }
            muxer.stop()
        } finally {
            runCatching { codec.stop() }
            codec.release()
            runCatching { muxer?.release() }
        }
    }
}
