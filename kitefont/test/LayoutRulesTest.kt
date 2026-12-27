package io.github.yuroyami.kitefont

import io.github.yuroyami.kitefont.FontBuilder.classKerning
import io.github.yuroyami.kitefont.FontBuilder.layout
import io.github.yuroyami.kitefont.FontBuilder.ligature
import io.github.yuroyami.kitefont.FontBuilder.mapped
import io.github.yuroyami.kitefont.FontBuilder.multiple
import io.github.yuroyami.kitefont.FontBuilder.single
import io.github.yuroyami.kitefont.FontBuilder.u16
import io.github.yuroyami.kitefont.FontBuilder.u32
import kotlin.test.Test
import kotlin.test.assertEquals

/** Which features and rules of a font apply, on small fonts. The expected values are those of HarfBuzz 15.2.0. */
class LayoutRulesTest {

    private fun gids(font: KiteFont, text: String) = KiteShaper(font).shape(text, 1000.0).glyphs.map { it.gid }
    private fun width(font: KiteFont, text: String) = KiteShaper(font).shape(text, 1000.0).width

    /** Glyph 1 for the letter a, which the feature [tag] replaces with glyph 2. */
    private fun swap(tag: String, required: Boolean = false, language: String? = null) =
        mapped(mapOf(0x61 to 1), "GSUB" to layout("DFLT", listOf(tag to listOf(0)), listOf(single(1, 2)), if (required) 0 else -1, language), glyphs = 3)

    @Test
    fun theLanguageSystemNamedDfltIsTheDefaultOne() {
        assertEquals(listOf(2), gids(swap("liga", language = "dflt"), "a"))
        assertEquals(listOf(1), gids(swap("liga", language = "TRK "), "a"))
    }

    @Test
    fun aRequiredFeatureAppliesWhateverItsTag() {
        for (tag in listOf("liga", "test", "smcp")) assertEquals(listOf(2), gids(swap(tag, required = true), "a"), tag)
        assertEquals(listOf(1), gids(swap("test"), "a"))
        // Once, although some shapers call for the features in many steps.
        for ((script, letter) in listOf("deva" to 0x915, "khmr" to 0x1780, "mymr" to 0x1000, "bali" to 0x1B13, "arab" to 0x627)) {
            val next = List(5) { single(it + 1, it + 2) }.reversed()
            val font = mapped(mapOf(letter to 1), "GSUB" to layout(script, listOf("test" to next.indices.toList()), next, required = 0), glyphs = 8)
            assertEquals(listOf(2), gids(font, letter.toChar().toString()), script)
            for (tag in listOf("liga", "clig")) {
                val ligature = mapped(mapOf(letter to 1), "GSUB" to layout(script, listOf(tag to listOf(0)), listOf(single(1, 2)), required = 0), glyphs = 3)
                for (on in listOf(true, false)) {
                    val line = KiteShaper(ligature).shape(letter.toChar().toString(), 16.0) { ligatures = on }
                    assertEquals(listOf(2), line.glyphs.map { it.gid }, "$script $tag $on")
                }
            }
        }
    }

    @Test
    fun featuresOfPositionsReplaceGlyphsToo() {
        for (tag in listOf("abvm", "blwm", "mark", "mkmk", "curs", "dist", "kern")) assertEquals(listOf(2), gids(swap(tag), "a"), tag)
    }

    @Test
    fun onlyTheFirstFeatureOfATagApplies() {
        val gsub = layout("DFLT", listOf("liga" to listOf(0), "liga" to listOf(1)), listOf(single(1, 2), single(2, 3)))
        assertEquals(listOf(2), gids(mapped(mapOf(0x61 to 1), "GSUB" to gsub, glyphs = 4), "a"))
    }

    @Test
    fun aPairOfTheClassZeroKerns() {
        val gpos = layout("DFLT", listOf("kern" to listOf(0)), listOf(classKerning(1, 2, other = -30, listed = -70)))
        val font = mapped(mapOf(0x61 to 1, 0x62 to 2, 0x63 to 3), "GPOS" to gpos)
        assertEquals(930.0, width(font, "ab"))
        assertEquals(970.0, width(font, "ac"))
        assertEquals(-30, font.kerning(1, 3))
    }

    @Test
    fun kerningGivesWhatTheShaperApplies() {
        // The kern table has the pair of the glyphs 3 and 2, which GPOS does not have.
        val kern = u16(0) + u16(1) + u16(0) + u16(20) + u16(1) + u16(1) + ByteArray(6) + u16(3) + u16(2) + u16(-90)
        val map = mapOf(0x61 to 1, 0x62 to 2, 0x63 to 3)
        val pairs = listOf(classKerning(1, 2, other = 0, listed = -70))
        val both = mapped(map, "GPOS" to layout("DFLT", listOf("kern" to listOf(0), "dist" to listOf(0)), pairs), "kern" to kern)
        assertEquals(1000.0, width(both, "cb"))
        assertEquals(0, both.kerning(3, 2))
        assertEquals(930.0, width(both, "ab"))
        assertEquals(-70, both.kerning(1, 2))
        // GPOS kerns another script only, so Latin text takes the kern table.
        val other = mapped(map, "GPOS" to layout("cans", listOf("kern" to listOf(0)), pairs), "kern" to kern)
        assertEquals(910.0, width(other, "cb"))
        assertEquals(-90, other.kerning(3, 2))
        val alone = mapped(map, "kern" to kern)
        assertEquals(910.0, width(alone, "cb"))
        assertEquals(-90, alone.kerning(3, 2))
    }

    @Test
    fun aLigatureStandsForAllItsLetters() {
        val gsub = layout("DFLT", listOf("liga" to listOf(0, 1)), listOf(multiple(2, 3, 4), ligature(5, 1, 3)))
        val line = KiteShaper(mapped(mapOf(0x41 to 1, 0x42 to 2), "GSUB" to gsub, glyphs = 6)).shape("AB", 1000.0)
        assertEquals(listOf(5, 4), line.glyphs.map { it.gid })
        assertEquals("AB", line.glyphs[0].text)
    }

    @Test
    fun aJoinerBreaksAnArabicLigature() {
        val gsub = layout("arab", listOf("liga" to listOf(0)), listOf(ligature(3, 1, 1)))
        val font = mapped(mapOf(0x644 to 1, 0x200D to 2), "GSUB" to gsub, glyphs = 4)
        assertEquals(listOf(3), gids(font, "\u0644\u0644"))
        assertEquals(listOf(1, 1), gids(font, "\u0644\u200D\u0644"))
    }

    @Test
    fun theFallbackOfArabicJoinsOverMarks() {
        val map = mapOf(0x644 to 1, 0x627 to 2, 0x64E to 3, 0xFEFB to 4, 0x628 to 5, 0x651 to 6, 0xFC60 to 7, 0xFEDF to 8, 0xFE8E to 9)
        val font = mapped(map)
        assertEquals(listOf(4), gids(font, "\u0644\u0627"))
        assertEquals(setOf(3, 4), gids(font, "\u0644\u064E\u0627").toSet())
        assertEquals(setOf(5, 7), gids(font, "\u0628\u0651\u064E").toSet())
        // A mark that keeps its glyph stands on the ligature and has no width.
        assertEquals(500.0, width(font, "\u0644\u064E\u0627"))
    }

    @Test
    fun theSyriacAbbreviationMarkGoesOverItsWord() {
        // The mark is glyph 1. Its parts are 2, 3 and 4, and 3 repeats.
        val gsub = layout("syrc", listOf("stch" to listOf(0)), listOf(multiple(1, 2, 3, 4)))
        val font = mapped(mapOf(0x70F to 1, 0x712 to 5, 0x61 to 6), "GSUB" to gsub, widths = mapOf(2 to 100, 3 to 200, 4 to 100))
        val line = KiteShaper(font).shape("\u070F\u0712\u0712", 1000.0)
        assertEquals(1000.0, line.width)
        assertEquals(mapOf(2 to 1, 3 to 4, 4 to 1, 5 to 2), line.glyphs.groupingBy { it.gid }.eachCount())
        // The parts stand side by side over the word, from its right end to its left one.
        val parts = line.glyphs.filter { it.gid in 2..4 }.sortedByDescending { it.x }
        assertEquals(listOf(2, 3, 3, 3, 3, 4), parts.map { it.gid })
        assertEquals(listOf(900.0, 700.0, 500.0, 300.0, 100.0, 0.0), parts.map { it.x })
    }

    @Test
    fun aHangulSyllableThatTheFontLacksSplits() {
        val jamo = mapOf(0x1100 to 1, 0x1161 to 2, 0x11A8 to 3)
        assertEquals(listOf(1, 2, 3), gids(mapped(jamo), "\uAC01"))
        assertEquals(listOf(1, 2, 3), gids(mapped(jamo), "\u1100\u1161\u11A8"))
        assertEquals(listOf(1, 2), gids(mapped(jamo), "\uAC00"))
        assertEquals(listOf(4), gids(mapped(jamo + (0xAC01 to 4)), "\u1100\u1161\u11A8"))
        // The first two do not join when the third cannot.
        assertEquals(listOf(1, 2, 3), gids(mapped(jamo + (0xAC00 to 4)), "\u1100\u1161\u11A8"))
        assertEquals(listOf(4), gids(mapped(jamo + (0xAC00 to 4)), "\uAC00"))
    }

    @Test
    fun contextualFormsDoNotReachJamo() {
        val gsub = layout("DFLT", listOf("calt" to listOf(0, 1)), listOf(single(1, 2), single(4, 5)))
        val font = mapped(mapOf(0x1100 to 1, 0x1161 to 3, 0xAC01 to 4), "GSUB" to gsub, glyphs = 6)
        assertEquals(listOf(1, 3), gids(font, "\u1100\u1161"))
        assertEquals(listOf(5), gids(font, "\uAC01"))
    }

    @Test
    fun digitsOfPaoCarrySigns() {
        val font = mapped(mapOf(0x116D1 to 1, 0x102D to 2, 0x25CC to 3))
        assertEquals(listOf(1, 2), gids(font, "\uD805\uDED1\u102D"))
    }

    @Test
    fun aMongolianSelectorKeepsTheFormOfItsLetter() {
        val gsub = layout("mong", listOf("init" to listOf(0)), listOf(ligature(4, 1, 2)))
        val font = mapped(mapOf(0x1820 to 1, 0x180B to 2, 0x1821 to 3), "GSUB" to gsub, glyphs = 5)
        assertEquals(listOf(4, 3), gids(font, "\u1820\u180B\u1821"))
    }

    @Test
    fun aLineFeedEndsAnOverride() {
        val text = "\u202Eabc\ndef".map { it.code }.toIntArray()
        assertEquals(listOf(0, 0, 0), Bidi.resolveLevels(text, 0).takeLast(3))
        assertEquals(listOf(1, 1, 1), Bidi.resolveLevels(text, 0).slice(1..3))
    }

    @Test
    fun aCaretStandsAfterTheWholeLetter() {
        val font = mapped(mapOf(0xFF76 to 1, 0xFF9E to 2), widths = mapOf(2 to 300))
        for (text in listOf("\uFF76\uFF9E", "\uFF76\uFF9E\u200B")) assertEquals(800.0, KiteShaper(font).shape(text, 1000.0).caretX(text.length))
    }

    @Test
    fun chineseTagsFollowTheirScript() {
        val want = mapOf(
            "zh-Hans-HK" to "ZHS ", "zh-Hans-MO" to "ZHS ", "zh-Hans-TW" to "ZHS ", "zh-Hans" to "ZHS ", "zh-Hant-HK" to "ZHH ", "zh-HK" to "ZHH ",
            "zh-TW" to "ZHT ", "zh" to "ZHS ", "yue" to "ZHH ", "yue-Hant-HK" to "ZHH ", "zh-yue" to "ZHH ", "yue-Hans" to "ZHS ",
        )
        assertEquals(want, want.mapValues { OpenTypeLanguage.tagOf(it.key) })
    }
}
