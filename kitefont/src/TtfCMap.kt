package io.github.yuroyami.kitefont

/**
 * TrueType / OpenType `cmap` table: character-code → glyph-index lookup.
 *
 * The `cmap` table has multiple subtables for different encodings; we pick the
 * best one (Unicode > Microsoft Unicode > everything else) and route lookups
 * through it. Format 4 (segment-mapping-to-delta) is the workhorse for BMP
 * Unicode; format 12 (segmented coverage) handles supplementary planes;
 * formats 0 and 6 are legacy but still appear in older fonts.
 *
 * Glyph index 0 is the special `.notdef` glyph. We return it for any
 * unmapped codepoint so callers always get something drawable.
 */
@KiteFontEngineApi
public class TtfCMap private constructor(
    private val subtable: Subtable,
    private val variations: VariationSequences? = null,
    /** The (3,0) subtable, by the codes of the font itself, or null when the font has none that reads. */
    private val symbol: Subtable? = null,
    /** The (1,0) subtable, by the codes of Mac OS Roman, or null when the font has none that reads. */
    private val macRoman: Subtable? = null,
    /** True when the font has no Unicode subtable that reads, so that [glyphIdFor] goes through the (3,0) one. */
    public val isSymbol: Boolean = false,
    /** True when the font has only the (1,0) subtable, so that [glyphIdFor] goes through the codes of Mac OS Roman. */
    public val isMacRoman: Boolean = false,
) {
    /** True when the font has no subtable that reads, so that no code has a glyph. */
    public val isEmpty: Boolean get() = subtable === EmptySubtable

    /**
     * The glyph of the one-byte [code] of a symbolic font, or 0. The (3,0) subtable gives it, whose codes can start
     * at 0xF000, 0xF100 or 0xF200, or the (1,0) one in a font without a (3,0) one (ISO 32000-1, 9.6.6.4).
     */
    public fun glyphIdForSymbol(code: Int): Int = if (code !in 0..0xFF) 0 else (symbol ?: macRoman)?.glyphId(code) ?: 0

    /** The glyph of the Mac OS Roman [code] by the (1,0) subtable, or 0 when it has none. */
    public fun glyphIdForMacRoman(code: Int): Int = if (code !in 0..0xFF) 0 else macRoman?.glyphId(code) ?: 0

    /**
     * The glyph that [codePoint] followed by the variation selector [selector] draws, by the
     * font's format 14 subtable (OpenType 1.9, cmap format 14; UTS #37), or 0 when the font does
     * not list the pair, in which case the base character keeps its ordinary glyph. A
     * pair of the default table draws the ordinary glyph.
     */
    public fun variationGlyphIdFor(codePoint: Int, selector: Int): Int {
        val v = variations ?: return 0
        return when (val gid = v.lookup(codePoint, selector)) {
            VariationSequences.DEFAULT -> subtable.glyphId(codePoint)
            VariationSequences.NONE -> 0
            else -> gid
        }
    }

    /** The glyph of the Unicode character [codePoint], or 0. */
    public fun glyphIdFor(codePoint: Int): Int = subtable.glyphId(codePoint)

    internal companion object {
        /** The characters of codes 0x80 to 0xFF. */
        private const val MAC_ROMAN =
            "\u00C4\u00C5\u00C7\u00C9\u00D1\u00D6\u00DC\u00E1\u00E0\u00E2\u00E4\u00E3\u00E5\u00E7\u00E9\u00E8" +
            "\u00EA\u00EB\u00ED\u00EC\u00EE\u00EF\u00F1\u00F3\u00F2\u00F4\u00F6\u00F5\u00FA\u00F9\u00FB\u00FC" +
            "\u2020\u00B0\u00A2\u00A3\u00A7\u2022\u00B6\u00DF\u00AE\u00A9\u2122\u00B4\u00A8\u2260\u00C6\u00D8" +
            "\u221E\u00B1\u2264\u2265\u00A5\u00B5\u2202\u2211\u220F\u03C0\u222B\u00AA\u00BA\u03A9\u00E6\u00F8" +
            "\u00BF\u00A1\u00AC\u221A\u0192\u2248\u2206\u00AB\u00BB\u2026\u00A0\u00C0\u00C3\u00D5\u0152\u0153" +
            "\u2013\u2014\u201C\u201D\u2018\u2019\u00F7\u25CA\u00FF\u0178\u2044\u20AC\u2039\u203A\uFB01\uFB02" +
            "\u2021\u00B7\u201A\u201E\u2030\u00C2\u00CA\u00C1\u00CB\u00C8\u00CD\u00CE\u00CF\u00CC\u00D3\u00D4" +
            "\uF8FF\u00D2\u00DA\u00DB\u00D9\u0131\u02C6\u02DC\u00AF\u02D8\u02D9\u02DA\u00B8\u02DD\u02DB\u02C7"

        /** The character of the Mac OS Roman [code], from 0 to 255. */
        fun macRomanChar(code: Int): Char = if (code < 0x80) code.toChar() else MAC_ROMAN[code - 0x80]

        /** A cmap that maps every code point to `.notdef`: for CID-keyed fonts that ship no `cmap`. */
        fun empty(): TtfCMap = TtfCMap(EmptySubtable)

        fun parse(reader: TtfReader, table: Table): TtfCMap {
            reader.seek(table.offset)
            reader.skip(2)  // version
            val numSubtables = reader.u16()

            // Read encoding records: pick the best one we recognise.
            data class Record(val platform: Int, val encoding: Int, val offset: Int)
            val records = List(numSubtables) {
                val platform = reader.u16()
                val encoding = reader.u16()
                val offset = reader.s32()
                Record(platform, encoding, offset)
            }
            // No usable subtables → an all-.notdef cmap (avoid first() on empty).
            if (records.isEmpty()) return TtfCMap(EmptySubtable)

            // Preference order: Unicode 4 (Unicode full repertoire) → Unicode 3 (BMP) →
            // Microsoft 10 (UCS-4) → Microsoft 1 (UCS-2) → Unicode 0/1/2 → Mac Roman.
            // We try records in this order and FALL BACK to the next one whenever the
            // best-ranked subtable is in a format we can't parse (yields EmptySubtable),
            // so a font whose top choice is format 2/13/14 still resolves via a lesser
            // subtable instead of mapping everything to .notdef.
            // A format 14 subtable maps variation sequences beside the ordinary cmap; it is never
            // the cmap itself. The first one that reads counts.
            val variations = records.asSequence().map { it.offset }.distinct().mapNotNull { offset ->
                val base = table.offset + offset
                orNull { reader.seek(base); base.takeIf { reader.u16() == 14 } }
            }.take(MAX_BROKEN).firstNotNullOfOrNull { base -> orNull { VariationSequences.parse(reader, base) } }
            val ranked = records.filter { rank(it.platform, it.encoding) < UNUSED }.sortedBy { rank(it.platform, it.encoding) }
            // Each place is read once, and a font with this many broken subtables has no more that count.
            val seen = HashMap<Int, Subtable>()
            var broken = 0
            fun read(rec: Record): Subtable = seen.getOrPut(rec.offset) {
                if (broken >= MAX_BROKEN) return EmptySubtable
                val base = table.offset + rec.offset
                // A malformed offset/subtable throws while parsing; treat that like an
                // unsupported subtable and fall through to the next candidate rather
                // than failing the whole cmap.
                try {
                    reader.seek(base)
                    val format = reader.u16()
                    parseSubtable(reader, base, format)
                } catch (_: RuntimeException) {
                    broken++
                    EmptySubtable
                }
            }
            fun firstOf(platform: Int, encoding: Int): Subtable? =
                records.filter { it.platform == platform && it.encoding == encoding }.firstNotNullOfOrNull { rec -> read(rec).takeIf { it !== EmptySubtable } }
            // (3,0) symbol subtables map into the private-use F000..F0FF range; wrap so callers can still pass
            // a bare 0x20..0xFF code. These two also stand beside a Unicode subtable.
            val symbol = firstOf(3, 0)?.let { SymbolSubtable(it) }
            val macRoman = firstOf(1, 0)
            val unicode = ranked.firstNotNullOfOrNull { rec ->
                if (rank(rec.platform, rec.encoding) >= rank(3, 0)) null else read(rec).takeIf { it !== EmptySubtable }
            }
            return TtfCMap(
                unicode ?: symbol ?: macRoman?.let { MacRomanSubtable(it) } ?: EmptySubtable, variations, symbol, macRoman,
                isSymbol = unicode == null && symbol != null,
                isMacRoman = unicode == null && symbol == null && macRoman != null,
            )
        }

        private fun rank(platform: Int, encoding: Int): Int = when (platform to encoding) {
            3 to 10 -> 0
            0 to 4 -> 1
            0 to 6 -> 2
            3 to 1 -> 3
            0 to 3 -> 4
            0 to 2 -> 5
            0 to 1 -> 6
            0 to 0 -> 7
            3 to 0 -> 8
            1 to 0 -> 9
            // The codes of the others, such as (3,2) for Shift JIS, are no Unicode.
            else -> UNUSED
        }

        private const val UNUSED = 10

        /** Limits the work of damaged fonts. */
        private const val MAX_BROKEN = 32

        private fun parseSubtable(reader: TtfReader, base: Int, format: Int): Subtable = when (format) {
            0 -> parseFormat0(reader)
            2 -> parseFormat2(reader, base)
            4 -> parseFormat4(reader, base)
            6 -> parseFormat6(reader)
            12 -> parseFormat12(reader, base)
            13 -> parseFormat13(reader, base)
            // Format 14 maps (base, selector) pairs, not a bare code point, so it is read apart
            // as [VariationSequences] and never stands for the cmap itself.
            else -> EmptySubtable
        }

        /** Format 0: byte-to-glyph 256-entry table. Trivial. */
        private fun parseFormat0(reader: TtfReader): Subtable {
            reader.skip(4)  // length + language
            val mapping = IntArray(256) { reader.u8() }
            return Format0Subtable(mapping)
        }

        /**
         * Format 2: high-byte mapping through table, the classic CJK encoding
         * (Shift-JIS, Big5, etc.). A 256-entry subHeaderKeys array routes each
         * lead byte either to single-byte handling (key 0) or to one of several
         * subHeaders covering a range of trailing bytes.
         */
        private fun parseFormat2(reader: TtfReader, base: Int): Subtable {
            reader.skip(2)  // length
            reader.skip(2)  // language
            // subHeaderKeys[256]: each is (subHeader index * 8).
            val keys = IntArray(256) { reader.u16() / 8 }
            var maxSub = 0
            for (k in keys) if (k > maxSub) maxSub = k
            val subHeaderCount = maxSub + 1
            // Each subHeader: firstCode(2) entryCount(2) idDelta(2) idRangeOffset(2).
            // idRangeOffset is relative to its own position; capture where the
            // subHeader array starts so we can compute glyphIndexArray positions.
            val subHeaderArrayLocal = reader.pos() - base
            val firstCode = IntArray(subHeaderCount)
            val entryCount = IntArray(subHeaderCount)
            val idDelta = IntArray(subHeaderCount)
            val idRangeOffset = IntArray(subHeaderCount)
            // Local offset of each subHeader's idRangeOffset field.
            val rangeOffLocal = IntArray(subHeaderCount)
            for (i in 0 until subHeaderCount) {
                firstCode[i] = reader.u16()
                entryCount[i] = reader.u16()
                idDelta[i] = reader.s16()
                rangeOffLocal[i] = reader.pos() - base
                idRangeOffset[i] = reader.u16()
            }
            // The glyphIndexArray fills the rest of the subtable; snapshot the whole
            // thing from base so lookups index an immutable copy.
            reader.seek(base + subHeaderArrayLocal + subHeaderCount * 8)
            // Determine subtable end: scan to the furthest glyphIndexArray entry any
            // subHeader can reach, then slice from base. Being generous is safe.
            var end = base + subHeaderArrayLocal + subHeaderCount * 8
            for (i in 0 until subHeaderCount) {
                if (idRangeOffset[i] != 0) {
                    val last = base + rangeOffLocal[i] + idRangeOffset[i] +
                        (entryCount[i]) * 2
                    if (last > end) end = last
                }
            }
            val subLen = (end - base).coerceIn(0, reader.bytes.size - base)
            val data = reader.slice(base, subLen)
            return Format2Subtable(keys, firstCode, entryCount, idDelta, idRangeOffset, rangeOffLocal, data)
        }

        /**
         * Format 4: segment mapping to delta values. The BMP workhorse used by
         * most Western fonts. Segments are sorted by endCount; binary search
         * within. Per-segment, glyph IDs are computed via either an idDelta
         * (simple offset) or an idRangeOffset (table lookup).
         */
        private fun parseFormat4(reader: TtfReader, base: Int): Subtable {
            // Caller already consumed the 2-byte `format`; layout from here is
            // length(2) language(2) segCountX2(2) searchRange(2) entrySelector(2)
            // rangeShift(2) endCount[segCount] reservedPad(2) startCount[] idDelta[]
            // idRangeOffset[] glyphIdArray[].
            val length = reader.u16()
            reader.skip(2)  // language
            val segCountX2 = reader.u16()
            val segCount = segCountX2 / 2
            reader.skip(6)  // searchRange + entrySelector + rangeShift

            val endCount = IntArray(segCount) { reader.u16() }
            reader.skip(2)  // reservedPad
            val startCount = IntArray(segCount) { reader.u16() }
            val idDelta = IntArray(segCount) { reader.s16() }
            // idRangeOffset is special: its value is an offset from the field's
            // own location into the glyphIdArray that follows it. We record the
            // in-subtable position of each idRangeOffset entry, then snapshot the
            // whole subtable's bytes so lookups index into an immutable copy rather
            // than seeking the shared reader (which made lookups non-reentrant).
            val rangeOffsetLocal = reader.pos() - base
            val idRangeOffset = IntArray(segCount) { reader.u16() }
            val rawLen = if (length in 1..0xFFFF) length else (reader.pos() - base)
            val subLen = rawLen.coerceIn(0, reader.bytes.size - base)
            val data = reader.slice(base, subLen)
            return Format4Subtable(endCount, startCount, idDelta, idRangeOffset, data, rangeOffsetLocal)
        }

        /** Format 6: trimmed byte-to-glyph table. Linear range of codes. */
        private fun parseFormat6(reader: TtfReader): Subtable {
            reader.skip(4)  // length + language
            val firstCode = reader.u16()
            val entryCount = reader.u16()
            val mapping = IntArray(entryCount) { reader.u16() }
            return Format6Subtable(firstCode, mapping)
        }

        /** Format 12: segmented coverage (32-bit codepoints, supplementary planes). */
        /**
         * A format 12 or 13 subtable holds [numGroups] records of 12 bytes after its 16-byte header,
         * within its own [length] and within the font. Three arrays were sized by the count before a
         * record was read, so a 16-byte subtable that claimed 100 million groups asked for 1.2 GB,
         * and the OutOfMemoryError was no RuntimeException to skip the subtable by.
         */
        private fun checkGroups(reader: TtfReader, numGroups: Int, length: Long) {
            val room = minOf(length - 16, (reader.size - reader.pos()).toLong())
            if (numGroups < 0 || numGroups.toLong() * 12 > room) {
                throw FontFormatException("cmap: $numGroups groups in $room bytes")
            }
        }

        private fun parseFormat12(reader: TtfReader, base: Int): Subtable {
            reader.skip(2)  // reserved
            val length = reader.u32()
            reader.skip(4)  // language
            val numGroups = reader.s32()
            checkGroups(reader, numGroups, length)
            val starts = IntArray(numGroups)
            val ends = IntArray(numGroups)
            val startGlyphs = IntArray(numGroups)
            for (i in 0 until numGroups) {
                starts[i] = reader.s32()
                ends[i] = reader.s32()
                startGlyphs[i] = reader.s32()
            }
            // Silence "unused" warning on `base`.
            if (base < 0) error("unreachable")
            return Format12Subtable(starts, ends, startGlyphs)
        }

        /**
         * Format 13: many-to-one range mappings. Same on-disk layout as format 12,
         * but every code point in a group maps to the SINGLE glyph in `glyphId`
         * (not an incrementing range). Used for things like the "last resort" font
         * where a whole block points at one placeholder glyph.
         */
        private fun parseFormat13(reader: TtfReader, base: Int): Subtable {
            reader.skip(2)  // reserved
            val length = reader.u32()
            reader.skip(4)  // language
            val numGroups = reader.s32()
            checkGroups(reader, numGroups, length)
            val starts = IntArray(numGroups)
            val ends = IntArray(numGroups)
            val glyphs = IntArray(numGroups)
            for (i in 0 until numGroups) {
                starts[i] = reader.s32()
                ends[i] = reader.s32()
                glyphs[i] = reader.s32()
            }
            if (base < 0) error("unreachable")
            return Format13Subtable(starts, ends, glyphs)
        }
    }

    /* ─── Subtable implementations ───────────────────────────────────────── */

    private interface Subtable {
        fun glyphId(codePoint: Int): Int
    }

    private object EmptySubtable : Subtable {
        override fun glyphId(codePoint: Int): Int = 0
    }

    private class Format0Subtable(private val mapping: IntArray) : Subtable {
        override fun glyphId(codePoint: Int): Int =
            if (codePoint in 0..255) mapping[codePoint] else 0
    }

    private class Format4Subtable(
        private val endCount: IntArray,
        private val startCount: IntArray,
        private val idDelta: IntArray,
        private val idRangeOffset: IntArray,
        // Immutable snapshot of the whole format-4 subtable, so glyphId() reads the
        // glyphIdArray without mutating any shared reader (lookups are reentrant).
        private val data: ByteArray,
        // Local offset (within [data]) of idRangeOffset[0].
        private val rangeOffsetLocal: Int,
    ) : Subtable {
        override fun glyphId(codePoint: Int): Int {
            if (codePoint < 0 || codePoint > 0xFFFF) return 0
            if (endCount.isEmpty()) return 0
            // Binary search for the smallest endCount[i] >= codePoint.
            var lo = 0; var hi = endCount.size - 1
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (endCount[mid] < codePoint) lo = mid + 1 else hi = mid
            }
            val i = lo
            // A font without the closing 0xFFFF segment ends the search on a segment below the character.
            if (codePoint !in startCount[i]..endCount[i]) return 0
            return if (idRangeOffset[i] == 0) {
                ((codePoint + idDelta[i]) and 0xFFFF)
            } else {
                // The spec defines the offset arithmetic relative to the
                // idRangeOffset field's own location. Translating that to a
                // local index into our snapshot:
                //   byteOffset = rangeOffsetLocal + 2*i + idRangeOffset[i]
                //                + 2*(c - startCount[i])
                val byteOffset = rangeOffsetLocal + 2 * i + idRangeOffset[i] +
                    2 * (codePoint - startCount[i])
                if (byteOffset < 0 || byteOffset + 2 > data.size) return 0
                val raw = ((data[byteOffset].toInt() and 0xFF) shl 8) or
                    (data[byteOffset + 1].toInt() and 0xFF)
                if (raw == 0) 0 else (raw + idDelta[i]) and 0xFFFF
            }
        }
    }

    private class Format6Subtable(
        private val firstCode: Int,
        private val mapping: IntArray,
    ) : Subtable {
        override fun glyphId(codePoint: Int): Int {
            val idx = codePoint - firstCode
            return if (idx in mapping.indices) mapping[idx] else 0
        }
    }

    /**
     * Format 2: high-byte mapping through table (CJK). A code point is treated as
     * up to two bytes: the high byte selects a subHeader (via [keys]); single-byte
     * codes use subHeader 0. Within a subHeader, the low byte indexes a run of
     * [entryCount] glyphIndexArray entries starting at [idRangeOffset].
     */
    private class Format2Subtable(
        private val keys: IntArray,
        private val firstCode: IntArray,
        private val entryCount: IntArray,
        private val idDelta: IntArray,
        private val idRangeOffset: IntArray,
        private val rangeOffLocal: IntArray,
        private val data: ByteArray,
    ) : Subtable {
        private fun u16(p: Int): Int =
            if (p < 0 || p + 2 > data.size) 0
            else ((data[p].toInt() and 0xFF) shl 8) or (data[p + 1].toInt() and 0xFF)

        override fun glyphId(codePoint: Int): Int {
            if (codePoint < 0 || codePoint > 0xFFFF) return 0
            val high = (codePoint ushr 8) and 0xFF
            val low = codePoint and 0xFF
            // Single-byte code (high == 0 selects subHeader 0). For a two-byte code
            // the high byte selects the subHeader; the low byte is the entry.
            val sub: Int
            val entryByte: Int
            if (high == 0 && keys[0] == 0) {
                sub = 0
                entryByte = low
            } else {
                sub = keys.getOrElse(high) { 0 }
                entryByte = low
            }
            if (sub < 0 || sub >= firstCode.size) return 0
            val idx = entryByte - firstCode[sub]
            if (idx < 0 || idx >= entryCount[sub]) return 0
            if (idRangeOffset[sub] == 0) return 0
            val p = rangeOffLocal[sub] + idRangeOffset[sub] + idx * 2
            val raw = u16(p)
            return if (raw == 0) 0 else (raw + idDelta[sub]) and 0xFFFF
        }
    }

    private class Format12Subtable(
        private val starts: IntArray,
        private val ends: IntArray,
        private val startGlyphs: IntArray,
    ) : Subtable {
        override fun glyphId(codePoint: Int): Int {
            var lo = 0; var hi = ends.size - 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                when {
                    codePoint > ends[mid] -> lo = mid + 1
                    codePoint < starts[mid] -> hi = mid - 1
                    else -> return startGlyphs[mid] + (codePoint - starts[mid])
                }
            }
            return 0
        }
    }

    /**
     * Format 13: many-to-one. Same group layout as format 12 but every code point
     * in a group maps to the same [glyphs] value (no per-code increment).
     */
    private class Format13Subtable(
        private val starts: IntArray,
        private val ends: IntArray,
        private val glyphs: IntArray,
    ) : Subtable {
        override fun glyphId(codePoint: Int): Int {
            var lo = 0; var hi = ends.size - 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                when {
                    codePoint > ends[mid] -> lo = mid + 1
                    codePoint < starts[mid] -> hi = mid - 1
                    else -> return glyphs[mid]
                }
            }
            return 0
        }
    }

    /** A subtable keyed by the codes of Mac OS Roman, which looks up the code of a Unicode character. */
    private class MacRomanSubtable(private val codes: Subtable) : Subtable {
        override fun glyphId(codePoint: Int): Int {
            if (codePoint < 0x80) return codes.glyphId(codePoint)
            val at = if (codePoint > 0xFFFF) -1 else MAC_ROMAN.indexOf(codePoint.toChar())
            return if (at < 0) 0 else codes.glyphId(0x80 + at)
        }
    }

    /**
     * Wraps a (3,0) "symbol" subtable. Symbol fonts map their glyphs into the
     * Unicode private-use range F000..F0FF, so a bare code such as 0x41 ('A') or
     * 0x20 (space) won't resolve directly. We first try the code as-is (in case
     * the caller already passed an F0xx code), then retry a code in the 0x00..0xFF
     * range with 0xF000, 0xF100 and 0xF200 added.
     */
    private class SymbolSubtable(private val inner: Subtable) : Subtable {
        override fun glyphId(codePoint: Int): Int {
            val direct = inner.glyphId(codePoint)
            if (direct != 0) return direct
            if (codePoint !in 0x00..0xFF) return 0
            for (range in 0xF000..0xF200 step 0x100) inner.glyphId(range or codePoint).let { if (it != 0) return it }
            return 0
        }
    }
}

/**
 * A cmap format 14 subtable (OpenType 1.9): for each variation selector, the bases whose
 * sequence draws the ordinary glyph (the default table) and those that map to a glyph of their own.
 */
internal class VariationSequences private constructor(
    private val defaults: Map<Int, IntArray>,
    private val glyphs: Map<Int, Map<Int, Int>>,
) {
    /** The glyph of the pair, [DEFAULT] for the ordinary one, or [NONE] when the font does not list it. */
    fun lookup(codePoint: Int, selector: Int): Int {
        glyphs[selector]?.get(codePoint)?.let { return it }
        val ranges = defaults[selector] ?: return NONE
        // Pairs of start and last code point, in order.
        var lo = 0
        var hi = ranges.size / 2 - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            when {
                codePoint < ranges[2 * mid] -> hi = mid - 1
                codePoint > ranges[2 * mid + 1] -> lo = mid + 1
                else -> return DEFAULT
            }
        }
        return NONE
    }

    companion object {
        const val DEFAULT = -1
        const val NONE = -2

        /** The records of each selector are bounded by the subtable's length, so a damaged count cannot run away. */
        fun parse(reader: TtfReader, base: Int): VariationSequences {
            reader.seek(base + 2)
            val length = reader.u32()
            val count = reader.u32()
            require(count >= 0 && count * 11 <= length) { "format 14: $count selector records in $length bytes" }
            fun u24(): Int = (reader.u8() shl 16) or (reader.u8() shl 8) or reader.u8()
            val defaults = HashMap<Int, IntArray>()
            val glyphs = HashMap<Int, Map<Int, Int>>()
            // Selectors can share a table, which is read once. Other tables do not overlap, so
            // together they are no longer than the subtable.
            val rangesAt = HashMap<Long, IntArray>()
            val mappingsAt = HashMap<Long, Map<Int, Int>>()
            var room = minOf(length, (reader.size - base).toLong())
            fun entries(size: Int): Int {
                val n = reader.u32()
                require(n * size <= minOf(room, (reader.size - reader.pos()).toLong())) { "format 14: $n entries" }
                room -= n * size
                return n.toInt()
            }
            for (i in 0 until count.toInt()) {
                reader.seek(base + 10 + i * 11)
                val selector = u24()
                val defaultOffset = reader.u32()
                val nonDefaultOffset = reader.u32()
                if (defaultOffset in 1 until length) defaults[selector] = rangesAt.getOrPut(defaultOffset) {
                    reader.seek(base + defaultOffset.toInt())
                    val ranges = IntArray(entries(4) * 2)
                    for (r in ranges.indices step 2) {
                        ranges[r] = u24()
                        ranges[r + 1] = ranges[r] + reader.u8()
                    }
                    ranges
                }
                if (nonDefaultOffset in 1 until length) glyphs[selector] = mappingsAt.getOrPut(nonDefaultOffset) {
                    reader.seek(base + nonDefaultOffset.toInt())
                    val n = entries(5)
                    val map = HashMap<Int, Int>()
                    repeat(n) {
                        val cp = u24()
                        map[cp] = reader.u16()
                    }
                    map
                }
            }
            return VariationSequences(defaults, glyphs)
        }
    }
}
