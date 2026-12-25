package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertTrue

/** A pair kerns across a joiner that draws nothing. */
class JoinerKerningTest {

    @Test
    fun devanagariPairsKernAcrossAJoiner() {
        val faults = faults(
            testFont("NotoSerifDevanagari-Regular.otf"),
            listOf(
                "\u092C\u094D\u200D\u0924" to "274+316|71+538",
                "\u092F\u094D\u200D\u0931" to "277+327|240+374",
                "\u0915\u094D\u200D\u091A" to "252+560|60+575",
            ),
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun hebrewPairsKernAcrossAJoiner() {
        val faults = faults(
            testFont("NotoSerifHebrew-Regular.otf"),
            listOf(
                "\u05D9\u05B0\u05E8\u05D5\u05BC\u05E9\u05B8\u05C1\u05DC\u05B4\u05B7\u034F\u05DD" to "30+582|52@90,0+0|80@35,0+0|62@-40,0+463|86@178,0+0|106@544,0+0|102+727|22@-11,0+0|124@-30,0+296|93+484|101@79,0+0|139+324",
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
