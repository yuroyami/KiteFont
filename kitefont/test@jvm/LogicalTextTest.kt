package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals

/** The glyphs of a line cover every character of its text, as the KDoc of KiteShaper says. */
class LogicalTextTest {

    private val shaper = KiteShaper(testFont("NotoSerif-Regular.otf"))

    private fun rebuilt(text: String) = shaper.shape(text).glyphs.sortedBy { it.textStart }.joinToString("") { it.text }

    @Test
    fun aSoftHyphenStaysInTheTextOfTheGlyphs() {
        assertEquals("co\u00ADop", rebuilt("co\u00ADop"))
    }

    @Test
    fun aTabStaysATabInTheTextOfTheGlyphs() {
        assertEquals("a\tb", rebuilt("a\tb"))
    }
}
