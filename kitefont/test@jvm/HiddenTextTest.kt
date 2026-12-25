package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals

/** The glyphs of a line stand for all of its text, also for the characters that draw nothing. */
class HiddenTextTest {

    @Test
    fun aJoinerBelongsToAGlyph() {
        val persian = KiteShaper(testFont("NotoNaskhArabic-Regular.otf")).shape("\u0645\u06CC\u200C\u062E\u0648\u0627\u0647\u0645")
        assertEquals(persian.text, persian.glyphs.sortedBy { it.textStart }.joinToString("") { it.text })
        val latin = KiteShaper(testFont("NotoSerif-Regular.otf")).shape("co\u00ADop")
        assertEquals(latin.text, latin.visualText)
    }
}
