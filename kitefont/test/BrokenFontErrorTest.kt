package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertFailsWith

class BrokenFontErrorTest {

    private fun font() = FontBuilder.glyfFont(listOf(FontBuilder.NONE, FontBuilder.square(0, 500)), listOf(500 to 0, 500 to 0))

    /** [font] with the length of the table [tag] set to [length] in the directory. */
    private fun withLength(font: ByteArray, tag: String, length: Int): ByteArray {
        val out = font.copyOf()
        for (at in 12 until 12 + 16 * font[5] step 16) {
            if (font.decodeToString(at, at + 4) == tag) FontBuilder.u32(length).copyInto(out, at + 12)
        }
        return out
    }

    @Test
    fun a_table_with_a_bad_length_is_a_font_format_error() {
        for (length in listOf(-4, Int.MAX_VALUE)) {
            assertFailsWith<FontFormatException>("length $length") { KiteFont.parse(withLength(font(), "glyf", length)) }
        }
    }

    @Test
    fun a_broken_cff_program_is_a_font_format_error() {
        val start = FontBuilder.bytes(1, 0, 4, 4) + FontBuilder.index(listOf("Test".encodeToByteArray()))
        val empty = FontBuilder.index(emptyList())
        val broken = mapOf(
            "no Top DICT" to start + empty + empty + empty,
            "a Top DICT that ends inside a number" to start + FontBuilder.index(listOf(FontBuilder.bytes(29, 0))) + empty + empty,
            "no glyph" to FontBuilder.cff(emptyList()),
            "a Private operator with one operand" to FontBuilder.cff(listOf(FontBuilder.BOX), tail = FontBuilder.bytes(139, 18)),
        )
        for ((what, program) in broken) assertFailsWith<FontFormatException>(what) { CffFont.parse(program) }
    }
}
