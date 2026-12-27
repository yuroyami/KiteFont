<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="art/readme/hero-dark.svg">
    <img src="art/readme/hero-light.svg" width="100%" alt="KiteFont, a font library for Kotlin Multiplatform. Separate letters flow together into the words waffle, سلام, हिन्दी and ខ្មែរ, and turn into outlines. Targets: Android, iOS, macOS, tvOS, watchOS, JVM, Linux, Windows, JS and Wasm. Install with io.github.yuroyami:kitefont:0.2.0.">
  </picture>
</p>

<p align="center">
  Give KiteFont a font file and a text. It gives you the outline and the place of every letter.<br>
  It is plain Kotlin, with no HarfBuzz, FreeType or system text engine under it.
</p>

<p align="center">
  <sub>AI tools write much of the code, tests and documentation in this project, under the direction
  and review of its author.</sub>
</p>

<p align="center">
  <a href="https://central.sonatype.com/artifact/io.github.yuroyami/kitefont"><img src="https://img.shields.io/maven-central/v/io.github.yuroyami/kitefont?label=Maven%20Central" alt="Maven Central"></a>
  <a href="https://kotlinlang.org"><img src="https://img.shields.io/badge/Kotlin-2.5.0-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.5.0"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-blue" alt="License: Apache-2.0"></a>
</p>

<p align="center">
  <b><a href="docs/index.md">Get started</a></b> · <a href="docs/supported.md">What is supported</a> · <a href="CHANGELOG.md">Changelog</a>
</p>

## What it does

| Task | What you get |
| --- | --- |
| [Shape text](docs/index.md#shape-a-line) | The right letter forms in the right places, also for Arabic, Hindi, Thai and Khmer. |
| [Draw text](docs/draw-text.md) | A path for Compose, SVG or any other canvas. |
| [Measure and wrap](docs/measure-and-wrap.md) | The width of a line, line breaks, and the character under a tap. |
| [Mix fonts](docs/fallback-fonts.md) | Each character takes the first font that has it. |
| [Mix directions](docs/scripts-and-direction.md) | Arabic or Hebrew and English on one line. |
| [Make a subset](docs/subsets.md) | A smaller font with only the letters you use, for PDF files. |

## Install

```kotlin
commonMain.dependencies {
    implementation("io.github.yuroyami:kitefont:0.2.0")
}
```

A multiplatform project needs Kotlin 2.5.0 or newer. [Get started](docs/index.md#install) covers the Kotlin Toolchain and older versions.

## Shape a line

```kotlin
val font = KiteFont.parse(File("NotoSerif-Regular.otf").readBytes())
val shaper = KiteShaper(font)
val line = shaper.shape("waffle", size = 100.0)

for (glyph in line.glyphs) {
    println("${glyph.text} at ${glyph.x}")
}
// w at 0.0
// a at 86.2
// ffl at 142.5
// e at 242.6
```

A *glyph* is one shape in a font. Here, one glyph stands for the three letters *ffl*.
Sizes and places are in pixels.

## Draw it

```kotlin
val path = line.outline()
```

The path is a list of lines and curves. [Draw text](docs/draw-text.md) has the code that puts it on a Compose canvas or in an SVG file.

## Wrap a paragraph

```kotlin
val lines = shaper.wrap(text, size = 16.0, width = 300.0)
```

## Use several fonts

```kotlin
val shaper = KiteShaper(listOf(serif, arabic, devanagari))
val line = shaper.shape("waffle سلام हिन्दी", size = 32.0)
```

## Platforms

Android, iOS, macOS (Apple silicon), tvOS, watchOS, JVM, Linux, Windows, JS and Wasm.
[The full list](docs/supported.md#platforms) names every target.

## Good to know

- KiteFont does not draw color fonts or emoji in color.
- It reads `.ttf`, `.otf` and `.ttc` files. Unpack a WOFF or WOFF2 file first.
- It does not find the fonts of the system. You give it the bytes of a font file.
- KiteFont is not at 1.0 yet, so the API can still change between minor versions.
- To build or change KiteFont, read [CONTRIBUTING.md](CONTRIBUTING.md).

## License

Apache-2.0. See [LICENSE](LICENSE). [NOTICE](NOTICE) names the sources of the data and the algorithms.
