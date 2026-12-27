package io.github.yuroyami.kitefont.samples

import io.github.yuroyami.kitefont.CffFont
import io.github.yuroyami.kitefont.FontFormatException
import io.github.yuroyami.kitefont.GsubGlyph
import io.github.yuroyami.kitefont.KiteFont
import io.github.yuroyami.kitefont.KiteFontEngineApi
import io.github.yuroyami.kitefont.OpenTypeGpos
import io.github.yuroyami.kitefont.TrueTypeFont
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Uses the parts of the engine from outside the library, as a document engine does. */
@OptIn(KiteFontEngineApi::class)
class EngineTest {
    private val fonts = File(generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "docs/index.md").exists() }, "kitefont/testResources@jvm/fonts")
    private fun bytes(file: String) = File(fonts, file).readBytes()
    private fun font(file: String) = KiteFont.parse(bytes(file))

    @Test
    fun aBareCffProgramFindsAGlyphByNameAndByCid() {
        val font = font("NotoSerif-Regular.otf")
        val named = CffFont.parse(assertNotNull(font.table("CFF ")))
        val a = font.glyphId('A'.code)
        assertEquals(a, named.glyphIdForName("A"))
        assertEquals("A", named.glyphNames[a])
        assertEquals(-1, named.glyphIdForName("no such glyph"))
        assertEquals("A", assertNotNull(named.builtInEncoding)[0x41])
        assertEquals(font.outline(a), named.outline(a))
        assertEquals(font.advance(a).toDouble(), named.programAdvance(a))
        assertTrue(named.programBytes in 1..assertNotNull(font.table("CFF ")).size)

        // In a subset, the CID of a glyph is its old id.
        val subset = font.subset(setOf(a, font.glyphId('B'.code)))
        val cid = CffFont.parse(subset.bytes)
        assertTrue(cid.isCidKeyed && !named.isCidKeyed)
        assertEquals(subset.glyphIds[a], cid.glyphIdForCid(a))
        assertEquals(-1, cid.glyphIdForCid(a + 5000))
        assertEquals(font.outline(a), cid.outline(cid.glyphIdForCid(a)))
    }

    @Test
    fun aFontThatIsCutInTheMiddleOfGlyfKeepsTheGlyphsBeforeTheCut() {
        val whole = TrueTypeFont.parse(bytes("thai-nogsub.ttf"))
        val tags = listOf("cmap", "head", "hhea", "hmtx", "loca", "maxp", "glyf")
        val file = sfnt(tags.mapNotNull { tag -> whole.rawTable(tag)?.let { tag to it } })
        val drawn = (0 until whole.numGlyphs).filter { whole.outline(it) != null }
        val cut = file.copyOf(file.size - assertNotNull(whole.rawTable("glyf")).size / 2)

        assertFailsWith<FontFormatException> { KiteFont.parse(cut) }
        val font = KiteFont.parse(cut, 0, allowCutGlyphs = true)
        val left = drawn.filter { font.outline(it) != null }
        assertTrue(left.isNotEmpty() && left.size < drawn.size, "$left of $drawn")
        assertEquals(drawn.take(left.size), left, "the glyphs before the cut")
        for (g in left) assertEquals(whole.outlinePath(g), font.outline(g))
        for (g in drawn) assertEquals(whole.advanceWidth(g), font.advance(g))
        // A subset leaves the glyphs that are cut off empty.
        val subset = font.subset(drawn.toSet())
        val small = KiteFont.parse(subset.bytes)
        for (g in drawn) assertEquals(font.outline(g), small.outline(subset.glyphIds.getValue(g)))
    }

    /** A font file of [tables] in this order. */
    private fun sfnt(tables: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        val data = DataOutputStream(out)
        data.writeInt(0x00010000); data.writeShort(tables.size); data.write(ByteArray(6))
        var offset = 12 + 16 * tables.size
        for ((tag, body) in tables) {
            data.write(tag.encodeToByteArray()); data.writeInt(0); data.writeInt(offset); data.writeInt(body.size)
            offset += (body.size + 3) / 4 * 4
        }
        for ((_, body) in tables) data.write(body.copyOf((body.size + 3) / 4 * 4))
        return out.toByteArray()
    }

    /** The places of [glyphs] in Arabic, with the advances of [font]. */
    private fun place(font: KiteFont, glyphs: List<GsubGlyph>, vertical: Boolean): OpenTypeGpos.Placement {
        val at = OpenTypeGpos.Placement(IntArray(glyphs.size), IntArray(glyphs.size), IntArray(glyphs.size) { if (glyphs[it].isMark) 0 else 1000 })
        assertNotNull(font.gpos).position(glyphs, at, "arab", null, rightToLeft = !vertical, vertical = vertical)
        return at
    }

    @Test
    fun aMarkGoesOnTheSecondLetterOfALigatureOfTheCaller() {
        val font = font("NotoNaskhArabic-Regular.otf")
        val gpos = assertNotNull(font.gpos)
        // The ligature of lam, lam and heh, by its name in the CFF program.
        val ligature = assertNotNull(font.cff).glyphIdForName("uniFEDF_uniFEE0_uniFEEA")
        val fatha = font.glyphId(0x064E)
        fun glyphs(component: Int) = listOf(
            GsubGlyph(ligature, 0).also { it.setLigature(id = 1, components = 3) },
            GsubGlyph(fatha, 1, isMark = true).also { it.setLigatureComponent(id = 1, component = component) },
        )
        val offsets = (1..3).map { assertNotNull(gpos.ligatureOffset(ligature, fatha, it, "arab")) }
        assertTrue(offsets[0].x > offsets[1].x && offsets[1].x > offsets[2].x, "the letters stand from right to left")
        for (component in 1..3) {
            val at = place(font, glyphs(component), vertical = false)
            // From right to left, the pen of the mark stands at the left end of the ligature.
            assertEquals(offsets[component - 1].x, at.xOffset[1])
            assertEquals(offsets[component - 1].y, at.yOffset[1])
        }
        assertNull(gpos.ligatureOffset(fatha, ligature, 1), "no anchors")
    }

    @Test
    fun aRunThatGoesDownThePageKeepsItsMarksAndDoesNotKern() {
        val font = font("NotoNaskhArabic-Regular.otf")
        val beh = font.glyphId(0x0628)
        val fatha = font.glyphId(0x064E)
        val offset = assertNotNull(assertNotNull(font.gpos).baseOffset(beh, fatha, "arab"))
        val at = place(font, listOf(GsubGlyph(beh, 0), GsubGlyph(beh, 1), GsubGlyph(fatha, 2, isMark = true)), vertical = true)
        assertEquals(listOf(1000, 1000, 0), at.advance.toList())
        assertEquals(offset.x, at.xOffset[2])
        assertEquals(offset.y + 1000, at.yOffset[2], "up by the advance of its base")

        val serif = font("NotoSerif-Regular.otf")
        val pair = "AV".map { serif.glyphId(it.code) }
        assertTrue(serif.kerning(pair[0], pair[1]) < 0)
        val down = OpenTypeGpos.Placement(IntArray(2), IntArray(2), IntArray(2) { 1000 })
        assertNotNull(serif.gpos).position(pair.mapIndexed { i, g -> GsubGlyph(g, i) }, down, "latn", null, rightToLeft = false, vertical = true)
        assertEquals(listOf(1000, 1000), down.advance.toList())
        assertEquals(listOf(0, 0), down.xOffset.toList())
    }
}
