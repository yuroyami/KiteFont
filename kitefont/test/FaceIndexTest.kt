package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertFailsWith

class FaceIndexTest {

    @Test
    fun a_single_font_has_only_face_0() {
        val font = FontBuilder.glyfFont(listOf(FontBuilder.NONE, FontBuilder.square(0, 500)), listOf(500 to 0, 500 to 0))
        KiteFont.parse(font, faceIndex = 0)
        assertFailsWith<FontFormatException> { KiteFont.parse(font, faceIndex = 1) }
    }
}
