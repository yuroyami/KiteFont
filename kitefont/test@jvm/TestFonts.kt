package io.github.yuroyami.kitefont

/** The bytes of a file in the test resources. */
internal fun resource(name: String): ByteArray =
    checkNotNull(object {}.javaClass.getResourceAsStream("/$name")) { "no test resource $name" }.use { it.readBytes() }

internal fun testFont(name: String): KiteFont = KiteFont.parse(resource("fonts/$name"))

/** [text] shaped at 1000 units an em, the scale of the expected values. */
internal fun KiteShaper.shape(text: String, rightToLeft: Boolean? = null, language: String? = null): ShapedLine =
    shape(text, 1000.0) { this.rightToLeft = rightToLeft; this.language = language }

/** The names of the test fonts. */
internal fun fontFiles(): List<String> =
    java.io.File(checkNotNull(object {}.javaClass.getResource("/fonts")).toURI()).list().orEmpty().filter { it.endsWith(".ttf") || it.endsWith(".otf") }.sorted()
