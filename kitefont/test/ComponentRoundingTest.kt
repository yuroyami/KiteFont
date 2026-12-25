package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals

class ComponentRoundingTest {

    @Test
    fun a_scaled_component_rounds_to_the_nearest_unit() {
        // A 100-unit square scaled by 16220 / 16384 is 98.999 units wide.
        val composite = with(FontBuilder) {
            u16(0xFFFF) + ByteArray(8) + u16(0x000A) + u16(1) + bytes(0, 0) + u16(16220)
        }
        val font = KiteFont.parse(
            FontBuilder.glyfFont(listOf(FontBuilder.NONE, FontBuilder.square(0, 100), composite), listOf(500 to 0, 500 to 0, 500 to 0)),
        )
        assertEquals(99.0, FontBuilder.box(font.outline(2)).maxX, 0.01)
    }
}
