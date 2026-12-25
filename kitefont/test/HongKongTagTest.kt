package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertEquals

/** Traditional Chinese of Hong Kong and Macao takes its own language system. */
class HongKongTagTest {

    @Test
    fun theRegionCountsBesideTheScript() {
        assertEquals("ZHH ", OpenTypeLanguage.tagOf("zh-Hant-HK"))
        assertEquals("ZHT ", OpenTypeLanguage.tagOf("zh-Hant"))
    }
}
