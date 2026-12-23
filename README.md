# KiteFont

A font library for Kotlin Multiplatform: it reads fonts, shapes text and gives glyph outlines, in plain Kotlin.

<sub>AI tools write much of the code, tests and documentation in this project, under the
direction and review of its author.</sub>

[![Kotlin](https://img.shields.io/badge/Kotlin-2.5.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![License](https://img.shields.io/badge/license-Apache--2.0-blue)](LICENSE)

## State

Nothing is published to Maven Central yet.

## Use it

```kotlin
val font = KiteFont.parse(fontBytes)
val line = KiteShaper(font).shape("AVATAR")
val scale = 16.0 / font.unitsPerEm // 16 px text

for (glyph in line.glyphs) {
    val outline = font.outline(glyph.gid) // a KitePath in font units, y up
    // draw the outline at (glyph.x, glyph.y) * 16 / 1000
}
```

## What it does

- **Files:** TrueType, OpenType with CFF or CFF2 outlines, and collections (`.ttc`). A CFF2 variable font draws its default instance. WOFF files are not supported.
- **Shaping:** ligatures, kerning, marks, Arabic joining, and the Indic, Khmer, Myanmar and Universal shapers. The tests compare words in 13 scripts with HarfBuzz.
- **Direction:** the bidirectional algorithm of Unicode 17 (UAX #9).
- **Subsets:** a smaller font file with only the glyphs in use, for documents that embed fonts.

Hinting, color glyphs and other variation instances are not supported.

## Platforms

JVM, Android, iOS, macOS, tvOS, watchOS, Linux, Windows, Android Native, JS and Wasm (browser and WASI).

## License

Apache 2.0. [NOTICE](NOTICE) lists the sources of the data tables and algorithms.
