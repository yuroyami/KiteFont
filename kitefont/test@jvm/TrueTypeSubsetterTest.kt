package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TrueTypeSubsetterTest {

    private val font = testFont("thai-nogsub.ttf").tables

    @Test
    fun aSubsetHasAValidChecksumAndKeepsItsOutlines() {
        val used = (1 until font.numGlyphs).filter { font.outlinePath(it)?.segments?.isNotEmpty() == true }.take(3).toSet()
        assertEquals(3, used.size)
        val sub = TrueTypeSubsetter.subset(font, used)
        // The words of a font add up to this number when head.checkSumAdjustment is right.
        assertEquals(0xB1B0AFBAL, wholeFontChecksum(sub.fontBytes))
        val again = TrueTypeFont.parse(sub.fontBytes)
        assertEquals(sub.oldToNew.size, again.numGlyphs)
        assertTrue(again.numGlyphs < font.numGlyphs)
        for (old in used) assertEquals(font.outlinePath(old)?.segments, assertNotNull(again.outlinePath(sub.oldToNew.getValue(old))).segments)
    }

    @Test
    fun anEmptySubsetStillHoldsTheMissingGlyph() {
        val sub = TrueTypeSubsetter.subset(font, emptySet())
        assertEquals(0xB1B0AFBAL, wholeFontChecksum(sub.fontBytes))
        assertTrue(0 in sub.oldToNew)
    }

    /** Sum of big-endian u32 words over the whole font, mod 2^32. */
    private fun wholeFontChecksum(b: ByteArray): Long {
        var sum = 0L
        var i = 0
        while (i + 3 < b.size) {
            val w = ((b[i].toLong() and 0xFF) shl 24) or ((b[i + 1].toLong() and 0xFF) shl 16) or
                ((b[i + 2].toLong() and 0xFF) shl 8) or (b[i + 3].toLong() and 0xFF)
            sum = (sum + w) and 0xFFFFFFFFL
            i += 4
        }
        return sum
    }
}
