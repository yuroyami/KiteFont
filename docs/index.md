# Get started

KiteFont turns text into glyphs with places and outlines. A *glyph* is one shape in a font. It can stand for a letter, a part of a letter or several letters.

![The words office, سلام and हिन्दी as outlines on one baseline](images/hero-light.svg#only-light)
![The words office, سلام and हिन्दी as outlines on one baseline](images/hero-dark.svg#only-dark)

## Install

=== "Gradle"

    ```kotlin
    commonMain.dependencies {
        implementation("io.github.yuroyami:kitefont:0.2.0")
    }
    ```

=== "Kotlin Toolchain"

    ```yaml
    dependencies:
      - io.github.yuroyami:kitefont:0.2.0
    ```

A multiplatform project needs Kotlin 2.5.0 or newer with Gradle, or Kotlin Toolchain 0.15.0 or newer, because the library is a Kotlin Archive (KAR). A project for only the JVM or Android can use `kitefont-jvm` or `kitefont-android` from Kotlin 2.4 on.

## Load a font

`KiteFont.parse` takes the bytes of a `.ttf`, `.otf` or `.ttc` file:

=== "JVM"

    ```kotlin
    val font = KiteFont.parse(File("NotoSerif-Regular.otf").readBytes())
    ```

=== "Android"

    ```kotlin
    val bytes = context.assets.open("NotoSerif-Regular.otf").use { it.readBytes() }
    val font = KiteFont.parse(bytes)
    ```

=== "Compose resources"

    ```kotlin
    // in a coroutine
    val font = KiteFont.parse(Res.readBytes("files/NotoSerif-Regular.otf"))
    ```

Keep the font and use it again. It remembers the outlines that it drew last, and threads can share it.

Bytes that are not a font throw a `FontFormatException`. `KiteFont.parseOrNull` gives null instead.

The font tells its name and style:

```kotlin
font.familyName  // Noto Serif
font.styleName   // Regular
font.weight      // 400, and 700 for bold
font.isItalic    // false
```

## Shape a line

`KiteShaper` turns a string into a `ShapedLine`:

```kotlin
val line = KiteShaper(font).shape("office", size = 100.0)

for (glyph in line.glyphs) {
    println("${glyph.text} at ${glyph.x}")
}
```

```text
o at 0.0
ffi at 57.7
c at 157.9
e at 207.1
```

Six letters give four glyphs, because Noto Serif has one glyph for *ffi*. Another font gives other numbers.

| Property | Meaning |
|---|---|
| `gid` | The number of the glyph in the font |
| `text` | The characters that the glyph stands for |
| `x`, `y` | The place of the glyph |
| `advance` | The width that the glyph takes on the line |

Every number is in the unit of `size`. Pass the text size in pixels and you get pixels.

Next: [draw the glyphs](draw-text.md).
