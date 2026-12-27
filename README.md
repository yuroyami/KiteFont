# KiteFont

KiteFont reads a font, shapes text with it and gives you the outline of every glyph.
It is plain Kotlin for Android, iOS, desktop, server and web, with no HarfBuzz, FreeType or system text engine under it.

<sub>AI tools write much of the code, tests and documentation in this project, under the direction and review of its author.</sub>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/hero-dark.svg">
  <img src="docs/images/hero-light.svg" width="100%" alt="The words office, سلام and हिन्दी as outlines on one baseline, with a box around each glyph">
</picture>

Three letters of *office* become one shape. The Arabic letters join. A Hindi vowel moves to the front. This is *shaping*.

## Shape a line of text

```kotlin
import io.github.yuroyami.kitefont.*
import java.io.File

fun main() {
    val font = KiteFont.parse(File("NotoSerif-Regular.otf").readBytes())
    val line = KiteShaper(font).shape("office", size = 100.0)

    for (glyph in line.glyphs) {
        println("${glyph.text} at ${glyph.x}")
    }
    // o at 0.0
    // ffi at 57.7
    // c at 157.9
    // e at 207.1
}
```

`size` is the text size in pixels, and every number of the line is in pixels too. `line.outline()` gives the lines and curves to [draw](docs/draw-text.md).

## Install

```kotlin
// Gradle
implementation("io.github.yuroyami:kitefont:0.2.0")
```

```yaml
# Kotlin Toolchain, in module.yaml
dependencies:
  - io.github.yuroyami:kitefont:0.2.0
```

A multiplatform project needs Kotlin 2.5.0 or newer with Gradle, or Kotlin Toolchain 0.15.0 or newer, because the library is a Kotlin Archive (KAR). A project for only the JVM or Android can use `kitefont-jvm` or `kitefont-android` from Kotlin 2.4 on.

## Guide

- [Get started](docs/index.md) on Android, iOS, desktop and web
- [Draw text](docs/draw-text.md) in Compose or SVG
- [Measure and wrap](docs/measure-and-wrap.md) a paragraph
- [Fallback fonts](docs/fallback-fonts.md) for missing characters
- [Scripts and direction](docs/scripts-and-direction.md) of a line
- [Subsets](docs/subsets.md) for PDF files
- [What is supported](docs/supported.md), and what is not

## License

Apache 2.0. [NOTICE](NOTICE) names the sources of the data and the algorithms.
