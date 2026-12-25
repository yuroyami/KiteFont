package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertTrue

/** A mark takes no advance of its own where HarfBuzz gives it none. */
class MarkAdvanceTest {

    @Test
    fun myanmarMarksTakeNoAdvance() {
        val faults = faults(
            testFont("NotoSerifMyanmar-Regular.otf"),
            listOf(
                "ဓြှ့ပ" to "218+196|69+630|419+0|72+630",
            ),
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun tamilMarksTakeNoAdvance() {
        val faults = faults(
            testFont("NotoSerifTamil-Regular.otf"),
            listOf(
                "ꣳ" to "27+0",
            ),
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun devanagariMarksTakeNoAdvance() {
        val faults = faults(
            testFont("NotoSerifDevanagari-Regular.otf"),
            listOf(
                "ᳲ" to "165+0",
                "ᳳ" to "166+0",
            ),
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    private val item = Regex("(\\d+)(?:@(-?\\d+),(-?\\d+))?\\+(-?\\d+)")

    /** What differs between [shape] of each text and the glyphs, places and width that `hb-shape` 15.2.0 prints for it. */
    private fun faults(font: KiteFont, rows: List<Pair<String, String>>, language: String? = null): List<String> {
        val shaper = KiteShaper(font)
        val scale = 1000.0 / font.unitsPerEm
        val out = ArrayList<String>()
        for ((text, printed) in rows) {
            var pen = 0
            val want = ArrayList<Triple<Int, Double, Double>>()
            for (part in printed.split('|')) {
                val (id, dx, dy, advance) = checkNotNull(item.matchEntire(part)) { "cannot read '$part'" }.destructured
                want += Triple(id.toInt(), (pen + (dx.toIntOrNull() ?: 0)) * scale, (dy.toIntOrNull() ?: 0) * scale)
                pen += advance.toInt()
            }
            val line = shaper.shape(text, language = language)
            val got = line.glyphs.map { Triple(it.gid, it.x, it.y) }
            val same = want.size == got.size && near(pen * scale, line.width) &&
                want.indices.all { want[it].first == got[it].first && near(want[it].second, got[it].second) && near(want[it].third, got[it].third) }
            if (!same) out += "$text\n  want $want width ${pen * scale}\n  got  $got width ${line.width}"
        }
        return out
    }

    private fun near(a: Double, b: Double) = kotlin.math.abs(a - b) <= 1.51
}
