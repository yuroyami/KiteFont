package io.github.yuroyami.kitefont

import io.github.yuroyami.kitefont.FontBuilder.u16
import io.github.yuroyami.kitefont.FontBuilder.u32
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/** A damaged font loads or gives a [FontFormatException]. It never fails in another way, and never takes long. */
class DamagedFontTest {

    @Test
    fun changedBytesGiveAFontOrAFontFormatException() {
        val faults = ArrayList<String>()
        for ((name, good) in fontFiles().map { it to resource("fonts/$it") } + madeFonts()) {
            val tables = tables(good)
            repeat(ROUNDS) { round ->
                val random = Random(name.hashCode() * 31 + round)
                val bytes = good.copyOf(if (round % 8 == 7) random.nextInt(good.size) else good.size)
                // A change inside one table, as a change anywhere hits the outlines nearly every time.
                val (start, length) = tables[round % tables.size]
                repeat(1 + random.nextInt(8)) {
                    val at = start + random.nextInt(minOf(length, if (random.nextBoolean()) 64 else length))
                    if (at < bytes.size) bytes[at] = if (random.nextBoolean()) -1 else random.nextInt(256).toByte()
                }
                val began = System.nanoTime()
                try {
                    use(KiteFont.parse(bytes))
                    use(KiteFont.parse(TrueTypeFont.extractFace(bytes, 0)))
                } catch (_: FontFormatException) {
                } catch (e: Throwable) {
                    faults += "$name, round $round: $e at ${e.stackTrace.firstOrNull { "kitefont" in it.className }}"
                }
                val seconds = (System.nanoTime() - began) / 1e9
                if (seconds > 5) faults += "$name, round $round: $seconds seconds"
            }
        }
        assertTrue(faults.isEmpty(), "${faults.size} faults\n" + faults.take(20).joinToString("\n"))
    }

    /** Kinds of fonts that no test resource has: CFF2 outlines, a `kern` table and a collection. */
    private fun madeFonts(): List<Pair<String, ByteArray>> {
        val pairs = listOf(1 to 2, 2 to 1, 2 to 2)
        val kern = u16(0) + u16(1) + u16(0) + u16(14 + 6 * pairs.size) + u16(1) + u16(pairs.size) + ByteArray(6) +
            pairs.map { (left, right) -> u16(left) + u16(right) + u16(-50) }.reduce(ByteArray::plus)
        val composite = u16(-1) + ByteArray(8) + u16(0x22) + u16(1) + u16(0) + u16(2) + u16(1) + u16(0)
        val tables = FontBuilder.glyfTables(listOf(FontBuilder.NONE, FontBuilder.square(0, 300), composite), List(3) { 500 to 0 }, FontBuilder.mappedTables(mapOf('A'.code to 1, 'V'.code to 2)).first { it.first == "cmap" }.second)
        val single = FontBuilder.sfnt((tables + ("kern" to kern)).sortedBy { it.first })
        // The offsets of a font count from the start of the file.
        val face = single.copyOf()
        for (i in 0 until face[5]) u32(16 + int(face, 20 + 16 * i)).copyInto(face, 20 + 16 * i)
        val collection = "ttcf".encodeToByteArray() + u32(0x00010000) + u32(1) + u32(16) + face
        return listOf("CFF2" to FontBuilder.otf(FontBuilder.cff2Square(), 2, tag = "CFF2"), "kern" to single, "collection" to collection)
    }

    /** Draws, shapes and subsets with [font]. */
    private fun use(font: KiteFont) {
        val shaper = KiteShaper(font)
        for (text in TEXTS) for (g in shaper.shape(text, 16.0).glyphs) font.outline(g.gid)
        val glyphs = (0 until font.glyphCount step maxOf(1, font.glyphCount / 20)).toSet()
        for (g in glyphs) font.outline(g)
        font.subset(glyphs)
    }

    /** The start and the length of each table of the font file [b], and of its directory. */
    private fun tables(b: ByteArray): List<Pair<Int, Int>> {
        val start = if (b[0] == 't'.code.toByte() && b[1] == 't'.code.toByte()) int(b, 12) else 0
        val n = int(b, start + 4) ushr 16
        return listOf(0 to start + 12 + 16 * n) + (0 until n).map { int(b, start + 12 + 16 * it + 8) to int(b, start + 12 + 16 * it + 12) }.filter { it.second > 0 }
    }

    private fun int(b: ByteArray, p: Int) = (0..3).fold(0) { v, i -> (v shl 8) or (b[p + i].toInt() and 0xFF) }

    private companion object {
        const val ROUNDS = 300
        val TEXTS = listOf("AVATAR fi 1⁄2", "سلام عَلَيْكُم", "שָׁלוֹם", "क्षत्रिय", "ខ្មែរ", "မြန်မာ", "สวัสดี", "각")
    }
}
