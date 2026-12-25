package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Each glyph of a subset draws like the glyph of the font it comes from. */
class SubsetRoundTripTest {

    @Test
    fun everyFontKeepsItsGlyphs() {
        for (name in fontFiles()) {
            val font = testFont(name)
            val glyphs = (0 until font.glyphCount step maxOf(1, font.glyphCount / 60)).toSet()
            val subset = font.subset(glyphs)
            assertTrue(subset.glyphIds.keys.containsAll(glyphs), name)
            when (subset.format) {
                FontSubset.Format.TRUE_TYPE -> {
                    val again = KiteFont.parse(subset.bytes)
                    assertEquals(font.unitsPerEm, again.unitsPerEm, name)
                    for (g in glyphs) {
                        val id = subset.glyphIds.getValue(g)
                        assertEquals(font.advance(g), again.advance(id), "$name, advance of $g")
                        assertEquals(font.outline(g)?.segments, again.outline(id)?.segments, "$name, outline of $g")
                    }
                }
                FontSubset.Format.CFF -> {
                    val again = CffFont.parse(subset.bytes)
                    assertEquals(font.unitsPerEm, again.unitsPerEm, name)
                    for (g in glyphs) {
                        val id = subset.glyphIds.getValue(g)
                        assertEquals(font.cff!!.programAdvance(g), again.programAdvance(id), "$name, advance of $g")
                        assertEquals(font.outline(g)?.segments, again.outline(id)?.segments, "$name, outline of $g")
                    }
                }
            }
        }
    }
}
