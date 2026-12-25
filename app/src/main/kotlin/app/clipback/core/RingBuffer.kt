package app.clipback.core

/**
 * Fixed-size rolling window of 16-bit mono audio, held only in RAM.
 *
 * The array is allocated once. Every write overwrites the oldest samples, so the buffer can never
 * hold more than [capacity] samples. Nothing in this class touches storage.
 */
class RingBuffer(val capacity: Int) {
    init { require(capacity > 0) }

    private val data = ShortArray(capacity)
    private var next = 0
    private var filled = 0

    val size: Int @Synchronized get() = filled

    @Synchronized
    fun write(src: ShortArray, length: Int = src.size) {
        require(length in 0..src.size)
        // Only the newest [capacity] samples of an oversized write can survive.
        var from = maxOf(0, length - capacity)
        var left = length - from
        while (left > 0) {
            val n = minOf(left, capacity - next)
            System.arraycopy(src, from, data, next, n)
            next = (next + n) % capacity
            from += n
            left -= n
        }
        filled = minOf(capacity.toLong(), filled.toLong() + length).toInt()
    }

    /** A copy of the window, oldest sample first. The window itself keeps rolling. */
    @Synchronized
    fun snapshot(): ShortArray {
        val out = ShortArray(filled)
        val start = (next - filled + capacity) % capacity
        val first = minOf(filled, capacity - start)
        System.arraycopy(data, start, out, 0, first)
        System.arraycopy(data, 0, out, first, filled - first)
        return out
    }

    /** Overwrites the samples with zeros. */
    @Synchronized
    fun wipe() {
        data.fill(0)
        next = 0
        filled = 0
    }
}
