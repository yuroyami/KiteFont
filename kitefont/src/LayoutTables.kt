package io.github.yuroyami.kitefont

/**
 * Reads the numbers of a GSUB, GPOS, GDEF or `kern` table. Each read is checked against the end of
 * the table, and [budget] limits all reads together, since offsets can name the same bytes again
 * and again.
 */
internal class LayoutReader(val bytes: ByteArray, private val budget: Budget = Budget(bytes.size)) {

    /** What the parse of one table may read. */
    class Budget(size: Int) { var reads: Long = size * 8L + 65_536 }

    private var p = 0

    fun seek(at: Int) { p = at }

    /** A reader of the same table at [at], with the same budget. */
    fun at(at: Int): LayoutReader = LayoutReader(bytes, budget).also { it.seek(at) }

    fun u16(): Int {
        if (--budget.reads < 0) throw FontFormatException("layout table: its offsets name too much data")
        if (p < 0 || p > bytes.size - 2) throw FontFormatException("layout table: read at $p of ${bytes.size} bytes")
        val v = ((bytes[p].toInt() and 0xFF) shl 8) or (bytes[p + 1].toInt() and 0xFF)
        p += 2
        return v
    }

    fun s16(): Int = u16().toShort().toInt()

    /** A 32-bit offset, which has to fall in the table. */
    fun offset32(): Int {
        val v = (u16() shl 16) or u16()
        if (v !in 0..bytes.size) throw FontFormatException("layout table: offset $v of ${bytes.size} bytes")
        return v
    }

    fun tag(): String { val a = u16(); val b = u16(); return charArrayOf((a shr 8).toChar(), (a and 0xFF).toChar(), (b shr 8).toChar(), (b and 0xFF).toChar()).concatToString() }

    /** A count of records of [size] bytes each, which the table has to have room for. */
    fun count(size: Int = 2, minus: Int = 0): Int = checked(maxOf(0, u16() - minus), size)

    fun checked(n: Int, size: Int): Int {
        if (n.toLong() * size > bytes.size - p) throw FontFormatException("layout table: $n records of $size bytes at $p of ${bytes.size}")
        return n
    }

    fun u16s(n: Int): IntArray { checked(n, 2); return IntArray(n) { u16() } }
}

/** The sorted ranges of a coverage or class definition table, and the first value of each. */
private fun search(starts: IntArray, ends: IntArray, gid: Int): Int {
    var lo = 0
    var hi = starts.size - 1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        when {
            gid < starts[mid] -> hi = mid - 1
            gid > ends[mid] -> lo = mid + 1
            else -> return mid
        }
    }
    return -1
}

/** A coverage table: the index of each glyph it lists. */
internal class Coverage(private val starts: IntArray, private val ends: IntArray, private val firstIndex: IntArray) {
    fun indexOf(gid: Int): Int {
        val i = search(starts, ends, gid)
        return if (i < 0) -1 else firstIndex[i] + (gid - starts[i])
    }

    operator fun contains(gid: Int): Boolean = search(starts, ends, gid) >= 0
}

/** A class definition table: the class of a glyph, 0 for any glyph it does not list. */
internal class ClassDef(private val starts: IntArray, private val ends: IntArray, private val classes: IntArray) {
    fun classOf(gid: Int): Int {
        val i = search(starts, ends, gid)
        return if (i < 0) 0 else classes[i]
    }

    companion object { val EMPTY = ClassDef(IntArray(0), IntArray(0), IntArray(0)) }
}

/** The coverages and class definitions of one table, each read once however many offsets name it. */
internal class LayoutShared(private val reader: LayoutReader) {
    private val coverages = HashMap<Int, Coverage>()
    private val classDefs = HashMap<Int, ClassDef>()

    fun coverage(at: Int): Coverage = coverages.getOrPut(at) {
        val r = reader.at(at)
        when (r.u16()) {
            1 -> { val glyphs = r.u16s(r.count()); Coverage(glyphs, glyphs, IntArray(glyphs.size) { it }) }
            2 -> {
                val n = r.count(6)
                val starts = IntArray(n); val ends = IntArray(n); val first = IntArray(n)
                for (i in 0 until n) { starts[i] = r.u16(); ends[i] = r.u16(); first[i] = r.u16() }
                Coverage(starts, ends, first)
            }
            else -> Coverage(IntArray(0), IntArray(0), IntArray(0))
        }
    }

    /** The class definition at [offset] from [base], or one that puts every glyph in class 0 when [offset] is 0. */
    fun classDef(base: Int, offset: Int): ClassDef = if (offset == 0) ClassDef.EMPTY else classDefs.getOrPut(base + offset) {
        val r = reader.at(base + offset)
        when (r.u16()) {
            1 -> {
                val start = r.u16()
                val classes = r.u16s(r.count())
                val glyphs = IntArray(classes.size) { start + it }
                ClassDef(glyphs, glyphs, classes)
            }
            2 -> {
                val n = r.count(6)
                val starts = IntArray(n); val ends = IntArray(n); val classes = IntArray(n)
                for (i in 0 until n) { starts[i] = r.u16(); ends[i] = r.u16(); classes[i] = r.u16() }
                ClassDef(starts, ends, classes)
            }
            else -> ClassDef.EMPTY
        }
    }
}

/** The glyph classes, the mark attachment classes and the mark sets of GDEF, which the lookup flags read. */
@KiteFontEngineApi
public class Gdef internal constructor(private val glyphClasses: ClassDef?, private val markAttach: ClassDef, private val markSets: List<Coverage>, private val table: ByteArray? = null) {

    /** The LigCaretList: where it starts, the glyphs that it covers, and the offsets of their places. */
    private class Carets(val start: Int, val coverage: Coverage, val glyphs: IntArray)

    private val carets by lazy {
        orNull {
            table?.let {
                val r = LayoutReader(it)
                r.seek(8)
                val start = r.u16()
                if (start == 0) return@let null
                r.seek(start)
                val coverage = LayoutShared(r).coverage(start + r.u16())
                Carets(start, coverage, r.u16s(r.count()))
            }
        }
    }

    /**
     * The [count] places between the letters of the ligature [gid] in font units, from the left. It is null when the font lists
     * none or another number of them, or a place at a point of the outline (format 2).
     */
    internal fun ligatureCarets(gid: Int, count: Int): IntArray? {
        val list = carets ?: return null
        val index = list.coverage.indexOf(gid)
        val glyph = list.start + (list.glyphs.getOrNull(index) ?: return null)
        return orNull {
            val at = LayoutReader(table!!).at(glyph)
            if (at.count() != count) return null
            val places = at.u16s(count).map { offset ->
                val value = at.at(glyph + offset)
                if (value.u16() == 2) return null
                value.s16()
            }
            places.sorted().toIntArray()
        }
    }

    /** The class of [g]. Without a class table, it comes from what the shaper knows about the glyph. */
    public fun classOf(g: GsubGlyph): Int {
        // HarfBuzz gives a glyph that a shaper inserted no class until a lookup replaces it.
        if (g.inserted && !g.substituted) return 0
        glyphClasses?.let { return it.classOf(g.gid) }
        return when {
            g.isMark -> MARK
            g.ligated && !g.multiplied -> LIGATURE
            else -> BASE
        }
    }

    /** True when a lookup with [flag] and [markSet] passes over [g] (OpenType 1.9, "Lookup Table"). */
    internal fun skips(g: GsubGlyph, flag: Int, markSet: Int): Boolean {
        if (flag and 0xFF1E == 0) return false
        return when (classOf(g)) {
            BASE -> flag and IGNORE_BASE != 0
            LIGATURE -> flag and IGNORE_LIGATURES != 0
            MARK -> when {
                flag and IGNORE_MARKS != 0 -> true
                flag and USE_MARK_FILTERING_SET != 0 -> markSets.getOrNull(markSet)?.contains(g.gid) != true
                flag and MARK_ATTACHMENT_TYPE != 0 -> markAttach.classOf(g.gid) != (flag ushr 8)
                else -> false
            }
            else -> false
        }
    }

    public companion object {
        public const val BASE: Int = 1
        public const val LIGATURE: Int = 2
        public const val MARK: Int = 3

        internal const val RIGHT_TO_LEFT = 0x1
        internal const val IGNORE_BASE = 0x2
        internal const val IGNORE_LIGATURES = 0x4
        internal const val IGNORE_MARKS = 0x8
        internal const val USE_MARK_FILTERING_SET = 0x10
        internal const val MARK_ATTACHMENT_TYPE = 0xFF00

        /** For a font with no usable GDEF. */
        public val NONE: Gdef = Gdef(null, ClassDef.EMPTY, emptyList())

        public fun from(table: ByteArray?): Gdef {
            table ?: return NONE
            return orNull {
                val r = LayoutReader(table)
                r.u16()
                val minor = r.u16()
                val classOff = r.u16()
                r.u16(); r.u16() // AttachList, LigCaretList
                val markAttachOff = r.u16()
                val markSetsOff = if (minor >= 2) r.u16() else 0
                val shared = LayoutShared(r)
                val markSets = if (markSetsOff == 0) emptyList() else {
                    val s = r.at(markSetsOff)
                    s.u16()
                    List(s.count(4)) { shared.coverage(markSetsOff + s.offset32()) }
                }
                Gdef(if (classOff == 0) null else shared.classDef(0, classOff), shared.classDef(0, markAttachOff), markSets, table)
            } ?: NONE
        }
    }
}

/** The script and feature lists of a GSUB or GPOS table: which lookups a text of one script and language takes. */
internal class LayoutPlanner(private val scripts: Map<String, Script>, private val features: List<Feature>) {
    class LangSys(val required: Int, val features: IntArray)
    class Script(val default: LangSys?, val languages: Map<String, LangSys>)
    class Feature(val tag: String, val lookups: IntArray)

    fun hasScript(tag: String): Boolean = tag in scripts

    private fun scriptOf(tag: String): Script? = TextShaper.sameScript(tag).firstNotNullOfOrNull { scripts[it] }
        ?: scripts["DFLT"] ?: scripts["dflt"] ?: scripts["latn"]

    /** True when the script that a text of [script] takes has a language system of its own for [language]. */
    fun hasLanguage(script: String, language: String): Boolean = scriptOf(script)?.languages?.containsKey(language) == true

    fun hasFeature(test: (String) -> Boolean): Boolean = features.any { test(it.tag) }

    /**
     * The features of [script] and [language], the required one first. Of several features with one tag, only the first counts,
     * besides the required one. A script the font lacks falls back as in HarfBuzz.
     */
    fun featuresOf(script: String, language: String?): List<Feature> {
        val system = systemOf(script, language) ?: return emptyList()
        return (listOfNotNull(features.getOrNull(system.required)) + firstOfEachTag(system)).distinct()
    }

    /** The features of [script] and [language] without the required one, the first of each tag. */
    fun optionalOf(script: String, language: String?): List<Feature> = systemOf(script, language)?.let(::firstOfEachTag).orEmpty()

    private fun firstOfEachTag(system: LangSys): List<Feature> = system.features.asList().mapNotNull { features.getOrNull(it) }.distinctBy { it.tag }

    /** The feature that a text of [script] and [language] always takes, or null when the font names none. */
    fun requiredOf(script: String, language: String?): Feature? = systemOf(script, language)?.let { features.getOrNull(it.required) }

    private fun systemOf(script: String, language: String?): LangSys? =
        scriptOf(script)?.let { s -> language?.let { s.languages[it] } ?: s.languages["dflt"] ?: s.default }

    /** The lookups of every feature tagged [tag], whatever its script, in order. */
    fun lookupsOf(tag: String): List<Int> = features.filter { it.tag == tag }.flatMap { it.lookups.asList() }.distinct().sorted()

    companion object {
        val EMPTY = LayoutPlanner(emptyMap(), emptyList())

        fun read(r: LayoutReader, scriptList: Int, featureList: Int): LayoutPlanner {
            fun langSys(at: Int): LangSys {
                val l = r.at(at)
                l.u16() // lookupOrder
                val required = l.u16().let { if (it == 0xFFFF) -1 else it }
                return LangSys(required, l.u16s(l.count()))
            }
            // Scripts can share their language systems.
            val systems = HashMap<Int, LangSys?>()
            fun system(at: Int): LangSys? = systems.getOrPut(at) { orNull { langSys(at) } }
            fun script(at: Int): Script {
                val sr = r.at(at)
                val default = sr.u16()
                val languages = HashMap<String, LangSys>()
                repeat(sr.count(6)) { val language = sr.tag(); system(at + sr.u16())?.let { languages[language] = it } }
                return Script(if (default == 0) null else system(at + default), languages)
            }
            // So can tags share their script.
            val shared = HashMap<Int, Script?>()
            val scripts = HashMap<String, Script>()
            val s = r.at(scriptList)
            repeat(s.count(6)) {
                val tag = s.tag()
                val at = scriptList + s.u16()
                shared.getOrPut(at) { orNull { script(at) } }?.let { scripts[tag] = it }
            }
            val f = r.at(featureList)
            val features = List(f.count(6)) {
                val tag = f.tag()
                val at = featureList + f.u16()
                orNull {
                    val fr = r.at(at)
                    fr.u16() // featureParams
                    Feature(tag, fr.u16s(fr.count()))
                } ?: Feature(tag, IntArray(0))
            }
            return LayoutPlanner(scripts, features)
        }
    }
}
