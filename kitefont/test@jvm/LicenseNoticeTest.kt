package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The library carries the notices of the data and code it holds.
 * It reads the class path, so also list the published jar, aar, klib and sources jar by hand once.
 */
class LicenseNoticeTest {

    @Test
    fun theLibraryCarriesTheNoticesOfUnicodeAndHarfBuzz() {
        val notices = KiteFont::class.java.classLoader.getResources("META-INF/NOTICE").toList().map { it.readText() }
        assertTrue(
            notices.any { "UNICODE LICENSE V3" in it.uppercase() && "HarfBuzz" in it },
            "${notices.size} NOTICE files on the class path, and none holds both notices",
        )
    }
}
