package io.github.yuroyami.kitefont

import io.github.yuroyami.kitefont.FontBuilder.bytes
import io.github.yuroyami.kitefont.FontBuilder.glyfTables
import io.github.yuroyami.kitefont.FontBuilder.num
import io.github.yuroyami.kitefont.FontBuilder.sfnt
import io.github.yuroyami.kitefont.FontBuilder.square
import io.github.yuroyami.kitefont.FontBuilder.u16
import io.github.yuroyami.kitefont.FontBuilder.u32
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The character map, the outlines and the subsets of small fonts. */
class FontFileRulesTest {

    @Test
    fun aCharacterAfterTheLastSegmentHasNoGlyph() {
        val segment = u16(0x5A) + u16(0) + u16(0x41) + u16(-64) + u16(0)
        val format4 = u16(4) + u16(14 + segment.size) + u16(0) + u16(2) + ByteArray(6) + segment
        val font = KiteFont.parse(FontBuilder.glyfFont(List(40) { square(0, 100) }, List(40) { 500 to 0 }, FontBuilder.cmap(3, 1, format4)))
        assertEquals(listOf(1, 26, 0, 0), listOf(0x41, 0x5A, 0x5B, 0x61).map { font.glyphId(it) })
    }

    @Test
    fun aSymbolFontMapsFourRanges() {
        for (code in listOf(0x41, 0xF041, 0xF141, 0xF241)) {
            val group = u16(code) + u16(0xFFFF) + u16(0) + u16(code) + u16(0xFFFF) + u16(1 - code) + u16(1) + u16(0) + u16(0)
            val format4 = u16(4) + u16(14 + group.size) + u16(0) + u16(4) + ByteArray(6) + group
            val font = KiteFont.parse(FontBuilder.glyfFont(List(3) { square(0, 100) }, List(3) { 500 to 0 }, FontBuilder.cmap(3, 0, format4)))
            assertEquals(1, font.tables.cmap?.glyphIdForSymbol(0x41), code.toString(16))
        }
    }

    @Test
    fun aCurveLeavesNoNumberForTheNextMove() {
        fun glyph(extra: ByteArray) = num(0) + num(0) + bytes(21) + num(10) + num(0) + num(10) + num(10) + num(0) + num(10) + extra + bytes(8) +
            num(10) + num(10) + bytes(21) + num(30) + num(0) + bytes(5) + num(0) + num(30) + bytes(5, 14)
        fun outline(extra: ByteArray) = KiteFont.parse(FontBuilder.otf(FontBuilder.cff(listOf(bytes(14), glyph(extra))), 2)).outline(1)
        assertEquals(outline(ByteArray(0))?.bounds(), outline(num(50))?.bounds())
    }

    @Test
    fun aSubsetOfAFontWithACutTableGivesAFontFormatException() {
        val good = FontBuilder.glyfFont(List(2) { square(0, 100) }, List(2) { 500 to 0 })
        for (tag in listOf("head", "maxp", "hhea")) {
            val cut = good.copyOf()
            for (i in 0 until cut[5]) if (cut.copyOfRange(12 + 16 * i, 16 + 16 * i).decodeToString() == tag) u32(0).copyInto(cut, 24 + 16 * i)
            assertFailsWith<FontFormatException>(tag) { KiteFont.parse(cut).subset(setOf(1)) }
        }
    }

    @Test
    fun aGlyphWithNoBearingStaysInItsPlaceInASubset() {
        val tables = glyfTables(listOf(square(0, 500), square(100, 500)), listOf(500 to 0))
        val source = KiteFont.parse(sfnt(tables.map { (tag, body) -> tag to if (tag == "hmtx") u16(500) + u16(0) else body }))
        val subset = source.subset(setOf(1))
        assertEquals(100.0, FontBuilder.box(source.outline(1)).minX.toDouble())
        assertEquals(source.outline(1)?.bounds(), KiteFont.parse(subset.bytes).outline(subset.glyphIds.getValue(1))?.bounds())
    }

    @Test
    fun theProgramOfASubsetOfCff2HasTheWidths() {
        val font = KiteFont.parse(FontBuilder.otf(FontBuilder.cff2Square(), 2, tag = "CFF2"))
        val subset = font.subset(setOf(1))
        assertEquals(font.advance(1).toDouble(), CffFont.parse(subset.bytes).advance(subset.glyphIds.getValue(1))?.toDouble())
    }
}
