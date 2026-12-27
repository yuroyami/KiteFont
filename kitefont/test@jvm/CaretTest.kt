package io.github.yuroyami.kitefont

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** From a point on a line to a character, and from a character to the place of its caret. */
class CaretTest {
    private val serif = testFont("NotoSerif-Regular.otf")
    private val arabic = testFont("NotoNaskhArabic-Regular.otf")
    private val devanagari = testFont("NotoSerifDevanagari-Regular.otf")
    private fun ShapedLine.carets() = (0..text.length).map { caretX(it) }

    private fun assertNear(expected: List<Double>, actual: List<Double>) =
        assertTrue(expected.size == actual.size && expected.indices.all { abs(expected[it] - actual[it]) < 1e-6 }, "expected $expected, got $actual")

    /** Every point between the caret of a character and its other side gives the character. */
    private fun assertPointsAgree(line: ShapedLine) {
        for (step in 0 until 400) {
            val x = line.width * step / 400
            val index = line.indexAt(x) ?: throw AssertionError("nothing at $x of ${line.width}")
            val rtl = line.glyphs.last { it.textStart <= index && index < it.textEnd }.rightToLeft
            assertTrue(if (rtl) line.caretX(index) >= x - 1e-9 else line.caretX(index) <= x + 1e-9, "$x gives $index at ${line.caretX(index)}")
        }
    }

    @Test
    fun a_ligature_splits_where_the_font_says() {
        val line = KiteShaper(serif).shape("office", 1000.0)
        assertEquals(4, line.glyphs.size)
        val ffi = line.glyphs[1].x
        assertNear(listOf(0.0, ffi, ffi + 334, ffi + 668, line.glyphs[2].x, line.glyphs[3].x, line.width), line.carets())
        assertEquals(listOf<Int?>(0, 1, 2, 3, 4), listOf(1.0, ffi + 1, ffi + 335, ffi + 669, line.glyphs[2].x + 1).map(line::indexAt))
        assertPointsAgree(line)
    }

    @Test
    fun a_ligature_with_no_places_splits_into_equal_parts() {
        // One glyph for x, y with a mark, and z.
        run {
            fun carets(rtl: Boolean) = LineCarets("xy\u0301z", 100.0, rtl, listOf(LineCarets.Cell(0, 4, 10.0, 100.0, rtl) { null }))
            assertNear(listOf(10.0, 40.0, 40.0, 70.0), (0..3).map(carets(false)::caretX))
            assertNear(listOf(100.0, 70.0, 70.0, 40.0), (0..3).map(carets(true)::caretX))
            assertEquals(listOf<Int?>(0, 0, 1, 3), listOf(0.0, 39.0, 41.0, 99.0).map(carets(false)::indexAt))
            assertEquals(listOf<Int?>(3, 1, 0), listOf(39.0, 41.0, 99.0).map(carets(true)::indexAt))
        }
    }

    @Test
    fun a_letter_without_room_shares_that_of_the_letter_before() {
        val line = KiteShaper(arabic).shape("\u0644\u0627", 1000.0)
        assertEquals(listOf(0.0, line.width), line.glyphs.map { it.advance }, "lam takes the room of both")
        assertNear(listOf(line.width, line.width / 2, 0.0), line.carets())
        assertEquals(1, line.indexAt(1.0))
    }

    @Test
    fun text_from_right_to_left_starts_at_the_right() {
        val line = KiteShaper(arabic).shape("سلام", 100.0)
        assertEquals(line.width, line.caretX(0), 1e-9)
        assertEquals(0.0, line.caretX(4))
        assertTrue(line.carets().zipWithNext().all { (a, b) -> a > b })
        assertEquals(3, line.indexAt(0.5))
        assertEquals(0, line.indexAt(line.width - 0.5))
        assertPointsAgree(line)
    }

    @Test
    fun a_line_of_both_directions() {
        val shaper = KiteShaper(listOf(serif, arabic))
        val line = shaper.shape("ab سلام cd", 100.0)
        val seen = line.caretX(3)
        assertTrue(seen > line.caretX(6) && line.caretX(6) > line.caretX(2), "the Arabic word starts at its right end")
        assertEquals(line.width, line.caretX(line.text.length))
        assertPointsAgree(line)
        val rtl = shaper.shape("سلام ab", 100.0)
        assertEquals(0.0, rtl.caretX(7))
        assertEquals(0.0, rtl.caretX(5), 1e-9, "a stands at the left end")
        assertPointsAgree(rtl)
    }

    @Test
    fun a_caret_never_stands_inside_a_character() {
        // A letter with a mark that stays apart, a conjunct with a vowel that goes to its left, and a character outside the BMP.
        val marked = KiteShaper(serif).shape("ax\u0301b", 100.0)
        assertEquals(marked.caretX(1), marked.caretX(2))
        assertEquals(1, marked.indexAt((marked.caretX(1) + marked.caretX(3)) / 2))
        val hindi = KiteShaper(devanagari).shape("हिन्दी", 100.0)
        val carets = hindi.carets()
        assertEquals(2, carets.dropLast(1).distinct().size, "$carets")
        assertEquals(listOf<Int?>(0, 2), (0 until 100).map { hindi.indexAt(hindi.width * it / 100) }.distinct())
        val wide = KiteShaper(serif).shape("a\uD83D\uDE00b", 100.0)
        assertEquals(wide.caretX(1), wide.caretX(2))
        assertTrue(wide.caretX(3) > wide.caretX(1))
        assertPointsAgree(marked); assertPointsAgree(hindi); assertPointsAgree(wide)
    }

    @Test
    fun a_point_outside_the_line_is_on_no_character() {
        val line = KiteShaper(serif).shape("ab", 100.0)
        for (x in listOf(-0.1, line.width, 1e9, Double.NaN)) assertNull(line.indexAt(x), "$x")
        assertFailsWith<IndexOutOfBoundsException> { line.caretX(3) }
        assertFailsWith<IndexOutOfBoundsException> { line.caretX(-1) }
    }

    @Test
    fun a_text_with_nothing_to_draw() {
        val empty = KiteShaper(serif).shape("", 100.0)
        assertEquals(0.0, empty.caretX(0))
        assertNull(empty.indexAt(0.0))
        val hidden = KiteShaper(serif).shape("\u200B\u200B", 100.0)
        assertEquals(listOf(0.0, 0.0, 0.0), hidden.carets())
        val between = KiteShaper(serif).shape("a\u200Bb", 100.0)
        assertEquals(listOf(0.0, 56.3, 56.3, between.width), between.carets().map { Math.round(it * 10) / 10.0 }.let { it.dropLast(1) + between.width })
    }

    @Test
    fun an_invisible_character_takes_no_room_from_a_letter() {
        for (fonts in listOf(serif to "ab", arabic to "\u0633\u0628")) {
            val (font, word) = fonts
            val plain = KiteShaper(font).shape(word, 1000.0)
            for (hidden in listOf("\u200B", "\u00AD", "\u2060", "\u200E", "\u200E\u200E\u200E", "\u2068\u2069")) for (at in 0..2) {
                val line = KiteShaper(font).shape(word.substring(0, at) + hidden + word.substring(at), 1000.0)
                val letters = (0..1).map { line.caretX(if (it < at) it else it + hidden.length) }
                if (font === serif) assertNear((0..1).map(plain::caretX), letters)
                for ((x, letter) in listOf(1.0 to 0, 100.0 to 0, plain.glyphs[1].x + 20 to 1, line.width - 1 to 1)) {
                    val expected = if (font === serif) letter else 1 - letter
                    if (font === serif || hidden == "\u2060") assertEquals(expected, line.indexAt(x)?.let { if (it < at) it else it - hidden.length }, "${hidden.length} at $at, $x")
                }
            }
        }
    }

    @Test
    fun hostile_carets_do_not_hold_up_a_line() {
        // A coverage of 60,000 ranges, each of all glyphs.
        fun u16(vararg v: Int) = v.map(FontBuilder::u16).reduce(ByteArray::plus)
        val range = u16(0, 0xFFFF, 0)
        val ranges = ByteArray(60_000 * 6) { range[it % 6] }
        val table = u16(1, 0, 0, 0, 12, 0) + u16(4, 0) + u16(2, 60_000) + ranges
        val time = kotlin.time.measureTime { assertNull(Gdef.from(table).ligatureCarets(5, 2)) }
        assertTrue(time.inWholeMilliseconds < 2000, "$time")
    }
}
