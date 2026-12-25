package io.github.yuroyami.kitefont

import io.github.yuroyami.kitecanvas.vector.KiteMatrix
import kotlin.test.Test
import kotlin.test.assertEquals

class SubsetScaleTest {

    @Test
    fun a_subset_keeps_the_font_matrix_of_the_program() {
        val font = CffFont.parse(FontBuilder.cff(listOf(FontBuilder.BOX, FontBuilder.BOX), top = FontBuilder.HALF))
        val subset = CffSubsetter.subset(font, setOf(1))
        val again = CffFont.parse(subset.cff)
        // 500 units of 1/2000 em are 250 of the 1000 units that an em has in a PDF.
        assertEquals(250.0, FontBuilder.box(font.thousandths(1)).maxX, 1e-6)
        assertEquals(250.0, FontBuilder.box(again.thousandths(subset.oldToNew.getValue(1))).maxX, 1e-6)
    }

    @Test
    fun a_converted_cff2_program_keeps_its_units_per_em() {
        val font = KiteFont.parse(FontBuilder.otf(FontBuilder.cff2Square(), glyphs = 2, unitsPerEm = 2000, tag = "CFF2"))
        assertEquals(300.0, FontBuilder.box(font.outline(1)).maxX, "font units")
        val converted = CffFont.parse(Cff2Converter.toCff(font.cff!!))
        assertEquals(150.0, FontBuilder.box(converted.thousandths(1)).maxX, 1e-6)
    }

    /** The outline of [glyph] at 1000 units an em. */
    private fun CffFont.thousandths(glyph: Int) = outline(glyph)?.mappedBy(KiteMatrix(1000.0 / unitsPerEm, 0.0, 0.0, 1000.0 / unitsPerEm, 0.0, 0.0))
}
