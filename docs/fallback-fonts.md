# Fallback fonts

One font does not have every character. Give the shaper a list of fonts, with the preferred one first:

```kotlin
val shaper = KiteShaper(listOf(serif, arabic, devanagari))
val line = shaper.shape("office سلام हिन्दी", size)
```

Each character takes the first font that has it. A letter stays in one font with its marks, and a space goes with the text before it.

## Draw the line

Every glyph names its font. Use it for the outline, because the same glyph number is another shape in another font:

```kotlin
for (glyph in line.glyphs) {
    val outline = glyph.font.outline(glyph.gid, size)
}
```

The height of the line, `ascent` and `descent`, is the largest of the first font and of the other fonts that it uses.

## Check a character

A character that no font has becomes glyph 0, which most fonts draw as an empty box. To look for such characters first:

```kotlin
val hasSeen = shaper.fonts.any { it.glyphId('س'.code) != 0 }
```
