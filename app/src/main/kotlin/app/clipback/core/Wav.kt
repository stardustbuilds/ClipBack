package app.clipback.core

import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

object Wav {
    const val HEADER_BYTES = 44

    fun write(out: OutputStream, pcm: ShortArray, sampleRate: Int) {
        val bytes = pcm.size * 2
        val b = ByteBuffer.allocate(HEADER_BYTES + bytes).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + bytes).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(bytes)
        b.asShortBuffer().put(pcm)
        out.write(b.array())
    }
}
