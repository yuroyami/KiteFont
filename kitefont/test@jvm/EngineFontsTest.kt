package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The parts of the engine behind [KiteFontEngineApi] with real fonts. */
class EngineFontsTest {

    @Test
    fun a_run_down_the_page_moves_no_letter() {
        // The kerning of this font also moves glyphs sideways, and its kern feature is the first one of the script.
        val font = testFont("NotoSerifHebrew-Regular.otf")
        val gpos = assertNotNull(font.gpos)
        val letters = (0x05D0..0x05EA).map { font.glyphId(it) }.filter { it != 0 }
        var kerned = 0
        for (a in letters) for (b in letters) {
            fun place(vertical: Boolean) = OpenTypeGpos.Placement(IntArray(2), IntArray(2), IntArray(2) { 1000 }).also {
                gpos.position(listOf(GsubGlyph(a, 0), GsubGlyph(b, 1)), it, "hebr", null, rightToLeft = !vertical, vertical = vertical)
            }
            fun numbers(at: OpenTypeGpos.Placement) = (at.xOffset + at.yOffset + at.advance).toList()
            if (numbers(place(false)) != listOf(0, 0, 0, 0, 1000, 1000)) kerned++
            assertEquals(listOf(0, 0, 0, 0, 1000, 1000), numbers(place(true)), "$a and $b")
        }
        assertTrue(kerned > 0)
    }

    @Test
    fun a_mark_goes_on_another_mark() {
        val font = testFont("NotoSerif-Regular.otf")
        val gpos = assertNotNull(font.gpos)
        val acute = font.glyphId(0x0301)
        val dieresis = font.glyphId(0x0308)
        val offset = assertNotNull(gpos.stackOffset(dieresis, acute, "latn"))
        val at = OpenTypeGpos.Placement(IntArray(2), IntArray(2), IntArray(2))
        gpos.position(listOf(GsubGlyph(dieresis, 0, isMark = true), GsubGlyph(acute, 1, isMark = true)), at, "latn", null, rightToLeft = false)
        assertEquals(at.xOffset[1] to at.yOffset[1], offset.x to offset.y)
        assertTrue(offset.y > 0, "above")
        assertEquals(null, gpos.stackOffset(font.glyphId('a'.code), acute))
    }

    @Test
    fun the_marks_of_a_universal_script_lose_their_advance_first() {
        val gsub = assertNotNull(testFont("NotoSerifMyanmar-Regular.otf").gsub)
        assertEquals(TextShaper.MarkAdvance.CLEARED_BEFORE, TextShaper.markAdvance(TextShaper.script(intArrayOf(0x1019), gsub), gsub))
        val indic = assertNotNull(testFont("NotoSerifDevanagari-Regular.otf").gsub)
        assertEquals(TextShaper.MarkAdvance.KEPT, TextShaper.markAdvance(TextShaper.script(intArrayOf(0x0939), indic), indic))
    }
}
