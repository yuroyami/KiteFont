package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertTrue

/** A mark on a ligature goes to the component it was typed on, not to the last one. */
class LigatureMarksTest {

    @Test
    fun khmerMarksStayOnTheirComponent() {
        val faults = faults(
            testFont("NotoSerifKhmer-Regular.otf"),
            listOf(
                "រដ្ឋាភិបាល" to "53+377|231+1006|171@-330,-16+0|50+705|80@10,-94+0|251+972|54+1001",
                "សង្កាត់" to "58+1001|217+1030|156@-360,-16+0|40+633|121@38,-66+0",
                "ម៉ោង" to "106+339|261+1001|116@-307,-94+0|28+684",
                "ឆ្នាំ" to "221+980|182@-341,-16+0|112@186,-114+0",
                "ញ៉ាំ" to "227+1357|90@-431,-333+0|112@191,-114+0",
                "ឃ្លាំង" to "215+1360|195@-323,-16+0|112@180,-114+0|28+684",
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
