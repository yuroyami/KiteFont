package io.github.yuroyami.kitefont

/** A byte array that grows, with numbers written big-endian as font files have them. */
internal class ByteArrayBuilder(initialCapacity: Int = 64) {
    init {
        require(initialCapacity >= 0) { "initialCapacity must be >= 0" }
    }

    private var buf: ByteArray = ByteArray(initialCapacity.coerceAtLeast(16))
    private var written: Int = 0

    fun append(b: Byte) {
        reserve(1)
        buf[written++] = b
    }

    fun append(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset) {
        require(offset >= 0 && length >= 0 && offset <= bytes.size - length) {
            "offset/length are outside the source array"
        }
        if (length == 0) return
        reserve(length)
        bytes.copyInto(buf, written, offset, offset + length)
        written += length
    }

    /** Append a 16-bit value big-endian. */
    fun appendU16BE(value: Int) {
        append((value ushr 8).toByte())
        append(value.toByte())
    }

    /** Append a 32-bit value big-endian. */
    fun appendU32BE(value: Int) {
        append((value ushr 24).toByte())
        append((value ushr 16).toByte())
        append((value ushr 8).toByte())
        append(value.toByte())
    }

    /** Append [count] copies of [b] in one reserved span (no per-byte grow check). */
    fun appendFill(b: Byte, count: Int) {
        require(count >= 0) { "count must be >= 0" }
        if (count == 0) return
        reserve(count)
        buf.fill(b, written, written + count)
        written += count
    }

    fun size(): Int = written

    fun toByteArray(): ByteArray = buf.copyOf(written)

    private fun reserve(additional: Int) {
        if (additional > Int.MAX_VALUE - written) {
            throw IllegalStateException("byte buffer exceeds the platform array limit")
        }
        val required = written + additional
        if (required > buf.size) grow(required)
    }

    private fun grow(minCapacity: Int) {
        var newCap = buf.size.coerceAtLeast(16)
        while (newCap < minCapacity) {
            val doubled = newCap.toLong() * 2L
            newCap = if (doubled >= Int.MAX_VALUE) Int.MAX_VALUE else doubled.toInt()
        }
        buf = buf.copyOf(newCap)
    }
}
