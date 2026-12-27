package io.github.yuroyami.kitefont

/**
 * Makes a TrueType font that holds only some glyphs of a font, with the glyphs that they are
 * composed of and the missing glyph. The glyphs get new ids, see [Subset.oldToNew].
 *
 * It writes `glyf`, `loca` and `hmtx` again, patches `head`, `maxp` and `hhea`, and copies the
 * tables of [COPY_VERBATIM]. The result has no `cmap`, so a caller finds its glyphs by id.
 */
@KiteFontEngineApi
public object TrueTypeSubsetter {

    // Tables copied unchanged when present (no glyph-id-indexed data, so safe).
    // NOT cmap (maps Unicode→old gid, which renumbering invalidates) and NOT post
    // (format 2.0 is glyph-id-indexed, so a verbatim copy would mismatch the subset).
    //
    // cvt/fpgm/prep are the hinting-program tables: `fpgm` defines functions and
    // `prep`/`cvt` set up the control-value table that per-glyph instructions rely
    // on. We copy the `glyf` bytes verbatim (instructions included), so we MUST keep
    // these three or strict hinting rasterisers reference missing functions/CVT
    // entries and mis-render or reject the font. They carry no glyph-id-indexed data,
    // so a verbatim copy is safe.
    private val COPY_VERBATIM = listOf("name", "OS/2", "cvt ", "fpgm", "prep")

    /** The new font, and the new id of each glyph that it keeps. */
    public class Subset internal constructor(public val fontBytes: ByteArray, public val oldToNew: Map<Int, Int>)

    /**
     * Subset [font] to [usedGids].
     *
     * @throws FontFormatException when the font is too damaged to subset.
     */
    @Throws(FontFormatException::class)
    public fun subset(font: TrueTypeFont, usedGids: Set<Int>): Subset {
        require(font.hasTable("glyf")) { "the font has no TrueType outlines" }
        // 1. Transitive glyph closure, always including .notdef (gid 0). Gid 0 is
        //    queued like any other seed (not pre-added to the closure) so that its
        //    own composite children, if .notdef is a composite glyph, are pulled
        //    in transitively too.
        val closure = HashMap<Int, ByteArray>()
        // Limits the work of damaged fonts.
        var room = 16L * font.programBytes + (1 shl 20)
        val work = ArrayDeque<Int>()
        work.addLast(0)
        usedGids.forEach { work.addLast(it) }
        while (work.isNotEmpty()) {
            val g = work.removeLast()
            if (g < 0 || g >= font.numGlyphs || g in closure) continue
            val bytes = font.glyfBytes(g)
            closure[g] = bytes
            room -= bytes.size
            if (room < 0) throw FontFormatException("the glyphs are damaged")
            for (child in font.compositeChildGids(bytes)) if (child !in closure) work.addLast(child)
        }

        // 2. Dense renumber in ascending original-id order (stable new ids).
        val oldGids = closure.keys.toIntArray()
        oldGids.sort()
        val numGlyphs = oldGids.size
        val oldToNew = HashMap<Int, Int>(numGlyphs * 2)
        for (newGid in oldGids.indices) oldToNew[oldGids[newGid]] = newGid

        // 3. Rebuild glyf (renumbering composite children) + long-format loca.
        val glyf = ByteArrayBuilder(4096)
        val loca = IntArray(numGlyphs + 1)
        for (i in 0 until numGlyphs) {
            loca[i] = glyf.size()
            val bytes = closure.getValue(oldGids[i])
            if (bytes.isNotEmpty()) {
                glyf.append(if (isComposite(bytes)) patchComposite(bytes, oldToNew) else bytes)
                if (glyf.size() % 2 != 0) glyf.append(0)   // word-align each glyph
            }
        }
        loca[numGlyphs] = glyf.size()

        val locaBytes = ByteArrayBuilder((numGlyphs + 1) * 4)
        for (off in loca) locaBytes.appendU32BE(off)

        // 4. hmtx with a full hMetric per subset glyph (advance + lsb from original).
        val hmtx = ByteArrayBuilder(numGlyphs * 4)
        for (i in 0 until numGlyphs) {
            hmtx.appendU16BE(font.advanceWidth(oldGids[i]) and 0xFFFF)
            hmtx.appendU16BE(leftSideBearing(font, oldGids[i], closure.getValue(oldGids[i])) and 0xFFFF)
        }

        // 5. Copy head/maxp/hhea and patch the fields the subset changes.
        val head = patchable(font, "head", 54)
        u16(head, 50, 1)                       // indexToLocFormat = long
        // The other maxp v1.0 stats (maxPoints, maxContours, maxComposite*, etc.)
        // are copied verbatim. They were computed over the FULL font, so they are
        // upper bounds for any subset of it. A rasteriser sizing scratch buffers
        // from them over-allocates at worst, never under-allocates. Only numGlyphs
        // must shrink to stay consistent with loca/glyf; we patch just that.
        val maxp = patchable(font, "maxp", 6)
        u16(maxp, 4, numGlyphs)                // maxp.numGlyphs
        val hhea = patchable(font, "hhea", 36)
        u16(hhea, 34, numGlyphs)               // hhea.numberOfHMetrics

        val out = linkedMapOf(
            "head" to head,
            "hhea" to hhea,
            "maxp" to maxp,
            "hmtx" to hmtx.toByteArray(),
            "loca" to locaBytes.toByteArray(),
            "glyf" to glyf.toByteArray(),
        )
        // Offsets inside these tables count from the table, so a copy stays valid.
        for (tag in COPY_VERBATIM) font.optionalTable(tag)?.let { out[tag] = it }

        return Subset(SfntWriter.assemble(out), oldToNew)
    }

    /** A copy of the table [tag], which has to hold [size] bytes. */
    private fun patchable(font: TrueTypeFont, tag: String, size: Int): ByteArray =
        font.rawTable(tag)?.takeIf { it.size >= size } ?: throw FontFormatException("the $tag table is too short")

    private fun isComposite(b: ByteArray): Boolean =
        b.size >= 2 && (((b[0].toInt() and 0xFF) shl 8) or (b[1].toInt() and 0xFF)).toShort() < 0

    /**
     * Rewrite a composite glyph's component glyph-id references to their new ids,
     * in place. Component layout per the `glyf` spec; only the 2-byte glyphIndex
     * after each component's flags is touched, so the byte length is unchanged.
     */
    private fun patchComposite(src: ByteArray, oldToNew: Map<Int, Int>): ByteArray {
        val b = src.copyOf()
        var pos = 10                            // skip numberOfContours + bbox
        while (pos + 4 <= b.size) {
            val flags = u16r(b, pos)
            val newChild = oldToNew[u16r(b, pos + 2)] ?: 0
            u16(b, pos + 2, newChild)
            pos += 4
            pos += if (flags and 0x0001 != 0) 4 else 2
            pos += when {
                flags and 0x0008 != 0 -> 2
                flags and 0x0040 != 0 -> 4
                flags and 0x0080 != 0 -> 8
                else -> 0
            }
            if (flags and 0x0020 == 0) break
        }
        return b
    }

    /** The left side bearing of [gid]. Without one, a glyph stands where its points are, so its xMin in [bytes] is the bearing. */
    private fun leftSideBearing(font: TrueTypeFont, gid: Int, bytes: ByteArray): Int =
        font.hmtx.leftSideBearing(gid) ?: if (bytes.size < 4) 0 else u16r(bytes, 2).toShort().toInt()

    private fun u16r(b: ByteArray, p: Int): Int = ((b[p].toInt() and 0xFF) shl 8) or (b[p + 1].toInt() and 0xFF)

    private fun u16(b: ByteArray, p: Int, v: Int) {
        b[p] = (v ushr 8).toByte()
        b[p + 1] = v.toByte()
    }
}
