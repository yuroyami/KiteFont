# Scripts and direction

`shape` finds the script of each part of the text and applies its rules. You do not choose a script or a mode.

## Right to left

Arabic and Hebrew run from right to left. The glyphs still come in order from the left, ready to draw:

```kotlin
val line = shaper.shape("سلام", size)

line.rightToLeft                  // true
line.glyphs.map { it.textStart }  // [3, 2, 1, 0]
```

`textStart` is the index of the letter in your string. The last letter is at the left end, so it comes first.

Such a line usually starts at the right edge:

```kotlin
val space = boxWidth - line.width
val left = if (line.rightToLeft) space else 0.0
```

## Choose the direction

The first letter with a direction decides for the line. A message in Arabic that starts with a Latin name then comes out in the wrong order. Set the direction when you know it:

```kotlin
shaper.shape("KiteFont مكتبة للخطوط", size) { rightToLeft = true }
```

Mixed lines follow the Unicode bidirectional algorithm (UAX #9). The `Bidi` object gives its levels and its order for a layout of your own.

## Choose the language

Some fonts draw a letter in another way for one language, such as Serbian Cyrillic or Romanian. Name the language with its tag:

```kotlin
shaper.shape("ţară", size) { language = "ro" }
```
