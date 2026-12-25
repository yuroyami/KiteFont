package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertTrue

/** The language of the text picks the localized forms of the font. */
class LocalizedFormsTest {

    @Test
    fun romanianTakesItsOwnForms() {
        val faults = faults(
            testFont("NotoSerif-Regular.otf"),
            listOf(
                "ţară" to "292+352|68+563|85+451|197+563",
                "şi" to "329+451|76+320",
            ),
            language = "ro",
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun serbianTakesItsOwnForms() {
        val faults = faults(
            testFont("NotoSerif-Regular.otf"),
            listOf(
                "бгдпт" to "2363+577|460+418|461+581|472+668|475+547",
            ),
            language = "sr",
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun urduTakesItsOwnForms() {
        val faults = faults(
            testFont("NotoNaskhArabic-Regular.otf"),
            listOf(
                "۴۵۶۷" to "1304+465|1284+454|1272+445|1305+420",
            ),
            language = "ur",
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun marathiTakesItsOwnForms() {
        val faults = faults(
            testFont("NotoSerifDevanagari-Regular.otf"),
            listOf(
                "शल" to "536+642|531+662",
                "लक्ष" to "531+662|90+695",
            ),
            language = "mr",
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun nepaliTakesItsOwnForms() {
        val faults = faults(
            testFont("NotoSerifDevanagari-Regular.otf"),
            listOf(
                "झण" to "100+839|70+698",
                "५८९" to "124+515|125+571|126+502",
            ),
            language = "ne",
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
