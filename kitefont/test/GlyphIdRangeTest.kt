package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals

class GlyphIdRangeTest {

    @Test
    fun a_cmap_that_points_past_the_last_glyph_gives_the_missing_glyph() {
        val format12 = with(FontBuilder) { u16(12) + u16(0) + u32(28) + u32(0) + u32(1) + u32(0x41) + u32(0x42) + u32(70_000) }
        val font = KiteFont.parse(
            FontBuilder.glyfFont(listOf(FontBuilder.NONE, FontBuilder.square(0, 500)), listOf(500 to 0, 500 to 0), FontBuilder.cmap(3, 10, format12)),
        )
        assertEquals(2, font.glyphCount)
        assertEquals(0, font.glyphId('A'.code))
    }
}
