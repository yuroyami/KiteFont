package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals

/** Every letter of a word belongs to a glyph, also when a ligature starts with a reordered letter. */
class LostTextTest {

    @Test
    fun aBurmeseLigatureKeepsTheLetterItStartsWith() {
        val shaper = KiteShaper(testFont("NotoSerifMyanmar-Regular.otf"))
        for (word in listOf("မြို့", "မြှင့်တင်", "မြှောက်", "မြှုပ်", "ကြွယ်ဝ")) {
            val line = shaper.shape(word)
            assertEquals(word, line.visualText)
            assertEquals(0, line.glyphs.minOf { it.textStart })
        }
    }
}
