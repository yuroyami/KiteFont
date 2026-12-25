package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertTrue

/** A word that starts with Latin letters shapes the rest in its own script. The fonts have no Latin letters, so those take glyph 0. */
class MixedScriptsTest {

    @Test
    fun bengaliAfterLatinShapesAsItself() {
        val faults = faults(
            testFont("NotoSerifBengali-Regular.otf"),
            listOf(
                "PDFটি" to "0+600|0+600|0+600|576+713",
            ),
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun devanagariAfterLatinShapesAsItself() {
        val faults = faults(
            testFont("NotoSerifDevanagari-Regular.otf"),
            listOf(
                "PDFमें" to "0+596|0+596|0+596|80+556|566@-95,0+0",
                "Cकी" to "0+596|55+711|673+246",
            ),
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun teluguAfterLatinShapesAsItself() {
        val faults = faults(
            testFont("NotoSerifTelugu-Regular.otf"),
            listOf(
                "TVకి" to "0+600|0+600|175+481",
            ),
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun tamilAfterLatinShapesAsItself() {
        val faults = faults(
            testFont("NotoSerifTamil-Regular.otf"),
            listOf(
                "PDFகோ" to "0+600|0+600|0+600|44+645|72+854|5+676",
            ),
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun malayalamAfterLatinShapesAsItself() {
        val faults = faults(
            testFont("NotoSerifMalayalam-Regular.otf"),
            listOf(
                "PDFൽനോ" to "0+600|0+600|0+600|119+1103|72+564|42+909|64+499",
            ),
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun khmerAfterLatinShapesAsItself() {
        val faults = faults(
            testFont("NotoSerifKhmer-Regular.otf"),
            listOf(
                "TVម៉ោ" to "0+634|0+634|106+339|261+1001|116@-307,-94+0",
            ),
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun thaiAfterLatinShapesAsItself() {
        val faults = faults(
            testFont("NotoSerifThai-Regular.otf"),
            listOf(
                "LINEที่" to "0+600|0+600|0+600|0+600|117+651|95@-14,0+0|45@-14,0+0",
            ),
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun sinhalaAfterLatinShapesAsItself() {
        val faults = faults(
            testFont("NotoSerifSinhala-Regular.otf"),
            listOf(
                "PDFකෙ" to "0+600|0+600|0+600|74+634|24+1007",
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
