package io.github.yuroyami.kitefont.samples

import io.github.yuroyami.kitecanvas.vector.KitePath.Segment
import io.github.yuroyami.kitefont.KiteShaper
import io.github.yuroyami.kitefont.ShapedLine

// [start:svg]
/** [text] as an SVG picture. [size] is the text size in pixels. */
fun svgOf(shaper: KiteShaper, text: String, size: Double): String {
    val line = shaper.shape(text, size)
    val path = StringBuilder()
    for (glyph in line.glyphs) {
        val outline = glyph.font.outline(glyph.gid, size) ?: continue
        fun point(x: Double, y: Double) =
            "${glyph.x + x} ${line.ascent - glyph.y - y} "
        for (s in outline.segments) when (s) {
            is Segment.MoveTo -> path.append("M" + point(s.x, s.y))
            is Segment.LineTo -> path.append("L" + point(s.x, s.y))
            is Segment.QuadTo ->
                path.append("Q" + point(s.x1, s.y1) + point(s.x2, s.y2))
            is Segment.CurveTo ->
                path.append("C" + point(s.x1, s.y1) + point(s.x2, s.y2))
                    .append(point(s.x3, s.y3))
            Segment.Close -> path.append("Z")
        }
    }
    val height = line.ascent + line.descent
    return """
        <svg xmlns="http://www.w3.org/2000/svg" width="${line.width}" height="$height">
            <path d="$path"/>
        </svg>
    """.trimIndent()
}
// [end:svg]

// [start:wrap]
/** [text] in lines of at most [width] pixels. */
fun wrap(shaper: KiteShaper, text: String, size: Double, width: Double): List<ShapedLine> {
    // Every line takes the direction of the whole paragraph.
    val direction = shaper.shape(text, size).rightToLeft
    fun shape(line: String) = shaper.shape(line, size) { rightToLeft = direction }

    val lines = ArrayList<ShapedLine>()
    var line = ""
    for (word in text.split(' ')) {
        val longer = if (line.isEmpty()) word else "$line $word"
        if (line.isEmpty() || shape(longer).width <= width) {
            line = longer
        } else {
            lines += shape(line)
            line = word
        }
    }
    return lines + shape(line)
}
// [end:wrap]

// [start:tap]
/** The index of the character at [x] pixels from the left end, or null. */
fun indexAt(line: ShapedLine, x: Double): Int? =
    line.glyphs.find { x >= it.x && x < it.x + it.advance }?.textStart
// [end:tap]

// [start:glyphs]
/** The glyphs that [texts] use. */
fun usedGlyphs(shaper: KiteShaper, texts: List<String>): Set<Int> =
    texts.flatMap { shaper.shape(it, 1.0).glyphs }.map { it.gid }.toSet()
// [end:glyphs]
