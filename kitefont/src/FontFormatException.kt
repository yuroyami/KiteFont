package io.github.yuroyami.kitefont

/** The bytes are no font, or a table of the font is broken. */
public class FontFormatException(message: String, cause: Throwable? = null) : IllegalArgumentException(message, cause)
