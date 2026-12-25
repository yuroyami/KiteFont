package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertTrue

/** Single adjustment and contextual positioning of GPOS (lookup types 1, 7 and 8) move glyphs. */
class PositioningTest {

    @Test
    fun teluguTextTakesEveryPositioningLookup() {
        val faults = faults(
            testFont("NotoSerifTelugu-Regular.otf"),
            listOf(
                "కృష్ణ" to "23+491|65+358|56+674|485@-73,-30+0",
                "నష్టం" to "42+658|56+674|481@-100,-30+0|6+490",
                "ఇష్టం" to "11+629|56+674|481@-100,-30+0|6+490",
                "రాష్ట్రం" to "165+818|56+659|481@-85,-30+0|497+374|6+490",
                "స్వాతంత్ర్యం" to "172+968|501+396|38+723|6+490|38+723|567+0|538@-22,0+402|6+490",
                "కష్టపడి" to "23+481|56+674|481@-100,-30+0|43+670|187+690",
                "దృష్టి" to "40+625|65+358|207+674|481@-100,-30+0",
                "సృష్టి" to "57+627|65+358|207+674|481@-100,-30+0",
                "ఉష్ణోగ్రత" to "13+798|431+966|485@-365,-30+0|25+570|554+0|38+723",
                "వ్రౄ" to "54+631|582+0|66@123,0+700",
                "జ్ఞానం" to "146+918|480@-251,0+0|42+658|6+490",
            ),
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun khmerTextTakesEveryPositioningLookup() {
        val faults = faults(
            testFont("NotoSerifKhmer-Regular.otf"),
            listOf(
                "ឃ្រ" to "193+371|27@-10,0+1014",
            ),
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun myanmarTextTakesEveryPositioningLookup() {
        val faults = faults(
            testFont("NotoSerifMyanmar-Regular.otf"),
            listOf(
                "ခြံ့" to "201+196|43+630|396+0|417@-65,0+0",
            ),
        )
        assertTrue(faults.isEmpty(), faults.joinToString("\n"))
    }

    @Test
    fun malayalamTextTakesEveryPositioningLookup() {
        val faults = faults(
            testFont("NotoSerifMalayalam-Regular.otf"),
            listOf(
                "ൺ്ക" to "116+1485|77@165,0+0|23+997",
                "ൻ്" to "117+1019|77@165,0+165",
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
