package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertFalse

/** The time to shape a text grows with its length, also when it has no spaces. */
class LongWordTest {

    @Test
    fun aLongTextWithoutSpacesShapesInSeconds() {
        val shaper = KiteShaper(testFont("NotoSerif-Regular.otf"))
        shaper.shape("warm up")
        val text = "a".repeat(100_000)
        val worker = Thread { shaper.shape(text) }
        worker.isDaemon = true
        worker.start()
        worker.join(8_000)
        assertFalse(worker.isAlive, "100,000 letters take more than 8 seconds")
    }
}
