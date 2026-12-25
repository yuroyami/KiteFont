package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertFailsWith

class SubsetWrongKindTest {

    @Test
    fun a_font_without_true_type_outlines_is_refused_by_the_true_type_subsetter() {
        val font = testFont("NotoSerif-Regular.otf")
        assertFailsWith<IllegalArgumentException> { TrueTypeSubsetter.subset(font.tables, setOf(font.glyphId('A'.code))) }
    }
}
