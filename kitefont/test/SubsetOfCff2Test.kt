package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals

class SubsetOfCff2Test {

    @Test
    fun a_subset_of_a_cff2_font_draws_the_same_glyph() {
        val font = CffFont.parse(FontBuilder.cff2Square())
        val subset = CffSubsetter.subset(font, setOf(1))
        val again = CffFont.parse(subset.cff)
        assertEquals(FontBuilder.box(font.outline(1)), FontBuilder.box(again.outline(subset.oldToNew.getValue(1))))
        assertEquals(font.outline(1)?.segments, again.outline(subset.oldToNew.getValue(1))?.segments)
    }
}
