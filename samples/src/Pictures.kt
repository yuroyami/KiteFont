package io.github.yuroyami.kitefont.samples

import io.github.yuroyami.kitecanvas.vector.KitePath.Segment
import io.github.yuroyami.kitefont.KiteShaper
import kotlin.math.floor

/** The colors of a picture. [start] and [end] are the ends of the gradient on the glyphs. */
class Theme(val paper: String, val ink: String, val rule: String, val start: String, val end: String, val fill: Double) {
    companion object {
        val Light = Theme("#ffffff", "#57606a", "#d0d7de", "#6152e8", "#c341d8", 0.1)
        val Dark = Theme("#0d1117", "#9198a1", "#30363d", "#9b8dff", "#dd7bee", 0.18)
    }
}

/** A line of text on a picture. [x] is its left end, [baseline] its height on the picture and [size] its em, in pixels. */
private class Placed(shaper: KiteShaper, text: String, val x: Double, baseline: Double, size: Double) {
    private val line = shaper.shape(text, size)
    val end = x + line.width

    /** The left edge and the width of the box of each glyph that moves the text on. */
    val boxes = line.glyphs.filter { it.advance > 0 }.map { x + it.x to it.advance }

    /** The end of each segment of each outline. */
    val points = ArrayList<Pair<Double, Double>>()

    /** The outlines of all glyphs as SVG path data. */
    val outline = buildString {
        for (glyph in line.glyphs) {
            val left = x + glyph.x
            val bottom = baseline - glyph.y
            fun add(command: Char, vararg values: Double) {
                append(command)
                val pairs = values.toList().chunked(2) { (px, py) -> left + px to bottom - py }
                pairs.joinTo(this, " ") { (px, py) -> "${n(px)} ${n(py)}" }
                pairs.lastOrNull()?.let { points += it }
            }
            for (s in shaper.font.outline(glyph.gid, size)?.segments.orEmpty()) when (s) {
                is Segment.MoveTo -> add('M', s.x, s.y)
                is Segment.LineTo -> add('L', s.x, s.y)
                is Segment.QuadTo -> add('Q', s.x1, s.y1, s.x2, s.y2)
                is Segment.CurveTo -> add('C', s.x1, s.y1, s.x2, s.y2, s.x3, s.y3)
                Segment.Close -> add('Z')
            }
        }
    }
}

/** The picture of the README: three words with their outlines, the baseline and the box of each glyph. */
fun heroPicture(serif: KiteShaper, arabic: KiteShaper, devanagari: KiteShaper, theme: Theme): String {
    val baseline = 254.0
    val words = ArrayList<Placed>()
    for ((shaper, text) in listOf(serif to "office", arabic to "سلام", devanagari to "हिन्दी")) {
        words += Placed(shaper, text, x = words.lastOrNull()?.let { it.end + 88 } ?: 1.0, baseline, size = 232.0)
    }
    val top = n(baseline - 216)
    val bottom = n(baseline + 88)
    val boxes = words.flatMap { it.boxes }.joinToString("") { (x, w) -> "M${n(x)} ${top}H${n(x + w)}V${bottom}H${n(x)}Z" }
    val points = words.flatMap { it.points }.joinToString("") { (x, y) -> "M${n(x - 2.75)} ${n(y - 2.75)}h5.5v5.5h-5.5Z" }
    return picture(
        1600, 380, theme,
        """<path d="M0 ${n(baseline)}H1600$boxes" fill="none" stroke="${theme.rule}" stroke-width="1.5"/>""",
        """<path d="${words.joinToString("") { it.outline }}" fill="url(#ink)" fill-opacity="${theme.fill}" stroke="url(#ink)" stroke-width="2"/>""",
        """<path d="$points" fill="${theme.paper}" stroke="url(#ink)" stroke-width="1.5"/>""",
    )
}

/** The picture of the page "Draw text": the numbers that place a glyph. */
fun metricsPicture(serif: KiteShaper, theme: Theme): String {
    val width = 760
    val size = 220.0
    val baseline = 238.0
    val line = serif.shape("Ag", size)
    val ascent = baseline - line.ascent
    val descent = baseline + line.descent
    val arrow = descent + 14
    val word = Placed(serif, "Ag", x = 255.0, baseline, size)
    val left = n(word.x)
    val middle = n(word.boxes[1].first)

    /** [text] at [x]. An [anchor] of 0 starts it there, 0.5 centers it and 1 ends it there. */
    fun label(text: String, x: Double, y: Double, anchor: Double = 0.0): String {
        val start = x - serif.shape(text, 17.0).width * anchor
        return """<path d="${Placed(serif, text, start, y, 17.0).outline}" fill="${theme.ink}"/>"""
    }

    return picture(
        width, 344, theme,
        """<path d="M0 ${n(ascent)}H${width}M0 ${n(baseline)}H${width}M0 ${n(descent)}H$width""" +
            listOf(left, middle, n(word.end)).joinToString("") { "M$it ${n(ascent)}V${n(descent)}" } +
            """" fill="none" stroke="${theme.rule}"/>""",
        """<path d="${word.outline}" fill="url(#ink)" fill-opacity="${theme.fill}" stroke="url(#ink)" stroke-width="1.5"/>""",
        """<path d="M$left ${n(arrow - 4)}v8m0 -4H${middle}m0 -4v8" fill="none" stroke="${theme.ink}"/>""",
        """<path d="M$middle ${n(baseline)}h0M${width - 48} ${n(baseline - 13)}h0" stroke="url(#ink)" stroke-width="9" stroke-linecap="round"/>""",
        label("ascent", 0.0, ascent + 22),
        label("baseline", 0.0, baseline - 8),
        label("descent", 0.0, descent - 8),
        label("x, y", width.toDouble(), baseline - 8, anchor = 1.0),
        label("advance", word.x + word.boxes[0].second / 2, arrow + 20, anchor = 0.5),
    )
}

private fun picture(width: Int, height: Int, theme: Theme, vararg parts: String): String = buildString {
    appendLine("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 $width $height">""")
    append("""<linearGradient id="ink" gradientUnits="userSpaceOnUse" x2="$width">""")
    appendLine("""<stop stop-color="${theme.start}"/><stop offset="1" stop-color="${theme.end}"/></linearGradient>""")
    parts.forEach { appendLine(it) }
    appendLine("</svg>")
}

/** [value] with one digit after the point, and none for a whole number. */
private fun n(value: Double): String {
    val rounded = floor(value * 10 + 0.5) / 10
    return if (rounded == floor(rounded)) rounded.toLong().toString() else rounded.toString()
}
