package io.github.yuroyami.kitefont

import io.github.yuroyami.kitecanvas.vector.Bounds
import io.github.yuroyami.kitecanvas.vector.KitePath
import kotlin.test.assertNotNull

/** Builds small fonts byte by byte. */
internal object FontBuilder {
    val NONE: ByteArray = ByteArray(0)

    fun bytes(vararg v: Int): ByteArray = ByteArray(v.size) { v[it].toByte() }
    fun u16(v: Int): ByteArray = bytes(v shr 8, v)
    fun u24(v: Int): ByteArray = bytes(v shr 16, v shr 8, v)
    fun u32(v: Int): ByteArray = bytes(v shr 24, v shr 16, v shr 8, v)

    fun box(path: KitePath?): Bounds = assertNotNull(assertNotNull(path, "an outline").bounds(), "a box")

    /* ── sfnt ── */

    fun sfnt(tables: List<Pair<String, ByteArray>>, scaler: Int = 0x00010000): ByteArray {
        val out = ByteArrayBuilder()
        out.append(u32(scaler)); out.append(u16(tables.size)); out.append(ByteArray(6))
        var offset = 12 + 16 * tables.size
        for ((tag, body) in tables) {
            out.append(tag.encodeToByteArray()); out.append(u32(0)); out.append(u32(offset)); out.append(u32(body.size))
            offset += (body.size + 3) and 3.inv()
        }
        for ((_, body) in tables) {
            out.append(body)
            out.append(ByteArray(((body.size + 3) and 3.inv()) - body.size))
        }
        return out.toByteArray()
    }

    fun head(unitsPerEm: Int, longLoca: Boolean): ByteArray = ByteArray(54).also {
        u16(unitsPerEm).copyInto(it, 18)
        if (longLoca) it[51] = 1
    }

    fun hhea(metrics: Int): ByteArray = ByteArray(36).also { u16(metrics).copyInto(it, 34) }

    /** A font with TrueType outlines. [metrics] holds the advance and the left side bearing of each glyph. */
    fun glyfFont(glyphs: List<ByteArray>, metrics: List<Pair<Int, Int>>, cmap: ByteArray? = null, unitsPerEm: Int = 1000): ByteArray =
        sfnt(glyfTables(glyphs, metrics, cmap, unitsPerEm))

    fun glyfTables(
        glyphs: List<ByteArray>,
        metrics: List<Pair<Int, Int>>,
        cmap: ByteArray? = null,
        unitsPerEm: Int = 1000,
    ): List<Pair<String, ByteArray>> {
        val glyf = ByteArrayBuilder()
        val loca = ByteArrayBuilder()
        for (g in glyphs) {
            loca.append(u32(glyf.size()))
            glyf.append(g)
            if (glyf.size() % 2 != 0) glyf.append(0.toByte())
        }
        loca.append(u32(glyf.size()))
        val hmtx = ByteArrayBuilder()
        for ((advance, bearing) in metrics) { hmtx.append(u16(advance)); hmtx.append(u16(bearing and 0xFFFF)) }
        val tables = ArrayList<Pair<String, ByteArray>>()
        if (cmap != null) tables.add("cmap" to cmap)
        tables.add("glyf" to glyf.toByteArray())
        tables.add("head" to head(unitsPerEm, longLoca = true))
        tables.add("hhea" to hhea(metrics.size))
        tables.add("hmtx" to hmtx.toByteArray())
        tables.add("loca" to loca.toByteArray())
        tables.add("maxp" to u32(0x00010000) + u16(glyphs.size) + ByteArray(26))
        return tables
    }

    /** A glyf record: a square of [side] units whose left edge is at [x]. */
    fun square(x: Int, side: Int): ByteArray {
        fun s16(v: Int) = u16(v and 0xFFFF)
        return u16(1) + s16(x) + s16(0) + s16(x + side) + s16(side) + u16(3) + u16(0) + bytes(1, 1, 1, 1) +
            s16(x) + s16(side) + s16(0) + s16(-side) + s16(0) + s16(0) + s16(side) + s16(0)
    }

    /** A `cmap` table with one subtable. */
    fun cmap(platform: Int, encoding: Int, subtable: ByteArray): ByteArray =
        u16(0) + u16(1) + u16(platform) + u16(encoding) + u32(12) + subtable

    /** An OpenType font around the CFF program [cff], stored in the table [tag]. */
    fun otf(cff: ByteArray, glyphs: Int, unitsPerEm: Int = 1000, tag: String = "CFF "): ByteArray {
        val hmtx = ByteArrayBuilder()
        repeat(glyphs) { hmtx.append(u16(600)); hmtx.append(u16(0)) }
        return sfnt(
            listOf(
                tag to cff, "head" to head(unitsPerEm, longLoca = false), "hhea" to hhea(glyphs),
                "hmtx" to hmtx.toByteArray(), "maxp" to u32(0x00005000) + u16(glyphs),
            ),
            scaler = 0x4F54544F,
        )
    }

    /* ── Layout ── */

    private fun cat(parts: List<ByteArray>): ByteArray = ByteArrayBuilder().also { for (p in parts) it.append(p) }.toByteArray()

    /** The tables of a font that maps each code point to its glyph. Every glyph is 500 units wide, but for those in [widths]. */
    fun mappedTables(map: Map<Int, Int>, widths: Map<Int, Int> = emptyMap(), glyphs: Int = map.values.max() + 1): List<Pair<String, ByteArray>> {
        val groups = map.entries.sortedBy { it.key }.map { (cp, gid) -> u32(cp) + u32(cp) + u32(gid) }
        val cmap = cmap(3, 10, u16(12) + u16(0) + u32(16 + 12 * groups.size) + u32(0) + u32(groups.size) + cat(groups))
        return glyfTables(List(glyphs) { if (it == 0) NONE else square(0, 100) }, List(glyphs) { (widths[it] ?: 500) to 0 }, cmap)
    }

    /** A font of [mappedTables] with the tables [extra]. */
    fun mapped(map: Map<Int, Int>, vararg extra: Pair<String, ByteArray>, widths: Map<Int, Int> = emptyMap(), glyphs: Int = map.values.max() + 1): KiteFont =
        KiteFont.parse(sfnt((mappedTables(map, widths, glyphs) + extra).sortedBy { it.first }))

    /**
     * A `GSUB` or `GPOS` table for [script]. Each of [features] is a tag with the lookups that it takes. [required] is the index
     * of the required feature, and [language] the tag of the only language system, which is the default one when it is null.
     */
    fun layout(script: String, features: List<Pair<String, List<Int>>>, lookups: List<ByteArray>, required: Int = -1, language: String? = null): ByteArray {
        val chosen = features.indices.filter { it != required }
        val system = u16(0) + u16(if (required < 0) 0xFFFF else required) + u16(chosen.size) + cat(chosen.map { u16(it) })
        val scripts = u16(1) + script.encodeToByteArray() + u16(8) +
            (if (language == null) u16(4) + u16(0) else u16(0) + u16(1) + language.encodeToByteArray() + u16(10)) + system
        val bodies = features.map { (_, list) -> u16(0) + u16(list.size) + cat(list.map { u16(it) }) }
        var at = 2 + 6 * features.size
        val records = features.mapIndexed { i, (tag, _) -> (tag.encodeToByteArray() + u16(at)).also { at += bodies[i].size } }
        val featureList = u16(features.size) + cat(records) + cat(bodies)
        at = 2 + 2 * lookups.size
        val lookupList = u16(lookups.size) + cat(lookups.map { l -> u16(at).also { at += l.size } }) + cat(lookups)
        return u32(0x10000) + u16(10) + u16(10 + scripts.size) + u16(10 + scripts.size + featureList.size) + scripts + featureList + lookupList
    }

    private fun lookup(type: Int, subtable: ByteArray): ByteArray = u16(type) + u16(0) + u16(1) + u16(8) + subtable

    /** A lookup that replaces glyph [from] with [to]. */
    fun single(from: Int, to: Int): ByteArray = lookup(1, u16(2) + u16(8) + u16(1) + u16(to) + u16(1) + u16(1) + u16(from))

    /** A lookup that replaces glyph [from] with the glyphs [to]. */
    fun multiple(from: Int, vararg to: Int): ByteArray =
        lookup(2, u16(1) + u16(8) + u16(1) + u16(14) + u16(1) + u16(1) + u16(from) + u16(to.size) + cat(to.map { u16(it) }))

    /** A lookup that joins the glyphs [parts] into [ligature]. */
    fun ligature(ligature: Int, vararg parts: Int): ByteArray =
        lookup(4, u16(1) + u16(8) + u16(1) + u16(14) + u16(1) + u16(1) + u16(parts[0]) + u16(1) + u16(4) + u16(ligature) + u16(parts.size) + cat(parts.drop(1).map { u16(it) }))

    /** A lookup that kerns glyph [left]: by [other] before any glyph, and by [listed] before glyph [right]. */
    fun classKerning(left: Int, right: Int, other: Int, listed: Int): ByteArray = lookup(
        2, u16(2) + u16(20) + u16(4) + u16(0) + u16(26) + u16(32) + u16(1) + u16(2) + u16(other) + u16(listed) +
            u16(1) + u16(1) + u16(left) + u16(1) + u16(left) + u16(0) + u16(1) + u16(right) + u16(1) + u16(1),
    )

    /* ── CFF ── */

    /** A CFF number, for a DICT and for a charstring. */
    fun num(v: Int): ByteArray = when (v) {
        in -107..107 -> bytes(v + 139)
        in 108..1131 -> bytes(247 + ((v - 108) shr 8), (v - 108) and 0xFF)
        in -1131..-108 -> bytes(251 + ((-v - 108) shr 8), (-v - 108) and 0xFF)
        else -> bytes(28, v shr 8, v)
    }

    private fun int5(v: Int): ByteArray = bytes(29) + u32(v)

    /** 0 0 rmoveto, then a box of 500 by 700 units, then endchar. */
    val BOX: ByteArray = num(0) + num(0) + bytes(21) + num(500) + num(0) + bytes(5) + num(0) + num(700) + bytes(5) +
        num(-500) + num(0) + bytes(5, 14)

    /** The FontMatrix `[.0005 0 0 .0005 0 0]`: 2000 units in an em. */
    val HALF: ByteArray = REAL_0005 + bytes(139, 139) + REAL_0005 + bytes(139, 139, 12, 7)
    private val REAL_0005: ByteArray get() = bytes(30, 0xA0, 0x00, 0x5F)

    fun index(items: List<ByteArray>): ByteArray {
        if (items.isEmpty()) return u16(0)
        val out = ByteArrayBuilder()
        out.append(u16(items.size)); out.append(4.toByte())
        var offset = 1
        out.append(u32(offset))
        for (item in items) { offset += item.size; out.append(u32(offset)) }
        for (item in items) out.append(item)
        return out.toByteArray()
    }

    /** A name-keyed CFF program. [top] goes before the offsets of its Top DICT, and [tail] after them. */
    fun cff(
        glyphs: List<ByteArray>,
        top: ByteArray = NONE,
        tail: ByteArray = NONE,
        strings: List<ByteArray> = emptyList(),
        charset: ByteArray? = null,
        privateDict: ByteArray = NONE,
    ): ByteArray {
        val start = bytes(1, 0, 4, 4) + index(listOf("Test".encodeToByteArray()))
        val between = index(strings) + index(emptyList())
        val charStrings = index(glyphs)
        fun topDict(cs: Int, charsetAt: Int, privateAt: Int): ByteArray = top + int5(cs) + bytes(17) +
            (if (charset == null) NONE else int5(charsetAt) + bytes(15)) +
            int5(privateDict.size) + int5(privateAt) + bytes(18) + tail
        val cs = start.size + index(listOf(topDict(0, 0, 0))).size + between.size
        val charsetAt = cs + charStrings.size
        val privateAt = charsetAt + (charset?.size ?: 0)
        return start + index(listOf(topDict(cs, charsetAt, privateAt))) + between + charStrings + (charset ?: NONE) + privateDict
    }

    /** A CID-keyed CFF program whose FontDicts are [fontDicts], with no Private DICT. */
    fun cidCff(glyphs: List<ByteArray>, fontDicts: List<ByteArray>, fdSelect: ByteArray, charset: ByteArray? = null): ByteArray {
        val start = bytes(1, 0, 4, 4) + index(listOf("Test".encodeToByteArray()))
        val between = index(emptyList()) + index(emptyList())
        val charStrings = index(glyphs)
        val fdArray = index(fontDicts)
        fun topDict(cs: Int, charsetAt: Int, fdArrayAt: Int, fdSelectAt: Int): ByteArray = bytes(139, 139, 139, 12, 30) +
            int5(cs) + bytes(17) + (if (charset == null) NONE else int5(charsetAt) + bytes(15)) +
            int5(fdArrayAt) + bytes(12, 36) + int5(fdSelectAt) + bytes(12, 37)
        val cs = start.size + index(listOf(topDict(0, 0, 0, 0))).size + between.size
        val charsetAt = cs + charStrings.size
        val fdArrayAt = charsetAt + (charset?.size ?: 0)
        val fdSelectAt = fdArrayAt + fdArray.size
        return start + index(listOf(topDict(cs, charsetAt, fdArrayAt, fdSelectAt))) + between + charStrings +
            (charset ?: NONE) + fdArray + fdSelect
    }

    /**
     * A CFF2 program of two glyphs over one region, as in FontFormatTest. Glyph 1 is a 200-unit square at (100, 100)
     * whose first side is `200 50 1 blend`.
     */
    fun cff2Square(): ByteArray {
        val topDictSize = 3 * 5 + 1 + 2 + 1
        val header = bytes(2, 0, 5) + u16(topDictSize)
        val globalSubrs = u32(0)
        val glyph1 = num(100) + num(100) + bytes(21) + num(200) + num(50) + num(1) + bytes(16) + num(0) + bytes(5) +
            num(0) + num(200) + bytes(5) + num(-200) + num(0) + bytes(5)
        val charStrings = u32(2) + bytes(1, 1, 1, 1 + glyph1.size) + glyph1
        val privateDict = bytes(139, 22)
        val csOffset = header.size + topDictSize + globalSubrs.size
        val fdArrayOffset = csOffset + charStrings.size
        val fontDictSize = 5 + 5 + 1
        val privateOffset = fdArrayOffset + 4 + 1 + 2 + fontDictSize
        val fontDict = int5(privateDict.size) + int5(privateOffset) + bytes(18)
        val fdArray = u32(1) + bytes(1, 1, 1 + fontDict.size) + fontDict
        val vstoreOffset = privateOffset + privateDict.size
        val regionList = u16(1) + u16(1) + u16(0) + u16(0x4000) + u16(0x4000)
        val itemData = u16(0) + u16(0) + u16(1) + u16(0)
        val storeHeader = 2 + 4 + 2 + 4
        val store = u16(1) + u32(storeHeader) + u16(1) + u32(storeHeader + regionList.size) + regionList + itemData
        val topDict = int5(csOffset) + bytes(17) + int5(fdArrayOffset) + bytes(12, 36) + int5(vstoreOffset) + bytes(24)
        check(topDict.size == topDictSize)
        return header + topDict + globalSubrs + charStrings + fdArray + privateDict + u16(store.size) + store
    }
}
