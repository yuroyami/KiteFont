package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * A lookup that ends past the table is left out on every platform. Put this file in `kitefont/test`
 * and run it on JS: it passes on the JVM, where the array read throws.
 */
class TruncatedTableTest {

    /** A GSUB table whose `ccmp` adds 4 to the glyph ids of a coverage of two glyphs, of which the table holds one. */
    private val table = (
        "00010000000a001e002c000144464c540008000400000000ffff00010000000163636d700008000000010000000100040001" +
        "000000010008000100060004000100020001"
    ).chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun aCoverageThatEndsPastTheTableSubstitutesNothing() {
        // Without its only subtable, the lookup changes no glyph.
        val gsub = assertNotNull(OpenTypeGsub.from(table))
        val glyphs = mutableListOf(GsubGlyph(1, 0))
        gsub.substitute(glyphs, "DFLT", null, listOf(listOf("ccmp")))
        assertEquals(1, glyphs.single().gid)
    }
}
