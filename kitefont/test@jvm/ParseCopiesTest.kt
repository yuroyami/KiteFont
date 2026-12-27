package io.github.yuroyami.kitefont

import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertTrue

/** Parsing a font does not copy its glyphs. */
class ParseCopiesTest {

    private fun u16(v: Int) = byteArrayOf((v shr 8).toByte(), v.toByte())
    private fun u32(v: Int) = u16(v ushr 16) + u16(v and 0xFFFF)

    private fun allocated(block: () -> Unit): Long {
        val bean = ManagementFactory.getThreadMXBean()
        val read = Class.forName("com.sun.management.ThreadMXBean").getMethod("getThreadAllocatedBytes", Long::class.javaPrimitiveType)
        val thread = Thread.currentThread().id
        val before = read.invoke(bean, thread) as Long
        block()
        return read.invoke(bean, thread) as Long - before
    }

    /** A font of two empty glyphs whose `glyf` table is [glyfSize] bytes long. */
    private fun font(glyfSize: Int): ByteArray {
        val tables = listOf(
            "head" to ByteArray(54).also { it[18] = 0x03; it[19] = 0xE8.toByte() },
            "hhea" to ByteArray(36).also { it[35] = 2 },
            "hmtx" to (u16(500) + u16(0) + u16(400) + u16(0)),
            "loca" to ByteArray(6),
            "maxp" to (u32(0x00010000) + u16(2) + ByteArray(26)),
            "glyf" to ByteArray(glyfSize),
        )
        var offset = 12 + 16 * tables.size
        var directory = u32(0x00010000) + u16(tables.size) + ByteArray(6)
        var bodies = ByteArray(0)
        for ((tag, body) in tables) {
            val padded = body.copyOf((body.size + 3) and 3.inv())
            directory += tag.encodeToByteArray() + u32(0) + u32(offset) + u32(body.size)
            bodies += padded
            offset += padded.size
        }
        return directory + bodies
    }

    @Test
    fun parsingAllocatesLessThanTheGlyphTable() {
        val glyfSize = 8 shl 20
        val bytes = font(glyfSize)
        KiteFont.parse(font(16))
        val used = allocated { KiteFont.parse(bytes) }
        assertTrue(used < glyfSize / 2, "parsing a font of ${bytes.size} bytes allocated $used bytes")
    }

    @Test
    fun parsingAllocatesLessThanTheGlyphPrograms() {
        fun program(glyphs: Int) = FontBuilder.otf(FontBuilder.cff(List(glyphs) { ByteArray(4000) + 14 }), glyphs)
        val bytes = program(2000)
        KiteFont.parse(program(2))
        val used = allocated { KiteFont.parse(bytes) }
        assertTrue(used < bytes.size / 2, "parsing a font of ${bytes.size} bytes allocated $used bytes")
    }
}
