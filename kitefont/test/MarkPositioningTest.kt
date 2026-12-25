package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * GPOS mark attachment: onto a base (type 4), onto the mark below (type 6,
 * which is what stacks diacritics), and onto a ligature component (type 5).
 */
class MarkPositioningTest {

    /** A byte sink that can patch a 16-bit offset once the target is known. */
    private class Buf {
        val bytes = ArrayList<Byte>()
        val size: Int get() = bytes.size
        fun u16(v: Int) { bytes.add(((v ushr 8) and 0xFF).toByte()); bytes.add((v and 0xFF).toByte()) }
        fun s16(v: Int) = u16(v and 0xFFFF)
        fun u32(v: Int) { u16((v ushr 16) and 0xFFFF); u16(v and 0xFFFF) }
        fun patch(at: Int, v: Int) {
            bytes[at] = ((v ushr 8) and 0xFF).toByte(); bytes[at + 1] = (v and 0xFF).toByte()
        }
        fun placeholder(): Int { val at = size; u16(0); return at }
        fun toByteArray() = bytes.toByteArray()
    }

    private fun coverage(b: Buf, gids: List<Int>) {
        b.u16(1); b.u16(gids.size); for (g in gids) b.u16(g)
    }

    private fun anchor(b: Buf, x: Int, y: Int) { b.u16(1); b.s16(x); b.s16(y) }

    /**
     * A GPOS table holding one lookup of [type] (4, 5 or 6) with one mark and
     * one target glyph. The mark anchor is (0,0); the target's is [tx],[ty],
     * so the offset a lookup reports is exactly the target anchor.
     */
    private fun gpos(type: Int, markGid: Int, targetGid: Int, tx: Int, ty: Int, components: Int = 1): ByteArray {
        val b = Buf()
        // header: 1.0, scriptList, featureList, lookupList
        b.u16(1); b.u16(0)
        val scriptListAt = b.placeholder()
        val featureListAt = b.placeholder()
        val lookupListAt = b.placeholder()
        // DFLT, whose default language system has the feature `mark` with lookup 0.
        b.patch(scriptListAt, b.size)
        b.u16(1); b.u32(0x44464C54); b.u16(8); b.u16(4); b.u16(0); b.u16(0); b.u16(0xFFFF); b.u16(1); b.u16(0)
        b.patch(featureListAt, b.size)
        b.u16(1); b.u32(0x6D61726B); b.u16(8); b.u16(0); b.u16(1); b.u16(0)

        b.patch(lookupListAt, b.size)
        val lookupListBase = b.size
        b.u16(1)                      // lookupCount
        val lookupOffAt = b.placeholder()
        b.patch(lookupOffAt, b.size - lookupListBase)

        val lookupBase = b.size
        b.u16(type); b.u16(0); b.u16(1)
        val subOffAt = b.placeholder()
        b.patch(subOffAt, b.size - lookupBase)

        val subBase = b.size
        b.u16(1)                      // posFormat
        val markCovAt = b.placeholder()
        val targetCovAt = b.placeholder()
        b.u16(1)                      // markClassCount
        val markArrayAt = b.placeholder()
        val targetArrayAt = b.placeholder()

        b.patch(markCovAt, b.size - subBase); coverage(b, listOf(markGid))
        b.patch(targetCovAt, b.size - subBase); coverage(b, listOf(targetGid))

        b.patch(markArrayAt, b.size - subBase)
        val markArrayBase = b.size
        b.u16(1)                      // markCount
        b.u16(0)                      // class
        val markAnchorAt = b.placeholder()
        b.patch(markAnchorAt, b.size - markArrayBase); anchor(b, 0, 0)

        b.patch(targetArrayAt, b.size - subBase)
        val targetArrayBase = b.size
        b.u16(1)                      // baseCount / mark2Count / ligatureCount
        if (type == 5) {
            val attachAt = b.placeholder()
            b.patch(attachAt, b.size - targetArrayBase)
            val attachBase = b.size
            b.u16(components)
            val anchorAts = (0 until components).map { b.placeholder() }
            anchorAts.forEachIndexed { i, at ->
                b.patch(at, b.size - attachBase)
                // Each component's anchor is distinct, so the test can tell them apart.
                anchor(b, tx + i * 100, ty)
            }
        } else {
            val anchorAt = b.placeholder()
            b.patch(anchorAt, b.size - targetArrayBase); anchor(b, tx, ty)
        }
        return b.toByteArray()
    }

    /** The offset of the last of [glyphs] from the pen, when every advance is 0. */
    private fun offset(table: ByteArray, vararg glyphs: GsubGlyph): Pair<Int, Int> {
        val gpos = assertNotNull(OpenTypeGpos.from(table, Gdef.NONE))
        val at = OpenTypeGpos.Placement(IntArray(glyphs.size), IntArray(glyphs.size), IntArray(glyphs.size))
        gpos.position(glyphs.asList(), at, "latn", null, rightToLeft = false)
        return at.xOffset.last() to at.yOffset.last()
    }

    private fun mark(gid: Int, component: Int = 0) = GsubGlyph(gid, 0, isMark = true).also { if (component > 0) { it.ligId = 1; it.ligComp = component } }

    @Test
    fun a_mark_attaches_to_its_base() {
        val table = gpos(4, markGid = 7, targetGid = 3, tx = 250, ty = 600)
        assertEquals(250 to 600, offset(table, GsubGlyph(3, 0), mark(7)))
        assertEquals(0 to 0, offset(table, GsubGlyph(4, 0), mark(7)), "a glyph outside the coverage attaches to nothing")
    }

    @Test
    fun a_mark_attaches_to_a_mark() {
        val table = gpos(6, markGid = 8, targetGid = 7, tx = 10, ty = 900)
        assertEquals(10 to 900, offset(table, GsubGlyph(3, 0), mark(7), mark(8)))
        assertEquals(0 to 0, offset(table, GsubGlyph(7, 0), mark(8)), "a type 6 lookup is not a base attachment")
    }

    @Test
    fun a_mark_attaches_to_its_component_of_a_ligature() {
        val table = gpos(5, markGid = 9, targetGid = 5, tx = 300, ty = 500, components = 3)
        fun ligature() = GsubGlyph(5, 0).also { it.ligId = 1; it.ligBase = true; it.ligComponents = 3; it.ligated = true }
        assertEquals(300 to 500, offset(table, ligature(), mark(9, component = 1)))
        assertEquals(400 to 500, offset(table, ligature(), mark(9, component = 2)))
        assertEquals(500 to 500, offset(table, ligature(), mark(9, component = 3)))
        assertEquals(500 to 500, offset(table, ligature(), mark(9)), "a mark of its own goes on the last letter")
    }

    @Test
    fun no_table_gives_no_positioning() = assertNull(OpenTypeGpos.from(null, Gdef.NONE))
}
