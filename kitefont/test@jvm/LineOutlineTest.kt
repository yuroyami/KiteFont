package io.github.yuroyami.kitefont

import io.github.yuroyami.kitecanvas.vector.KitePath
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The outline of a whole line. */
class LineOutlineTest {
    private val serif = testFont("NotoSerif-Regular.otf")
    private val arabic = testFont("NotoNaskhArabic-Regular.otf")

    private fun points(path: KitePath): List<Double> = path.segments.flatMap { s ->
        when (s) {
            is KitePath.Segment.MoveTo -> listOf(s.x, s.y)
            is KitePath.Segment.LineTo -> listOf(s.x, s.y)
            is KitePath.Segment.QuadTo -> listOf(s.x1, s.y1, s.x2, s.y2)
            is KitePath.Segment.CurveTo -> listOf(s.x1, s.y1, s.x2, s.y2, s.x3, s.y3)
            KitePath.Segment.Close -> emptyList()
        }
    }

    @Test
    fun the_line_holds_the_outline_of_each_glyph_at_its_place() {
        // Marks above the baseline, two directions and two fonts.
        val line = KiteShaper(listOf(serif, arabic)).shape("office سَلام e\u0301", 40.0)
        assertTrue(line.glyphs.any { it.y != 0.0 })
        val expected = line.glyphs.flatMap { g ->
            points(g.font.outline(g.gid, 40.0) ?: return@flatMap emptyList()).mapIndexed { i, v -> if (i % 2 == 0) 7.0 + g.x + v else 100.0 - g.y - v }
        }
        val got = points(line.outline(x = 7.0, baseline = 100.0))
        assertEquals(expected.size, got.size)
        for (i in got.indices) assertTrue(abs(expected[i] - got[i]) < 1e-9, "number $i: ${expected[i]} and ${got[i]}")
    }

    @Test
    fun the_line_starts_at_its_top_left_corner() {
        val line = KiteShaper(serif).shape("Hg", 100.0)
        val box = assertNotNull(line.outline().bounds())
        assertTrue(box.minX >= 0.0 && box.maxX <= line.width, "$box")
        // H stands on the baseline, 71.4 high, and g hangs below it.
        assertTrue(box.minY in 0.0..line.ascent - 71.0 && box.maxY in line.ascent + 10..line.ascent + line.descent, "$box in ${line.ascent} and ${line.descent}")
    }

    @Test
    fun a_line_without_shapes_is_an_empty_path() {
        for (text in listOf("", "  ")) assertTrue(KiteShaper(serif).shape(text, 16.0).outline().isEmpty())
    }
}
