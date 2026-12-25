package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals

/** Each format of a character map gives the glyph of a character (OpenType, cmap). */
class CmapFormatsTest {

    private fun glyphs(subtable: ByteArray, vararg codes: Int, platform: Int = 3, encoding: Int = 10): List<Int> {
        val square = FontBuilder.square(0, 500)
        val font = KiteFont.parse(
            FontBuilder.glyfFont(List(6) { if (it == 0) FontBuilder.NONE else square }, List(6) { 500 to 0 }, FontBuilder.cmap(platform, encoding, subtable)),
        )
        return codes.map { font.glyphId(it) }
    }

    @Test
    fun format6HoldsOneRange() {
        val table = with(FontBuilder) { u16(6) + u16(16) + u16(0) + u16(0x41) + u16(3) + u16(1) + u16(0) + u16(3) }
        assertEquals(listOf(0, 1, 0, 3, 0), glyphs(table, 0x40, 0x41, 0x42, 0x43, 0x44, encoding = 1))
    }

    @Test
    fun format12HoldsRangesOfAllPlanes() {
        val table = with(FontBuilder) {
            u16(12) + u16(0) + u32(40) + u32(0) + u32(2) + u32(0x41) + u32(0x42) + u32(1) + u32(0x1F600) + u32(0x1F602) + u32(3)
        }
        assertEquals(listOf(0, 1, 2, 0, 3, 5, 0), glyphs(table, 0x40, 0x41, 0x42, 0x43, 0x1F600, 0x1F602, 0x1F603))
    }

    @Test
    fun format13GivesOneGlyphToAWholeRange() {
        val table = with(FontBuilder) { u16(13) + u16(0) + u32(28) + u32(0) + u32(1) + u32(0x4E00) + u32(0x9FFF) + u32(2) }
        assertEquals(listOf(0, 2, 2, 0), glyphs(table, 0x4DFF, 0x4E00, 0x9FFF, 0xA000))
    }
}
