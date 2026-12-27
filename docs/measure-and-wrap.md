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

`wrap` gives the lines of a text. No line is wider than `width`, unless one letter is:

```kotlin
val lines = shaper.wrap(text, size = 16.0, width = 300.0)

var top = 0.0
for (line in lines) {
    draw(line.outline(x = 0.0, baseline = top + line.ascent))
    top += line.ascent + line.descent
}
```

`draw` is your own function, see [Draw text](draw-text.md).

- A line ends after a space or a hyphen, or between two Chinese or Japanese characters, by the rules of Unicode.
- A line feed in the text always ends a line. Each paragraph has its own direction.
- A word that is wider than the line breaks between two letters.
- The spaces at the end of a line belong to no line. `line.start` is the index in `text` where the line starts.
- Thai, Lao, Khmer and Burmese put no space between words. KiteFont has no dictionary to find the words, so these texts break at spaces, and else between two letters.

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
