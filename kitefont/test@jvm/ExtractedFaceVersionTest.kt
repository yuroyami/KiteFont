package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals

class ExtractedFaceVersionTest {

    @Test
    fun an_extracted_cff_face_is_marked_as_an_opentype_cff_font() {
        val face = TrueTypeFont.extractFace(collectionOf(resource("fonts/NotoSerifHebrew-Regular.otf")), 0)
        assertEquals("OTTO", face.decodeToString(0, 4))
    }

    /** [font] as the only face of a collection: a 16-byte header, then the font with its table offsets moved. */
    private fun collectionOf(font: ByteArray): ByteArray = with(FontBuilder) {
        val shifted = font.copyOf()
        val reader = TtfReader(font)
        reader.seek(4)
        val tables = reader.u16()
        for (i in 0 until tables) {
            val at = 12 + 16 * i + 8
            reader.seek(at)
            u32(reader.s32() + 16).copyInto(shifted, at)
        }
        "ttcf".encodeToByteArray() + u32(0x00010000) + u32(1) + u32(16) + shifted
    }
}
