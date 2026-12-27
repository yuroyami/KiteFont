package io.github.yuroyami.kitefont

import io.github.yuroyami.kitefont.FontBuilder.bytes
import io.github.yuroyami.kitefont.FontBuilder.u16
import io.github.yuroyami.kitefont.FontBuilder.u32
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The name, the style and the numbers that a font tells about itself. */
class FontDescriptionTest {

    private class Name(val platform: Int, val encoding: Int, val language: Int, val id: Int, val text: ByteArray)

    private fun windows(id: Int, text: String, language: Int = 0x409, encoding: Int = 1) = Name(3, encoding, language, id, utf16(text))
    private fun utf16(s: String) = s.fold(ByteArray(0)) { out, c -> out + u16(c.code) }

    private fun nameTable(vararg names: Name): ByteArray {
        var out = u16(0) + u16(names.size) + u16(6 + 12 * names.size)
        var at = 0
        for (n in names) {
            out += u16(n.platform) + u16(n.encoding) + u16(n.language) + u16(n.id) + u16(n.text.size) + u16(at)
            at += n.text.size
        }
        return names.fold(out) { all, n -> all + n.text }
    }

    private fun os2(version: Int = 4, weight: Int = 400, selection: Int = 0x40, xHeight: Int = 500, capHeight: Int = 700, size: Int = 96) = ByteArray(96).also {
        u16(version).copyInto(it, 0); u16(weight).copyInto(it, 4); u16(selection).copyInto(it, 62)
        u16(xHeight).copyInto(it, 86); u16(capHeight).copyInto(it, 88)
    }.copyOf(size)

    private fun font(name: ByteArray? = null, os2: ByteArray? = null, post: ByteArray? = null, macStyle: Int = 0, hhea: List<Int>? = null): KiteFont {
        val tables = FontBuilder.glyfTables(listOf(FontBuilder.NONE), listOf(500 to 0)).toMutableList()
        tables.first { it.first == "head" }.second.let { u16(macStyle).copyInto(it, 44) }
        hhea?.forEachIndexed { i, v -> u16(v and 0xFFFF).copyInto(tables.first { it.first == "hhea" }.second, 4 + 2 * i) }
        name?.let { tables += "name" to it }
        os2?.let { tables += "OS/2" to it }
        post?.let { tables += "post" to it }
        return KiteFont.parse(FontBuilder.sfnt(tables))
    }

    @Test
    fun the_typographic_names_come_first() {
        val font = font(nameTable(windows(1, "Kite Light"), windows(2, "Regular"), windows(16, "Kite"), windows(17, "Light")))
        assertEquals("Kite" to "Light", font.familyName to font.styleName)
        val old = font(nameTable(windows(1, "Kite"), windows(2, "Bold Italic")))
        assertEquals("Kite" to "Bold Italic", old.familyName to old.styleName)
    }

    @Test
    fun the_english_name_comes_first() {
        val french = windows(1, "Cerf-volant", language = 0x40C)
        val british = windows(1, "Kite UK", language = 0x809)
        val unicode = Name(0, 3, 0, 1, utf16("Kite Unicode"))
        val mac = Name(1, 0, 0, 1, bytes(0x4B, 0x8E))
        val macFrench = Name(1, 0, 1, 1, bytes(0x4C))
        val order = listOf(windows(1, "Kite"), british, unicode, mac, french, macFrench)
        val names = listOf("Kite", "Kite UK", "Kite Unicode", "K\u00E9", "Cerf-volant", "L")
        for (from in order.indices) {
            assertEquals(names[from], font(nameTable(*order.drop(from).reversed().toTypedArray())).familyName)
        }
        // The codes of Shift JIS are no UTF-16.
        assertNull(font(nameTable(windows(1, "Kite", encoding = 2))).familyName)
    }

    @Test
    fun an_english_name_comes_before_a_typographic_one_of_another_language() {
        val japanese = 0x411
        val font = font(nameTable(windows(1, "Kite"), windows(2, "Bold"), windows(16, "\u51E7", japanese), windows(17, "\u592A", japanese)))
        assertEquals("Kite" to "Bold", font.familyName to font.styleName)
        val only = font(nameTable(windows(1, "\u51E7 B", japanese), windows(16, "\u51E7", japanese)))
        assertEquals("\u51E7", only.familyName)
    }

    @Test
    fun a_damaged_or_empty_name_counts_as_none() {
        assertNull(font().familyName)
        assertNull(font(bytes(0, 0, 0)).familyName)
        assertEquals("Kite", font(nameTable(windows(16, " "), windows(1, "Kite"))).familyName)
        // The records run past the end, and so does the text of the second one.
        val table = nameTable(windows(1, "Kite"), windows(2, "Bold"))
        u16(500).copyInto(table, 2)
        val font = font(table.copyOf(table.size - 2))
        assertEquals("Kite" to null, font.familyName to font.styleName)
    }

    @Test
    fun the_weight_and_the_slant() {
        assertEquals(listOf(700, 300, 400, 400, 1000), listOf(700, 3, 0, 1001, 1000).map { font(os2 = os2(weight = it)).weight })
        assertEquals(listOf(400 to false, 700 to false, 400 to true), listOf(0, 1, 2).map { m -> font(macStyle = m).let { it.weight to it.isItalic } })
        assertEquals(listOf(700, 700), listOf(font(os2 = os2(weight = 0, selection = 0x20)), font(os2 = os2(weight = 5000), macStyle = 1)).map { it.weight })
        assertTrue(font(os2 = os2(selection = 1)).isItalic)
        assertTrue(font(os2 = os2(selection = 0x200)).isItalic)
        assertFalse(font(os2 = os2(selection = 0x200, version = 3)).isItalic, "a reserved bit before version 4")
        assertFalse(font(os2 = os2(), macStyle = 2).isItalic, "the OS/2 table counts")
    }

    @Test
    fun the_heights_and_the_underline() {
        val font = font(os2 = os2(), post = u32(0x30000) + u32(0) + u16(-100 and 0xFFFF) + u16(50))
        assertEquals(listOf<Double?>(500.0, 700.0, -100.0, 50.0), listOf(font.xHeight, font.capHeight, font.underlinePosition, font.underlineThickness))
        for (none in listOf(font(), font(os2 = os2(version = 1)), font(os2 = os2(size = 78)), font(os2 = os2(xHeight = 0, capHeight = 0), post = ByteArray(32)))) {
            assertEquals(listOf<Double?>(null, null, null, null), listOf(none.xHeight, none.capHeight, none.underlinePosition, none.underlineThickness))
        }
    }

    @Test
    fun the_line_gap() {
        assertEquals(90.0, font(hhea = listOf(900, -200, 90)).lineGap)
        assertEquals(0.0, font(hhea = listOf(900, -200, -90)).lineGap)
        assertEquals(0.0, font(hhea = listOf(900, -200, 32767)).lineGap, "damage")
        assertEquals(0.0, font(hhea = listOf(0, 0, 90)).lineGap, "the table gives no usable height")
    }
}
