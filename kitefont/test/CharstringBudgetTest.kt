package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.TimeSource

/**
 * A glyph program runs within a budget, so a corrupt font becomes an empty glyph and the rest of
 * the page draws.
 */
class CharstringBudgetTest {

    /** One small integer operand, -107 to 107. */
    private fun n(v: Int): Byte = (v + 139).toByte()

    /** Subroutine k calls subroutine k + 1 ten times; the last draws one line. [bias] maps an index to its operand. */
    private fun fanOut(levels: Int, bias: Int): List<ByteArray> = List(levels) { k ->
        if (k == levels - 1) byteArrayOf(n(10), n(0), 5, 11)
        else ByteArray(21) { i -> if (i == 20) 11 else if (i % 2 == 0) n(k + 1 - bias) else 10 }
    }

    private fun main(bias: Int, vararg head: Byte): ByteArray =
        head + ByteArray(20) { i -> if (i % 2 == 0) n(0 - bias) else 10 } + byteArrayOf(14)

    @Test
    fun subroutinesThatFanOutEndAsAnEmptyGlyph() {
        val start = TimeSource.Monotonic.markNow()
        // Nine levels of ten calls would be 10^8 lines or more.
        val type2 = CharstringInterpreter(main(107, n(0), n(0), 21), fanOut(9, 107), emptyList(), 0.0, 0.0).interpret()
        assertTrue(type2.segments.isEmpty(), "Type 2: ${type2.segments.size} segments")
        assertTrue(start.elapsedNow().inWholeSeconds < 10, "took ${start.elapsedNow()}")
    }

    @Test
    fun aProgramWithinTheBudgetStillDraws() {
        // Three levels: 1,000 lines.
        val type2 = CharstringInterpreter(main(107, n(0), n(0), 21), fanOut(3, 107), emptyList(), 0.0, 0.0).interpret()
        assertTrue(type2.segments.size >= 1000, "Type 2: ${type2.segments.size} segments")
    }
}
