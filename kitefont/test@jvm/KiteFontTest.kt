package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KiteFontTest {

    @Test
    fun aFontGivesItsMetricsGlyphsAndOutlines() {
        val font = testFont("NotoSerif-Regular.otf")
        assertEquals(1000, font.unitsPerEm)
        assertTrue(font.ascent > 700.0 && font.descent > 200.0, "ascent ${font.ascent}, descent ${font.descent}")
        val a = font.glyphId('A'.code)
        assertTrue(a != 0)
        assertTrue(font.advance(a) in 600..800)
        assertTrue(assertNotNull(font.outline(a)).segments.size > 10)
        assertEquals(0, font.glyphId(0x4E2D), "the font has no Chinese")
    }

    @Test
    fun aFontWithTrueTypeOutlinesDrawsToo() {
        val font = testFont("thai-nogsub.ttf")
        assertNull(font.cff)
        assertTrue((1 until font.glyphCount).any { font.outline(it)?.segments?.isNotEmpty() == true })
    }

    @Test
    fun kerningMovesAPairCloser() {
        val font = testFont("NotoSerif-Regular.otf")
        assertTrue(font.kerning(font.glyphId('A'.code), font.glyphId('V'.code)) < 0)
        assertEquals(0, font.kerning(font.glyphId('H'.code), font.glyphId('H'.code)))
    }

    @Test
    fun bytesThatAreNoFontGiveOneErrorType() {
        for (bytes in listOf(ByteArray(0), ByteArray(3), ByteArray(64), "ttcf".encodeToByteArray(), "OTTO".encodeToByteArray())) {
            assertFailsWith<FontFormatException> { KiteFont.parse(bytes) }
        }
        val whole = resource("fonts/NotoSerifHebrew-Regular.otf")
        for (length in listOf(12, 100, 500, 5_000)) assertFailsWith<FontFormatException>("$length bytes") { KiteFont.parse(whole.copyOf(length)) }
    }

    @Test
    fun aFontTellsItsName() {
        // The numbers are those that fontTools reads.
        val font = testFont("NotoSerif-Regular.otf")
        assertEquals("Noto Serif" to "Regular", font.familyName to font.styleName)
        assertEquals(400, font.weight)
        assertEquals(false, font.isItalic)
        assertEquals(listOf<Double?>(0.0, 714.0, 536.0, -100.0, 50.0), listOf(font.lineGap, font.capHeight, font.xHeight, font.underlinePosition, font.underlineThickness))
    }
}
