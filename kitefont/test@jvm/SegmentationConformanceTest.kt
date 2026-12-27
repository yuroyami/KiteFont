package io.github.yuroyami.kitefont

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The grapheme clusters and the line breaks against the conformance files of Unicode 17. Each line holds the
 * characters of a text, with `÷` where it breaks and `×` where it does not.
 */
class SegmentationConformanceTest {

    @Test
    fun the_grapheme_break_test_passes() = check("GraphemeBreakTest.txt") { cps -> GraphemeBreaks.starts(cps).toList() }

    @Test
    fun the_sample_of_the_line_break_test_passes() = check("LineBreakTest-sample.txt") { cps ->
        // The file says that a line cannot break at the start of a text.
        LineBreaks.of(cps).map { it.toInt() != LineBreaks.NONE }
    }

    private fun check(name: String, breaks: (IntArray) -> List<Boolean>) {
        val lines = javaClass.getResourceAsStream("/segmentation/$name")!!.bufferedReader().readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        val failures = lines.filter { line ->
            val parts = line.trim().split(' ')
            val cps = parts.filterIndexed { i, _ -> i % 2 == 1 }.map { it.toInt(16) }.toIntArray()
            breaks(cps) != parts.filterIndexed { i, _ -> i % 2 == 0 }.map { it == "÷" }
        }
        println("$name: ${lines.size - failures.size} of ${lines.size} pass")
        assertTrue(lines.size > 700 && failures.isEmpty(), failures.take(10).joinToString("\n"))
    }
}
