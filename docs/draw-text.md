# Draw text

A line of text stands on its *baseline*. Each glyph has a place on the line, `x` and `y`, and an outline that is drawn from there.

![The letters A and g with the ascent, the baseline and the descent of the line](images/metrics-light.svg#only-light)
![The letters A and g with the ascent, the baseline and the descent of the line](images/metrics-dark.svg#only-dark)

## Up is positive

Every number of a line is in pixels when `size` is in pixels.

In a font, `y` grows upward from the baseline. On most canvases, `y` grows downward, so subtract it:

```text
pixelX = left     + glyph.x + x
pixelY = baseline - glyph.y - y
```

`x` and `y` are a point of the outline. To put the top of the line at 0, use `line.ascent` as the baseline.

## The code

`KiteFont.outline` gives a `KitePath`, a list of lines and curves from the [KiteCanvas](https://github.com/yuroyami/KiteCanvas) library. It comes with KiteFont.

=== "Compose"

    ```kotlin
    import androidx.compose.ui.graphics.Path
    import io.github.yuroyami.kitecanvas.vector.KitePath.Segment

    /** [text] as one path. The top of the line is at 0. */
    fun textPath(shaper: KiteShaper, text: String, size: Float): Path {
        val line = shaper.shape(text, size.toDouble())
        val path = Path()
        for (glyph in line.glyphs) {
            val outline = shaper.font.outline(glyph.gid, size.toDouble()) ?: continue
            fun x(v: Double) = (glyph.x + v).toFloat()
            fun y(v: Double) = (line.ascent - glyph.y - v).toFloat()
            for (s in outline.segments) when (s) {
                is Segment.MoveTo -> path.moveTo(x(s.x), y(s.y))
                is Segment.LineTo -> path.lineTo(x(s.x), y(s.y))
                is Segment.QuadTo ->
                    path.quadraticTo(x(s.x1), y(s.y1), x(s.x2), y(s.y2))
                is Segment.CurveTo ->
                    path.cubicTo(
                        x(s.x1), y(s.y1), x(s.x2), y(s.y2), x(s.x3), y(s.y3),
                    )
                Segment.Close -> path.close()
            }
        }
        return path
    }
    ```

    ```kotlin
    @Composable
    fun Headline(shaper: KiteShaper, text: String) {
        val size = with(LocalDensity.current) { 32.sp.toPx() }
        val path = remember(shaper, text, size) { textPath(shaper, text, size) }
        Canvas(Modifier.fillMaxWidth().height(48.dp)) {
            drawPath(path, Color.Black)
        }
    }
    ```

=== "SVG"

    ```kotlin
    /** [text] as an SVG picture. [size] is the text size in pixels. */
    fun svgOf(shaper: KiteShaper, text: String, size: Double): String {
        val line = shaper.shape(text, size)
        val path = StringBuilder()
        for (glyph in line.glyphs) {
            val outline = shaper.font.outline(glyph.gid, size) ?: continue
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
    ```

For another canvas, keep the code and change the five path calls.

Fill the path with the nonzero rule, the default of Compose and SVG. A space has no lines to draw: its outline is null.
