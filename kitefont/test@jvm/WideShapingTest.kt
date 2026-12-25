package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * [KiteShaper] against HarfBuzz 15.2.0 for the 1,950 texts of `shaping-wide.txt`: common words of each
 * script, and random strings of letters, marks and joiners. Put that file in `testResources@jvm`.
 * It has the format of `shaping.txt`.
 */
class WideShapingTest {

    private val item = Regex("(\\d+)(?:@(-?\\d+),(-?\\d+))?\\+(-?\\d+)")

    private fun near(a: Double, b: Double) = kotlin.math.abs(a - b) <= 1.51

    @Test
    fun everyTextGetsTheGlyphsAndThePlacesOfHarfBuzz() {
        val lines = resource("shaping-wide.txt").decodeToString().lines().filter { it.isNotBlank() && !it.startsWith("#") }
        assertTrue(lines.size >= 1900, "the file holds ${lines.size} texts")
        val faults = LinkedHashMap<String, MutableList<String>>()
        for ((name, rows) in lines.map { it.split('\t') }.groupBy { it[0] }) {
            val shaper = KiteShaper(testFont(name))
            val scale = 1000.0 / shaper.font.unitsPerEm
            for ((_, text, printed) in rows) {
                var pen = 0
                val want = ArrayList<Triple<Int, Double, Double>>()
                for (part in printed.split('|')) {
                    val (id, dx, dy, advance) = checkNotNull(item.matchEntire(part)) { "cannot read '$part'" }.destructured
                    want += Triple(id.toInt(), (pen + (dx.toIntOrNull() ?: 0)) * scale, (dy.toIntOrNull() ?: 0) * scale)
                    pen += advance.toInt()
                }
                val line = shaper.shape(text)
                val got = line.glyphs.map { Triple(it.gid, it.x, it.y) }
                val same = want.size == got.size && near(pen * scale, line.width) &&
                    want.indices.all { want[it].first == got[it].first && near(want[it].second, got[it].second) && near(want[it].third, got[it].third) }
                if (!same) faults.getOrPut(name) { ArrayList() } += "$text\n  want $want width ${pen * scale}\n  got  $got width ${line.width}"
            }
        }
        assertTrue(
            faults.isEmpty(),
            faults.entries.joinToString("\n") { (name, list) -> "$name: ${list.size} texts differ\n" + list.take(8).joinToString("\n") },
        )
    }
}
