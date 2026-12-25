package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** GPOS pair kerning, read directly and from behind an Extension lookup. */
class PairPositioningTest {

    private class Bytes {
        val out = ArrayList<Byte>()
        fun u16(v: Int) { out += (v shr 8).toByte(); out += v.toByte() }
        fun u32(v: Long) { u16((v shr 16).toInt()); u16(v.toInt()) }
        val size get() = out.size
    }

    /** A pair adjustment, format 1: glyph 1 then glyph 2 kerns by [value] units. */
    private fun pairPos(value: Int): Bytes = Bytes().apply {
        u16(1)          // posFormat
        u16(12)         // coverage, after the 12-byte header with its one pair set offset
        u16(0x0004)     // valueFormat1: XAdvance
        u16(0)          // valueFormat2
        u16(1)          // pairSetCount
        u16(18)         // pairSet offset
        // Coverage format 1 at 12: one glyph, 1.
        u16(1); u16(1); u16(1)
        // PairSet at 18: one record, the second glyph 2, XAdvance [value].
        u16(1); u16(2); u16(value and 0xFFFF)
    }

    /** A GPOS whose only feature, kern, uses one lookup holding [subtable] as a lookup of [type]. */
    private fun gpos(type: Int, subtable: Bytes, flags: Int = 0): ByteArray {
        val b = Bytes()
        b.u16(1); b.u16(0)
        b.u16(10)          // ScriptList
        b.u16(30)          // FeatureList
        b.u16(44)          // LookupList
        // ScriptList at 10: DFLT, whose default language system has feature 0.
        b.u16(1); b.u32(0x44464C54L); b.u16(8)
        b.u16(4); b.u16(0)
        b.u16(0); b.u16(0xFFFF); b.u16(1); b.u16(0)
        // FeatureList at 30: kern, at offset 8 from it.
        b.u16(1); b.u32(0x6B65726EL); b.u16(8)
        b.u16(0); b.u16(1); b.u16(0)      // Feature: no params, lookup 0
        // LookupList at 44: one lookup at offset 4.
        b.u16(1); b.u16(4)
        // Lookup at 48: [type], [flags], one subtable at offset 8.
        b.u16(type); b.u16(flags); b.u16(1); b.u16(8)
        b.out += subtable.out
        return b.out.toByteArray()
    }

    private fun font(type: Int, subtable: Bytes, flags: Int = 0) = assertNotNull(OpenTypeGpos.from(gpos(type, subtable, flags), Gdef.NONE))

    /** The advance after glyph 1 when a mark, glyph 9, stands between it and glyph 2. */
    private fun acrossAMark(gpos: OpenTypeGpos): Int {
        val at = OpenTypeGpos.Placement(IntArray(3), IntArray(3), IntArray(3))
        gpos.position(listOf(GsubGlyph(1, 0), GsubGlyph(9, 1, isMark = true), GsubGlyph(2, 2)), at, "latn", null, rightToLeft = false)
        return at.advance[0]
    }

    @Test
    fun pairKerningReadsFromALookupOfType2() {
        assertEquals(-80, font(2, pairPos(-80)).kerning(1, 2))
        assertEquals(0, font(2, pairPos(-80)).kerning(2, 1))
    }

    @Test
    fun onlyALookupThatIgnoresMarksKernsAcrossThem() {
        assertEquals(0, acrossAMark(font(2, pairPos(-80))))
        assertEquals(-80, acrossAMark(font(2, pairPos(-80), flags = 0x0008)))
    }

    @Test
    fun pairKerningReadsFromBehindAnExtensionLookup() {
        // OpenType 1.9, GPOS Lookup Type 9: format 1, the real type 2, and a 32-bit offset from the extension subtable.
        val ext = Bytes().apply { u16(1); u16(2); u32(8) }
        ext.out += pairPos(-80).out
        assertEquals(-80, font(9, ext).kerning(1, 2))
    }
}
