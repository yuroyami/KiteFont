package io.github.yuroyami.kitefont

/**
 * Makes a CFF program that holds only some glyphs of a font, as a CID-keyed program: the CID of
 * each glyph is its glyph id in the original font. A PDF that embeds it as a CIDFont can keep the
 * original glyph ids in its text.
 *
 * The subroutines and FontDicts are kept whole, which avoids a renumbering of every charstring.
 * A glyph that the `seac` form of `endchar` builds from a base and an accent is
 * written from its outline as a plain charstring, since the CID-keyed result
 * has no glyph names to find the components by.
 */
@KiteFontEngineApi
public object CffSubsetter {

    /** The new program, and the new id of each glyph that it keeps. */
    public class Subset internal constructor(public val cff: ByteArray, public val oldToNew: Map<Int, Int>)

    /**
     * Subset [cff] to [usedGids] plus `.notdef`. The result draws at the size of the original: it
     * records the units per em in its `FontMatrix` when they are not 1000 (Adobe Technical Note 5176, Table 9).
     *
     * [advance] gives the width of a glyph for which [cff] has none, such as every glyph of a CFF2 program. In an OpenType
     * font, it is the width of the `hmtx` table.
     */
    public fun subset(cff: CffFont, usedGids: Set<Int>, advance: (Int) -> Double? = { null }): Subset {
        val numGlyphsOrig = cff.numGlyphs

        // Closure = used glyphs + .notdef, renumbered densely in ascending order.
        val keep = HashSet<Int>()
        keep.add(0)
        for (g in usedGids) if (g in 0 until numGlyphsOrig) keep.add(g)
        val oldGids = keep.toIntArray()
        oldGids.sort()
        val n = oldGids.size
        val oldToNew = HashMap<Int, Int>(n * 2)
        for (i in oldGids.indices) oldToNew[oldGids[i]] = i

        // CFF2 operators mean nothing to a CFF reader, and FontDicts of different scales or more than
        // 256 of them do not fit the result, so such a font is written from its outlines.
        val redraw = cff.isCff2 || cff.unitMatrices.any { it != null } || cff.localSubrsPerFd.size > 256
        // Else keep all FontDicts, so that their indices and local subroutines stay valid.
        val numFds = if (redraw) 1 else maxOf(1, cff.localSubrsPerFd.size)
        fun fdOf(oldGid: Int): Int = if (redraw) 0 else cff.fdOf(oldGid)
        fun widthsOf(fd: Int) = if (redraw) CffFont.FdPrivate(0.0, 0.0) else cff.fdPrivates.getOrElse(fd) { CffFont.FdPrivate(0.0, 0.0) }
        fun drawn(gid: Int): ByteArray {
            val widths = widthsOf(fdOf(gid))
            val width = cff.advance(gid) ?: advance(gid)
            return Cff2Converter.charString(cff.outline(gid), width?.takeIf { it != widths.defaultWidthX }?.let { it - widths.nominalWidthX })
        }

        // ── Fixed sections (independent of absolute offsets) ──────────────────
        val nameIndex = writeIndex(listOf("KiteSubset".encodeToByteArray()))
        val stringIndex = writeIndex(listOf("Adobe".encodeToByteArray(), "Identity".encodeToByteArray()))
        val gsubrIndex = writeIndex(if (redraw) emptyList() else cff.globalSubrs)
        // A glyph that seac builds from a base and an accent finds them by name, which a CID-keyed
        // font has none of, so it is written from its outline instead, components and all.
        val charStringsIndex = writeIndex(List(n) { i ->
            val old = oldGids[i]
            if (redraw || cff.composedBySeac(old)) drawn(old) else if (old in cff.charStrings.indices) cff.charStrings[old] else ByteArray(0)
        })

        // Charset format 0: CID for new gid 1..n-1 is the original gid.
        val charset = ByteArrayBuilder(1 + 2 * n).apply {
            append(0)
            for (i in 1 until n) appendU16BE(oldGids[i])
        }.toByteArray()

        val fdselect = buildFdSelect(n) { fdOf(oldGids[it]) }

        // The Private DICT of each FontDict, and the local subroutines after all of them. FontDicts can share subroutines.
        fun localsOf(fd: Int): CffIndex = if (redraw) CffIndex.EMPTY else cff.localSubrsPerFd.getOrElse(fd) { CffIndex.EMPTY }
        val subrIndexes = (0 until numFds).map(::localsOf).filter { it.isNotEmpty() }.distinctBy { it.start(0) }
        val subrBytes = subrIndexes.map(::writeIndex)
        val subrAt = HashMap<Int, Int>()
        /** The Private DICT of [fd] when it stands at [at]. Its size is the same everywhere. */
        fun private(fd: Int, at: Int): ByteArray {
            val locals = localsOf(fd)
            val p = widthsOf(fd)
            val widths = ByteArrayBuilder(16).apply {
                if (p.defaultWidthX != 0.0) { append(dictNumber(p.defaultWidthX)); append(op(20)) }
                if (p.nominalWidthX != 0.0) { append(dictNumber(p.nominalWidthX)); append(op(21)) }
            }.toByteArray()
            // The offset of the subroutines counts from the start of the Private DICT.
            return if (locals.isEmpty()) widths else widths + dictInt5((subrAt[locals.start(0)] ?: 0) - at) + op(19)
        }
        val privSizes = IntArray(numFds) { private(it, 0).size }

        // FontDict INDEX: each FontDict carries only its Private (size, offset). Fixed-size.
        fun fontDict(privSize: Int, privOffset: Int): ByteArray =
            ByteArrayBuilder(12).apply { append(dictInt5(privSize)); append(dictInt5(privOffset)); append(op(18)) }.toByteArray()

        val maxCid = oldGids[n - 1]
        // No FontDict carries a FontMatrix, so every FontDict takes this one.
        val fontMatrix = fontMatrix(cff.unitsPerEm)
        // Measure the Top DICT (fixed size: all offsets are 5-byte) to lay everything out.
        fun topDict(charsetOff: Int, charStringsOff: Int, fdArrayOff: Int, fdSelectOff: Int): ByteArray =
            ByteArrayBuilder(48).apply {
                append(dictInt(391)); append(dictInt(392)); append(dictInt(0)); append(op(0x0C1E)) // ROS
                append(fontMatrix)                                                                  // FontMatrix
                append(dictInt(maxCid + 1)); append(op(0x0C22))                                     // CIDCount
                append(dictInt5(charsetOff)); append(op(15))                                        // charset
                append(dictInt5(charStringsOff)); append(op(17))                                    // CharStrings
                append(dictInt5(fdArrayOff)); append(op(0x0C24))                                    // FDArray
                append(dictInt5(fdSelectOff)); append(op(0x0C25))                                   // FDSelect
            }.toByteArray()

        val topDictLen = topDict(0, 0, 0, 0).size
        val topDictIndexLen = writeIndex(listOf(ByteArray(topDictLen))).size

        // ── Layout: compute absolute offsets ─────────────────────────────────
        var pos = 4 // header
        pos += nameIndex.size
        pos += topDictIndexLen
        pos += stringIndex.size
        pos += gsubrIndex.size
        val charStringsOffset = pos; pos += charStringsIndex.size
        val charsetOffset = pos; pos += charset.size
        val fdSelectOffset = pos; pos += fdselect.size
        val fdArrayOffset = pos
        val fontDictsSized = (0 until numFds).map { fontDict(privSizes[it], 0) }
        pos += writeIndex(fontDictsSized).size
        val privateOffsets = IntArray(numFds)
        for (fd in 0 until numFds) {
            privateOffsets[fd] = pos
            pos += privSizes[fd]
        }
        for ((i, index) in subrIndexes.withIndex()) {
            subrAt[index.start(0)] = pos
            pos += subrBytes[i].size
        }

        // ── Assemble with the real offsets ───────────────────────────────────
        val topDictIndex = writeIndex(listOf(topDict(charsetOffset, charStringsOffset, fdArrayOffset, fdSelectOffset)))
        val fdArrayIndex = writeIndex((0 until numFds).map { fontDict(privSizes[it], privateOffsets[it]) })

        val out = ByteArrayBuilder(pos)
        out.append(byteArrayOf(1, 0, 4, 4))            // header: major=1 minor=0 hdrSize=4 offSize=4
        out.append(nameIndex)
        out.append(topDictIndex)
        out.append(stringIndex)
        out.append(gsubrIndex)
        out.append(charStringsIndex)
        out.append(charset)
        out.append(fdselect)
        out.append(fdArrayIndex)
        for (fd in 0 until numFds) out.append(private(fd, privateOffsets[fd]))
        for (bytes in subrBytes) out.append(bytes)
        return Subset(out.toByteArray(), oldToNew)
    }

    /** FDSelect format 3: ranges of new-gid → FontDict index. */
    private fun buildFdSelect(n: Int, fdOf: (Int) -> Int): ByteArray {
        val ranges = ArrayList<Pair<Int, Int>>()  // (firstGid, fd)
        var prev = -1
        for (g in 0 until n) {
            val fd = fdOf(g)
            if (fd != prev) { ranges.add(g to fd); prev = fd }
        }
        return ByteArrayBuilder(3 + 3 * ranges.size + 2).apply {
            append(3)                       // format
            appendU16BE(ranges.size)
            for ((first, fd) in ranges) { appendU16BE(first); append(fd.toByte()) }
            appendU16BE(n)                  // sentinel
        }.toByteArray()
    }

    /* ─── CFF primitives (Adobe Tech Note 5176) ──────────────────────────── */

    /** A CFF INDEX: count(u16), offSize(u8), offsets, data. Empty → just a 0 count. */
    private fun writeIndex(items: List<ByteArray>): ByteArray {
        if (items.isEmpty()) return byteArrayOf(0, 0)
        val dataSize = items.sumOf { it.size }
        val offSize = when {
            dataSize + 1 < 0x100 -> 1
            dataSize + 1 < 0x10000 -> 2
            dataSize + 1 < 0x1000000 -> 3
            else -> 4
        }
        val out = ByteArrayBuilder(3 + (items.size + 1) * offSize + dataSize)
        out.appendU16BE(items.size)
        out.append(offSize.toByte())
        var off = 1
        writeOffset(out, off, offSize)
        for (it in items) { off += it.size; writeOffset(out, off, offSize) }
        for (it in items) out.append(it)
        return out.toByteArray()
    }

    private fun writeOffset(out: ByteArrayBuilder, value: Int, size: Int) {
        for (i in size - 1 downTo 0) out.append((value ushr (8 * i)).toByte())
    }

    /** A two-byte DICT operator (12 xx) or one-byte operator. */
    private fun op(o: Int): ByteArray =
        if (o >= 0x0C00) byteArrayOf(12, (o and 0xFF).toByte()) else byteArrayOf(o.toByte())

    /** Variable-length DICT integer operand encoding. */
    private fun dictInt(v: Int): ByteArray = when {
        v in -107..107 -> byteArrayOf((v + 139).toByte())
        v in 108..1131 -> { val w = v - 108; byteArrayOf((247 + (w ushr 8)).toByte(), (w and 0xFF).toByte()) }
        v in -1131..-108 -> { val w = -v - 108; byteArrayOf((251 + (w ushr 8)).toByte(), (w and 0xFF).toByte()) }
        v in -32768..32767 -> byteArrayOf(28, (v ushr 8).toByte(), v.toByte())
        else -> dictInt5(v)
    }

    /** The `FontMatrix` entry of a program with [unitsPerEm] units, empty for the 1000 that it stands for by default. */
    internal fun fontMatrix(unitsPerEm: Int): ByteArray {
        if (unitsPerEm == 1000) return ByteArray(0)
        val scale = dictReal(1.0 / unitsPerEm)
        return ByteArrayBuilder(32).apply {
            append(scale); append(dictInt(0)); append(dictInt(0)); append(scale); append(dictInt(0)); append(dictInt(0))
            append(op(0x0C07))
        }.toByteArray()
    }

    private fun dictNumber(v: Double): ByteArray = if (v == v.toInt().toDouble()) dictInt(v.toInt()) else dictReal(v)

    /** DICT real operand: 30, then the number's characters as nibbles, ended by 0xF. */
    private fun dictReal(v: Double): ByteArray {
        val nibbles = ArrayList<Int>()
        val text = v.toString()
        var i = 0
        while (i < text.length) {
            when (val ch = text[i]) {
                in '0'..'9' -> nibbles.add(ch - '0')
                '.' -> nibbles.add(0xA)
                '-' -> nibbles.add(0xE)
                'E', 'e' -> when (text.getOrNull(i + 1)) {
                    '-' -> { nibbles.add(0xC); i++ }
                    '+' -> { nibbles.add(0xB); i++ }
                    else -> nibbles.add(0xB)
                }
            }
            i++
        }
        nibbles.add(0xF)
        if (nibbles.size % 2 == 1) nibbles.add(0xF)
        return ByteArray(1 + nibbles.size / 2) { k ->
            if (k == 0) 30 else ((nibbles[2 * k - 2] shl 4) or nibbles[2 * k - 1]).toByte()
        }
    }

    /** Fixed 5-byte DICT integer (29 + i32). Keeps DICT sizes stable for offset backpatching. */
    private fun dictInt5(v: Int): ByteArray =
        byteArrayOf(29, (v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
}
