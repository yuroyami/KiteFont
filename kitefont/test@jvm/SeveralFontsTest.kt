package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A shaper with several fonts. */
class SeveralFontsTest {
    private val serif = testFont("NotoSerif-Regular.otf")
    private val arabic = testFont("NotoNaskhArabic-Regular.otf")
    private val devanagari = testFont("NotoSerifDevanagari-Regular.otf")
    private val hebrew = testFont("NotoSerifHebrew-Regular.otf")
    private val shaper = KiteShaper(listOf(serif, arabic, devanagari))

    private fun ShapedLine.numbers() = glyphs.map { listOf(it.gid, it.x, it.y, it.advance, it.textStart, it.textEnd) }

    @Test
    fun each_word_takes_the_font_that_has_it() {
        val line = shaper.shape("office سلام हिन्दी", 1000.0)
        assertEquals(listOf(serif, arabic, devanagari), line.glyphs.map { it.font }.distinct())
        assertTrue(line.glyphs.none { it.gid == 0 })
        // The parts keep the glyphs that each font gives alone.
        val parts = listOf(KiteShaper(serif).shape("office ", 1000.0), KiteShaper(arabic).shape("سلام", 1000.0), KiteShaper(devanagari).shape("हिन्दी", 1000.0))
        for ((font, part) in listOf(serif, arabic, devanagari).zip(parts)) {
            assertTrue(line.glyphs.filter { it.font === font }.map { it.gid }.containsAll(part.glyphs.map { it.gid }))
        }
    }

    @Test
    fun one_font_that_has_everything_gives_the_same_line() {
        for (text in listOf("AVATAR office", "e\u0301 a\u0308\u0323", "", "one\ttwo")) {
            assertEquals(KiteShaper(serif).shape(text, 16.0).numbers(), KiteShaper(listOf(serif, arabic)).shape(text, 16.0).numbers(), text)
        }
        val salam = "سلام عليكم"
        val line = KiteShaper(listOf(devanagari, arabic)).shape(salam, 16.0)
        assertEquals(KiteShaper(arabic).shape(salam, 16.0).glyphs.map { it.gid }, line.glyphs.map { it.gid }, "a space goes with the text before it")
        assertTrue(line.glyphs.all { it.font === arabic })
    }

    @Test
    fun a_letter_keeps_its_marks_and_joiners_in_its_font() {
        // The Hebrew font has no Latin letter, and the serif font has no Hebrew point.
        val line = KiteShaper(listOf(serif, hebrew)).shape("a\u05E9\u05B8\u05C1b", 16.0)
        assertEquals(listOf(serif, hebrew, serif), line.glyphs.map { it.font }.fold(emptyList<KiteFont>()) { all, f -> if (all.lastOrNull() === f) all else all + f })
        // The font of the letter decides when no font has all of it.
        val mixed = KiteShaper(listOf(serif, hebrew)).shape("x\u05B8", 16.0)
        assertSame(serif, mixed.glyphs[0].font)
        // A letter in parts takes the font that has it whole.
        assertTrue(KiteShaper(listOf(arabic, serif)).shape("s\u0327", 16.0).glyphs.all { it.font === serif && it.gid != 0 })
    }

    @Test
    fun a_word_joins_over_a_letter_of_another_font() {
        // Another font has the last letter, teh. Seen and beh still join to it, as in the whole word.
        val word = "\u0633\u0628\u062A"
        val alone = KiteShaper(arabic).shape(word, 1000.0)
        val one = KiteFont.parse(oneLetter(0x062A))
        val line = KiteShaper(listOf(one, arabic)).shape(word, 1000.0)
        assertEquals(listOf(one, arabic, arabic), line.glyphs.filter { it.text.isNotEmpty() }.map { it.font })
        val rest = line.glyphs.filter { it.font === arabic }.map { it.gid }
        assertTrue(alone.glyphs.map { it.gid }.containsAll(rest), "$rest of ${alone.glyphs.map { it.gid }}")
        val apart = KiteShaper(arabic).shape(word.dropLast(1), 1000.0).glyphs.map { it.gid }
        assertTrue(rest != apart, "beh would end the word")
    }

    /** A font of 2048 units an em that has only [codePoint], 1024 units wide, and stands 1800 above and 700 below the line. */
    private fun oneLetter(codePoint: Int): ByteArray {
        val format6 = listOf(6, 12, 0, codePoint, 1, 1).map(FontBuilder::u16).reduce(ByteArray::plus)
        val tables = FontBuilder.glyfTables(listOf(FontBuilder.NONE, FontBuilder.square(0, 500)), listOf(2048 to 0, 1024 to 0), FontBuilder.cmap(3, 1, format6), 2048)
        tables.first { it.first == "hhea" }.second.let { FontBuilder.u16(3000).copyInto(it, 4); FontBuilder.u16(-1000 and 0xFFFF).copyInto(it, 6) }
        return FontBuilder.sfnt(tables)
    }

    @Test
    fun fonts_of_other_units_share_a_line() {
        val big = KiteFont.parse(oneLetter(0x4E00))
        val line = KiteShaper(listOf(serif, big)).shape("a\u4E00b", 100.0)
        val a = serif.advance(serif.glyphId('a'.code)) / 10.0
        assertEquals(listOf(0.0, a, a + 50.0), line.glyphs.map { it.x })
        assertEquals(a + 50.0 + serif.advance(serif.glyphId('b'.code)) / 10.0, line.width, 1e-9)
        assertEquals(3000 * 100.0 / 2048, line.ascent)
        assertEquals(1000 * 100.0 / 2048, line.descent, "the descent of the larger font")
        val plain = KiteShaper(listOf(serif, big)).shape("ab", 100.0)
        assertEquals(KiteShaper(serif).shape("ab", 100.0).ascent, plain.ascent, "a font that the line does not use")
    }

    @Test
    fun a_character_that_no_font_has_is_the_missing_glyph_of_the_first() {
        val glyph = shaper.shape("\u4E00", 16.0).glyphs.single()
        assertEquals(0, glyph.gid)
        assertSame(serif, glyph.font)
    }

    @Test
    fun a_line_separator_is_a_space_in_every_font() {
        for (feed in "\n\t\r\u000B\u000C\u0085\u2028\u2029") for (fonts in listOf(listOf(arabic), listOf(arabic, serif))) {
            val glyphs = KiteShaper(fonts).shape("\u0628${feed}\u0628", 1000.0).glyphs
            assertTrue(glyphs.all { it.gid != 0 }, "U+${feed.code.toString(16)}")
        }
    }

    @Test
    fun a_shaper_needs_a_font() {
        assertFailsWith<IllegalArgumentException> { KiteShaper(emptyList()) }
        assertEquals(listOf(serif), KiteShaper(serif).fonts)
    }
}
