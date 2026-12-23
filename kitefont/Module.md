# Module kitefont

Reads fonts, shapes text and gives glyph outlines, in plain Kotlin on every target.

```kotlin
val font = KiteFont.parse(fontBytes)
val line = KiteShaper(font).shape("AVATAR")
for (glyph in line.glyphs) {
    val outline = font.outline(glyph.gid) // font units, y up
    // draw the outline at glyph.x, glyph.y
}
```

- `KiteFont` is one parsed font: metrics, glyph ids, advances, kerning and outlines.
- `KiteShaper` turns a string into glyphs with their places. Places are in thousandths of an em.
- `Bidi` is the Unicode algorithm for text that mixes directions.
- `TrueTypeSubsetter` and `CffSubsetter` write a font that holds only some glyphs, for a file that embeds it.
- `TrueTypeFont`, `CffFont` and the `OpenType` classes read single tables.

# Package io.github.yuroyami.kitefont

Fonts, shaping, outlines and subsetting.
