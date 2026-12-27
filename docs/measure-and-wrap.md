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

`indexAt` gives the index of the character at a place, counted from the left end of the line. It is null outside the line:

```kotlin
val index = line.indexAt(tapX)
```

`caretX` goes the other way. It gives the place of a text cursor before a character:

```kotlin
val x = line.caretX(index)
val end = line.caretX(line.text.length)
```

Both know that Arabic runs from right to left, that *ffi* can be one glyph for three letters, and that a letter and its marks are one character for the reader.
