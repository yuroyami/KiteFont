package io.github.yuroyami.kitefont

/** The bytes of a file in the test resources. */
internal fun resource(name: String): ByteArray =
    checkNotNull(object {}.javaClass.getResourceAsStream("/$name")) { "no test resource $name" }.use { it.readBytes() }

internal fun testFont(name: String): KiteFont = KiteFont.parse(resource("fonts/$name"))
