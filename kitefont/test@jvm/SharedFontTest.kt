package io.github.yuroyami.kitefont

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals

/** Threads that share one font and one shaper get the same glyphs as one thread. */
class SharedFontTest {

    @Test
    fun eightThreadsShapeAndDrawWithOneFont() {
        for (name in listOf("NotoNaskhArabic-Regular.otf", "NotoSerif-Regular.otf")) {
            fun work(shaper: KiteShaper): List<Any?> = listOf("سلام abc", "AVATAR", "fi ffl").flatMap { text ->
                shaper.shape(text, 16.0).glyphs.map { listOf(it.gid, it.x, it.y, shaper.font.outline(it.gid)?.segments) }
            }
            val want = work(KiteShaper(testFont(name)))
            repeat(20) {
                val shared = KiteShaper(testFont(name))
                val pool = Executors.newFixedThreadPool(8)
                try {
                    for (got in pool.invokeAll(List(8) { Callable { work(shared) } })) assertEquals(want, got.get(), name)
                } finally {
                    pool.shutdownNow()
                }
            }
        }
    }
}
