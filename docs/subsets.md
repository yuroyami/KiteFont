# Subsets

A PDF file that embeds a font needs only the glyphs that it uses. A *subset* is a smaller font with those glyphs.

First collect the glyphs. Keep them apart for each font, because the same glyph number is another shape in another font:

```kotlin
/** The glyphs that [texts] use, for each font of [shaper]. */
fun usedGlyphs(shaper: KiteShaper, texts: List<String>): Map<KiteFont, Set<Int>> =
    texts.flatMap { shaper.shape(it, 1.0).glyphs }
        .groupBy({ it.font }, { it.gid })
        .mapValues { (_, glyphs) -> glyphs.toSet() }
```

Then ask each font for its glyphs:

```kotlin
val subset = font.subset(glyphs)

subset.bytes     // the smaller font
subset.format    // TRUE_TYPE or CFF
subset.glyphIds  // old glyph numbers to new ones
```

## In a PDF file

| `format` | What `bytes` holds | Where it goes |
|---|---|---|
| `TRUE_TYPE` | A font file | `FontFile2`. Write `glyphIds` as the `CIDToGIDMap`. |
| `CFF` | A CFF program | `FontFile3` with the subtype `CIDFontType0C`. No map is needed. |

In both cases your text can keep the old glyph numbers.

!!! warning
    A subset has no table from characters to glyphs. It works in a file that names glyphs by number, such as a PDF file. It does not work as an installed font or a web font.

A subset always keeps glyph 0, the shape for a missing character.
