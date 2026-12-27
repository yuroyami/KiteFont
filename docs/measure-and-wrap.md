# Measure and wrap

A shaped line knows its width, so you can place, wrap and center text before you draw it.

## Width

```kotlin
val pixels = shaper.shape("office", size = 16.0).width
```

In Noto Serif, this gives 41.7 pixels.

## Height

`ascent` is the space above the baseline and `descent` is the space below it. Both are positive numbers:

```kotlin
val height = line.ascent + line.descent
```

Some fonts ask for more space between two lines. `font.lineGap` is that space in font units, where `font.unitsPerEm` units are the text size.

## Wrap a paragraph

KiteFont shapes one line at a time. This function adds words to a line until it is full:

```kotlin
/** [text] in lines of at most [width] pixels. */
fun wrap(shaper: KiteShaper, text: String, size: Double, width: Double): List<ShapedLine> {
    // Every line takes the direction of the whole paragraph.
    val direction = shaper.shape(text, size).rightToLeft
    fun shape(line: String) = shaper.shape(line, size) { rightToLeft = direction }

    val lines = ArrayList<ShapedLine>()
    var line = ""
    for (word in text.split(' ')) {
        val longer = if (line.isEmpty()) word else "$line $word"
        if (line.isEmpty() || shape(longer).width <= width) {
            line = longer
        } else {
            lines += shape(line)
            line = word
        }
    }
    return lines + shape(line)
}
```

```kotlin
val lines = wrap(shaper, text, size = 16.0, width = 300.0)
```

- Cut the text at its line breaks first. `shape` draws a line break as a space.
- Chinese, Japanese, Thai and Khmer do not put a space between words. They need a line breaker, which KiteFont does not have.

## Find the character under a tap

```kotlin
/** The index of the character at [x] pixels from the left end, or null. */
fun indexAt(line: ShapedLine, x: Double): Int? =
    line.glyphs.find { x >= it.x && x < it.x + it.advance }?.textStart
```

```kotlin
val index = indexAt(line, tapX)
```

The glyphs are in order from left to right in every script, so this also works for Arabic. A tap on a ligature, such as *ffi*, gives its first letter.
