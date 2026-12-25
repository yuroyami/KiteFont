package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals

class CmapEncodingTest {

    private val square = FontBuilder.square(0, 500)

    private fun font(cmap: ByteArray) =
        KiteFont.parse(FontBuilder.glyfFont(listOf(FontBuilder.NONE, square, square), listOf(500 to 0, 500 to 0, 500 to 0), cmap))

    @Test
    fun a_mac_roman_cmap_is_read_through_mac_roman() {
        // In Mac OS Roman, 0x8E is e acute and 0xE9 is E grave.
        val map = ByteArray(256).also { it[0x41] = 1; it[0x8E] = 1; it[0xE9] = 2 }
        val font = font(FontBuilder.cmap(1, 0, FontBuilder.u16(0) + FontBuilder.u16(262) + FontBuilder.u16(0) + map))
        assertEquals(1, font.glyphId('A'.code))
        assertEquals(1, font.glyphId(0x00E9), "e acute")
        assertEquals(2, font.glyphId(0x00C8), "E grave")
    }

    @Test
    fun a_cmap_of_another_encoding_is_not_read_as_unicode() {
        // Windows PRC (3,3): the code B0A1 is a Chinese character, and U+B0A1 is a Korean syllable.
        val format4 = with(FontBuilder) {
            u16(4) + u16(32) + u16(0) + u16(4) + u16(4) + u16(1) + u16(0) +
                u16(0xB0A1) + u16(0xFFFF) + u16(0) + u16(0xB0A1) + u16(0xFFFF) + u16((1 - 0xB0A1) and 0xFFFF) + u16(1) + u16(0) + u16(0)
        }
        assertEquals(0, font(FontBuilder.cmap(3, 3, format4)).glyphId(0xB0A1))
    }
}
