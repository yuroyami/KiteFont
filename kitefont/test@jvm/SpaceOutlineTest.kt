package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SpaceOutlineTest {

    @Test
    fun a_space_has_no_outline_in_either_kind_of_font() {
        val font = testFont("NotoSerif-Regular.otf")
        val space = font.glyphId(' '.code)
        assertEquals(3, space)
        assertNull(font.outline(space))
    }
}
