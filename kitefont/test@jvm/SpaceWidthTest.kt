package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals

/** A space of its own width keeps that width. */
class SpaceWidthTest {

    /** Glyph 3 is the ASCII space, 250 units wide. Glyph 4 is the ideographic space U+3000, 1000 units wide. */
    private val font: KiteFont by lazy {
        KiteFont.parse(java.util.Base64.getDecoder().decode(
            "AAEAAAAHAIAAAwAAY21hcK8YuA0AAAB8AAAAjGdseWYHzAgwAAABCAAAAKpoZWFkX3pBSQAAAbQAAAA2aGhlYQMiAyUAAAHsAAAAJGhtdHgLhgAAAAACEAAA" +
            "ABRsb2NhAGYAmQAAAiQAAAAMbWF4cAAGAAAAAAIwAAAAIAAAAAIAAwABAAAAFAADAAoAAABMAAQAOAAAAAoAAAAAAAAAIDAATgBOjP//AAAAIDAATgBOjP//" +
            "/+PQBLIBsXYAAQAAAAAAAAAAAAAADAAAAAAAQAAAAAAAAAAEAAAAIAAAACAAAAADAAAwAAAAMAAAAAAEAABOAAAATgAAAAABAABOjAAATowAAAACAAEAAAAA" +
            "AGQAZAADAAABAQEBAAAAZAAA/5wAAAAAAGQAAAABAAAAAABkAGQAAwAAAQEBAQAAAGQAAP+cAAAAAABkAAAAAQAAAAAAZABkAAMAAAEBAQEAAABkAAD/nAAA" +
            "AAAAZAAAAAEAAAAAAGQAZAADAAABAQEBAAAAZAAA/5wAAAAAAGQAAAABAAAAAABkAGQAAwAAAQEBAQAAAGQAAP+cAAAAAABkAAAAAAABAAAAAQAAAAAAAF8P" +
            "PPUAAwPoAAAAAAAAAAAAAAAAAAAAAAAAAAAAZABkAAAACAACAAAAAAAAAAEAAAMg/zgAAAPoAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAFAfQAAAJYAAACWAAA" +
            "APoAAAPoAAAAAAARACIAMwBEAFUAAQAAAAUAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA==",
        ))
    }

    @Test
    fun theIdeographicSpaceTakesItsOwnGlyph() {
        val line = KiteShaper(font).shape("\u4E00\u3000\u4E8C")
        assertEquals(listOf(1, 4, 2), line.glyphs.map { it.gid })
        assertEquals(2200.0, line.width, 0.01)
    }

    /** The widths that `hb-shape` 15.2.0 gives to spaces that the font has no glyph for. */
    @Test
    fun aSpaceThatTheFontLacksIsNoMissingGlyph() {
        val shaper = KiteShaper(testFont("NotoSerifDevanagari-Regular.otf"))
        val widths = mapOf(0x2002 to 500.0, 0x2003 to 1000.0, 0x2007 to 559.0, 0x2009 to 200.0, 0x202F to 130.0)
        val got = widths.keys.associateWith { shaper.shape(it.toChar().toString()).let { line -> line.glyphs.map { g -> g.gid } to line.width } }
        assertEquals(widths.mapValues { listOf(shaper.font.glyphId(' '.code)) to it.value }, got)
    }
}
