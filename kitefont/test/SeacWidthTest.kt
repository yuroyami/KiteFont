package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals

class SeacWidthTest {

    @Test
    fun an_accented_glyph_keeps_its_width_in_a_subset() {
        // Glyph 3 is `100 600 0 32 33 endchar`: its width is nominalWidthX + 100 = 700, and glyphs 1 and 2 are its parts.
        val accented = with(FontBuilder) { num(100) + num(600) + num(0) + num(32) + num(33) + bytes(14) }
        val widths = with(FontBuilder) { num(500) + bytes(20) + num(600) + bytes(21) }
        val box = FontBuilder.BOX
        val font = CffFont.parse(FontBuilder.cff(listOf(box, box, box, accented), privateDict = widths))
        assertEquals(700.0, font.programAdvance(3))
        val subset = CffSubsetter.subset(font, setOf(3))
        assertEquals(700.0, CffFont.parse(subset.cff).programAdvance(subset.oldToNew.getValue(3)))
    }
}
