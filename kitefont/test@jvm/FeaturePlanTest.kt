package io.github.yuroyami.kitefont

import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The feature plan of a script is built once for a font, not once for each word.
 */
class FeaturePlanTest {

    private fun allocated(block: () -> Unit): Long {
        val bean = ManagementFactory.getThreadMXBean()
        val read = Class.forName("com.sun.management.ThreadMXBean").getMethod("getThreadAllocatedBytes", Long::class.javaPrimitiveType)
        val thread = Thread.currentThread().id
        val before = read.invoke(bean, thread) as Long
        block()
        return read.invoke(bean, thread) as Long - before
    }

    @Test
    fun aShortWordAllocatesLittle() {
        val shaper = KiteShaper(testFont("NotoSerif-Regular.otf"))
        val words = 2_000
        val text = "a ".repeat(words)
        shaper.shape(text)
        val perWord = allocated { shaper.shape(text) } / words
        assertTrue(perWord < 4_000, "$perWord bytes for each word of one letter")
    }
}
