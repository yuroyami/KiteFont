package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals

/** U+180F, the fourth Mongolian variation selector, draws nothing. */
class VariationSelectorTest {

    @Test
    fun theFourthMongolianSelectorIsHidden() {
        val shaper = KiteShaper(testFont("NotoSerif-Regular.otf"))
        assertEquals(shaper.shape("ab").width, shaper.shape("a\u180Fb").width, 0.01)
    }
}
