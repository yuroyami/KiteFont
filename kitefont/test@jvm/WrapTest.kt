package io.github.yuroyami.kitefont

import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.measureTime

/** A text in lines of a width. */
class WrapTest {
    private val serif = testFont("NotoSerif-Regular.otf")
    private val arabic = testFont("NotoNaskhArabic-Regular.otf")
    private val shaper = KiteShaper(listOf(serif, arabic, testFont("NotoSerifHebrew-Regular.otf"), testFont("NotoSerifDevanagari-Regular.otf"), testFont("NotoSerifThai-Regular.otf")))
    private fun width(text: String) = shaper.shape(text, 100.0).width
    private fun wrap(text: String, width: Double) = shaper.wrap(text, 100.0, width).map { it.text }

    @Test
    fun a_line_holds_as_many_words_as_fit() {
        val text = "a font is a file with outlines"
        assertEquals(listOf("a font is a", "file with", "outlines"), wrap(text, width("a font is a")))
        assertEquals(listOf(text), wrap(text, width(text)))
        assertEquals(listOf(text), wrap(text, Double.POSITIVE_INFINITY))
        val lines = shaper.wrap(text, 100.0, width("a font is a"))
        assertEquals(listOf(0, 12, 22), lines.map { it.start })
        for (line in lines) assertEquals(line.text, text.substring(line.start, line.start + line.text.length))
    }

    @Test
    fun the_spaces_at_a_break_belong_to_no_line() {
        assertEquals(listOf("one", "two"), wrap("one   two", width("two")))
        assertEquals(listOf("  one", "two"), wrap("  one two  ", width("  one")))
        assertEquals(listOf("one\u00A0two"), wrap("one\u00A0two", width("one two")))
        assertEquals(listOf(""), wrap("   ", 1.0))
    }

    @Test
    fun a_line_feed_always_ends_a_line() {
        for (feed in listOf("\n", "\r\n", "\r", "\u0085", "\u2028", "\u2029", "\u000B", "\u000C")) {
            val lines = shaper.wrap("one${feed}${feed}two$feed", 100.0, 1e9)
            assertEquals(listOf("one", "", "two", ""), lines.map { it.text })
            assertEquals(listOf(0, 3 + feed.length, 3 + 2 * feed.length, 6 + 3 * feed.length), lines.map { it.start })
        }
        assertEquals(listOf(""), wrap("", 100.0))
        assertTrue(shaper.wrap("", 100.0, 10.0).single().ascent > 0)
    }

    @Test
    fun a_word_that_is_too_wide_breaks_between_letters() {
        assertEquals(listOf("wo", "rd"), wrap("word", width("wo")))
        // Not between a letter and its mark, and each line has at least one letter.
        assertEquals(listOf("a", "x\u0301", "b"), wrap("ax\u0301b", 0.0))
        assertEquals(listOf("a", "x\u0301", "b"), wrap("ax\u0301b", -5.0))
        // The spaces after a letter that is too wide start no line.
        assertEquals(listOf("a", "b", "c", "d"), wrap("ab  cd", 0.0))
        assertEquals(listOf("W", "i"), wrap("W i", 60.0))
        assertEquals(listOf("so", "wo", "rd", "so"), wrap("so word so", width("wo")))
    }

    @Test
    fun an_invisible_character_gets_no_line_of_its_own() {
        for (hidden in listOf("\u200E", "\u200B", "\u00AD", "\u200E\u200E")) {
            assertEquals(listOf("W$hidden", "W"), wrap("W${hidden}W", 60.0))
            assertEquals(listOf("W$hidden"), wrap("W$hidden", 60.0))
            assertEquals(listOf("${hidden}W"), wrap("${hidden}W", 60.0))
            assertEquals(listOf("W", "${hidden}W"), wrap("W ${hidden}W", 60.0))
        }
        assertEquals(listOf("\u2067\uD83D\uDE00\u2069", "abc"), wrap("\u2067\uD83D\uDE00\u2069 abc", minOf(width("\uD83D\uDE00") - 1, width("abc"))).let { listOf(it.first(), it.drop(1).joinToString("")) })
        // A break by the rules stays, also before an invisible character.
        assertEquals(listOf("one", "\u200Etwo"), wrap("one \u200Etwo", width("two") + 1))
    }

    @Test
    fun ideographs_break_without_spaces() {
        // No font has them, so each takes the room of the missing glyph.
        val one = width("\u6F22")
        assertEquals(listOf("\u6F22\u5B57", "\u6F22\u5B57"), wrap("\u6F22\u5B57\u6F22\u5B57", 2.1 * one))
        // A full stop does not start a line.
        assertEquals(listOf("\u6F22", "\u5B57\u3002"), wrap("\u6F22\u5B57\u3002", 2.1 * one))
        assertEquals(listOf("well-", "known"), wrap("well-known", width("well-kn")))
    }

    @Test
    fun every_line_has_the_direction_of_its_paragraph() {
        val lines = shaper.wrap("سلام office office\nabc سلام", 100.0, width("office") + 1)
        assertEquals(listOf("سلام", "office", "office", "abc", "سلام"), lines.map { it.text })
        assertEquals(listOf(true, true, true, false, false), lines.map { it.rightToLeft })
        val forced = shaper.wrap("abc\nabc", 100.0, 1e9) { rightToLeft = true }
        assertTrue(forced.all { it.rightToLeft })
    }

    @Test
    fun a_line_is_the_one_that_shape_gives() {
        val text = "AVATAR office To Way fjord  affluent Yo-Yo Wave"
        for (width in listOf(300.0, 500.0, 900.0)) for (line in shaper.wrap(text, 100.0, width)) {
            val alone = shaper.shape(line.text, 100.0)
            assertEquals(alone.glyphs.map { Triple(it.gid, it.x, it.advance) }, line.glyphs.map { Triple(it.gid, it.x, it.advance) })
            assertEquals(alone.width, line.width)
        }
    }

    @Test
    fun random_texts_keep_their_characters_and_the_width() {
        val random = Random(44)
        val pieces = listOf("a", "office", "V", " ", " ", "  ", "-", "سلام", "لا", "שלום", "हिन्दी", "ภาษา", "\u6F22", "(", ")", ".", "12,5", "e\u0301", "\u200B", "\u00AD", "\uD83D\uDE00", "\n", "\t", "\u2028")
        repeat(1500) {
            val text = buildString { repeat(random.nextInt(1, 25)) { append(pieces.random(random)) } }
            val width = random.nextDouble(0.0, 1200.0)
            val lines = shaper.wrap(text, 100.0, width)
            var at = 0
            for (line in lines) {
                val inside = line.start > 0 && !LineBreaks.isNewline(text[line.start - 1].code)
                assertTrue(!inside || line.text.isEmpty() && line.start == text.length || !line.text.startsWith(" ") && line.text.isNotEmpty(), "'$text' at $width: '${line.text}' at ${line.start}")
                assertTrue(line.start >= at && text.substring(at, line.start).all(::drawsNothing), "'$text' at $width: characters are lost before ${line.start}")
                assertEquals(line.text, text.substring(line.start, line.start + line.text.length))
                assertTrue(line.width <= width || GraphemeBreaks.starts(codePoints(line.text).filter { !TextShaper.isDefaultIgnorable(it) }.toIntArray()).count { it } <= 2, "'$text': '${line.text}' is ${line.width} of $width")
                at = line.start + line.text.length
            }
            assertTrue(text.substring(at).all(::drawsNothing), "'$text' at $width")
        }
    }

    private fun drawsNothing(c: Char) = c.isWhitespace() || TextShaper.isDefaultIgnorable(c.code)

    @Test
    fun a_long_text_wraps_soon() {
        val word = "a".repeat(40_000)
        val words = "one two ".repeat(5_000)
        val nothing = "\u200B".repeat(20_000) + "abc"
        val spaces = "a" + " ".repeat(20_000) + "\u3000".repeat(20_000) + "b"
        val time = java.util.concurrent.FutureTask {
            measureTime { for (text in listOf(word, words, nothing, spaces)) for (width in listOf(0.0, 50.0, 1000.0)) shaper.wrap(text, 16.0, width) }
        }
        Thread(time).also { it.isDaemon = true }.start()
        println("wrap of long texts: ${time.get(60, TimeUnit.SECONDS)}")
    }

    @Test
    fun a_width_has_to_be_a_number() {
        assertFailsWith<IllegalArgumentException> { shaper.wrap("a", 16.0, Double.NaN) }
    }
}
