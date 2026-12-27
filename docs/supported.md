# What is supported

## Font files

| File | Support |
|---|---|
| TrueType, OpenType with CFF outlines | Yes |
| Collections (`.ttc`) | Yes. `KiteFont.parse(bytes, faceIndex = 1)` reads the second font, and `KiteFont.faceCount(bytes)` counts them. |
| Variable fonts | The default style only |
| WOFF and WOFF2 | No. Unpack the file first. |

## Scripts

- **Letters that join:** Arabic, Syriac, N'Ko, Mongolian and others
- **Letters that build syllables:** Devanagari, Bengali, Gurmukhi, Gujarati, Odia, Tamil, Telugu, Kannada, Malayalam, Sinhala, Khmer, Myanmar, Tibetan, Javanese and others
- **All other scripts:** ligatures, kerning and marks, as the font gives them

The shaping rules follow HarfBuzz. The tests compare words in Latin, Greek, Cyrillic, Arabic, Hebrew, Armenian, Devanagari, Bengali, Tamil, Telugu, Malayalam, Sinhala, Thai, Khmer and Myanmar with its output.

## Not supported

- **Color fonts and emoji.** A color glyph draws in one color or not at all.
- **Hinting.** KiteFont ignores the instructions that fit small text to the pixels of a screen.
- **A choice of font features,** such as small capitals or stylistic sets. The usual ligatures and kerning are on, and `ligatures = false` turns the ligatures off.
- **Vertical text.**
- **Hyphenation and justified text.** A line can end at a soft hyphen, but no hyphen is drawn there.
- **Line breaks between the words of Thai, Lao, Khmer and Burmese,** which need a dictionary. [Measure and wrap](measure-and-wrap.md) works for all other scripts.
- **System fonts by name.** You give KiteFont the bytes of a font file.

## Platforms

| Platform | Targets |
|---|---|
| JVM | Java 11 and later |
| Android | API 21 and later |
| Apple | iOS, macOS on Apple silicon, tvOS and watchOS |
| Linux, Windows | `linuxX64`, `linuxArm64`, `mingwX64` |
| Android Native | All four targets |
| Web | `js`, `wasmJs` |
| WASI | `wasmWasi` |

The code that reads fonts and shapes text is the same on every platform.
