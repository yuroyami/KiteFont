package io.github.yuroyami.kitefont.samples

import io.github.yuroyami.kitefont.FontFormatException
import io.github.yuroyami.kitefont.FontSubset
import io.github.yuroyami.kitefont.KiteFont
import io.github.yuroyami.kitefont.KiteShaper
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Checks the code, the numbers and the pictures of the docs. KITEFONT_RECORD_IMAGES=1 writes the pictures. */
class DocsTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "docs/index.md").exists() }
    private fun shaper(file: String) = KiteShaper(KiteFont.parse(File(root, "kitefont/testResources@jvm/fonts/$file").readBytes()))
    private val serif = shaper("NotoSerif-Regular.otf")
    private val arabic = shaper("NotoNaskhArabic-Regular.otf")
    private val devanagari = shaper("NotoSerifDevanagari-Regular.otf")

    @Test
    fun thePicturesShowWhatTheLibraryDraws() {
        for ((name, theme) in listOf("light" to Theme.Light, "dark" to Theme.Dark)) {
            check("hero-$name.svg", heroPicture(serif, arabic, devanagari, theme))
            check("metrics-$name.svg", metricsPicture(serif, theme))
        }
    }

    private fun check(name: String, svg: String) {
        val file = File(root, "docs/images/$name")
        if (System.getenv("KITEFONT_RECORD_IMAGES") == "1") file.writeText(svg)
        assertEquals(file.readText(), svg, "docs/images/$name is old. Run the tests with KITEFONT_RECORD_IMAGES=1.")
    }

    @Test
    fun theFirstExamplePrintsTheLinesOfTheReadme() {
        val printed = serif.shape("waffle", size = 100.0).glyphs.map { "${it.text} at ${it.x}" }
        assertEquals(listOf("w at 0.0", "a at 86.2", "ffl at 142.5", "e at 242.6"), printed)
        for (page in listOf("README.md", "docs/index.md")) {
            val lines = File(root, page).readLines().map { it.trim().removePrefix("// ") }
            assertTrue(lines.containsAll(printed), page)
        }
    }

    @Test
    fun theNumbersOfTheMeasurePageAreRight() {
        val line = serif.shape("office", size = 16.0)
        assertEquals(41.696, line.width, 1e-9)
        assertEquals(2, line.indexAt(16.0), "the second f of the glyph ffi")
        assertNull(line.indexAt(48.0))
        assertEquals(line.width, line.caretX(6))
    }

    @Test
    fun wrapKeepsEveryWordAndTheWidth() {
        val text = "a font is a file with outlines and rules"
        val lines = serif.wrap(text, size = 16.0, width = 120.0)
        assertTrue(lines.size > 1 && lines.all { it.width <= 120.0 })
        assertEquals(text, lines.joinToString(" ") { it.text })
    }

    @Test
    fun fallbackGivesEachWordItsFont() {
        val fonts = listOf(serif, arabic, devanagari).map { it.font }
        val line = KiteShaper(fonts).shape("office سلام हिन्दी", 1000.0)
        assertEquals(fonts, line.glyphs.map { it.font }.distinct())
        assertTrue(line.glyphs.none { it.gid == 0 })
        val used = usedGlyphs(KiteShaper(fonts), listOf("office سلام"))
        assertEquals(mapOf(fonts[0] to line.glyphs.filter { it.font === fonts[0] }.map { it.gid }.toSet()), used.filterKeys { it === fonts[0] })
        assertEquals(setOf(fonts[0], fonts[1]), used.keys)
    }

    @Test
    fun theDirectionPageIsRight() {
        val line = arabic.shape("سلام", 16.0)
        assertTrue(line.rightToLeft)
        assertEquals(listOf("م", "ا", "ل", "س"), line.glyphs.map { it.text })
        assertEquals(listOf(3, 2, 1, 0), line.glyphs.map { it.textStart })
    }

    @Test
    fun aMissingCharacterIsGlyphZero() {
        assertEquals(0, serif.font.glyphId('س'.code))
        assertTrue(serif.shape("سلام", 16.0).glyphs.all { it.gid == 0 })
    }

    @Test
    fun aSubsetIsSmallerAndKeepsItsOutlines() {
        val whole = assertNotNull(serif.font.table("CFF ")).size
        val glyphs = usedGlyphs(serif, listOf("office")).getValue(serif.font)
        val cff = serif.font.subset(glyphs)
        assertEquals(FontSubset.Format.CFF, cff.format)
        assertTrue(cff.bytes.size < whole / 2, "${cff.bytes.size} of $whole bytes")
        assertEquals(glyphs + 0, cff.glyphIds.keys, "four glyphs and the box for a missing character")

        val thai = shaper("thai-nogsub.ttf")
        val trueType = thai.font.subset(usedGlyphs(thai, listOf("ก")).getValue(thai.font))
        assertEquals(FontSubset.Format.TRUE_TYPE, trueType.format)
        assertEquals(trueType.glyphIds.size, KiteFont.parse(trueType.bytes).glyphCount)
    }

    @Test
    fun theSvgHasAPathAndTheSizeOfTheLine() {
        val svg = svgOf(serif, "office", 100.0)
        assertTrue("""width="260.6""" in svg && "M" in svg.substringAfter("<path"), svg.take(200))
    }

    @Test
    fun aWoffFileIsRefused() {
        val woff = "wOFF".encodeToByteArray() + ByteArray(60)
        assertFailsWith<FontFormatException> { KiteFont.parse(woff) }
    }

    @Test
    fun everyPageHoldsTheCodeAndThePicturesThatExist() {
        val pages = File(root, "docs").listFiles { f -> f.extension == "md" }!!
        val text = pages.joinToString("\n") { page -> page.readLines().joinToString("\n") { it.trim() } }
        val sections = Regex("""// \[start:(\w+)]\n(.*?)// \[end:""", RegexOption.DOT_MATCHES_ALL).findAll(File(root, "samples/src/Guide.kt").readText()).toList()
        assertTrue(sections.isNotEmpty())
        for (m in sections) {
            val code = m.groupValues[2].trim().lines().joinToString("\n") { it.trim() }
            assertTrue(code in text, "no page has the code of ${m.groupValues[1]} in samples/src/Guide.kt")
        }
        for (m in Regex("""\(images/([\w-]+\.svg)""").findAll(text)) assertTrue(File(root, "docs/images/${m.groupValues[1]}").exists(), m.value)
    }
}
