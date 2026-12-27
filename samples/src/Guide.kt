package io.github.yuroyami.kitefont.samples

import io.github.yuroyami.kitecanvas.vector.KitePath.Segment
import io.github.yuroyami.kitefont.KiteFont
import io.github.yuroyami.kitefont.KiteShaper

// [start:svg]
/** [text] as an SVG picture. [size] is the text size in pixels. */
fun svgOf(shaper: KiteShaper, text: String, size: Double): String {
    val line = shaper.shape(text, size)
    val path = StringBuilder()
    for (s in line.outline().segments) when (s) {
        is Segment.MoveTo -> path.append("M${s.x} ${s.y} ")
        is Segment.LineTo -> path.append("L${s.x} ${s.y} ")
        is Segment.QuadTo -> path.append("Q${s.x1} ${s.y1} ${s.x2} ${s.y2} ")
        is Segment.CurveTo ->
            path.append("C${s.x1} ${s.y1} ${s.x2} ${s.y2} ${s.x3} ${s.y3} ")
        Segment.Close -> path.append("Z")
    }
    val height = line.ascent + line.descent
    return """
        <svg xmlns="http://www.w3.org/2000/svg" width="${line.width}" height="$height">
            <path d="$path"/>
        </svg>
    """.trimIndent()
}
// [end:svg]

// [start:glyphs]
/** The glyphs that [texts] use, for each font of [shaper]. */
fun usedGlyphs(shaper: KiteShaper, texts: List<String>): Map<KiteFont, Set<Int>> =
    texts.flatMap { shaper.shape(it, 1.0).glyphs }
        .groupBy({ it.font }, { it.gid })
        .mapValues { (_, glyphs) -> glyphs.toSet() }
// [end:glyphs]
