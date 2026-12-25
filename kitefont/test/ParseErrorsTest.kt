package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** KiteFont.parse gives a font or a FontFormatException, and a broken optional table does not cost the font. */
class ParseErrorsTest {

    private fun u16(v: Int) = byteArrayOf((v shr 8).toByte(), v.toByte())
    private fun u32(v: Int) = u16(v ushr 16) + u16(v and 0xFFFF)

    private val metrics = listOf(
        "head" to ByteArray(54).also { it[18] = 0x03; it[19] = 0xE8.toByte() },
        "hhea" to ByteArray(36).also { it[35] = 2 },
        "hmtx" to (u16(500) + u16(0) + u16(400) + u16(0)),
        "maxp" to (u32(0x00010000) + u16(2) + ByteArray(26)),
    )

    /** An sfnt of [tables]. [broken] is one more table record whose offset is past the end of the file. */
    private fun sfnt(tables: List<Pair<String, ByteArray>>, broken: String? = null): ByteArray {
        val count = tables.size + if (broken == null) 0 else 1
        var offset = 12 + 16 * count
        var directory = u32(0x00010000) + u16(count) + ByteArray(6)
        var bodies = ByteArray(0)
        for ((tag, body) in tables) {
            val padded = body.copyOf((body.size + 3) and 3.inv())
            directory += tag.encodeToByteArray() + u32(0) + u32(offset) + u32(body.size)
            bodies += padded
            offset += padded.size
        }
        if (broken != null) directory += broken.encodeToByteArray() + u32(0) + u32(1_000_000) + u32(100)
        return directory + bodies
    }

    @Test
    fun aCffTableWithNoTopDictIsAFontFormatException() {
        // Header, then an empty Name, Top DICT, String and Global Subr INDEX.
        val cff = byteArrayOf(1, 0, 4, 1) + ByteArray(8)
        assertFailsWith<FontFormatException> { KiteFont.parse(sfnt(metrics + ("CFF " to cff))) }
    }

    @Test
    fun aKerningTableOutsideTheFileDoesNotCostTheFont() {
        for (tag in listOf("GPOS", "GSUB", "GDEF", "kern")) {
            assertEquals(400, KiteFont.parse(sfnt(metrics, broken = tag)).advance(1), tag)
        }
    }
}
