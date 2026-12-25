package io.github.yuroyami.kitefont

import io.github.yuroyami.kitecanvas.vector.KitePath
import kotlin.test.Test
import kotlin.test.assertEquals

class SubroutineDepthTest {

    private fun n(v: Int): Byte = (v + 139).toByte()

    /** [levels] subroutines: each calls the next one, and the last draws a line. */
    private fun chain(levels: Int): List<ByteArray> = List(levels) { k ->
        if (k == levels - 1) byteArrayOf(n(10), n(0), 5, 11) else byteArrayOf(n(k + 1 - 107), 10, 11)
    }

    @Test
    fun subroutines_nest_ten_deep() {
        for (levels in 1..10) {
            val main = byteArrayOf(n(0), n(0), 21, n(0 - 107), 10, 14)
            val path = CharstringInterpreter(main, chain(levels), emptyList(), 0.0, 0.0).interpret()
            val expected = listOf(KitePath.Segment.MoveTo(0.0, 0.0), KitePath.Segment.LineTo(10.0, 0.0), KitePath.Segment.Close)
            assertEquals(expected, path.segments, "$levels levels")
        }
    }
}
