package io.github.yuroyami.kitefont

import io.github.yuroyami.kitecanvas.vector.KitePath
import kotlin.test.Test
import kotlin.test.assertEquals

class MissingEndcharTest {

    @Test
    fun a_charstring_without_endchar_closes_its_last_contour() {
        val program = with(FontBuilder) { num(0) + num(0) + bytes(21) + num(10) + num(0) + bytes(5) + num(0) + num(10) + bytes(5) }
        val path = CharstringInterpreter(program, emptyList(), emptyList(), 0.0, 0.0).interpret()
        assertEquals<KitePath.Segment?>(KitePath.Segment.Close, path.segments.lastOrNull())
    }
}
