package io.github.yuroyami.kitefont

import io.github.yuroyami.kitecanvas.vector.KitePath
import kotlin.math.absoluteValue

/**
 * The tables of a TrueType or OpenType file that measure and draw glyphs: `head`, `maxp`, `hhea`,
 * `hmtx`, `cmap`, `loca` and `glyf`. A font with CFF outlines opens too, and [CffFont] draws it.
 * Colour tables are not read, so an emoji draws as its plain outline or not at all.
 *
 * It keeps the bytes of the file and reads a glyph when it is drawn.
 */
@KiteFontEngineApi
public class TrueTypeFont private constructor(
    private val reader: TtfReader,
    private val tables: Map<String, Table>,
    public val head: Head,
    public val maxp: Maxp,
    public val hhea: Hhea,
    public val hmtx: Hmtx,
    public val cmap: TtfCMap,
    private val locaOffsets: IntArray,
    /** True when the glyphs that are not in the file count as empty, see [parse]. */
    private val allowCutGlyphs: Boolean,
) {

    /** The font units in an em, 1000 when the font gives a value outside 16 to 16384. */
    // Coerce to the spec's valid range (16..16384); a bad value would make
    // fontSize/unitsPerEm blow up to Infinity and render glyphs invisibly.
    public val unitsPerEm: Int get() = head.unitsPerEm.takeIf { it in 16..16384 } ?: 1000
    public val numGlyphs: Int get() = maxp.numGlyphs

    /** The paths of the glyphs that were drawn. The points they come from are not kept. */
    private val paths = BoundedCache<Int, KitePath> { it.segments.size }

    /** The bytes of the font program that this face keeps. */
    public val programBytes: Int get() = reader.size

    /** Convert a unicode codepoint to a glyph index, or 0 (.notdef) if unmapped. */
    public fun glyphIdForCodePoint(codePoint: Int): Int = inFont(cmap.glyphIdFor(codePoint))

    /** The glyph of [codePoint] followed by the variation selector [selector], or 0 when the font has none. */
    public fun glyphIdForVariation(codePoint: Int, selector: Int): Int = inFont(cmap.variationGlyphIdFor(codePoint, selector))

    /** A damaged cmap can name a glyph the font does not have: that is the missing glyph. */
    private fun inFont(glyphId: Int): Int = if (glyphId in 0 until numGlyphs) glyphId else 0

    /** Glyph advance width in font design units. */
    public fun advanceWidth(glyphId: Int): Int = hmtx.advanceWidth(glyphId)

    /** True when the font has the SFNT table [tag]. */
    public fun hasTable(tag: String): Boolean = tag in tables

    /**
     * Raw bytes of the SFNT table [tag] (e.g. `"name"`, `"OS/2"`, `"glyf"`), or
     * null if the font has no such table. Lets the writer's font-embedding path
     * read tables the renderer itself doesn't parse.
     */
    public fun rawTable(tag: String): ByteArray? =
        tables[tag]?.let { reader.slice(it.offset, it.length) }

    /** A reader of the SFNT table [tag] that copies nothing, or null when the font has no such table. */
    internal fun tableReader(tag: String): TtfReader? = tables[tag]?.let { reader.part(it.offset, it.length) }

    /** [rawTable] for a table the font can do without: null as well when its entry points outside the file. */
    internal fun optionalTable(tag: String): ByteArray? = try {
        rawTable(tag)
    } catch (e: FontFormatException) {
        null
    }

    /**
     * Raw `glyf` bytes for [glyphId] (empty for an empty/zero-length glyph), used
     * by the subsetter to copy a glyph verbatim into a new font. Does not move the
     * shared reader position ([TtfReader.slice] copies by absolute offset).
     */
    internal fun glyfBytes(glyphId: Int): ByteArray {
        if (glyphId < 0 || glyphId >= maxp.numGlyphs || glyphId + 1 >= locaOffsets.size) return EMPTY
        val start = locaOffsets[glyphId]
        val end = locaOffsets[glyphId + 1]
        if (end <= start) return EMPTY
        val glyf = tables["glyf"] ?: return EMPTY
        if (allowCutGlyphs && (glyf.offset < 0 || start < 0 || glyf.offset.toLong() + end > reader.size)) {
            // The cut can fall in the padding after the last point, and then the glyph still draws.
            return if (outline(glyphId) == null) EMPTY else reader.slice(glyf.offset + start, reader.size - glyf.offset - start)
        }
        return reader.slice(glyf.offset + start, end - start)
    }

    /**
     * The component glyph ids that the composite glyph of the bytes [b] references (empty for
     * a simple or empty glyph). The subsetter uses this to pull a composite's dependencies
     * into the subset and to renumber the references.
     */
    internal fun compositeChildGids(b: ByteArray): List<Int> {
        if (b.size < 10) return emptyList()
        // numberOfContours < 0 marks a composite glyph.
        if (u16(b, 0).toShort() >= 0) return emptyList()
        val children = ArrayList<Int>(2)
        var pos = 10
        while (pos + 4 <= b.size) {
            val flags = u16(b, pos)
            children.add(u16(b, pos + 2))
            pos += 4
            pos += if (flags and 0x0001 != 0) 4 else 2   // ARGS_ARE_WORDS
            pos += when {                                 // transform
                flags and 0x0008 != 0 -> 2                // WE_HAVE_A_SCALE
                flags and 0x0040 != 0 -> 4                // X_AND_Y_SCALE
                flags and 0x0080 != 0 -> 8                // TWO_BY_TWO
                else -> 0
            }
            if (flags and 0x0020 == 0) break              // MORE_COMPONENTS
        }
        return children
    }

    private fun u16(b: ByteArray, p: Int): Int = ((b[p].toInt() and 0xFF) shl 8) or (b[p + 1].toInt() and 0xFF)

    /** The points of [glyphId], or null for a glyph that draws nothing or is broken. */
    public fun outline(glyphId: Int): GlyphOutline? = if (glyphId in 0 until numGlyphs) parseOrEmpty(glyphId) else null

    /** Maximum composite-glyph nesting depth before we abort (malformed-font guard). */
    // The depth bound covers the recursion; [GlyphBudget] covers the repetition.
    private val maxCompositeDepth = 8

    /** The path of [glyphId], or null for a glyph that draws nothing or is broken. */
    public fun outlinePath(glyphId: Int): KitePath? =
        if (glyphId in 0 until numGlyphs) paths.getOrMake(glyphId) { parseOrEmpty(glyphId)?.toKitePath() } else null

    /**
     * The glyph, or null when it reads past the end of the font: one broken glyph draws
     * nothing, as a broken CFF or Type 1 glyph does, and the page around it still draws.
     */
    private fun parseOrEmpty(glyphId: Int): GlyphOutline? = try {
        val budget = GlyphBudget()
        // The bearing in hmtx says where the glyph starts, whatever xMin its points have (OpenType, hmtx).
        parseGlyph(glyphId, depth = 0, active = HashSet(), budget = budget)?.movedX(-(budget.origins[glyphId] ?: 0))
    } catch (e: FontFormatException) {
        null
    }

    /**
     * What one top-level glyph may cost. The depth bound and the cycle check let a composite that
     * names one component ten times, level after level, parse its leaf 10^8 times within the font's
     * own `maxp` limits, and a font of 1,220 bytes filled the heap. So each component glyph
     * parses once per top-level glyph, and the points that the composite collects have a ceiling.
     */
    private class GlyphBudget {
        val parsed = HashMap<Int, GlyphOutline?>()

        /** Where the origin of each parsed glyph lies: `xMin` minus the left side bearing. */
        val origins = HashMap<Int, Int>()
        private var points = 0L
        private var read = 0L

        fun spend(n: Int) {
            points += n
            if (points > MAX_GLYPH_POINTS) throw FontFormatException("a composite glyph of more than $MAX_GLYPH_POINTS points")
        }

        /** Counts [n] components, contours or points that were read. */
        fun read(n: Int) {
            read += n
            if (read > MAX_GLYPH_READS) throw FontFormatException("a glyph of more than $MAX_GLYPH_READS parts")
        }
    }

    private fun parseGlyph(glyphId: Int, depth: Int, active: HashSet<Int>, budget: GlyphBudget): GlyphOutline? {
        if (glyphId < 0 || glyphId >= maxp.numGlyphs) return null
        if (locaOffsets.size <= glyphId + 1) return null
        val start = locaOffsets[glyphId]
        val end = locaOffsets[glyphId + 1]
        if (end <= start) return null   // empty glyph (space, .notdef in many fonts)

        val glyfTable = tables["glyf"] ?: return null
        if (glyfTable.offset < 0 || start < 0) return null
        // Per-call cursor over the shared bytes: seeking the shared reader made
        // glyph parsing non-reentrant, so two threads decoding outlines on the
        // same font clobbered each other's position (same fix as the cmap
        // path in TtfCMap). Composite recursion allocates its own cursor per
        // child, which also removes the old save/restore position dance.
        val r = TtfReader(reader.bytes)
        r.seek(glyfTable.offset + start)
        val numberOfContours = r.s16()
        val xMin = r.s16()
        val yMin = r.s16()
        val xMax = r.s16()
        val yMax = r.s16()
        val bbox = GlyphBbox(xMin, yMin, xMax, yMax)
        budget.origins[glyphId] = hmtx.leftSideBearing(glyphId)?.let { xMin - it } ?: 0

        return if (numberOfContours >= 0) {
            parseSimpleGlyph(r, numberOfContours, bbox, budget)
        } else {
            parseCompositeGlyph(r, glyphId, bbox, depth, active, budget)
        }
    }

    /* ─── Simple glyph (most glyphs) ─────────────────────────────────────── */

    private fun parseSimpleGlyph(reader: TtfReader, numContours: Int, bbox: GlyphBbox, budget: GlyphBudget): GlyphOutline {
        if (numContours == 0) return GlyphOutline(emptyList(), bbox)
        budget.read(numContours)

        // endPtsOfContours: numContours entries, last one + 1 = total point count.
        val endPts = IntArray(numContours) { reader.u16() }
        val numPoints = endPts.last() + 1
        budget.read(numPoints)

        // Skip instructions.
        val instructionLength = reader.u16()
        reader.skip(instructionLength)

        // Flags array (variable-length: repeat encoding).
        val flags = IntArray(numPoints)
        var i = 0
        while (i < numPoints) {
            val flag = reader.u8()
            flags[i++] = flag
            if (flag and FLAG_REPEAT != 0) {
                val repeatCount = reader.u8()
                for (r in 0 until repeatCount) {
                    if (i >= numPoints) break
                    flags[i++] = flag
                }
            }
        }

        // X coordinates (deltas from previous; flags determine size and sign).
        val xs = IntArray(numPoints)
        var x = 0
        for (k in 0 until numPoints) {
            val flag = flags[k]
            x += readCoordinate(reader, flag, FLAG_X_SHORT, FLAG_X_SAME_OR_POS)
            xs[k] = x
        }
        val ys = IntArray(numPoints)
        var y = 0
        for (k in 0 until numPoints) {
            val flag = flags[k]
            y += readCoordinate(reader, flag, FLAG_Y_SHORT, FLAG_Y_SAME_OR_POS)
            ys[k] = y
        }

        // Slice points into contours by endPts. A malformed font can carry
        // NON-MONOTONIC endPts (an interior entry larger than the last one,
        // which sizes the point arrays). Clamp instead of crashing.
        val contours = mutableListOf<Contour>()
        var startPt = 0
        for (endPtRaw in endPts) {
            val endPt = endPtRaw.coerceAtMost(numPoints - 1)
            if (endPt < startPt) continue
            val pts = mutableListOf<GlyphPoint>()
            for (k in startPt..endPt) {
                pts.add(GlyphPoint(xs[k].toDouble(), ys[k].toDouble(), onCurve = (flags[k] and FLAG_ON_CURVE) != 0))
            }
            contours.add(Contour(pts))
            startPt = endPt + 1
        }
        return GlyphOutline(contours, bbox)
    }

    /**
     * Composite glyph: a list of (glyph id, transform) entries referring to
     * other glyphs in the same font (e.g. accented characters built from base
     * + accent). We resolve each child via [outline] recursively and apply
     * the embedded 2×3 transform.
     */
    private fun parseCompositeGlyph(
        reader: TtfReader,
        glyphId: Int,
        bbox: GlyphBbox,
        depth: Int,
        active: HashSet<Int>,
        budget: GlyphBudget,
    ): GlyphOutline {
        // Cycle / runaway-recursion guard: a self-referencing or cyclic composite
        // (a malformed-font DoS) would otherwise recurse until StackOverflowError.
        // The public glyph cache is only written after a full parse, so it does
        // not break the cycle on its own. Track the active chain here instead.
        if (depth >= maxCompositeDepth || !active.add(glyphId)) {
            return GlyphOutline(emptyList(), bbox)
        }
        try {
            val merged = mutableListOf<Contour>()
            // Every point placed so far, for components that attach to one by its number.
            val placed = ArrayList<GlyphPoint>()
            while (true) {
                budget.read(1)
                val flags = reader.u16()
                val childGlyphId = reader.u16()

                // Read the two arguments: they're either x/y offsets (ARGS_ARE_XY_VALUES
                // set) or a pair of point indices for point-matching (flag clear).
                val (arg1, arg2) = if (flags and CG_ARGS_ARE_WORDS != 0) {
                    if (flags and CG_ARGS_ARE_XY_VALUES != 0) reader.s16() to reader.s16()
                    else reader.u16() to reader.u16()
                } else {
                    if (flags and CG_ARGS_ARE_XY_VALUES != 0) reader.s8() to reader.s8()
                    else reader.u8() to reader.u8()
                }
                // Read scale matrix.
                val (sx, sy01, sy10, sy) = when {
                    flags and CG_WE_HAVE_A_SCALE != 0 -> {
                        val s = readF2Dot14(reader)
                        arrayOf(s, 0.0, 0.0, s)
                    }
                    flags and CG_WE_HAVE_X_AND_Y_SCALE != 0 -> {
                        val xS = readF2Dot14(reader); val yS = readF2Dot14(reader)
                        arrayOf(xS, 0.0, 0.0, yS)
                    }
                    flags and CG_WE_HAVE_TWO_BY_TWO != 0 -> {
                        val a = readF2Dot14(reader); val b = readF2Dot14(reader)
                        val c = readF2Dot14(reader); val d = readF2Dot14(reader)
                        arrayOf(a, b, c, d)
                    }
                    else -> arrayOf(1.0, 0.0, 0.0, 1.0)
                }

                // A component on the active chain is a cycle: parse it to get the empty outline,
                // and do not keep that answer for a later reference that is not one.
                val child = if (childGlyphId in active) {
                    parseGlyph(childGlyphId, depth + 1, active, budget)
                } else if (budget.parsed.containsKey(childGlyphId)) {
                    budget.parsed[childGlyphId]
                } else {
                    parseGlyph(childGlyphId, depth + 1, active, budget).also { budget.parsed[childGlyphId] = it }
                }
                if (flags and CG_USE_MY_METRICS != 0) budget.origins[childGlyphId]?.let { budget.origins[glyphId] = it }
                child?.let { c -> budget.spend(c.contours.sumOf { it.points.size }) }

                child?.let { c ->
                    // Transform the child's points through the 2×2 scale first;
                    // the translation depends on whether we're offsetting or
                    // point-matching, so resolve that below.
                    val scaled = c.contours.map { contour ->
                        contour.points.map {
                            val x = sx * it.x + sy10 * it.y
                            val y = sy01 * it.x + sy * it.y
                            GlyphPoint(x, y, it.onCurve)
                        }
                    }

                    val (dx, dy) = if (flags and CG_ARGS_ARE_XY_VALUES != 0) {
                        // arg1/arg2 are x/y offsets. SCALED_COMPONENT_OFFSET asks for the
                        // offset to go through the component's transform too; without it, or
                        // with UNSCALED_COMPONENT_OFFSET, it is added as it is (OpenType, glyf,
                        // Composite Glyph Flags).
                        if (flags and CG_SCALED_COMPONENT_OFFSET != 0 && flags and CG_UNSCALED_COMPONENT_OFFSET == 0) {
                            (sx * arg1 + sy10 * arg2) to (sy01 * arg1 + sy * arg2)
                        } else {
                            arg1.toDouble() to arg2.toDouble()
                        }
                    } else {
                        // Point-matching: arg1 is a point index into the parent
                        // (points placed so far), arg2 is a point index into this
                        // child. Align so the child point coincides with the parent
                        // point. Indices out of range → no offset (best effort).
                        val parentPt = placed.getOrNull(arg1)
                        val childPt = pointAt(scaled, arg2)
                        if (parentPt != null && childPt != null) {
                            (parentPt.x - childPt.x) to (parentPt.y - childPt.y)
                        } else {
                            0.0 to 0.0
                        }
                    }

                    for (contour in scaled) {
                        val translated = contour.map {
                            GlyphPoint(it.x + dx, it.y + dy, it.onCurve)
                        }
                        placed.addAll(translated)
                        merged.add(Contour(translated))
                    }
                }

                if (flags and CG_MORE_COMPONENTS == 0) break
            }
            return GlyphOutline(merged, bbox)
        } finally {
            active.remove(glyphId)
        }
    }

    /** Point [n] of [contours], counted over all of them, or null when there is none. */
    private fun pointAt(contours: List<List<GlyphPoint>>, n: Int): GlyphPoint? {
        var idx = n
        for (pts in contours) {
            if (idx < pts.size) return pts.getOrNull(idx)
            idx -= pts.size
        }
        return null
    }

    private fun readF2Dot14(reader: TtfReader): Double {
        // 16-bit fixed-point 2.14: high 2 bits integer, low 14 bits fraction.
        val raw = reader.s16()
        return raw / 16384.0
    }

    /**
     * Read one coordinate component (x or y) per TTF spec §glyf.
     *   shortFlag set    → 1 byte; sameOrPosFlag is sign (1=positive)
     *   shortFlag unset  → if sameOrPos set: same as previous (delta = 0)
     *                      else: 2-byte signed delta
     */
    private fun readCoordinate(reader: TtfReader, flag: Int, shortFlag: Int, sameOrPos: Int): Int {
        return if (flag and shortFlag != 0) {
            val v = reader.u8()
            if (flag and sameOrPos != 0) v else -v
        } else {
            if (flag and sameOrPos != 0) 0 else reader.s16()
        }
    }

    /* ─── Companion: parse(bytes) ─────────────────────────────────────────── */

    public companion object {

        private val EMPTY = ByteArray(0)

        /** Parse a font from a raw `.ttf` / `.otf` byte buffer; the first face of a `.ttc` collection. */
        @Throws(FontFormatException::class)
        public fun parse(bytes: ByteArray): TrueTypeFont = parse(bytes, faceIndex = 0)

        /**
         * Parse face [faceIndex] of [bytes]. A TrueType collection (`ttcf`) holds several
         * faces that share tables, and a single font has only face 0.
         */
        @Throws(FontFormatException::class)
        public fun parse(bytes: ByteArray, faceIndex: Int): TrueTypeFont = parse(bytes, faceIndex, allowCutGlyphs = false)

        /**
         * Parse face [faceIndex] of [bytes], also when it is damaged.
         *
         * A `glyf` table that runs past the end of the file means no font, unless [allowCutGlyphs] is true: then only
         * the glyphs that are cut off have no outline, and a subset writes them empty. Some PDF files hold such fonts.
         */
        @Throws(FontFormatException::class)
        public fun parse(bytes: ByteArray, faceIndex: Int, allowCutGlyphs: Boolean): TrueTypeFont {
            val reader = TtfReader(bytes)
            reader.seek(faceStart(reader, faceIndex))
            // ── sfnt header ───────────────────────────────────────────────
            val scalerType = reader.u32()
            if (scalerType != 0x00010000L && scalerType != 0x4F54544FL && // "OTTO"
                scalerType != 0x74727565L && scalerType != 0x74797031L      // "true" / "typ1"
            ) {
                throw FontFormatException("Unrecognised sfnt scaler 0x${scalerType.toString(16)}")
            }
            val numTables = reader.u16()
            reader.skip(6)  // searchRange / entrySelector / rangeShift

            // ── table directory ───────────────────────────────────────────
            val tables = HashMap<String, Table>(numTables)
            repeat(numTables) {
                val tag = reader.tag()
                reader.skip(4)  // checksum
                val offset = reader.s32()
                val length = reader.s32()
                tables[tag] = Table(tag, offset, length)
            }

            // Broken glyphs are skipped one by one, but outlines outside the file mean no font.
            if (!allowCutGlyphs) tables["glyf"]?.let { if (it.offset < 0 || it.length < 0 || it.offset > bytes.size - it.length) throw FontFormatException("the glyf table is not in the file") }

            // ── required tables ───────────────────────────────────────────
            val head = parseHead(reader, tables.required("head"))
            val maxp = parseMaxp(reader, tables.required("maxp"))
            val hhea = parseHhea(reader, tables.required("hhea"))
            val hmtx = parseHmtx(reader, tables.required("hmtx"), hhea.numberOfHMetrics, maxp.numGlyphs)
            // cmap is optional: CID-keyed fonts (incl. our own subsets) select glyphs
            // by glyph id and not through a cmap, so they ship none.
            val cmap = tables["cmap"]?.let { TtfCMap.parse(reader, it) } ?: TtfCMap.empty()
            // glyf/loca are optional too: OpenType/CFF (.otf) fonts carry outlines in a
            // CFF table instead, but still expose cmap/hmtx/head/hhea metrics here.
            val locaOffsets = tables["loca"]
                ?.let { parseLoca(reader, it, head.indexToLocFormat, maxp.numGlyphs) }
                ?: IntArray(0)

            return TrueTypeFont(reader, tables, head, maxp, hhea, hmtx, cmap, locaOffsets, allowCutGlyphs)
        }

        /** The number of faces in [bytes]: the count of a TrueType collection, else 1. */
        public fun faceCount(bytes: ByteArray): Int {
            if (bytes.size < 12 || !isCollection(bytes)) return 1
            val reader = TtfReader(bytes)
            reader.seek(8)
            return reader.u32().coerceIn(0L, MAX_FACES.toLong()).toInt()
        }

        /**
         * Face [faceIndex] of [bytes] as a font of its own: the tables of that face in a new
         * sfnt, for a writer that must embed one font program. A single font comes back as it is.
         */
        @Throws(FontFormatException::class)
        public fun extractFace(bytes: ByteArray, faceIndex: Int): ByteArray {
            if (!isCollection(bytes)) {
                require(faceIndex == 0) { "a single font has only face 0" }
                return bytes
            }
            val face = parse(bytes, faceIndex)
            // Tables can share bytes, but a face larger than its file is damaged.
            val lengths = face.tables.values.map { it.length.toLong() }
            if (lengths.any { it < 0 } || lengths.sum() > bytes.size) throw FontFormatException("the tables of face $faceIndex are damaged")
            return SfntWriter.assemble(LinkedHashMap<String, ByteArray>().apply {
                for (tag in face.tables.keys.sorted()) face.rawTable(tag)?.let { put(tag, it) }
            })
        }

        private fun isCollection(bytes: ByteArray): Boolean =
            bytes.size >= 4 && bytes[0] == 't'.code.toByte() && bytes[1] == 't'.code.toByte() &&
                bytes[2] == 'c'.code.toByte() && bytes[3] == 'f'.code.toByte()

        /**
         * Where the table directory of face [faceIndex] starts. A collection lists one offset
         * for each face after its header, and the table offsets inside stay absolute.
         */
        private fun faceStart(reader: TtfReader, faceIndex: Int): Int {
            if (!isCollection(reader.bytes)) {
                if (faceIndex != 0) throw FontFormatException("a single font has only face 0, not $faceIndex")
                return 0
            }
            reader.seek(8)
            val count = reader.u32()
            if (faceIndex < 0 || faceIndex >= count || count > MAX_FACES) {
                throw FontFormatException("face $faceIndex is not in a collection of $count")
            }
            reader.seek(12 + 4 * faceIndex)
            return reader.u32().toInt()
        }

        /** More faces than any real collection holds; a larger count is a corrupt header. */
        private const val MAX_FACES = 4096

        private fun parseHead(reader: TtfReader, table: Table): Head {
            reader.seek(table.offset)
            // majorVersion(2) + minorVersion(2) + fontRevision(4) +
            // checkSumAdjustment(4) + magicNumber(4) = 16 bytes before `flags`.
            reader.skip(16)
            val flags = reader.u16()
            val unitsPerEm = reader.u16()
            reader.skip(16)  // created + modified
            val xMin = reader.s16()
            val yMin = reader.s16()
            val xMax = reader.s16()
            val yMax = reader.s16()
            reader.skip(6)  // macStyle + lowestRecPPEM + fontDirectionHint
            val indexToLocFormat = reader.s16()
            return Head(flags, unitsPerEm, xMin, yMin, xMax, yMax, indexToLocFormat)
        }

        private fun parseMaxp(reader: TtfReader, table: Table): Maxp {
            reader.seek(table.offset)
            reader.skip(4)  // version
            return Maxp(numGlyphs = reader.u16())
        }

        private fun parseHhea(reader: TtfReader, table: Table): Hhea {
            reader.seek(table.offset)
            reader.skip(4)  // version
            val ascent = reader.s16()
            val descent = reader.s16()
            val lineGap = reader.s16()
            reader.skip(24)  // various metrics we don't need now
            val numberOfHMetrics = reader.u16()
            return Hhea(ascent, descent, lineGap, numberOfHMetrics)
        }

        private fun parseHmtx(reader: TtfReader, table: Table, numHMetrics: Int, numGlyphs: Int): Hmtx {
            reader.seek(table.offset)
            val widths = IntArray(numGlyphs)
            val bearings = arrayOfNulls<Int>(numGlyphs)
            var lastWidth = 0
            // A subsetter can leave numberOfHMetrics above numGlyphs, or past the table: read what
            // both counts and the table allow, and keep the font (OpenType hmtx).
            val metrics = minOf(numHMetrics, numGlyphs, (table.length / 4).coerceAtLeast(0))
            for (i in 0 until metrics) {
                widths[i] = reader.u16()
                lastWidth = widths[i]
                bearings[i] = reader.s16()
            }
            // Glyphs past numHMetrics share the last advance width.
            for (i in metrics until numGlyphs) {
                widths[i] = lastWidth
                // Their bearings follow the long metrics, as far as the table goes.
                if (table.length - metrics * 4 >= (i - metrics + 1) * 2) bearings[i] = reader.s16()
            }
            return Hmtx(widths, bearings)
        }

        private fun parseLoca(reader: TtfReader, table: Table, format: Int, numGlyphs: Int): IntArray {
            reader.seek(table.offset)
            // As many entries as the table holds, so a numGlyphs past it leaves the glyphs it does
            // not reach empty instead of reading the next table or failing the font.
            val entries = minOf(numGlyphs + 1, (table.length / (if (format == 0) 2 else 4)).coerceAtLeast(0))
            val offsets = IntArray(entries)
            return if (format == 0) {
                // Short format: 16-bit values × 2.
                for (i in 0 until entries) offsets[i] = reader.u16() * 2
                offsets
            } else {
                // Long format: 32-bit values.
                for (i in 0 until entries) offsets[i] = reader.s32()
                offsets
            }
        }

        private fun Map<String, Table>.required(tag: String): Table =
            this[tag] ?: throw FontFormatException("Required table missing: '$tag'")

        private const val FLAG_ON_CURVE = 0x01
        private const val FLAG_X_SHORT = 0x02
        private const val FLAG_Y_SHORT = 0x04
        private const val FLAG_REPEAT = 0x08
        private const val FLAG_X_SAME_OR_POS = 0x10
        private const val FLAG_Y_SAME_OR_POS = 0x20

        private const val CG_ARGS_ARE_WORDS = 0x0001
        private const val CG_ARGS_ARE_XY_VALUES = 0x0002
        private const val CG_WE_HAVE_A_SCALE = 0x0008
        private const val CG_MORE_COMPONENTS = 0x0020
        private const val CG_WE_HAVE_X_AND_Y_SCALE = 0x0040
        private const val CG_WE_HAVE_TWO_BY_TWO = 0x0080
        private const val CG_USE_MY_METRICS = 0x0200
        private const val CG_SCALED_COMPONENT_OFFSET = 0x0800
        private const val CG_UNSCALED_COMPONENT_OFFSET = 0x1000
    }
}

/** SFNT table location in the byte buffer. */
internal data class Table(val tag: String, val offset: Int, val length: Int)

@KiteFontEngineApi
public data class Head(
    public val flags: Int,
    public val unitsPerEm: Int,
    public val xMin: Int, public val yMin: Int, public val xMax: Int, public val yMax: Int,
    /** 0 = short loca (uint16 × 2), 1 = long loca (uint32). */
    public val indexToLocFormat: Int,
)

@KiteFontEngineApi
public data class Maxp(public val numGlyphs: Int)

@KiteFontEngineApi
public data class Hhea(public val ascent: Int, public val descent: Int, public val lineGap: Int, public val numberOfHMetrics: Int)

@KiteFontEngineApi
public class Hmtx internal constructor(private val widths: IntArray, private val bearings: Array<Int?>) {
    public fun advanceWidth(glyphId: Int): Int =
        if (glyphId < 0 || glyphId >= widths.size) 0 else widths[glyphId]

    /** The left side bearing of [glyphId], or null when the table does not reach it. */
    public fun leftSideBearing(glyphId: Int): Int? = bearings.getOrNull(glyphId)
}

/** A single glyph point in font design units. */
@KiteFontEngineApi
public data class GlyphPoint(public val x: Double, public val y: Double, public val onCurve: Boolean)

/** One contour = sequence of points around a closed loop. */
@KiteFontEngineApi
public data class Contour(public val points: List<GlyphPoint>)

@KiteFontEngineApi
public data class GlyphBbox(public val xMin: Int, public val yMin: Int, public val xMax: Int, public val yMax: Int)

/**
 * Parsed glyph outline. TrueType outlines are sequences of contours, where
 * each contour is points with on/off-curve flags. Off-curve points are
 * quadratic Bézier control points; consecutive off-curve points imply an
 * implied on-curve point at their midpoint.
 *
 * [toKitePath] is the canonical interpretation that turns these into a
 * sequence of `moveTo`, `lineTo`, `quadTo`, `close` commands.
 *
 * The outline is in font design units (multiply by `fontSize / unitsPerEm`
 * to get text units). Y is positive-up, the typical TrueType convention.
 */
@KiteFontEngineApi
public data class GlyphOutline(public val contours: List<Contour>, public val bbox: GlyphBbox) {

    internal fun movedX(dx: Int): GlyphOutline = if (dx == 0) this else GlyphOutline(
        contours.map { c -> Contour(c.points.map { GlyphPoint(it.x + dx, it.y, it.onCurve) }) },
        GlyphBbox(bbox.xMin + dx, bbox.yMin, bbox.xMax + dx, bbox.yMax),
    )

    public fun toKitePath(): KitePath {
        val b = KitePath.Builder()
        for (contour in contours) {
            renderContour(contour.points, b)
        }
        return b.build()
    }

    private fun renderContour(points: List<GlyphPoint>, b: KitePath.Builder) {
        if (points.isEmpty()) return

        // Find a starting on-curve point: if the first point is off-curve we
        // either use the last point (if it's on-curve) or generate an implied
        // midpoint at the start.
        val first = points.first()
        var startIdx = 0
        var startX = first.x.toDouble()
        var startY = first.y.toDouble()
        if (!first.onCurve) {
            val last = points.last()
            if (last.onCurve) {
                startX = last.x.toDouble(); startY = last.y.toDouble()
                startIdx = 0
            } else {
                // Both first and last off-curve: implied midpoint.
                startX = (first.x + last.x) / 2.0
                startY = (first.y + last.y) / 2.0
                startIdx = 0
            }
        } else {
            startIdx = 1
        }

        b.moveTo(startX, startY)

        var curX = startX
        var curY = startY
        var ctrlX = Double.NaN
        var ctrlY = Double.NaN

        // Wrap around: we visit |points| points starting at startIdx.
        for (k in 0 until points.size) {
            val p = points[(startIdx + k) % points.size]
            val px = p.x.toDouble()
            val py = p.y.toDouble()
            if (p.onCurve) {
                if (!ctrlX.isNaN()) {
                    b.quadTo(ctrlX, ctrlY, px, py)
                    ctrlX = Double.NaN
                } else {
                    b.lineTo(px, py)
                }
                curX = px; curY = py
            } else {
                if (!ctrlX.isNaN()) {
                    // Two consecutive off-curve: emit a curve to the midpoint.
                    val mx = (ctrlX + px) / 2.0
                    val my = (ctrlY + py) / 2.0
                    b.quadTo(ctrlX, ctrlY, mx, my)
                    curX = mx; curY = my
                }
                ctrlX = px; ctrlY = py
            }
        }
        // Close the contour. If we ended on an off-curve point, finish back
        // to the start.
        if (!ctrlX.isNaN()) {
            b.quadTo(ctrlX, ctrlY, startX, startY)
        }
        b.close()

        // Silence "unused": curX/curY are kept for future use (kerning, etc).
        if (curX.absoluteValue < 0) error("unreachable")
        if (curY.absoluteValue < 0) error("unreachable")
    }
}

/** The most points one glyph may collect from its components. `maxp` allows 65,535 a glyph. */
private const val MAX_GLYPH_POINTS = 262_144L

/** The most components, contours and points that are read for one glyph, each component glyph once. */
private const val MAX_GLYPH_READS = 1_048_576L
