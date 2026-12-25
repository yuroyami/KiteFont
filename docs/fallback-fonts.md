# Fallback fonts

A shaper uses one font. A character that the font lacks becomes glyph 0, which most fonts draw as an empty box.

## Check a character

```kotlin
val hasSeen = font.glyphId('س'.code) != 0
```

## Mix fonts in one line

This function gives each word the first font that has its characters. A whole word stays in one font, so its letters can join:

```kotlin
/** A part of a line in one font. [x] is its left end. */
class Run(val font: KiteFont, val line: ShapedLine, val x: Double)

/** Each word of [text] takes the font with the fewest missing glyphs. */
fun shapeWithFallback(text: String, size: Double, shapers: List<KiteShaper>): List<Run> {
    val direction = shapers.first().shape(text, size).rightToLeft
    val words = text.split(' ')

    // Neighbors in the same font become one part.
    val parts = ArrayList<Pair<KiteShaper, String>>()
    for ((i, word) in words.withIndex()) {
        val shaper = shapers.minBy { missing(it, word) }
        val piece = if (i < words.lastIndex) "$word " else word
        val last = parts.lastOrNull()
        if (last != null && last.first === shaper) {
            parts[parts.lastIndex] = shaper to last.second + piece
        } else {
            parts += shaper to piece
        }
    }

    var x = 0.0
    val fromLeft = if (direction) parts.asReversed() else parts
    return fromLeft.map { (shaper, part) ->
        val line = shaper.shape(part, size) { rightToLeft = direction }
        Run(shaper.font, line, x).also { x += line.width }
    }
}

fun missing(shaper: KiteShaper, word: String): Int =
    shaper.shape(word, 1.0).glyphs.count { it.gid == 0 }
```

```kotlin
val shapers = listOf(serif, arabic, devanagari)
val runs = shapeWithFallback("office سلام हिन्दी", size, shapers)
```

Draw each run on the same baseline, moved right by `run.x`. For the height of the line, take the largest `ascent` and the largest `descent`.

The parts follow the direction of the line. This is wrong in one rare case: a phrase in the other direction that needs two fonts. `Bidi` gives the right order for it.
