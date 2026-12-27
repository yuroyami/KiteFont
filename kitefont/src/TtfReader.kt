package io.github.yuroyami.kitefont

/**
 * Big-endian binary reader for SFNT / TrueType / OpenType tables.
 *
 * All multi-byte fields in those formats are big-endian (network order), so
 * we deliberately avoid the platform's NIO ByteBuffer (which is little-endian
 * by default on x86 and not common-source available anyway).
 *
 * Methods read at the current position and advance. Seeking is supported so
 * the parser can jump to a table by offset.
 */
@KiteFontEngineApi
public class TtfReader internal constructor(public val bytes: ByteArray, internal val start: Int, private val end: Int) {

    /** Reads all of [bytes]. */
    public constructor(bytes: ByteArray) : this(bytes, 0, bytes.size)

    private var position: Int = start

    public val size: Int get() = end - start
    public fun pos(): Int = position - start

    public fun seek(offset: Int) {
        if (offset < 0 || offset > size) {
            throw FontFormatException("TTF seek out of bounds: $offset (size=$size)")
        }
        position = start + offset
    }

    public fun skip(n: Int) {
        seek(pos() + n)
    }

    public fun u8(): Int {
        if (position >= end) throw FontFormatException("TTF EOF at ${pos()}")
        return bytes[position++].toInt() and 0xFF
    }

    public fun s8(): Int {
        if (position >= end) throw FontFormatException("TTF EOF at ${pos()}")
        return bytes[position++].toInt()
    }

    public fun u16(): Int {
        val hi = u8()
        val lo = u8()
        return (hi shl 8) or lo
    }

    public fun s16(): Int {
        val v = u16()
        return if (v and 0x8000 != 0) v - 0x10000 else v
    }

    public fun u32(): Long {
        val a = u8().toLong()
        val b = u8().toLong()
        val c = u8().toLong()
        val d = u8().toLong()
        return (a shl 24) or (b shl 16) or (c shl 8) or d
    }

    public fun s32(): Int {
        val v = u32()
        return v.toInt()
    }

    /** Read a fixed-length ASCII tag (4 bytes): table tags, version markers. */
    public fun tag(): String {
        val sb = StringBuilder(4)
        repeat(4) { sb.append(u8().toChar()) }
        return sb.toString()
    }

    /** Read a byte range as a fresh array without advancing position. */
    public fun slice(offset: Int, length: Int): ByteArray {
        checkRange(offset, length)
        return bytes.copyOfRange(start + offset, start + offset + length)
    }

    /** A reader of [length] bytes from [offset], whose places count from [offset]. It copies nothing. */
    internal fun part(offset: Int, length: Int): TtfReader {
        checkRange(offset, length)
        return TtfReader(bytes, start + offset, start + offset + length)
    }

    private fun checkRange(offset: Int, length: Int) {
        if (offset < 0 || length < 0 || offset > size - length) {
            throw FontFormatException("TTF slice OOB: offset=$offset length=$length")
        }
    }
}
