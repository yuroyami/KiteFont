package io.github.yuroyami.kitefont

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/** A damaged font loads or gives a [FontFormatException]. It never fails in another way, and never takes long. */
class DamagedFontTest {

    @Test
    fun changedBytesGiveAFontOrAFontFormatException() {
        val faults = ArrayList<String>()
        for (name in fontFiles()) {
            val good = resource("fonts/$name")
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
        fun u32(p: Int) = (0..3).fold(0) { v, i -> (v shl 8) or (b[p + i].toInt() and 0xFF) }
        val n = u32(4) ushr 16
        return listOf(0 to 12 + 16 * n) + (0 until n).map { u32(12 + 16 * it + 8) to u32(12 + 16 * it + 12) }.filter { it.second > 0 }
    }

    private companion object {
        const val ROUNDS = 300
        val TEXTS = listOf("AVATAR fi 1⁄2", "سلام عَلَيْكُم", "שָׁלוֹם", "क्षत्रिय", "ខ្មែរ", "မြန်မာ", "สวัสดี", "각")
    }
}
