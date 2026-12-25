package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertTrue

/** Each parse function declares its exception, which Swift needs to catch it. */
class ThrowsTest {

    @Test
    fun parseDeclaresFontFormatException() {
        val int = Int::class.javaPrimitiveType
        val functions = listOf(
            KiteFont.Companion::class.java.getMethod("parse", ByteArray::class.java, int),
            TrueTypeFont.Companion::class.java.getMethod("parse", ByteArray::class.java),
            TrueTypeFont.Companion::class.java.getMethod("parse", ByteArray::class.java, int),
            CffFont.Companion::class.java.getMethod("parse", ByteArray::class.java),
        )
        for (f in functions) assertTrue(FontFormatException::class.java in f.exceptionTypes, "$f")
    }
}
