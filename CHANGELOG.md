# Changelog

## 0.2.0

The library is now a Kotlin Archive (KAR), one file for all native and web platforms. A multiplatform project needs Kotlin 2.5.0 or newer with Gradle, or Kotlin Toolchain 0.15.0 or newer. `kitefont-jvm` and `kitefont-android` work with older versions too.

- `KiteShaper.wrap` breaks a text into lines of a width, by the line break rules of Unicode 17.
- `ShapedLine.indexAt` gives the character at a place of the line, and `ShapedLine.caretX` the place of a caret before a character.
- `ShapedLine.outline` gives the whole line as one path, ready for a canvas or an SVG picture.
- `KiteShaper` takes a list of fonts. Each character takes the first font that has it, and `ShapedGlyph.font` names the font of a glyph.
- `KiteFont` tells its `familyName`, `styleName`, `weight`, `isItalic`, `lineGap`, `capHeight`, `xHeight`, `underlinePosition` and `underlineThickness`.
- U+2028, U+0085 and the other line separators are drawn as a space, like a line feed.
- The parts of the font engine that a document engine needs, such as a PDF reader, are public behind `@OptIn(KiteFontEngineApi::class)`. They can change in any minor release.
- New engine functions open a font whose `glyf` table is cut off, find a CFF glyph by its name or CID, read the symbol and Mac Roman subtables of `cmap`, place one mark on one base, and place a run that goes down the page.

## 0.1.0

The first release.

- `KiteFont` reads TrueType and OpenType fonts and gives their metrics, glyphs and outlines.
- `KiteShaper` shapes a line of text, with ligatures, kerning, marks and both directions.
- `KiteFont.subset` writes a smaller font for a file that embeds it, such as a PDF.

[What is supported](docs/supported.md) lists the scripts, the platforms and the limits.
