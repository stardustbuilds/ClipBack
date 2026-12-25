package app.clipback.audio

import android.content.Context
import android.os.SystemClock
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Test build only; the released app doesn't contain this file. Plays files/mic.raw (16-bit mono at
 * the rate asked for) as if it were the microphone, slowed down by files/pace for slow emulators.
 */
object Inputs {
    fun open(context: Context, sampleRate: Int): AudioInput? {
        val f = File(context.filesDir, "mic$sampleRate.raw")
        if (!f.exists()) return MicInput.open(sampleRate)
        val pace = File(context.filesDir, "pace").takeIf { it.exists() }?.readText()?.trim()?.toDoubleOrNull() ?: 1.0
        val raw = RandomAccessFile(f, "r")
        return object : AudioInput {
            var due = SystemClock.elapsedRealtime()
            override val silenced get() = File(context.filesDir, "silenced").exists()
            override fun read(buffer: ShortArray): Boolean {
                if (File(context.filesDir, "fail").exists()) return false
                due += (buffer.size * 1000L / sampleRate * pace).toLong()
                SystemClock.sleep(maxOf(0, due - SystemClock.elapsedRealtime()))
                val b = ByteArray(buffer.size * 2)
                val n = raw.read(b)
                if (n < b.size) { java.util.Random().let { r -> for (i in buffer.indices) buffer[i] = (r.nextGaussian() * 20).toInt().toShort() }; return true }
                ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(buffer)
                return true
            }
            override fun close() = raw.close()
        }
    }
}
