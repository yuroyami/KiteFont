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

    /** How often [path] turns around the point ([x], [y]), with its curves as lines between their ends. */
    private fun winding(path: KitePath, x: Double, y: Double): Int {
        var turns = 0
        var startX = 0.0; var startY = 0.0; var atX = 0.0; var atY = 0.0
        fun line(toX: Double, toY: Double) {
            val side = (toX - atX) * (y - atY) - (x - atX) * (toY - atY)
            if (atY <= y && toY > y && side > 0) turns++ else if (atY > y && toY <= y && side < 0) turns--
            atX = toX; atY = toY
        }
        for (s in path.segments) when (s) {
            is KitePath.Segment.MoveTo -> { line(startX, startY); startX = s.x; startY = s.y; atX = s.x; atY = s.y }
            is KitePath.Segment.LineTo -> line(s.x, s.y)
            is KitePath.Segment.QuadTo -> line(s.x2, s.y2)
            is KitePath.Segment.CurveTo -> line(s.x3, s.y3)
            KitePath.Segment.Close -> line(startX, startY)
        }
        line(startX, startY)
        return turns
    }

    /** A square 4096 wide and high, which turns clockwise. */
    private val clockwise = listOf(1, -1024, 0, 3072, 4096, 3, 0).map { FontBuilder.u16(it and 0xFFFF) }.reduce(ByteArray::plus) +
        FontBuilder.bytes(1, 1, 1, 1) + listOf(-1024, 0, 4096, 0, 0, 4096, 0, -4096).map { FontBuilder.u16(it and 0xFFFF) }.reduce(ByteArray::plus)

    private val trueType = trueType(clockwise)

    /** A TrueType font of 2048 units an em with [glyph] for the character U+4E00, wider than its advance. */
    private fun trueType(glyph: ByteArray) = KiteFont.parse(
        FontBuilder.glyfFont(
            listOf(FontBuilder.NONE, glyph), listOf(2048 to 0, 1024 to -1024),
            FontBuilder.cmap(3, 1, listOf(6, 12, 0, 0x4E00, 1, 1).map(FontBuilder::u16).reduce(ByteArray::plus)), 2048,
        ),
    )

    @Test
    fun glyphs_of_both_kinds_of_font_leave_no_hole_where_they_overlap() {
        // Also for a font whose contours turn the unusual way.
        for (other in listOf(trueType, trueType(FontBuilder.square(-1024, 4096)))) assertNoHole(other)
    }

    private fun assertNoHole(other: KiteFont) {
        val line = KiteShaper(listOf(serif, other)).shape("I\u4E00", 1000.0)
        assertEquals(listOf(serif, other), line.glyphs.map { it.font })
        // The middle of the stem of I, which the square covers too.
        val i = assertNotNull(line.glyphs[0].let { it.font.outline(it.gid, 1000.0) }?.bounds())
        val x = (i.minX + i.maxX) / 2
        val y = line.ascent - i.maxY / 2
        assertEquals(2, abs(winding(line.outline(), x, y)))
        val square = assertNotNull(line.outline().bounds())
        assertEquals(line.glyphs[1].x - 500 + 2000, square.maxX, 1e-6)
    }

    @Test
    fun a_reversed_path_has_the_same_points() {
        for (font in listOf(serif, trueType)) for (gid in 1 until minOf(font.glyphCount, 200)) {
            val path = font.outline(gid) ?: continue
            assertEquals(points(path).size, points(path.reversed()).size)
            assertEquals(path.bounds(), path.reversed().bounds())
            assertEquals(points(path.reversed()), points(path.reversed().reversed().reversed()))
            val box = assertNotNull(path.bounds())
            for (k in 1..5) {
                val x = box.minX + (box.maxX - box.minX) * k / 6.1
                val y = box.minY + (box.maxY - box.minY) * k / 6.3
                assertEquals(winding(path, x, y), -winding(path.reversed(), x, y), "glyph $gid at $x, $y")
            }
        }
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
