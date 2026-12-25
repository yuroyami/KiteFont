package io.github.yuroyami.kitefont

import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.test.Test
import kotlin.test.assertTrue

/** The time to shape text without spaces grows with its length, not with its square. */
class LongTextTest {

    private fun bestNanos(runs: Int, block: () -> Unit): Long = (1..runs).minOf {
        val start = System.nanoTime()
        block()
        System.nanoTime() - start
    }

    /** Runs [block] on a daemon thread, so that a slow run cannot hold the test run. */
    private fun <T : Any> within(seconds: Long, block: () -> T): T {
        val task = java.util.concurrent.FutureTask(block)
        Thread(task).also { it.isDaemon = true }.start()
        try {
            return task.get(seconds, TimeUnit.SECONDS)
        } catch (e: TimeoutException) {
            throw AssertionError("not done after $seconds seconds", e)
        }
    }

    @Test
    fun fourTimesTheTextTakesAboutFourTimesTheTime() {
        val shaper = KiteShaper(testFont("NotoSerif-Regular.otf"))
        val (short, long) = within(30) {
            repeat(20) { shaper.shape("a".repeat(1_000)) }
            bestNanos(3) { shaper.shape("a".repeat(5_000)) } to bestNanos(3) { shaper.shape("a".repeat(20_000)) }
        }
        val ratio = long.toDouble() / short
        assertTrue(ratio < 8.0, "5,000 characters: ${short / 1_000_000.0} ms, 20,000 characters: ${long / 1_000_000.0} ms, ratio $ratio")
    }
}
