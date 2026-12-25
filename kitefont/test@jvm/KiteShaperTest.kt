package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** [KiteShaper] against the glyphs and places of HarfBuzz in `shaping.txt`, which `tools/gen_shaping.py` writes. */
class KiteShaperTest {

    private class Glyph(val id: Int, val dx: Int, val dy: Int, val advance: Int)

    private val pattern = Regex("(\\d+)(?:@(-?\\d+),(-?\\d+))?\\+(-?\\d+)")

    private fun read(glyphs: String): List<Glyph> = glyphs.split('|').map { item ->
        val (id, dx, dy, advance) = checkNotNull(pattern.matchEntire(item)) { "cannot read '$item'" }.destructured
        Glyph(id.toInt(), dx.toIntOrNull() ?: 0, dy.toIntOrNull() ?: 0, advance.toInt())
    }

    @Test
    fun everyWordGetsTheGlyphsAndThePlacesOfHarfBuzz() {
        val faults = ArrayList<String>()
        val lines = resource("shaping.txt").decodeToString().lines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertTrue(lines.size >= 48, "the file holds ${lines.size} words")
        for ((name, rows) in lines.map { it.split('\t') }.groupBy { it[0] }) {
            val shaper = KiteShaper(testFont(name))
            val scale = 1000.0 / shaper.font.unitsPerEm
            for ((_, word, glyphs) in rows) {
                val expected = read(glyphs)
                var pen = 0
                val want = expected.map { g -> Triple(g.id, (pen + g.dx) * scale, g.dy * scale).also { pen += g.advance } }
                val line = shaper.shape(word)
                val got = line.glyphs.map { Triple(it.gid, it.x, it.y) }
                val same = want.size == got.size && want.zip(got).all { (a, b) ->
                    a.first == b.first && near(a.second, b.second) && near(a.third, b.third)
                } && near(pen * scale, line.width)
                if (!same) faults += "$name $word\n  want $want width ${pen * scale}\n  got  $got width ${line.width}"
            }
        }
        assertTrue(faults.isEmpty(), "${faults.size} of ${lines.size} words differ:\n" + faults.joinToString("\n"))
    }

    private fun near(a: Double, b: Double) = kotlin.math.abs(a - b) <= 1.51

    @Test
    fun aRightToLeftLineRunsFromTheRightAndKeepsItsText() {
        val line = KiteShaper(testFont("NotoNaskhArabic-Regular.otf")).shape("سلام")
        assertTrue(line.rightToLeft)
        assertEquals("م", line.glyphs.first().text)
        assertEquals("س", line.glyphs.last().text)
        assertEquals("سلام", line.glyphs.reversed().joinToString("") { it.text })
    }

    @Test
    fun aMixedLineOrdersItsRunsByUax9() {
        val line = KiteShaper(testFont("NotoNaskhArabic-Regular.otf")).shape("abc سلام def", rightToLeft = false)
        val texts = line.glyphs.map { it.text }
        assertEquals("abc ", texts.take(4).joinToString(""))
        assertEquals(" def", texts.takeLast(4).joinToString(""))
        assertEquals("سلام", texts.subList(4, 8).reversed().joinToString(""))
    }
}
