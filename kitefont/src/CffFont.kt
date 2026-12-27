package io.github.yuroyami.kitefont

import io.github.yuroyami.kitecanvas.vector.KiteMatrix
import io.github.yuroyami.kitecanvas.vector.KitePath
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A CFF program (Compact Font Format, Adobe Technical Note 5176), or a CFF2 program at its default
 * instance. It holds the outlines of an OpenType font that has no `glyf` table.
 *
 * It reads simple and CID-keyed programs, all charsets, subroutines and font matrices. The
 * outlines come from [CharstringInterpreter], which skips hints.
 */
@KiteFontEngineApi
public class CffFont private constructor(
    /** The PostScript name of the program. */
    public val name: String,
    /** The charstring of each glyph, by glyph ID. */
    internal val charStrings: CffIndex,
    /** Global subroutines, indexable with the Type 2 subr-bias adjustment. */
    internal val globalSubrs: CffIndex,
    /** Local subroutines per FontDict (just one for non-CID fonts). */
    internal val localSubrsPerFd: List<CffIndex>,
    /** FDSelect[gid] = font-dict index. Empty for non-CID fonts (always index 0). */
    internal val fdSelect: IntArray,
    /** The name of each glyph. Empty for a CID-keyed or a CFF2 program, which has no names. */
    public val glyphNames: List<String?>,
    /** The glyph of each glyph name. */
    private val nameToGid: Map<String, Int>,
    /** Default char width in design units (from Private DICT, defaultWidthX). */
    internal val defaultWidthX: Double,
    /** Nominal width offset (from Private DICT, nominalWidthX). */
    internal val nominalWidthX: Double,
    /** True when the font uses CFF CIDFont operators (ROS / FDArray / FDSelect). */
    public val isCidKeyed: Boolean,
    /** Per-FontDict private data (one entry for a non-CID font). The subsetter re-emits it. */
    internal val fdPrivates: List<FdPrivate>,
    /** True for a CFF2 program (OpenType 1.8), whose charstrings run at the default instance. */
    public val isCff2: Boolean = false,
    /** For CFF2: the number of regions of each item variation data, which `blend` reads. */
    private val regionCounts: IntArray = IntArray(0),
    /** For CFF2: the `vsindex` of each FontDict's Private DICT, the default for its charstrings. */
    private val fdVsindex: IntArray = IntArray(0),
    /** The font units in an em: those of the OpenType font around the program, or its own. */
    public val unitsPerEm: Int = 1000,
    /** Per FontDict, of which a program with glyph names has one: the map from its units to [unitsPerEm], or null where they are the same. */
    internal val unitMatrices: List<KiteMatrix?> = emptyList(),
    /**
     * The glyph name of each code from 0 to 255 in the encoding of the program itself, null for a code without one. Null
     * for a CID-keyed or a CFF2 program, for the predefined Expert encoding, and for a damaged one.
     */
    public val builtInEncoding: List<String?>? = null,
    /** The CIDs of a CID-keyed program in rising order, each once, and the first glyph of each. */
    private val charsetCids: IntArray = IntArray(0),
    private val charsetGids: IntArray = IntArray(0),
    /** The size in bytes of the program, which this font keeps. */
    public val programBytes: Int,
) {

    /** The bits of a Private DICT the subsetter re-emits (hints are dropped). */
    internal class FdPrivate(val defaultWidthX: Double, val nominalWidthX: Double)

    public val numGlyphs: Int get() = charStrings.size

    private val outlines = BoundedCache<Int, KitePath> { it.segments.size }

    /** The outline of [glyphId] in [unitsPerEm] units an em, or null for a glyph that draws nothing or is broken. */
    public fun outline(glyphId: Int): KitePath? {
        if (glyphId !in charStrings.indices) return null
        return outlines.getOrMake(glyphId) {
            programOutline(glyphId)?.let { p -> unitMatrices.getOrNull(fdOf(glyphId))?.let { p.mappedBy(it) } ?: p }
        }
    }

    /**
     * Whether glyph [glyphId] is built from a base and an accent by the `seac` form of `endchar`
     * (Adobe Technical Note 5177, Appendix C), which finds them by glyph name, so a CID-keyed copy
     * of the charstring draws nothing.
     */
    internal fun composedBySeac(glyphId: Int): Boolean {
        if (isCff2 || glyphId !in charStrings.indices || charStrings.isEmpty(glyphId)) return false
        var found = false
        orNull { interpreter(glyphId) { _, _, _, _, _ -> found = true }.interpret() }
        return found
    }

    /**
     * The `seac` form of `endchar` (Adobe Technical Note 5177, Appendix C): the base glyph at the
     * origin and the accent moved by ([adx], [ady]), each named by its StandardEncoding code and
     * found through the charset. The parts draw without a `seac` of their own, so a glyph that names
     * itself ends.
     */
    private fun seac(baseCode: Int, accentCode: Int, adx: Double, ady: Double, into: KitePath.Builder) {
        fun part(code: Int): KitePath? {
            val name = Encodings.standardEncoding.getOrNull(code and 0xFF) ?: return null
            val gid = glyphIdForName(name).takeIf { it > 0 && it < charStrings.size } ?: return null
            return orNull { interpreter(gid).interpret() }
        }
        part(baseCode)?.let { appendPath(into, it, 0.0, 0.0) }
        part(accentCode)?.let { appendPath(into, it, adx, ady) }
    }

    private fun appendPath(into: KitePath.Builder, path: KitePath, dx: Double, dy: Double) {
        for (seg in path.segments) when (seg) {
            is KitePath.Segment.MoveTo -> into.moveTo(seg.x + dx, seg.y + dy)
            is KitePath.Segment.LineTo -> into.lineTo(seg.x + dx, seg.y + dy)
            is KitePath.Segment.CurveTo -> into.curveTo(seg.x1 + dx, seg.y1 + dy, seg.x2 + dx, seg.y2 + dy, seg.x3 + dx, seg.y3 + dy)
            is KitePath.Segment.QuadTo -> into.quadTo(seg.x1 + dx, seg.y1 + dy, seg.x2 + dx, seg.y2 + dy)
            KitePath.Segment.Close -> into.close()
            else -> {}
        }
    }

    internal fun fdOf(glyphId: Int): Int = if (fdSelect.isNotEmpty()) fdSelect.getOrElse(glyphId) { 0 } else 0

    private fun interpreter(
        glyphId: Int,
        seacRenderer: ((Int, Int, Double, Double, KitePath.Builder) -> Unit)? = null,
    ): CharstringInterpreter {
        val fd = fdOf(glyphId)
        val widths = fdPrivates.getOrNull(fd)
        return CharstringInterpreter(
            charStrings.bytes, localSubrsPerFd.getOrNull(fd) ?: CffIndex.EMPTY, globalSubrs,
            widths?.defaultWidthX ?: defaultWidthX, widths?.nominalWidthX ?: nominalWidthX,
            seacRenderer = seacRenderer,
            cff2 = isCff2,
            regionCount = { regionCounts.getOrElse(it) { 0 } },
            vsindex = fdVsindex.getOrElse(fd) { 0 },
            start = charStrings.start(glyphId),
            end = charStrings.end(glyphId),
        )
    }

    /** The outline before the font matrix, in the units of the glyph's own FontDict, or null for a glyph that draws nothing or is broken. */
    public fun programOutline(glyphId: Int): KitePath? {
        if (glyphId !in charStrings.indices || charStrings.isEmpty(glyphId)) return null
        return orNull { interpreter(glyphId, ::seac).interpret() }?.takeUnless { it.isEmpty() }
    }

    /** The width that the charstring of [glyphId] gives, in the units of its FontDict. CFF2 has none. */
    public fun programAdvance(glyphId: Int): Double? {
        if (isCff2 || glyphId !in charStrings.indices || charStrings.isEmpty(glyphId)) return null
        return orNull { interpreter(glyphId).also { it.interpret() }.advanceWidth }
    }

    /** [programAdvance] in [unitsPerEm] units an em, like [outline]. It can differ from the advance in a font file around the program. */
    public fun advance(glyphId: Int): Double? = programAdvance(glyphId)?.let { it * (unitMatrices.getOrNull(fdOf(glyphId))?.a ?: 1.0) }

    /** Glyph id for a PostScript glyph name; -1 if unknown. The first glyph counts when two have the name. */
    public fun glyphIdForName(name: String): Int = nameToGid[name] ?: -1

    /**
     * The glyph that draws [cid] in a CIDFont of a PDF file, or -1 when the program has none. A CID-keyed program finds it
     * in its charset. In any other program, the CID is the glyph id (ISO 32000-1, 9.7.4.2).
     */
    public fun glyphIdForCid(cid: Int): Int {
        if (cid == 0) return 0
        if (charsetCids.isEmpty()) return if (cid in charStrings.indices) cid else -1
        var lo = 0
        var hi = charsetCids.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (cid < charsetCids[mid]) hi = mid - 1 else if (cid > charsetCids[mid]) lo = mid + 1 else return charsetGids[mid]
        }
        return -1
    }

    public companion object {

        /**
         * Reads a bare CFF program, such as the content of a `CFF ` table. The font keeps [bytes], so do not change
         * the array afterwards.
         *
         * @throws FontFormatException when [bytes] are no CFF program.
         */
        @Throws(FontFormatException::class)
        public fun parse(bytes: ByteArray): CffFont = parse(bytes, unitsPerEm = null)

        /**
         * Parse a CFF program whose units per em default to [unitsPerEm] when its Top DICT
         * has no `FontMatrix`. A bare program has 1000. The `CFF ` table of an OpenType font
         * takes the `head` value, as FreeType does.
         *
         * @throws FontFormatException when [bytes] are no CFF program.
         */
        @Throws(FontFormatException::class)
        public fun parse(bytes: ByteArray, unitsPerEm: Int?): CffFont = parse(TtfReader(bytes), unitsPerEm)

        /** [parse] for the program that [reader] reads, such as a table inside a font file. */
        @Throws(FontFormatException::class)
        internal fun parse(reader: TtfReader, unitsPerEm: Int?): CffFont = try {
            parseProgram(reader, unitsPerEm)
        } catch (e: FontFormatException) {
            throw e
        } catch (e: RuntimeException) {
            throw FontFormatException("CFF: damaged program (${e.message})")
        }

        /** [own], the units of the OpenType font, or those that the first matrix gives, or 1000. */
        private fun unitsOf(own: Int?, matrices: List<KiteMatrix?>): Int =
            own ?: matrices.firstNotNullOfOrNull { it }?.let { (1.0 / it.a) }?.takeIf { it in 16.0..16384.0 }?.roundToInt() ?: 1000

        private fun parseProgram(reader: TtfReader, unitsPerEm: Int?): CffFont {
            // ── Header ────────────────────────────────────────────────────
            val major = reader.u8()
            reader.u8()  // minor
            val hdrSize = reader.u8()
            reader.u8()  // offSize
            if (major == 2) return parseCff2(reader, unitsPerEm)
            if (major != 1) throw FontFormatException("CFF: unsupported major version $major")
            reader.seek(hdrSize)

            val nameIndex = readIndex(reader)
            val name = nameIndex.firstOrNull()?.decodeToString() ?: "Unnamed"
            val topDictIndex = readIndex(reader)
            val stringIndex = readIndex(reader)
            val globalSubrs = readIndex(reader)

            val topDict = parseDict(topDictIndex.firstOrNull() ?: throw FontFormatException("CFF: no Top DICT"))

            // Strings: SIDs 0..390 are the standard strings table (built-in);
            // SIDs 391+ index into our parsed stringIndex.
            // Many glyphs can name one string, which decodes once.
            val decoded = arrayOfNulls<String>(stringIndex.size)
            val stringResolver: (Int) -> String? = { sid ->
                when {
                    sid < 0 -> null
                    sid < STANDARD_STRINGS.size -> STANDARD_STRINGS[sid]
                    sid - STANDARD_STRINGS.size < stringIndex.size -> (sid - STANDARD_STRINGS.size).let { i ->
                        decoded[i] ?: stringIndex[i].decodeToString().also { decoded[i] = it }
                    }
                    else -> null
                }
            }

            // CharStrings INDEX: offset is in /CharStrings (operator 17).
            val csOffset = (topDict[17]?.firstOrNull() as? Double)?.toInt()
                ?: throw FontFormatException("CFF: missing /CharStrings offset")
            reader.seek(csOffset)
            val charStringsIndex = readIndex(reader)
            val numGlyphs = charStringsIndex.size
            if (numGlyphs == 0) throw FontFormatException("CFF: no glyphs")

            // Charsets: glyph 0 = .notdef. For non-CID, charset[gid] = SID (glyph name).
            // For CID, charset[gid] = CID.
            val isCidKeyed = topDict.containsKey(0x0C1E) || topDict.containsKey(0x0C22)
            val charsetOffset = (topDict[15]?.firstOrNull() as? Double)?.toInt() ?: 0
            val glyphNames = Array<String?>(numGlyphs) { null }
            val nameToGid = HashMap<String, Int>()
            val namedSids = HashSet<Int>()
            fun name(gid: Int, sid: Int) {
                val glyphName = stringResolver(sid) ?: return
                glyphNames[gid] = glyphName
                // The first glyph of a name counts. Each SID is looked up once.
                if (namedSids.add(sid) && glyphName !in nameToGid) nameToGid[glyphName] = gid
            }
            if (!isCidKeyed) name(0, 0)
            var charsetCids = IntArray(0)
            var charsetGids = IntArray(0)
            if (charsetOffset > 2) {
                reader.seek(charsetOffset)
                val format = reader.u8()
                val sids = readCharset(reader, format, numGlyphs - 1)
                for ((i, sid) in sids.withIndex()) {
                    val gid = i + 1
                    if (!isCidKeyed) name(gid, sid)
                }
                if (isCidKeyed) {
                    // Glyphs sorted by CID. When two glyphs share a CID, the first one counts, as in FreeType.
                    val pairs = LongArray(sids.size + 1) { if (it == 0) 0L else (sids[it - 1].toLong() shl 32) or it.toLong() }
                    pairs.sort()
                    val first = pairs.indices.filter { it == 0 || pairs[it] ushr 32 != pairs[it - 1] ushr 32 }
                    charsetCids = IntArray(first.size) { (pairs[first[it]] ushr 32).toInt() }
                    charsetGids = IntArray(first.size) { pairs[first[it]].toInt() }
                }
            } else if (!isCidKeyed) {
                // Predefined charsets: 0 = ISOAdobe, 1 = Expert, 2 = ExpertSubset, each in its own order.
                val table = predefinedCharset(charsetOffset)
                for (gid in 1 until numGlyphs) {
                    val sid = table.getOrNull(gid - 1) ?: continue
                    name(gid, sid)
                }
            }
            val encodingOffset = (topDict[16]?.firstOrNull() as? Double)?.toInt() ?: 0
            val builtInEncoding = if (isCidKeyed) null else {
                orNull { readEncoding(reader, encodingOffset, glyphNames, stringResolver) }
            }
            // ── Private DICT + Local Subrs (per FontDict for CID-keyed) ───
            val priv = parsePrivateAndFdData(reader, topDict, isCidKeyed, numGlyphs)

            // A FontDict matrix applies first, then the Top DICT matrix, and a FontDict
            // without one takes the Top DICT's, as FreeType and pdf.js combine them.
            // Only an explicit Top DICT matrix multiplies a FontDict matrix.
            val explicitTop = fontMatrixOf(topDict[0x0C07]?.filterIsInstance<Double>())
            val topMatrix = explicitTop ?: if (unitsPerEm == null || unitsPerEm == 1000 || unitsPerEm <= 0) null else {
                KiteMatrix(1.0 / unitsPerEm, 0.0, 0.0, 1.0 / unitsPerEm, 0.0, 0.0)
            }
            val fontMatrices = if (isCidKeyed && priv.fdMatrices.isNotEmpty()) {
                priv.fdMatrices.map { fd -> if (fd == null) topMatrix else explicitTop?.concat(fd) ?: fd }
            } else {
                listOf(topMatrix)
            }
            val units = unitsOf(unitsPerEm, fontMatrices)
            // In a font file, the head table tells the scale, and the matrix of a program with glyph names only its shape, as in FreeType.
            val matrices = if (isCidKeyed || unitsPerEm == null) fontMatrices else fontMatrices.map { m ->
                m?.takeIf { it.d != 0.0 }?.let { (1.0 / (abs(it.d) * units)).let { s -> fontMatrixOf(listOf(it.a * s, it.b * s, it.c * s, it.d * s, it.e * s, it.f * s)) } }
            }

            return CffFont(
                name = name,
                charStrings = charStringsIndex,
                globalSubrs = globalSubrs,
                localSubrsPerFd = priv.localSubrsPerFd,
                fdSelect = priv.fdSelect,
                glyphNames = if (isCidKeyed) emptyList() else glyphNames.asList(),
                nameToGid = nameToGid,
                defaultWidthX = priv.defaultWidthX,
                nominalWidthX = priv.nominalWidthX,
                isCidKeyed = isCidKeyed,
                fdPrivates = priv.fdPrivates,
                unitsPerEm = units,
                unitMatrices = matrices.map { unitMatrix(it, units) },
                builtInEncoding = builtInEncoding,
                charsetCids = charsetCids,
                charsetGids = charsetGids,
                programBytes = reader.size,
            )
        }

        /**
         * The Encoding at [offset], operator 16 of the Top DICT (Adobe Technical Note 5176, 12): 0 is
         * StandardEncoding, and 1, the Expert encoding, gives null. Format 0 lists one code for each glyph, format 1
         * lists ranges of codes, and the high bit of the format adds more codes, each with the name of its glyph.
         */
        private fun readEncoding(reader: TtfReader, offset: Int, glyphNames: Array<String?>, nameOf: (Int) -> String?): List<String?>? {
            if (offset == 0) return Encodings.standardEncoding.asList()
            if (offset == 1) return null
            reader.seek(offset)
            val format = reader.u8()
            val out = arrayOfNulls<String>(256)
            when (format and 0x7F) {
                0 -> for (gid in 1..reader.u8()) out[reader.u8()] = glyphNames.getOrNull(gid)
                1 -> {
                    var gid = 1
                    repeat(reader.u8()) {
                        val first = reader.u8()
                        for (code in first..first + reader.u8()) {
                            if (code < 256) out[code] = glyphNames.getOrNull(gid)
                            gid++
                        }
                    }
                }
                else -> return null
            }
            if (format and 0x80 != 0) repeat(reader.u8()) {
                val code = reader.u8()
                out[code] = nameOf(reader.u16())
            }
            return out.asList()
        }

        /**
         * A CFF2 program, the `CFF2` table of an OpenType 1.8 font. Its Top DICT sits
         * right after the header instead of in an INDEX, an INDEX counts in 32 bits, there
         * is no name, string or charset data, and every glyph has a FontDict. The
         * charstrings run at the default instance, so a `blend` keeps its default values
         * and needs only the region count of each item variation data.
         */
        private fun parseCff2(reader: TtfReader, unitsPerEm: Int?): CffFont {
            reader.seek(2)
            val hdrSize = reader.u8()
            val topDictLength = reader.u16()
            val topDict = parseDict(reader.slice(hdrSize, topDictLength))
            reader.seek(hdrSize + topDictLength)
            val globalSubrs = readIndex(reader, cff2 = true)

            val csOffset = (topDict[17]?.firstOrNull() as? Double)?.toInt()
                ?: throw FontFormatException("CFF2: missing /CharStrings offset")
            reader.seek(csOffset)
            val charStrings = readIndex(reader, cff2 = true)
            val numGlyphs = charStrings.size

            val fdArrayOffset = (topDict[0x0C24]?.firstOrNull() as? Double)?.toInt()
                ?: throw FontFormatException("CFF2: missing /FDArray offset")
            reader.seek(fdArrayOffset)
            val fdArray = readIndex(reader, cff2 = true)
            val locals = ArrayList<CffIndex>(fdArray.size)
            val vsindexes = IntArray(fdArray.size)
            val privates = Privates(reader, cff2 = true)
            val fdMatrices = ArrayList<KiteMatrix?>(fdArray.size)
            for ((i, entry) in fdArray.withIndex()) {
                val dict = parseDict(entry)
                val priv = dict[18]?.takeIf { it.size >= 2 }?.let(privates::read)
                vsindexes[i] = priv?.vsindex ?: 0
                locals += priv?.subrs ?: CffIndex.EMPTY
                fdMatrices += fontMatrixOf(dict[0x0C07]?.filterIsInstance<Double>())
            }
            val fdSelectOffset = (topDict[0x0C25]?.firstOrNull() as? Double)?.toInt() ?: 0
            val fdSelect = if (fdSelectOffset > 0 && fdArray.size > 1) readFdSelect(reader, fdSelectOffset, numGlyphs) else IntArray(numGlyphs)
            val vstoreOffset = (topDict[24]?.firstOrNull() as? Double)?.toInt() ?: 0
            val regionCounts = if (vstoreOffset > 0) readRegionCounts(reader, vstoreOffset) else IntArray(0)

            val explicitTop = fontMatrixOf(topDict[0x0C07]?.filterIsInstance<Double>())
            val topMatrix = explicitTop ?: if (unitsPerEm == null || unitsPerEm == 1000 || unitsPerEm <= 0) null else {
                KiteMatrix(1.0 / unitsPerEm, 0.0, 0.0, 1.0 / unitsPerEm, 0.0, 0.0)
            }
            val fontMatrices = fdMatrices.map { fd -> if (fd == null) topMatrix else explicitTop?.concat(fd) ?: fd }
            val units = unitsOf(unitsPerEm, fontMatrices)
            return CffFont(
                name = "CFF2",
                charStrings = charStrings,
                globalSubrs = globalSubrs,
                localSubrsPerFd = locals,
                fdSelect = fdSelect,
                glyphNames = emptyList(),
                nameToGid = emptyMap(),
                defaultWidthX = 0.0,
                nominalWidthX = 0.0,
                isCidKeyed = false,
                fdPrivates = List(fdArray.size) { FdPrivate(0.0, 0.0) },
                isCff2 = true,
                regionCounts = regionCounts,
                fdVsindex = vsindexes,
                unitsPerEm = units,
                unitMatrices = fontMatrices.map { unitMatrix(it, units) },
                programBytes = reader.size,
            )
        }

        /**
         * The region count of each item variation data in the CFF2 VariationStore at [offset]:
         * a 16-bit length, then an ItemVariationStore whose offsets count from its own start.
         */
        private fun readRegionCounts(reader: TtfReader, offset: Int): IntArray {
            val store = offset + 2
            reader.seek(store)
            if (reader.u16() != 1) return IntArray(0)
            reader.skip(4) // variationRegionListOffset
            val count = reader.u16()
            val offsets = IntArray(count) { reader.u32().toInt() }
            return IntArray(count) { i ->
                reader.seek(store + offsets[i])
                reader.skip(4) // itemCount, wordDeltaCount
                reader.u16()
            }
        }

        /* ─── INDEX parser (Section 5 of CFF spec) ──────────────────────── */

        /** An INDEX: its count is 16 bits in CFF and 32 bits in CFF2. */
        private fun readIndex(reader: TtfReader, cff2: Boolean = false): CffIndex {
            val count = if (cff2) reader.u32().toInt() else reader.u16()
            if (count < 0) throw FontFormatException("CFF2: INDEX count out of range")
            if (count == 0) return CffIndex.EMPTY
            val offSize = reader.u8()
            // The offset array must fit in what is left, before it is sized by the count: a CFF2
            // INDEX count is 32 bits, so one header asked for gigabytes.
            if (offSize !in 1..4 || (count + 1L) * offSize > reader.size - reader.pos()) {
                throw FontFormatException("CFF: INDEX of $count entries of $offSize bytes")
            }
            val offsets = IntArray(count + 1) { readOffset(reader, offSize) }
            val dataStart = reader.pos() - 1  // offset is relative to byte BEFORE data
            val room = reader.size - dataStart
            for (i in 0..count) {
                if (offsets[i] !in (if (i == 0) 0 else offsets[i - 1])..room) throw FontFormatException("CFF: INDEX entry $i is not in the program")
            }
            reader.seek(dataStart + offsets[count])
            // From places in the program to places in the bytes around it.
            for (i in 0..count) offsets[i] += reader.start + dataStart
            return CffIndex(reader.bytes, offsets)
        }

        private fun readOffset(reader: TtfReader, size: Int): Int {
            var v = 0
            for (i in 0 until size) v = (v shl 8) or reader.u8()
            return v
        }

        /* ─── DICT parser (Section 4) ────────────────────────────────────── */

        /**
         * Parse a CFF DICT (a series of (operands, operator) pairs).
         * Returns map of operator → operand list. Two-byte operators use 0x0Cxx.
         */
        private fun parseDict(bytes: ByteArray): Map<Int, List<Any>> {
            val result = HashMap<Int, List<Any>>()
            val operands = mutableListOf<Any>()
            var i = 0
            while (i < bytes.size) {
                val b = bytes[i].toInt() and 0xFF
                when {
                    b == 12 -> {
                        if (i + 1 >= bytes.size) break
                        val operator = 0x0C00 or (bytes[i + 1].toInt() and 0xFF)
                        result[operator] = operands.toList()
                        operands.clear()
                        i += 2
                    }
                    // 22 to 27 are reserved in CFF, and CFF2 uses 22 (vsindex), 23 (blend) and 24 (vstore).
                    b <= 27 -> {
                        result[b] = operands.toList()
                        operands.clear()
                        i++
                    }
                    else -> {
                        // Operand: integer or real.
                        val (value, consumed) = readDictOperand(bytes, i)
                        operands.add(value)
                        i += consumed
                    }
                }
            }
            return result
        }

        private fun readDictOperand(bytes: ByteArray, offset: Int): Pair<Double, Int> {
            val b0 = bytes[offset].toInt() and 0xFF
            val length = when { b0 == 28 -> 3; b0 == 29 -> 5; b0 in 247..254 -> 2; else -> 1 }
            if (offset + length > bytes.size) throw FontFormatException("CFF: DICT ends inside a number")
            return when {
                b0 == 28 -> {
                    val v = ((bytes[offset + 1].toInt() and 0xFF) shl 8) or (bytes[offset + 2].toInt() and 0xFF)
                    val signed = if (v and 0x8000 != 0) v - 0x10000 else v
                    signed.toDouble() to 3
                }
                b0 == 29 -> {
                    val v = ((bytes[offset + 1].toInt() and 0xFF) shl 24) or
                        ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
                        ((bytes[offset + 3].toInt() and 0xFF) shl 8) or
                        (bytes[offset + 4].toInt() and 0xFF)
                    v.toDouble() to 5
                }
                b0 == 30 -> {
                    // BCD real number.
                    val (real, consumed) = readBcdReal(bytes, offset + 1)
                    real to (1 + consumed)
                }
                b0 in 32..246 -> (b0 - 139).toDouble() to 1
                b0 in 247..250 -> {
                    val b1 = bytes[offset + 1].toInt() and 0xFF
                    ((b0 - 247) * 256 + b1 + 108).toDouble() to 2
                }
                b0 in 251..254 -> {
                    val b1 = bytes[offset + 1].toInt() and 0xFF
                    (-(b0 - 251) * 256 - b1 - 108).toDouble() to 2
                }
                else -> 0.0 to 1   // shouldn't happen
            }
        }

        private fun readBcdReal(bytes: ByteArray, offset: Int): Pair<Double, Int> {
            val sb = StringBuilder()
            var i = offset
            outer@ while (i < bytes.size) {
                val b = bytes[i++].toInt() and 0xFF
                for (nibble in listOf(b ushr 4, b and 0x0F)) {
                    when (nibble) {
                        in 0..9 -> sb.append(nibble.toString())
                        10 -> sb.append('.')
                        11 -> sb.append('E')
                        12 -> sb.append("E-")
                        14 -> sb.append('-')
                        15 -> break@outer
                    }
                }
            }
            return (sb.toString().toDoubleOrNull() ?: 0.0) to (i - offset)
        }

        /* ─── Charset parser (Section 13) ─────────────────────────────────── */

        private fun readCharset(reader: TtfReader, format: Int, numGlyphsMinusNotdef: Int): IntArray {
            val out = IntArray(numGlyphsMinusNotdef)
            when (format) {
                0 -> for (i in 0 until numGlyphsMinusNotdef) out[i] = reader.u16()
                1, 2 -> {
                    var i = 0
                    while (i < numGlyphsMinusNotdef) {
                        val first = reader.u16()
                        val nLeft = if (format == 1) reader.u8() else reader.u16()
                        for (k in 0..nLeft) {
                            if (i >= numGlyphsMinusNotdef) break
                            out[i++] = first + k
                        }
                    }
                }
                else -> throw FontFormatException("CFF: unsupported charset format $format")
            }
            return out
        }

        /**
         * The SIDs of glyphs 1 on of predefined charset [which]: 0 ISOAdobe, 1 Expert and 2 ExpertSubset
         * (Adobe Technical Note 5176, 13 and Appendix C). Each has its own order, so an expert font
         * read as ISOAdobe named its glyphs wrong.
         */
        private fun predefinedCharset(which: Int): IntArray = when (which) {
            1 -> EXPERT_CHARSET
            2 -> EXPERT_SUBSET_CHARSET
            else -> IntArray(228) { it + 1 }
        }

        /** The Expert charset after `.notdef`, 165 SIDs (Technical Note 5176, Appendix C). */
        private val EXPERT_CHARSET = intArrayOf(
            1, 229, 230, 231, 232, 233, 234, 235, 236, 237, 238, 13, 14, 15, 99, 239, 240, 241, 242, 243,
            244, 245, 246, 247, 248, 27, 28, 249, 250, 251, 252, 253, 254, 255, 256, 257, 258, 259, 260, 261,
            262, 263, 264, 265, 266, 109, 110, 267, 268, 269, 270, 271, 272, 273, 274, 275, 276, 277, 278,
            279, 280, 281, 282, 283, 284, 285, 286, 287, 288, 289, 290, 291, 292, 293, 294, 295, 296, 297,
            298, 299, 300, 301, 302, 303, 304, 305, 306, 307, 308, 309, 310, 311, 312, 313, 314, 315, 316,
            317, 318, 158, 155, 163, 319, 320, 321, 322, 323, 324, 325, 326, 150, 164, 169, 327, 328, 329,
            330, 331, 332, 333, 334, 335, 336, 337, 338, 339, 340, 341, 342, 343, 344, 345, 346, 347, 348,
            349, 350, 351, 352, 353, 354, 355, 356, 357, 358, 359, 360, 361, 362, 363, 364, 365, 366, 367,
            368, 369, 370, 371, 372, 373, 374, 375, 376, 377, 378,
        )

        /** The ExpertSubset charset after `.notdef`, 86 SIDs (Technical Note 5176, Appendix C). */
        private val EXPERT_SUBSET_CHARSET = intArrayOf(
            1, 231, 232, 235, 236, 237, 238, 13, 14, 15, 99, 239, 240, 241, 242, 243, 244, 245, 246, 247,
            248, 27, 28, 249, 250, 251, 253, 254, 255, 256, 257, 258, 259, 260, 261, 262, 263, 264, 265, 266,
            109, 110, 267, 268, 269, 270, 272, 300, 301, 302, 305, 314, 315, 158, 155, 163, 320, 321, 322,
            323, 324, 325, 326, 150, 164, 169, 327, 328, 329, 330, 331, 332, 333, 334, 335, 336, 337, 338,
            339, 340, 341, 342, 343, 344, 345, 346,
        )

        /* ─── Private DICT + Local Subrs + FDSelect ────────────────────── */

        private data class PrivateData(
            val localSubrsPerFd: List<CffIndex>,
            val defaultWidthX: Double,
            val nominalWidthX: Double,
            val fdSelect: IntArray,
            val fdPrivates: List<FdPrivate>,
            /** Each FontDict's own `FontMatrix`, null where it has none. Empty for a non-CID font. */
            val fdMatrices: List<KiteMatrix?> = emptyList(),
        )

        /** What a Private DICT tells: the widths of CFF, the variation data of CFF2, and the local subroutines. */
        private class Private(val defaultWidthX: Double, val nominalWidthX: Double, val vsindex: Int, val subrs: CffIndex)

        /**
         * Reads the Private DICTs of a program. FontDicts can share one, or the subroutines of one, and each is read once.
         * It limits the work of damaged fonts.
         */
        private class Privates(private val reader: TtfReader, private val cff2: Boolean) {
            private val privateAt = HashMap<Long, Private>()
            private val subrsAt = HashMap<Int, CffIndex>()
            private var room = 4L * reader.size + 65_536

            private fun spend(bytes: Int) {
                room -= bytes
                if (room < 0) throw FontFormatException("CFF: the Private DICTs are damaged")
            }

            /** The Private DICT of the size and the offset in [operands]. */
            fun read(operands: List<Any>): Private {
                val size = (operands[0] as Double).toInt()
                val offset = (operands[1] as Double).toInt()
                return privateAt.getOrPut((offset.toLong() shl 32) or (size.toLong() and 0xFFFFFFFFL)) {
                    val bytes = reader.slice(offset, size)
                    spend(size)
                    val dict = parseDict(bytes)
                    fun number(operator: Int): Double = (dict[operator]?.firstOrNull() as? Double) ?: 0.0
                    val subrsOffset = number(19).toInt()
                    val subrs = if (subrsOffset <= 0) CffIndex.EMPTY else subrsAt.getOrPut(offset + subrsOffset) {
                        reader.seek(offset + subrsOffset)
                        readIndex(reader, cff2).also { spend(reader.pos() - offset - subrsOffset) }
                    }
                    Private(number(20), number(21), number(22).toInt(), subrs)
                }
            }
        }

        private fun parsePrivateAndFdData(
            reader: TtfReader,
            topDict: Map<Int, List<Any>>,
            isCidKeyed: Boolean,
            numGlyphs: Int,
        ): PrivateData {
            if (isCidKeyed) {
                val fdArrayOffset = (topDict[0x0C24]?.firstOrNull() as? Double)?.toInt() ?: 0
                val fdSelectOffset = (topDict[0x0C25]?.firstOrNull() as? Double)?.toInt() ?: 0
                val fdSelect = if (fdSelectOffset > 0) readFdSelect(reader, fdSelectOffset, numGlyphs) else IntArray(numGlyphs)
                val locals = mutableListOf<CffIndex>()
                val fdPrivates = mutableListOf<FdPrivate>()
                val fdMatrices = mutableListOf<KiteMatrix?>()
                var defaultW = 0.0; var nominalW = 0.0
                val privates = Privates(reader, cff2 = false)
                if (fdArrayOffset > 0) {
                    reader.seek(fdArrayOffset)
                    val fdArray = readIndex(reader)
                    if (fdArray.size > 256) throw FontFormatException("CFF: ${fdArray.size} FontDicts, where an FDSelect names 256")
                    for (entry in fdArray) {
                        val dict = parseDict(entry)
                        val priv = readPrivate(privates, dict)
                        locals.add(priv.subrs)
                        fdPrivates.add(FdPrivate(priv.defaultWidthX, priv.nominalWidthX))
                        fdMatrices.add(fontMatrixOf(dict[0x0C07]?.filterIsInstance<Double>()))
                        if (defaultW == 0.0) defaultW = priv.defaultWidthX
                        if (nominalW == 0.0) nominalW = priv.nominalWidthX
                    }
                }
                return PrivateData(locals, defaultW, nominalW, fdSelect, fdPrivates, fdMatrices)
            } else {
                val priv = readPrivate(Privates(reader, cff2 = false), topDict)
                return PrivateData(
                    listOf(priv.subrs), priv.defaultWidthX, priv.nominalWidthX, IntArray(0), listOf(FdPrivate(priv.defaultWidthX, priv.nominalWidthX)),
                )
            }
        }

        /** The Private DICT that [dict] names, or an empty one. */
        private fun readPrivate(privates: Privates, dict: Map<Int, List<Any>>): Private {
            val priv = dict[18] ?: return Private(0.0, 0.0, 0, CffIndex.EMPTY)
            if (priv.size < 2) throw FontFormatException("CFF: the Private operator has ${priv.size} operands, not 2")
            return privates.read(priv)
        }

        /** The ranges of an FDSelect rise. Ranges that go back would visit the glyphs again and again. */
        private fun requireRising(firsts: IntArray) {
            for (i in firsts.indices) if (firsts[i] <= (if (i == 0) -1 else firsts[i - 1])) throw FontFormatException("CFF: FDSelect ranges out of order")
        }

        private fun readFdSelect(reader: TtfReader, offset: Int, numGlyphs: Int): IntArray {
            reader.seek(offset)
            val format = reader.u8()
            return when (format) {
                0 -> IntArray(numGlyphs) { reader.u8() }
                4 -> {
                    // CFF2: {first: u32, fd: u16} ranges and a u32 sentinel.
                    val nRanges = reader.u32().let {
                        if (it * 6 > reader.size - reader.pos()) throw FontFormatException("CFF2: FDSelect of $it ranges")
                        it.toInt()
                    }
                    val firsts = IntArray(nRanges)
                    val fds = IntArray(nRanges)
                    for (i in 0 until nRanges) {
                        firsts[i] = reader.u32().toInt()
                        fds[i] = reader.u16()
                    }
                    val sentinel = reader.u32().toInt()
                    requireRising(firsts)
                    val out = IntArray(numGlyphs)
                    for (i in 0 until nRanges) {
                        val end = if (i + 1 < nRanges) firsts[i + 1] else sentinel
                        for (g in firsts[i] until minOf(end, numGlyphs)) if (g >= 0) out[g] = fds[i]
                    }
                    out
                }
                3 -> {
                    // Format 3 ranges are interleaved {first: u16, fd: u8} pairs,
                    // then a sentinel u16 (gid past the last range). Reading all
                    // firsts then all fds (as before) only worked for nRanges==1
                    // and gave every glyph the wrong FontDict on multi-FD CID CFF.
                    val nRanges = reader.u16()
                    val firsts = IntArray(nRanges)
                    val fds = IntArray(nRanges)
                    for (i in 0 until nRanges) {
                        firsts[i] = reader.u16()
                        fds[i] = reader.u8()
                    }
                    val sentinel = reader.u16()   // gid past the last range
                    requireRising(firsts)
                    val out = IntArray(numGlyphs)
                    for (i in 0 until nRanges) {
                        val end = if (i + 1 < nRanges) firsts[i + 1] else sentinel
                        for (g in firsts[i] until end) {
                            if (g in 0 until numGlyphs) out[g] = fds[i]
                        }
                    }
                    out
                }
                else -> IntArray(numGlyphs)
            }
        }

        /** The 391 standard strings of CFF, by SID (Adobe Technical Note 5176, Appendix A). */
        private val STANDARD_STRINGS: Array<String> = arrayOf(
            ".notdef", "space", "exclam", "quotedbl", "numbersign", "dollar", "percent", "ampersand",
            "quoteright", "parenleft", "parenright", "asterisk", "plus", "comma", "hyphen", "period",
            "slash", "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
            "colon", "semicolon", "less", "equal", "greater", "question", "at", "A", "B", "C", "D",
            "E", "F", "G", "H", "I", "J", "K", "L", "M", "N", "O", "P", "Q", "R", "S", "T", "U", "V",
            "W", "X", "Y", "Z", "bracketleft", "backslash", "bracketright", "asciicircum",
            "underscore", "quoteleft", "a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k", "l", "m",
            "n", "o", "p", "q", "r", "s", "t", "u", "v", "w", "x", "y", "z", "braceleft", "bar",
            "braceright", "asciitilde", "exclamdown", "cent", "sterling", "fraction", "yen", "florin",
            "section", "currency", "quotesingle", "quotedblleft", "guillemotleft", "guilsinglleft",
            "guilsinglright", "fi", "fl", "endash", "dagger", "daggerdbl", "periodcentered",
            "paragraph", "bullet", "quotesinglbase", "quotedblbase", "quotedblright", "guillemotright",
            "ellipsis", "perthousand", "questiondown", "grave", "acute", "circumflex", "tilde",
            "macron", "breve", "dotaccent", "dieresis", "ring", "cedilla", "hungarumlaut", "ogonek",
            "caron", "emdash", "AE", "ordfeminine", "Lslash", "Oslash", "OE", "ordmasculine", "ae",
            "dotlessi", "lslash", "oslash", "oe", "germandbls", "onesuperior", "logicalnot", "mu",
            "trademark", "Eth", "onehalf", "plusminus", "Thorn", "onequarter", "divide", "brokenbar",
            "degree", "thorn", "threequarters", "twosuperior", "registered", "minus", "eth",
            "multiply", "threesuperior", "copyright", "Aacute", "Acircumflex", "Adieresis", "Agrave",
            "Aring", "Atilde", "Ccedilla", "Eacute", "Ecircumflex", "Edieresis", "Egrave", "Iacute",
            "Icircumflex", "Idieresis", "Igrave", "Ntilde", "Oacute", "Ocircumflex", "Odieresis",
            "Ograve", "Otilde", "Scaron", "Uacute", "Ucircumflex", "Udieresis", "Ugrave", "Yacute",
            "Ydieresis", "Zcaron", "aacute", "acircumflex", "adieresis", "agrave", "aring", "atilde",
            "ccedilla", "eacute", "ecircumflex", "edieresis", "egrave", "iacute", "icircumflex",
            "idieresis", "igrave", "ntilde", "oacute", "ocircumflex", "odieresis", "ograve", "otilde",
            "scaron", "uacute", "ucircumflex", "udieresis", "ugrave", "yacute", "ydieresis", "zcaron",
            "exclamsmall", "Hungarumlautsmall", "dollaroldstyle", "dollarsuperior", "ampersandsmall",
            "Acutesmall", "parenleftsuperior", "parenrightsuperior", "twodotenleader",
            "onedotenleader", "zerooldstyle", "oneoldstyle", "twooldstyle", "threeoldstyle",
            "fouroldstyle", "fiveoldstyle", "sixoldstyle", "sevenoldstyle", "eightoldstyle",
            "nineoldstyle", "commasuperior", "threequartersemdash", "periodsuperior", "questionsmall",
            "asuperior", "bsuperior", "centsuperior", "dsuperior", "esuperior", "isuperior",
            "lsuperior", "msuperior", "nsuperior", "osuperior", "rsuperior", "ssuperior", "tsuperior",
            "ff", "ffi", "ffl", "parenleftinferior", "parenrightinferior", "Circumflexsmall",
            "hyphensuperior", "Gravesmall", "Asmall", "Bsmall", "Csmall", "Dsmall", "Esmall", "Fsmall",
            "Gsmall", "Hsmall", "Ismall", "Jsmall", "Ksmall", "Lsmall", "Msmall", "Nsmall", "Osmall",
            "Psmall", "Qsmall", "Rsmall", "Ssmall", "Tsmall", "Usmall", "Vsmall", "Wsmall", "Xsmall",
            "Ysmall", "Zsmall", "colonmonetary", "onefitted", "rupiah", "Tildesmall",
            "exclamdownsmall", "centoldstyle", "Lslashsmall", "Scaronsmall", "Zcaronsmall",
            "Dieresissmall", "Brevesmall", "Caronsmall", "Dotaccentsmall", "Macronsmall", "figuredash",
            "hypheninferior", "Ogoneksmall", "Ringsmall", "Cedillasmall", "questiondownsmall",
            "oneeighth", "threeeighths", "fiveeighths", "seveneighths", "onethird", "twothirds",
            "zerosuperior", "foursuperior", "fivesuperior", "sixsuperior", "sevensuperior",
            "eightsuperior", "ninesuperior", "zeroinferior", "oneinferior", "twoinferior",
            "threeinferior", "fourinferior", "fiveinferior", "sixinferior", "seveninferior",
            "eightinferior", "nineinferior", "centinferior", "dollarinferior", "periodinferior",
            "commainferior", "Agravesmall", "Aacutesmall", "Acircumflexsmall", "Atildesmall",
            "Adieresissmall", "Aringsmall", "AEsmall", "Ccedillasmall", "Egravesmall", "Eacutesmall",
            "Ecircumflexsmall", "Edieresissmall", "Igravesmall", "Iacutesmall", "Icircumflexsmall",
            "Idieresissmall", "Ethsmall", "Ntildesmall", "Ogravesmall", "Oacutesmall",
            "Ocircumflexsmall", "Otildesmall", "Odieresissmall", "OEsmall", "Oslashsmall",
            "Ugravesmall", "Uacutesmall", "Ucircumflexsmall", "Udieresissmall", "Yacutesmall",
            "Thornsmall", "Ydieresissmall", "001.000", "001.001", "001.002", "001.003", "Black",
            "Bold", "Book", "Light", "Medium", "Regular", "Roman", "Semibold",
        )

    }
}
