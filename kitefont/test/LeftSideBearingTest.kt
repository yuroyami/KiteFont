package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals

class LeftSideBearingTest {

    @Test
    fun a_true_type_outline_starts_at_its_left_side_bearing() {
        // Both glyphs are a square from x = 0 to x = 500. The hmtx table puts the left edge of glyph 2 at 200.
        val square = FontBuilder.square(0, 500)
        val font = KiteFont.parse(FontBuilder.glyfFont(listOf(FontBuilder.NONE, square, square), listOf(500 to 0, 500 to 0, 900 to 200)))
        assertEquals(0.0, FontBuilder.box(font.outline(1)).minX, "a bearing equal to xMin moves nothing")
        val moved = FontBuilder.box(font.outline(2))
        assertEquals(200.0, moved.minX)
        assertEquals(700.0, moved.maxX)
        assertEquals(0.0, moved.minY)
    }
}
