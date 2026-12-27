# Changelog

## 0.2.0

The library is now a Kotlin Archive (KAR), one file for all native and web platforms. A multiplatform project needs Kotlin 2.5.0 or newer with Gradle, or Kotlin Toolchain 0.15.0 or newer. `kitefont-jvm` and `kitefont-android` work from Kotlin 2.4 on.

- `KiteShaper.wrap` breaks a text into lines of a width, by the line break rules of Unicode 17.
- `ShapedLine.indexAt` gives the character at a place of the line, and `ShapedLine.caretX` the place of a caret before a character.
- `ShapedLine.outline` gives the whole line as one path, ready for a canvas or an SVG picture.
- `KiteShaper` takes a list of fonts. Each character takes the first font that has it, and `ShapedGlyph.font` names the font of a glyph.
- `KiteFont` tells its `familyName`, `styleName`, `weight`, `isItalic`, `lineGap`, `capHeight`, `xHeight`, `underlinePosition` and `underlineThickness`.
- U+2028, U+0085 and the other line separators are drawn as a space, like a line feed.
- The parts of the font engine that a document engine needs, such as a PDF reader, are public behind `@OptIn(KiteFontEngineApi::class)`. They can change in any minor release.
- `KiteShaper.wrap` throws an `IllegalArgumentException` for a size that is not a finite number.
- A subset of a font with CFF2 outlines has the widths of its glyphs, and a glyph with no left side bearing keeps its place.
- Shaping follows HarfBuzz 15.2.0 in more cases:
    - The Syriac abbreviation mark goes over its whole word.
    - The feature that a font requires always applies, and so do `mark`, `kern` and other position features in `GSUB`.
    - Arabic letters join over marks in a font with no `GSUB` table, and a joiner next to Latin text counts.
    - A Korean syllable that the font lacks is drawn with its letters.
    - Simplified Chinese keeps its forms in every region, and Cantonese has those of Hong Kong.
    - Smaller fixes for Balinese, Bengali, Khmer, Mongolian, Myanmar and Sinhala.
- `KiteFont.kerning` gives the value that `KiteShaper` applies, also for a font that lists a pair twice.
- A character after the last one of the font no longer gets a wrong glyph, so a fallback font can draw it.
- Opening a font with CFF outlines no longer copies the glyphs, and long texts with marks shape faster.
- Damaged fonts are refused with a `FontFormatException` in more cases, or take less time.
- The archive holds the `LICENSE` and the `NOTICE`.
- New engine functions open a font whose `glyf` table is cut off, find a CFF glyph by its name or CID, read the symbol and Mac Roman subtables of `cmap`, place one mark on one base, and place a run that goes down the page.

## 0.1.0

The first release.

- `KiteFont` reads TrueType and OpenType fonts and gives their metrics, glyphs and outlines.
- `KiteShaper` shapes a line of text, with ligatures, kerning, marks and both directions.
- `KiteFont.subset` writes a smaller font for a file that embeds it, such as a PDF.

[What is supported](docs/supported.md) lists the scripts, the platforms and the limits.
