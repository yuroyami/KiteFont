package io.github.yuroyami.kitefont

import io.github.yuroyami.kitefont.FontBuilder.BOX
import io.github.yuroyami.kitefont.FontBuilder.bytes
import io.github.yuroyami.kitefont.FontBuilder.num
import io.github.yuroyami.kitefont.FontBuilder.u16
import io.github.yuroyami.kitefont.FontBuilder.u32
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/** The parts of the engine behind [KiteFontEngineApi] that the library itself does not use. */
class EngineApiTest {

    /* ── CFF ── */

    /** The glyphs `.notdef`, `A`, `B` and `alpha`, a string of the font. */
    private val charset = bytes(0) + u16(34) + u16(35) + u16(391)

    /** [cff] with an Encoding of [encoding], which goes to the end of the program. */
    private fun encoded(encoding: ByteArray): CffFont {
        fun build(at: Int) = FontBuilder.cff(
            List(4) { BOX }, top = bytes(29) + u32(at) + bytes(16), strings = listOf("alpha".encodeToByteArray()), charset = charset,
        )
        return CffFont.parse(build(build(0).size) + encoding)
    }

    @Test
    fun a_cff_program_tells_its_names_and_its_encoding() {
        val font = encoded(bytes(0, 3, 0x61, 0x62, 0x63))
        assertEquals("Test", font.name)
        assertEquals(listOf<String?>(".notdef", "A", "B", "alpha"), font.glyphNames)
        assertEquals(3, font.glyphIdForName("alpha"))
        val encoding = assertNotNull(font.builtInEncoding)
        assertEquals(listOf("A", "B", "alpha", null), encoding.subList(0x61, 0x65))
        assertEquals(256, encoding.size)
    }

    @Test
    fun an_encoding_can_hold_ranges_and_supplements() {
        // Two codes from 0x30, then one at 0xFF. The supplement gives 0x40 the name B too.
        val encoding = assertNotNull(encoded(bytes(0x81, 2, 0x30, 1, 0xFF, 0, 1, 0x40) + u16(35)).builtInEncoding)
        assertEquals(mapOf(0x30 to "A", 0x31 to "B", 0x40 to "B", 0xFF to "alpha"), encoding.withIndex().filter { it.value != null }.associate { it.index to it.value })
        // A range past the last code still counts its glyphs.
        val past = assertNotNull(encoded(bytes(1, 2, 0xFF, 1, 0x20, 0)).builtInEncoding)
        assertEquals("A" to "alpha", past[0xFF] to past[0x20])
    }

    @Test
    fun an_encoding_that_is_damaged_or_predefined() {
        assertNull(encoded(bytes(0, 200, 1)).builtInEncoding)
        val standard = CffFont.parse(FontBuilder.cff(List(2) { BOX }))
        assertEquals("quoteright", assertNotNull(standard.builtInEncoding)[0x27])
        assertNull(CffFont.parse(FontBuilder.cff(List(2) { BOX }, top = num(1) + bytes(16))).builtInEncoding)
    }

    @Test
    fun a_cid_finds_its_glyph_through_the_charset() {
        fun cid(charset: ByteArray?) = CffFont.parse(FontBuilder.cidCff(List(4) { BOX }, listOf(FontBuilder.NONE), bytes(0, 0, 0, 0, 0), charset))
        val font = cid(bytes(0) + u16(900) + u16(7) + u16(900))
        assertTrue(font.isCidKeyed)
        assertEquals(listOf(0, 1, 2, -1, -1), listOf(0, 900, 7, 1, 65535).map(font::glyphIdForCid), "two glyphs of CID 900: the first")
        assertEquals(emptyList(), font.glyphNames)
        assertNull(font.builtInEncoding)
        val identity = cid(null)
        assertEquals(listOf(0, 3, -1, -1), listOf(0, 3, 4, -5).map(identity::glyphIdForCid))
    }

    @Test
    fun the_program_outline_comes_before_the_font_matrix() {
        val program = FontBuilder.cidCff(List(2) { BOX }, listOf(FontBuilder.HALF), bytes(0, 0, 0))
        val font = CffFont.parse(program, 1000)
        assertEquals(500.0, FontBuilder.box(font.programOutline(1)).let { it.maxX - it.minX })
        assertEquals(250.0, FontBuilder.box(font.outline(1)).let { it.maxX - it.minX }, 1e-6)
        assertNull(font.programOutline(9))
        assertEquals(program.size, font.programBytes)
    }

    /** `FontMatrix` with the six [values], thousandths of an em. */
    private fun fontMatrix(vararg values: Double): ByteArray = values.fold(ByteArray(0)) { all, v -> all + real(v / 1000) } + bytes(12, 7)

    /** A DICT number such as 0.0005 in the form of nibbles. */
    private fun real(v: Double): ByteArray {
        val ten = (v * 1e7).roundToInt()
        val nibbles = (if (ten < 0) "e" else "") + abs(ten).toString() + "c7f"
        return bytes(30) + (nibbles + if (nibbles.length % 2 == 1) "f" else "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    @Test
    fun the_matrix_of_a_program_with_names_shapes_its_glyphs() {
        val oblique = FontBuilder.cff(List(2) { BOX }, top = fontMatrix(1.0, 0.0, 0.2, 1.0, 0.0, 0.0))
        for (units in listOf(null, 1000, 2000)) {
            val box = FontBuilder.box(CffFont.parse(oblique, units).outline(1))
            assertEquals(640.0, box.maxX - box.minX, 1e-6, "500 wide, and 700 high at a slope of 0.2, in $units")
        }
        val narrow = CffFont.parse(FontBuilder.cff(List(2) { BOX }, top = fontMatrix(0.5, 0.0, 0.0, 1.0, 0.0, 0.0)), 1000)
        assertEquals(listOf(250.0, 700.0), FontBuilder.box(narrow.outline(1)).let { listOf(it.maxX - it.minX, it.maxY - it.minY) })
        // The scale of a program in a font file is that of the head table.
        val half = CffFont.parse(FontBuilder.cff(List(2) { BOX }, top = fontMatrix(0.5, 0.0, 0.0, 0.5, 0.0, 0.0)), 1000)
        assertEquals(500.0, FontBuilder.box(half.outline(1)).let { it.maxX - it.minX })
    }

    @Test
    fun the_advance_is_in_the_units_of_the_font() {
        val glyph = num(700) + num(0) + num(0) + bytes(21) + num(500) + num(0) + bytes(5) + num(0) + num(500) + bytes(5, 14)
        val font = CffFont.parse(FontBuilder.cidCff(List(2) { glyph }, listOf(FontBuilder.HALF), bytes(0, 0, 0)), 1000)
        assertEquals(listOf<Double?>(700.0, 350.0, null), listOf(font.programAdvance(1), font.advance(1), font.advance(2)))
    }

    @Test
    fun a_name_that_two_glyphs_share_means_the_first() {
        val font = CffFont.parse(FontBuilder.cff(List(4) { BOX }, charset = bytes(0) + u16(34) + u16(34) + u16(9000)))
        assertEquals(1, font.glyphIdForName("A"))
        assertEquals(listOf(".notdef", "A", "A", null), font.glyphNames, "the string 9000 is not in the font")
        assertEquals(-1, font.glyphIdForName(""))
    }

    @Test
    fun a_program_can_be_written_from_charstrings() {
        val path = CffFont.parse(FontBuilder.cff(List(2) { BOX })).outline(1)
        val bytes = Cff2Converter.cidKeyed("Drawn", listOf(Cff2Converter.charString(null), Cff2Converter.charString(path, 640.0)), 1200)
        val font = CffFont.parse(bytes)
        assertEquals(listOf<Any>("Drawn", 1200, true, 2), listOf(font.name, font.unitsPerEm, font.isCidKeyed, font.numGlyphs))
        assertEquals(500.0, FontBuilder.box(font.outline(font.glyphIdForCid(1))).let { it.maxX - it.minX }, 1e-6)
        assertEquals(640.0, font.advance(1))
        assertFailsWith<IllegalArgumentException> { Cff2Converter.cidKeyed("None", emptyList(), 1000) }
    }

    /* ── cmap ── */

    private fun font(cmap: ByteArray) = TrueTypeFont.parse(
        FontBuilder.glyfFont(listOf(FontBuilder.NONE) + List(4) { FontBuilder.square(0, 500) }, List(5) { 500 to 0 }, cmap),
    )

    private fun format0(vararg codes: Pair<Int, Int>): ByteArray =
        u16(0) + u16(262) + u16(0) + ByteArray(256).also { for ((code, gid) in codes) it[code] = gid.toByte() }

    /** Format 6 with one code. */
    private fun format6(code: Int, gid: Int): ByteArray = u16(6) + u16(12) + u16(0) + u16(code) + u16(1) + u16(gid)

    private fun cmap(vararg subtables: Triple<Int, Int, ByteArray>): ByteArray {
        var at = 4 + 8 * subtables.size
        var out = u16(0) + u16(subtables.size)
        for ((platform, encoding, body) in subtables) { out += u16(platform) + u16(encoding) + u32(at); at += body.size }
        for ((_, _, body) in subtables) out += body
        return out
    }

    private fun TtfCMap.kind() = listOf(isSymbol, isMacRoman, isEmpty)

    @Test
    fun each_subtable_of_a_cmap_answers_for_its_own_codes() {
        val all = font(cmap(Triple(1, 0, format0(0x8E to 1)), Triple(3, 0, format6(0xF041, 2)), Triple(3, 1, format6(0x41, 3)))).cmap
        assertEquals(listOf(false, false, false), all.kind())
        assertEquals(listOf(3, 2, 1), listOf(all.glyphIdFor(0x41), all.glyphIdForSymbol(0x41), all.glyphIdForMacRoman(0x8E)))
        assertEquals(listOf(0, 0, 0), listOf(all.glyphIdForSymbol(0x8E), all.glyphIdForMacRoman(0x41), all.glyphIdForSymbol(0x141)))
    }

    @Test
    fun a_cmap_tells_which_subtable_it_uses() {
        val symbol = font(cmap(Triple(1, 0, format0(0x41 to 1)), Triple(3, 0, format6(0xF041, 2)))).cmap
        assertEquals(listOf(true, false, false), symbol.kind())
        assertEquals(2, symbol.glyphIdFor(0x41))
        val mac = font(cmap(Triple(1, 0, format0(0x8E to 1)))).cmap
        assertEquals(listOf(false, true, false), mac.kind())
        assertEquals(1, mac.glyphIdForSymbol(0x8E), "the (1,0) subtable stands in")
        assertEquals(1, mac.glyphIdFor(0xE9))
        val none = font(cmap(Triple(3, 3, format6(0x41, 1)))).cmap
        assertEquals(listOf(false, false, true), none.kind())
        assertEquals(0, none.glyphIdForSymbol(0x41))
    }

    @Test
    fun a_cmap_of_many_broken_subtables_reads_soon() {
        // Every record points at one subtable that ends too early, or at a place of its own.
        for (step in listOf(0, 1)) {
            val count = 20_000
            val body = u16(6) + u16(12) + u16(0) + u16(0) + u16(0xFFFF)
            var out = ByteArray(4 + 8 * count + body.size + 100_000)
            (u16(0) + u16(count)).copyInto(out)
            for (i in 0 until count) (u16(1) + u16(0) + u32(4 + 8 * count + i * step)).copyInto(out, 4 + 8 * i)
            body.copyInto(out, 4 + 8 * count)
            out += ByteArray(2)
            val time = measureTime { assertEquals(0, font(out).cmap.glyphIdForMacRoman(0x41)) }
            assertTrue(time < 5.seconds, "$time")
        }
    }

    /* ── glyf past the end ── */

    @Test
    fun a_glyf_table_outside_the_file_leaves_a_font_without_outlines() {
        val square = FontBuilder.square(0, 500)
        val file = FontBuilder.glyfFont(listOf(FontBuilder.NONE, square), List(2) { 500 to 0 })
        // The offset of the first table, glyf.
        for (offset in listOf(0x7FFFFFF0, -4, -0x80000000L.toInt())) {
            val bad = file.copyOf().also { u32(offset).copyInto(it, 12 + 8) }
            val font = KiteFont.parse(bad, 0, allowCutGlyphs = true)
            assertNull(font.outline(1), "$offset")
            assertEquals(500, font.advance(1))
            font.subset(setOf(1))
        }
    }

    /* ── GSUB and GPOS ── */

    /**
     * A GSUB table of one script, `latn`. Its default language system has no features, and `ROM ` has `locl`, which adds 4 to
     * the ids of the glyphs 1 and 2.
     */
    private val locl = u16(1) + u16(0) + u16(10) + u16(42) + u16(56) +
        // At 10: the script, its two language systems.
        u16(1) + "latn".encodeToByteArray() + u16(8) + u16(10) + u16(1) + "ROM ".encodeToByteArray() + u16(16) +
        u16(0) + u16(0xFFFF) + u16(0) + u16(0) + u16(0xFFFF) + u16(1) + u16(0) +
        // At 42 is the feature list, at 56 the lookup list.
        u16(1) + "locl".encodeToByteArray() + u16(8) + u16(0) + u16(1) + u16(0) +
        u16(1) + u16(4) + u16(1) + u16(0) + u16(1) + u16(8) + u16(1) + u16(6) + u16(4) + u16(1) + u16(2) + u16(1) + u16(2)

    @Test
    fun the_local_form_needs_rules_for_the_language() {
        val gsub = assertNotNull(OpenTypeGsub.from(locl))
        assertEquals(5, gsub.localForm(1, "latn", "ROM "))
        assertNull(gsub.localForm(3, "latn", "ROM "), "a glyph with no form of its own")
        assertNull(gsub.localForm(1, "latn", "TRK "), "a language with no rules")
    }

    @Test
    fun the_marks_of_each_script_lose_their_advance_at_their_time() {
        val gsub = OpenTypeGsub.EMPTY
        val expected = mapOf(
            "latn" to TextShaper.MarkAdvance.CLEARED_AFTER, "arab" to TextShaper.MarkAdvance.CLEARED_AFTER,
            "khmr" to TextShaper.MarkAdvance.KEPT, "hang" to TextShaper.MarkAdvance.KEPT,
        )
        for ((script, rule) in expected) assertEquals(rule, TextShaper.markAdvance(script, gsub), script)
    }

    @Test
    fun a_ligature_of_the_caller_counts_its_letters() {
        val ligature = GsubGlyph(1, 0).also { it.setLigature(4, 3) }
        val mark = GsubGlyph(2, 1, isMark = true).also { it.setLigatureComponent(4, 2) }
        assertEquals(3 to 0, ligature.components to ligature.component)
        assertEquals(2, mark.component)
        assertFalse(mark.ligated)
    }

    @Test
    fun the_tables_of_the_caller_do_not_change() {
        val head = ByteArray(56) { 7 }
        SfntWriter.assemble(mapOf("head" to head))
        assertContentEquals(ByteArray(56) { 7 }, head)
    }

    @Test
    fun a_cut_font_without_its_last_tables_still_gives_a_subset() {
        val tables = FontBuilder.glyfTables(listOf(FontBuilder.NONE, FontBuilder.square(0, 500)), List(2) { 500 to 0 })
        val file = FontBuilder.sfnt(tables + ("name" to ByteArray(40)) + ("OS/2" to ByteArray(96)))
        val font = KiteFont.parse(file.copyOf(file.size - 100), 0, allowCutGlyphs = true)
        assertNotNull(KiteFont.parse(font.subset(setOf(1)).bytes).outline(1))
    }

    @Test
    fun an_extracted_table_reads_as_it_was_written() {
        val tables = mapOf("abcd" to bytes(1, 2, 3), "head" to FontBuilder.head(1000, longLoca = false))
        val reader = TtfReader(SfntWriter.assemble(tables))
        reader.seek(12)
        assertEquals("abcd", reader.tag())
        reader.skip(4)
        assertContentEquals(bytes(1, 2, 3), reader.slice(reader.s32(), reader.s32()))
    }
}
