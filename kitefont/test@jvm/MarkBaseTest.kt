package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertTrue

/** A mark or a joiner that attaches to nothing does not become the base of the marks after it. */
class MarkBaseTest {

    @Test
    fun teluguMarksFindTheirBase() {
        val faults = faults(
            testFont("NotoSerifTelugu-Regular.otf"),
            listOf(
                "విష్ణువు" to "205+687|56+674|63+318|485@-391,0+0|250+916",
                "చంద్రుడు" to "28+713|6+490|40+657|63+318|569@-318,0+0|35+695|63+318",
                "తగ్గుదల" to "38+723|25+562|63+318|473@-388,0+0|40+657|51+665",
                "ఎత్తు" to "17+671|38+703|63+318|486@-374,0+0",
            ),
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun khmerMarksFindTheirBase() {
        val faults = faults(
            testFont("NotoSerifKhmer-Regular.otf"),
            listOf(
                "ភ្នំពេញ" to "50+705|182@-19,-16+0|112@7,-126+0|106+339|49+657|33+1007",
            ),
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun arabicMarksFindTheirBase() {
        val faults = faults(
            testFont("NotoNaskhArabic-Regular.otf"),
            listOf(
                "\u0627\u200C\u064D" to "1422@48,-106+0|3+238",
                "\u06A4\u034F\u064E" to "1426@526,299+0|327+848",
                "\u0628\uFE0E\u064E" to "1426@275,26+0|35+772",
            ),
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun hebrewMarksFindTheirBase() {
        val faults = faults(
            testFont("NotoSerifHebrew-Regular.otf"),
            listOf(
                "בְׁ" to "101@178,0+0|106+0|19+539",
            ),
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun latinMarksFindTheirBase() {
        val faults = faults(
            testFont("NotoSerif-Regular.otf"),
            listOf(
                "\u003A\u0307\u0310" to "29+286|2877+0|2891@0,224+0",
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
