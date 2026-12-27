package io.github.yuroyami.kitefont

/** The bytes are no font, or a table of the font is broken. */
public class FontFormatException(message: String, cause: Throwable? = null) : IllegalArgumentException(message, cause)

/** [block], or null when the font data is damaged. An [Error], such as a lack of memory, reaches the caller. */
internal inline fun <T> orNull(block: () -> T): T? = try {
    block()
} catch (e: Throwable) {
    if (e is Error) throw e
    null
}
