package io.github.yuroyami.kitefont

import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Rules of single scripts, on real fonts. The expected glyphs are those of HarfBuzz 15.2.0. */
class ScriptRulesTest {
    private val latin = testFont("NotoSerif-Regular.otf")

    private fun gids(name: String, text: String) = KiteShaper(testFont(name)).shape(text).glyphs.map { it.gid }
    private fun afterLatin(name: String, text: String) = KiteShaper(listOf(latin, testFont(name))).shape(text).glyphs.filter { it.font !== latin }.map { it.gid }

    @Test
    fun aVowelSignDoesNotPassASpace() {
        val font = testFont("NotoSerifSinhala-Regular.otf")
        val (letter, space, sign, circle) = listOf(0x0DB8, 0x20, 0x0DD9, 0x25CC).map { font.glyphId(it) }
        assertEquals(listOf(letter, space, sign, circle), gids("NotoSerifSinhala-Regular.otf", "\u0DB8 \u0DD9"))
    }

    @Test
    fun anInvisibleCharacterDoesNotHideAWrongPairOfVowels() {
        val circle = testFont("NotoSerifSinhala-Regular.otf").glyphId(0x25CC)
        for (text in listOf("\u0D85\u0DCF", "\u0D85\u200D\u0DCF")) assertTrue(circle in gids("NotoSerifSinhala-Regular.otf", text))
    }

    @Test
    fun oneSubscriptRoMovesBeforeItsLetter() {
        assertEquals(listOf(193, 24, 132, 53), gids("NotoSerifKhmer-Regular.otf", "\u1780\u17D2\u179A\u17D2\u179A"))
    }

    @Test
    fun aBengaliVowelTakesItsStartFormOnlyAtTheStartOfAWord() {
        val start = gids("NotoSerifBengali-Regular.otf", "\u0995\u09C7")
        val inside = afterLatin("NotoSerifBengali-Regular.otf", "a\u0995\u09C7")
        assertEquals(listOf(124, 123), listOf(start[0], inside[0]))
        assertEquals(start, afterLatin("NotoSerifBengali-Regular.otf", "a \u0995\u09C7"))
        assertEquals(start.drop(1), inside.drop(1))
    }

    @Test
    fun aLetterJoinsAJoinerAfterLatin() {
        for (joiner in listOf("\u0640", "\u200D")) {
            assertTrue(516 in gids("NotoNaskhArabic-Regular.otf", "$joiner\u0647"))
            assertTrue(516 in afterLatin("NotoNaskhArabic-Regular.otf", "a $joiner\u0647"))
        }
        assertEquals(listOf(515), afterLatin("NotoNaskhArabic-Regular.otf", "a \u0647"))
    }

    @Test
    fun kerningCountsALookupOfTwoFeaturesOnce() {
        val font = testFont("NotoSerifTamil-Regular.otf")
        val (left, right) = listOf(font.glyphId('"'.code), font.glyphId(0x0B85))
        assertEquals(-254, font.kerning(left, right))
        assertEquals(-254.0, KiteShaper(font).shape("\"\u0B85", font.unitsPerEm.toDouble()).width - font.advance(left) - font.advance(right))
    }

    @Test
    fun invisibleCharactersAfterASpaceGetNoLine() {
        val shaper = KiteShaper(latin)
        fun wrap(text: String, word: String) = shaper.wrap(text, 100.0, shaper.shape(word, 100.0).width).map { it.text }
        assertEquals(listOf("abc"), wrap("abc \u200F", "abc"))
        assertEquals(listOf("word", "word"), wrap("word \u200E word", "word"))
        for (hidden in listOf("\u200E", "\u200C", "\u200D", "\u034F", "\uFE0F")) {
            assertEquals(listOf("word"), wrap("word $hidden", "word"))
            assertEquals(listOf("word"), wrap("word $hidden", "word word"), "in a wider line")
            assertEquals(listOf("word", "word"), wrap("word $hidden word", "word"))
            // Before a letter, they go with the letter.
            assertEquals(listOf("word", "${hidden}word", "word"), wrap("word ${hidden}word word", "word"))
            assertEquals(listOf("a", "b", "${hidden}c", "d"), wrap("a b  ${hidden}c d", "i"))
        }
    }

    @Test
    fun aSizeHasToBeANumber() {
        for (size in listOf(Double.NaN, Double.POSITIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException> { KiteShaper(latin).wrap("a b", size, 100.0) }
        }
    }

    @Test
    fun marksInTheOrderOfUnicodeShapeSoon() {
        val shaper = KiteShaper(testFont("NotoNaskhArabic-Regular.otf"))
        val task = FutureTask { shaper.shape("\u0628\u064E\u0651".repeat(200_000), 16.0).glyphs.size }
        Thread(task).also { it.isDaemon = true }.start()
        assertTrue(task.get(20, TimeUnit.SECONDS) > 200_000)
    }
}
