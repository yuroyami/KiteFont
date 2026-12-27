# Module kitefont

Reads fonts, shapes text and gives the outline of every glyph, in plain Kotlin.

```kotlin
val font = KiteFont.parse(fontBytes)
val line = KiteShaper(font).shape("office", size = 16.0)

for (glyph in line.glyphs) {
    val outline = glyph.font.outline(glyph.gid, 16.0)
    // draw the outline at glyph.x, glyph.y
}
```

All numbers of a line are in the unit of the text size. `y` grows upward from the baseline.

Start with these types:

- `KiteFont` is one font: its size numbers, glyphs and outlines.
- `KiteShaper` turns a string into a `ShapedLine`, with one font or several.
- `Bidi` orders text that mixes directions.
- `KiteFont.subset` writes a smaller font for a file that embeds it.

The parts marked `KiteFontEngineApi` are for document engines, such as a PDF reader. An app does not need them, and they can change in any minor release.

The [guide](https://github.com/yuroyami/KiteFont/blob/main/docs/index.md) shows how to draw, measure and wrap text.

# Package io.github.yuroyami.kitefont

Fonts, shaping, outlines and subsets.
