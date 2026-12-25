package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals

class FontDictMatrixTest {

    @Test
    fun a_glyph_goes_through_the_matrix_of_its_font_dict() {
        // Glyph 1 uses FontDict 0 with no matrix, and glyph 2 uses FontDict 1 with 2000 units an em.
        val box = FontBuilder.BOX
        val program = FontBuilder.cidCff(listOf(box, box, box), listOf(FontBuilder.NONE, FontBuilder.HALF), FontBuilder.bytes(0, 0, 0, 1))
        val font = KiteFont.parse(FontBuilder.otf(program, glyphs = 3))
        assertEquals(500.0, FontBuilder.box(font.outline(1)).maxX, 1e-6)
        assertEquals(250.0, FontBuilder.box(font.outline(2)).maxX, 1e-6)
        assertEquals(350.0, FontBuilder.box(font.outline(2)).maxY, 1e-6)
    }
}
