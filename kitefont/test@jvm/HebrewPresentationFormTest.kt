package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals

/** A font without mark positioning draws a Hebrew letter and its dagesh with the precomposed glyph. */
class HebrewPresentationFormTest {

    /** Bet is glyph 1, dagesh is glyph 2, and bet with dagesh (U+FB31) is glyph 3. There is no GPOS table. */
    private val font: KiteFont by lazy {
        KiteFont.parse(java.util.Base64.getDecoder().decode(
            "AAEAAAAHAIAAAwAAY21hcPwKGbEAAAB8AAAAjGdseWYHzAgwAAABCAAAAKpoZWFkX3pBSQAAAbQAAAA2aGhlYQMiAyUAAAHsAAAAJGhtdHgKKAAAAAACEAAA" +
            "ABRsb2NhAGYAmQAAAiQAAAAMbWF4cAAGAAAAAAIwAAAAIAAAAAIAAwABAAAAFAADAAoAAABMAAQAOAAAAAoAAAAAAAAAIAW8BdH7Mf//AAAAIAW8BdH7Mf//" +
            "/+T6RvowBNIAAQAAAAAAAAAAAAAADAAAAAAAQAAAAAAAAAAEAAAAIAAAACAAAAAEAAAFvAAABbwAAAACAAAF0QAABdEAAAABAAD7MQAA+zEAAAADAAEAAAAA" +
            "AGQAZAADAAABAQEBAAAAZAAA/5wAAAAAAGQAAAABAAAAAABkAGQAAwAAAQEBAQAAAGQAAP+cAAAAAABkAAAAAQAAAAAAZABkAAMAAAEBAQEAAABkAAD/nAAA" +
            "AAAAZAAAAAEAAAAAAGQAZAADAAABAQEBAAAAZAAA/5wAAAAAAGQAAAABAAAAAABkAGQAAwAAAQEBAQAAAGQAAP+cAAAAAABkAAAAAAABAAAAAQAAAAAAAF8P" +
            "PPUAAwPoAAAAAAAAAAAAAAAAAAAAAAAAAAAAZABkAAAACAACAAAAAAAAAAEAAAMg/zgAAAPoAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAFAfQAAAJYAAACWAAA" +
            "AooAAAD6AAAAAAARACIAMwBEAFUAAQAAAAUAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA==",
        ))
    }

    @Test
    fun betAndDageshTakeThePrecomposedGlyph() {
        assertEquals(listOf(3), KiteShaper(font).shape("\u05D1\u05BC").glyphs.map { it.gid })
    }
}
