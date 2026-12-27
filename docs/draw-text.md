# Draw text

A line of text stands on its *baseline*. Each glyph has a place on the line, `x` and `y`, and an outline that is drawn from there.

![The letters A and g with the ascent, the baseline and the descent of the line](images/metrics-light.svg#only-light)
![The letters A and g with the ascent, the baseline and the descent of the line](images/metrics-dark.svg#only-dark)

## The outline of a line

`line.outline()` gives the whole line as one `KitePath`, a list of lines and curves from the [KiteCanvas](https://github.com/yuroyami/KiteCanvas) library. It comes with KiteFont. The top left corner of the line is at 0, 0 and `y` grows downward, as on most canvases:

=== "Compose"

    ```kotlin
    import androidx.compose.ui.graphics.Path
    import io.github.yuroyami.kitecanvas.vector.KitePath.Segment

    /** [text] as one path. The top of the line is at 0. */
    fun textPath(shaper: KiteShaper, text: String, size: Float): Path {
        val path = Path()
        fun f(v: Double) = v.toFloat()
        for (s in shaper.shape(text, size.toDouble()).outline().segments) when (s) {
            is Segment.MoveTo -> path.moveTo(f(s.x), f(s.y))
            is Segment.LineTo -> path.lineTo(f(s.x), f(s.y))
            is Segment.QuadTo -> path.quadraticTo(f(s.x1), f(s.y1), f(s.x2), f(s.y2))
            is Segment.CurveTo ->
                path.cubicTo(f(s.x1), f(s.y1), f(s.x2), f(s.y2), f(s.x3), f(s.y3))
            Segment.Close -> path.close()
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
    ```

For another canvas, keep the code and change the five path calls.

To draw the line at another place, give its left end and its baseline: `line.outline(x = 20.0, baseline = 100.0)`.

Fill the path with the nonzero rule, the default of Compose and SVG.

## One glyph at a time

An app that draws a lot of text can keep the path of each glyph and use it again. `KiteFont.outline` gives the outline of one glyph:

```kotlin
val outline = glyph.font.outline(glyph.gid, size)
```

A space has no lines to draw: its outline is null.

In this outline, `y` grows upward from the baseline. The `y` of a glyph does too. On a canvas where `y` grows downward, subtract them:

```text
pixelX = left     + glyph.x + x
pixelY = baseline - glyph.y - y
```

`x` and `y` are a point of the outline. To put the top of the line at 0, use `line.ascent` as the baseline.
