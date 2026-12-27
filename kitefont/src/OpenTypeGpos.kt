package io.github.yuroyami.kitefont

/**
 * The positioning half of OpenType shaping: the `GPOS` table (OpenType 1.9, "GPOS: Glyph
 * Positioning Table").
 *
 * [position] works as HarfBuzz does on one run of glyphs in logical order. The lookups of the
 * `kern`, `dist`, `curs`, `mark`, `mkmk`, `abvm` and `blwm` features of the script and the
 * language apply in the order of the LookupList, each over the whole run. Every lookup type reads:
 * single (1), pair (2), cursive (3), mark to base (4), mark to ligature (5), mark to mark (6),
 * context (7), chained context (8) and extension (9). Device tables and variations are not read,
 * so the places are those of the default instance.
 *
 * The lookups are read from the bytes of the table while they apply, so a large class table
 * costs no memory.
 */
@KiteFontEngineApi
public class OpenTypeGpos private constructor(
    private val reader: LayoutReader,
    private val planner: LayoutPlanner,
    private val lookups: List<Lookup?>,
    private val gdef: Gdef,
) {
    /** The places of the glyphs of a run, in font units: the offset of each drawing from the pen, where y points up, and the advance after it. */
    public class Placement(public val xOffset: IntArray, public val yOffset: IntArray, public val advance: IntArray)

    /** The offset of a mark from the glyph it goes on, in font units. [y] points up. */
    public class Offset internal constructor(public val x: Int, public val y: Int)

    private class Lookup(val flag: Int, val markSet: Int, val types: IntArray, val subtables: IntArray)

    private val b get() = reader.bytes

    /** True when a text of [script] and [language] takes a `kern` feature, so the `kern` table does not count. */
    public fun kerns(script: String, language: String?): Boolean = hasFeature("kern", script, language)

    public fun hasFeature(tag: String, script: String, language: String?): Boolean = planner.featuresOf(script, language).any { it.tag == tag }

    /** The change of the space between [left] and [right] by the kerning of any script. */
    public fun kerning(left: Int, right: Int): Int {
        val glyphs = listOf(GsubGlyph(left, 0), GsubGlyph(right, 1))
        val run = Run(glyphs, Placement(IntArray(2), IntArray(2), IntArray(2)), false)
        for (index in planner.lookupsOf("kern") + planner.lookupsOf("dist")) {
            val lookup = lookups.getOrNull(index) ?: continue
            if (lookup.types.any { it == PAIR }) run.apply(lookup, 0)
        }
        return run.at.advance[0] + run.at.xOffset[1] - run.at.xOffset[0]
    }

    /**
     * Moves [glyphs], one run in logical order, from the places that [at] gives them, which hold their advances.
     * [script] and [language] are OpenType tags. [beforeFinish] can still change the advances before the marks find
     * their place over their base.
     *
     * With [vertical], the run goes down the page: [Placement.advance] counts downward, and [Placement.yOffset] still
     * upward. Marks attach, and pairs do not kern, as in HarfBuzz. A mark keeps to its base, so when [at] already holds the
     * offset of each glyph from its vertical origin, the marks go along with their bases. [rightToLeft] then has no effect.
     *
     * The glyphs can come from the caller. [GsubGlyph.setLigature] and [GsubGlyph.setLigatureComponent] then tell
     * which letter of a ligature a mark belongs to.
     */
    public fun position(
        glyphs: List<GsubGlyph>, at: Placement, script: String, language: String?, rightToLeft: Boolean,
        vertical: Boolean = false, beforeFinish: () -> Unit = {},
    ) {
        require(at.xOffset.size == glyphs.size && at.yOffset.size == glyphs.size && at.advance.size == glyphs.size) { "the places are not those of ${glyphs.size} glyphs" }
        val run = Run(glyphs, at, rightToLeft && !vertical, vertical)
        // lookup index -> whether a mark feature references it
        val active = HashMap<Int, Boolean>()
        val features = planner.featuresOf(script, language)
        val wanted = if (vertical) MARK_FEATURES else FEATURES
        val required = planner.requiredOf(script, language)
        for (f in features) {
            if (f.tag !in wanted && !(f === required && f.tag !in OPTIONAL)) continue
            val marks = f.tag == "mark" || f.tag == "mkmk"
            for (li in f.lookups) active[li] = active[li] == true || marks
        }
        for (li in active.keys.sorted()) {
            val lookup = lookups.getOrNull(li) ?: continue
            // A ZWJ is a glyph like any other to the mark features, as HarfBuzz's F_MANUAL_JOINERS asks.
            run.passesZwj = active[li] != true
            var i = 0
            while (i < glyphs.size && run.budget > 0) {
                val next = if (gdef.skips(glyphs[i], lookup.flag, lookup.markSet)) -1 else run.apply(lookup, i)
                i = if (next > i) next else i + 1
            }
        }
        beforeFinish()
        run.finish()
    }

    /**
     * Where the glyph [mark] goes on the glyph [base]: the offset of its origin from the origin of [base], or null when the
     * font has no anchors for the pair. With no [script], the lookups of every script count, else those of the
     * OpenType tags [script] and [language].
     */
    public fun baseOffset(base: Int, mark: Int, script: String? = null, language: String? = null): Offset? =
        offset(MARK_TO_BASE, GsubGlyph(base, 0), GsubGlyph(mark, 0, isMark = true), script, language)

    /** [baseOffset] for a [mark] that goes on another mark, [below]. */
    public fun stackOffset(below: Int, mark: Int, script: String? = null, language: String? = null): Offset? =
        offset(MARK_TO_MARK, GsubGlyph(below, 0, isMark = true), GsubGlyph(mark, 0, isMark = true), script, language)

    /**
     * [baseOffset] for a [mark] that goes on letter [component] of the glyph [ligature]. The first letter is 1, as in
     * [GsubGlyph.component]. A number past the last letter gives the last one.
     */
    public fun ligatureOffset(ligature: Int, mark: Int, component: Int, script: String? = null, language: String? = null): Offset? {
        val on = GsubGlyph(ligature, 0).also { it.setLigature(1, component) }
        return offset(MARK_TO_LIGATURE, on, GsubGlyph(mark, 0, isMark = true).also { it.setLigatureComponent(1, component) }, script, language)
    }

    private fun offset(type: Int, on: GsubGlyph, mark: GsubGlyph, script: String?, language: String?): Offset? {
        val indices = if (script == null) lookups.indices.toList() else {
            planner.featuresOf(script, language).filter { it.tag in MARK_FEATURES }.flatMap { it.lookups.asList() }.distinct().sorted()
        }
        var found: Offset? = null
        for (index in indices) {
            val lookup = lookups.getOrNull(index) ?: continue
            if (lookup.types.none { it == type } || gdef.skips(mark, lookup.flag, lookup.markSet)) continue
            val at = Placement(IntArray(2), IntArray(2), IntArray(2))
            if (Run(listOf(on, mark), at, false).apply(lookup, 1) < 0) continue
            val offset = Offset(at.xOffset[1], at.yOffset[1])
            // In a run, a later lookup moves the mark again. Without a script, the lookups of other scripts must not.
            if (script == null) return offset
            found = offset
        }
        return found
    }

    /* ─── Reading ─── */

    /** 0 outside the table, which no valid font reaches. */
    private fun u16(at: Int): Int = if (at < 0 || at > b.size - 2) 0 else ((b[at].toInt() and 0xFF) shl 8) or (b[at + 1].toInt() and 0xFF)

    private fun s16(at: Int): Int = u16(at).toShort().toInt()

    /** The index of [gid] in the coverage table at [at], or -1. */
    private fun coverage(at: Int, gid: Int): Int {
        val format = u16(at)
        var lo = 0
        var hi = u16(at + 2) - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (format == 1) {
                val g = u16(at + 4 + 2 * mid)
                if (gid < g) hi = mid - 1 else if (gid > g) lo = mid + 1 else return mid
            } else {
                val r = at + 4 + 6 * mid
                val start = u16(r)
                if (gid < start) hi = mid - 1 else if (gid > u16(r + 2)) lo = mid + 1 else return if (format == 2) u16(r + 4) + gid - start else -1
            }
        }
        return -1
    }

    /** The class of [gid] in the class definition at [offset] from [base]. A table that is missing gives class 0. */
    private fun classOf(base: Int, offset: Int, gid: Int): Int {
        if (offset == 0) return 0
        val at = base + offset
        if (u16(at) == 1) {
            val k = gid - u16(at + 2)
            return if (k in 0 until u16(at + 4)) u16(at + 6 + 2 * k) else 0
        }
        if (u16(at) != 2) return 0
        var lo = 0
        var hi = u16(at + 2) - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val r = at + 4 + 6 * mid
            if (gid < u16(r)) hi = mid - 1 else if (gid > u16(r + 2)) lo = mid + 1 else return u16(r + 4)
        }
        return 0
    }

    /** One run while the lookups apply. */
    private inner class Run(val glyphs: List<GsubGlyph>, val at: Placement, val rightToLeft: Boolean, val vertical: Boolean = false) {
        private val n = glyphs.size

        /** The distance from each attached glyph to the glyph it hangs on, 0 for none. */
        private val parent = IntArray(n)

        /** True for a glyph that hangs on another by a cursive attachment, not as a mark. */
        private val cursive = BooleanArray(n)
        var passesZwj = true

        /** What the run may spend on nested lookups and on searches, as HarfBuzz limits its operations. */
        var budget: Long = maxOf(n * 1024L, 16_384L)
        private var nesting = 0

        private fun hidden(g: GsubGlyph): Boolean =
            g.ignorable != null && !g.substituted && (g.ignorable != GsubGlyph.Ignorable.ZWJ || passesZwj)

        /** The next glyph from [from] in the direction of [step] that a lookup with [flag] sees, or -1. */
        private fun seek(from: Int, step: Int, flag: Int, markSet: Int): Int {
            var p = from + step
            while (p in 0 until n) {
                if (!hidden(glyphs[p]) && !gdef.skips(glyphs[p], flag, markSet)) return p
                budget--
                p += step
            }
            return -1
        }

        /** Applies the first subtable of [lookup] that matches at [i]; the index to go on from, or -1. */
        fun apply(lookup: Lookup, i: Int): Int {
            for (k in lookup.subtables.indices) {
                val s = lookup.subtables[k]
                val next = when (lookup.types[k]) {
                    SINGLE -> single(s, i)
                    PAIR -> pair(lookup, s, i)
                    CURSIVE -> cursive(lookup, s, i)
                    MARK_TO_BASE, MARK_TO_LIGATURE -> markToBase(s, i, lookup.types[k] == MARK_TO_LIGATURE)
                    MARK_TO_MARK -> markToMark(lookup, s, i)
                    CONTEXT -> context(lookup, s, i, chained = false)
                    CHAIN -> context(lookup, s, i, chained = true)
                    else -> -1
                }
                if (next >= 0) return next
            }
            return -1
        }

        /** Adds the value record of [format] at [v] to glyph [i]. */
        private fun value(v: Int, format: Int, i: Int) {
            var p = v
            if (format and 1 != 0) { at.xOffset[i] += s16(p); p += 2 }
            if (format and 2 != 0) { at.yOffset[i] += s16(p); p += 2 }
            if (format and 4 != 0) { if (!vertical) at.advance[i] += s16(p); p += 2 }
            // The font counts this one downward too.
            if (format and 8 != 0 && vertical) at.advance[i] += s16(p)
        }

        private fun size(format: Int): Int = 2 * (format and 0xFF).countOneBits()

        private fun single(s: Int, i: Int): Int {
            val c = coverage(s + u16(s + 2), glyphs[i].gid)
            if (c < 0) return -1
            val format = u16(s + 4)
            when (u16(s)) {
                1 -> value(s + 6, format, i)
                2 -> if (c < u16(s + 6)) value(s + 8 + c * size(format), format, i) else return -1
                else -> return -1
            }
            return i + 1
        }

        private fun pair(lookup: Lookup, s: Int, i: Int): Int {
            val c = coverage(s + u16(s + 2), glyphs[i].gid)
            if (c < 0) return -1
            val j = seek(i, 1, lookup.flag, lookup.markSet)
            if (j < 0) return -1
            val format1 = u16(s + 4)
            val format2 = u16(s + 6)
            val first = size(format1)
            val second = glyphs[j].gid
            val v = when (u16(s)) {
                1 -> {
                    if (c >= u16(s + 8)) return -1
                    val set = s + u16(s + 10 + 2 * c)
                    val record = 2 + first + size(format2)
                    var lo = 0
                    var hi = u16(set) - 1
                    var found = -1
                    while (lo <= hi && found < 0) {
                        val mid = (lo + hi) ushr 1
                        val g = u16(set + 2 + mid * record)
                        if (second < g) hi = mid - 1 else if (second > g) lo = mid + 1 else found = set + 4 + mid * record
                    }
                    if (found < 0) return -1
                    found
                }
                2 -> {
                    val class2 = classOf(s, u16(s + 10), second)
                    // Class 0 of the second glyph means that the pair has no rule, as in HarfBuzz.
                    if (class2 == 0) return -1
                    val class1 = classOf(s, u16(s + 8), glyphs[i].gid)
                    val count2 = u16(s + 14)
                    if (class1 >= u16(s + 12) || class2 >= count2) return -1
                    s + 16 + (class1 * count2 + class2) * (first + size(format2))
                }
                else -> return -1
            }
            value(v, format1, i)
            value(v + first, format2, j)
            return if (format2 != 0) j + 1 else j
        }

        private fun cursive(lookup: Lookup, s: Int, j: Int): Int {
            // The letters of a line that goes down the page do not join.
            if (vertical || u16(s) != 1) return -1
            val coverageAt = s + u16(s + 2)
            val count = u16(s + 4)
            val c = coverage(coverageAt, glyphs[j].gid)
            if (c !in 0 until count) return -1
            val entry = u16(s + 6 + 4 * c)
            if (entry == 0) return -1
            val i = seek(j, -1, lookup.flag, lookup.markSet)
            if (i < 0) return -1
            val d = coverage(coverageAt, glyphs[i].gid)
            if (d !in 0 until count) return -1
            val exit = u16(s + 8 + 4 * d)
            if (exit == 0) return -1
            val entryX = s16(s + entry + 2)
            val exitX = s16(s + exit + 2)
            if (rightToLeft) {
                val x = exitX + at.xOffset[i]
                at.advance[i] -= x
                at.xOffset[i] -= x
                at.advance[j] = entryX + at.xOffset[j]
            } else {
                at.advance[i] = exitX + at.xOffset[i]
                val x = entryX + at.xOffset[j]
                at.advance[j] -= x
                at.xOffset[j] -= x
            }
            // With the RightToLeft flag, the last letter stays on the baseline and the ones before hang on it.
            var child = i
            var on = j
            var y = s16(s + entry + 4) - s16(s + exit + 4)
            if (lookup.flag and Gdef.RIGHT_TO_LEFT == 0) { child = j; on = i; y = -y }
            turnChain(child, on)
            cursive[child] = true
            parent[child] = on - child
            at.yOffset[child] = y
            // A glyph cannot hang on its own child.
            if (parent[on] == child - on) { parent[on] = 0; at.yOffset[on] = 0 }
            return j + 1
        }

        /** A child that hung on another glyph turns its old chain around, so that the chain hangs on it. */
        private fun turnChain(child: Int, newParent: Int) {
            val chain = ArrayList<Int>()
            var i = child
            while (cursive[i] && parent[i] != 0 && chain.size < n) {
                val next = i + parent[i]
                if (next == newParent) break
                chain += i
                i = next
            }
            for (k in chain.indices.reversed()) {
                val from = chain[k]
                val to = from + parent[from]
                at.yOffset[to] = -at.yOffset[from]
                parent[to] = from - to
                cursive[to] = true
                parent[from] = 0
            }
        }

        private fun markToBase(s: Int, i: Int, ligature: Boolean): Int {
            val mark = coverage(s + u16(s + 2), glyphs[i].gid)
            if (mark < 0) return -1
            val bases = s + u16(s + 4)
            // The nearest glyph before the mark that is no mark itself.
            var j = i - 1
            while (j >= 0) {
                val g = glyphs[j]
                if (gdef.classOf(g) != Gdef.MARK && !hidden(g) && (startsPart(j) || coverage(bases, g.gid) >= 0)) break
                budget--
                j--
            }
            if (j < 0) return -1
            val base = coverage(bases, glyphs[j].gid)
            if (base < 0) return -1
            val classes = u16(s + 6)
            val array = s + u16(s + 10)
            if (base >= u16(array)) return -1
            if (!ligature) return attach(s, mark, i, j, array, array + 2 + 2 * base * classes, classes)
            val components = array + u16(array + 2 + 2 * base)
            val count = u16(components)
            if (count == 0) return -1
            val m = glyphs[i]
            val lig = glyphs[j]
            // A mark of the ligature goes on its own letter, any other mark on the last one.
            val part = if (lig.ligId != 0 && lig.ligId == m.ligId && m.component > 0) minOf(count, m.component) - 1 else count - 1
            return attach(s, mark, i, j, components, components + 2 + 2 * part * classes, classes)
        }

        /** Of the parts of a multiple substitution, only the first takes marks, unless the font lists another as a base. */
        private fun startsPart(j: Int): Boolean {
            val g = glyphs[j]
            if (!g.multiplied || g.component == 0 || j == 0) return true
            val before = glyphs[j - 1]
            return gdef.classOf(before) == Gdef.MARK || before.ligId != g.ligId || before.component + 1 != g.component
        }

        private fun markToMark(lookup: Lookup, s: Int, i: Int): Int {
            val mark = coverage(s + u16(s + 2), glyphs[i].gid)
            if (mark < 0) return -1
            val j = seek(i, -1, lookup.flag and 0xE.inv(), lookup.markSet)
            if (j < 0 || gdef.classOf(glyphs[j]) != Gdef.MARK) return -1
            val a = glyphs[i]
            val z = glyphs[j]
            val together = if (a.ligId == z.ligId) a.ligId == 0 || a.component == z.component
            else a.ligId > 0 && a.component == 0 || z.ligId > 0 && z.component == 0
            if (!together) return -1
            val on = coverage(s + u16(s + 4), z.gid)
            val classes = u16(s + 6)
            val array = s + u16(s + 10)
            if (on !in 0 until u16(array)) return -1
            return attach(s, mark, i, j, array, array + 2 + 2 * on * classes, classes)
        }

        /** Puts mark [i] on glyph [j], whose anchors start at [row], as offsets from [anchors]. */
        private fun attach(s: Int, mark: Int, i: Int, j: Int, anchors: Int, row: Int, classes: Int): Int {
            val marks = s + u16(s + 8)
            if (mark >= u16(marks)) return -1
            val markClass = u16(marks + 2 + 4 * mark)
            if (markClass >= classes) return -1
            val offset = u16(row + 2 * markClass)
            if (offset == 0) return -1
            val m = marks + u16(marks + 4 + 4 * mark)
            val a = anchors + offset
            at.xOffset[i] = s16(a + 2) - s16(m + 2)
            at.yOffset[i] = s16(a + 4) - s16(m + 4)
            parent[i] = j - i
            cursive[i] = false
            return i + 1
        }

        /** Whether [gid] matches [value], a glyph id, a class or an offset of a coverage, by [format]. */
        private fun matches(s: Int, format: Int, classes: Int, value: Int, gid: Int): Boolean = when (format) {
            1 -> gid == value
            2 -> classOf(s, classes, gid) == value
            else -> coverage(s + value, gid) >= 0
        }

        private fun context(lookup: Lookup, s: Int, i: Int, chained: Boolean): Int {
            val gid = glyphs[i].gid
            when (val format = u16(s)) {
                1, 2 -> {
                    val c = coverage(s + u16(s + 2), gid)
                    if (c < 0) return -1
                    val classed = format == 2
                    val inputClasses = if (classed) u16(s + (if (chained) 6 else 4)) else 0
                    val backClasses = if (classed) u16(s + 4) else 0
                    val aheadClasses = if (classed) u16(s + 8) else 0
                    val sets = s + if (!classed) 4 else if (chained) 10 else 6
                    val index = if (classed) classOf(s, inputClasses, gid) else c
                    if (index >= u16(sets) || u16(sets + 2 + 2 * index) == 0) return -1
                    val set = s + u16(sets + 2 + 2 * index)
                    for (k in 0 until u16(set)) {
                        if (--budget < 0) return -1
                        var p = set + u16(set + 2 + 2 * k)
                        var back = 0
                        var backAt = 0
                        var ahead = 0
                        var aheadAt = 0
                        val inputAt: Int
                        val input: Int
                        val records: Int
                        val recordsAt: Int
                        if (chained) {
                            back = u16(p); backAt = p + 2; p = backAt + 2 * back
                            input = maxOf(1, u16(p)); inputAt = p + 2; p = inputAt + 2 * (input - 1)
                            ahead = u16(p); aheadAt = p + 2; p = aheadAt + 2 * ahead
                            records = u16(p); recordsAt = p + 2
                        } else {
                            input = maxOf(1, u16(p)); records = u16(p + 2); inputAt = p + 4; recordsAt = inputAt + 2 * (input - 1)
                        }
                        val positions = input(lookup, s, i, input, format, inputClasses, inputAt) ?: continue
                        if (!around(lookup, s, i, -1, back, format, backClasses, backAt)) continue
                        if (!around(lookup, s, positions.last(), 1, ahead, format, aheadClasses, aheadAt)) continue
                        return nested(positions, records, recordsAt)
                    }
                    return -1
                }
                3 -> {
                    var back = 0
                    var ahead = 0
                    var aheadAt = 0
                    val input: Int
                    val inputAt: Int
                    val records: Int
                    val recordsAt: Int
                    if (chained) {
                        back = u16(s + 2)
                        val p = s + 4 + 2 * back
                        input = u16(p); inputAt = p + 2
                        val q = inputAt + 2 * input
                        ahead = u16(q); aheadAt = q + 2
                        records = u16(aheadAt + 2 * ahead); recordsAt = aheadAt + 2 * ahead + 2
                    } else {
                        input = u16(s + 2); records = u16(s + 4); inputAt = s + 6; recordsAt = inputAt + 2 * input
                    }
                    if (input == 0 || !matches(s, 3, 0, u16(inputAt), gid)) return -1
                    val positions = input(lookup, s, i, input, 3, 0, inputAt + 2) ?: return -1
                    if (!around(lookup, s, i, -1, back, 3, 0, s + 4)) return -1
                    if (!around(lookup, s, positions.last(), 1, ahead, 3, 0, aheadAt)) return -1
                    return nested(positions, records, recordsAt)
                }
                else -> return -1
            }
        }

        /** The places of the [count] input glyphs from [i], when those after the first match the values at [values]. */
        private fun input(lookup: Lookup, s: Int, i: Int, count: Int, format: Int, classes: Int, values: Int): IntArray? {
            if (count > n - i) return null
            val positions = IntArray(count)
            positions[0] = i
            var p = i
            for (k in 1 until count) {
                p = seek(p, 1, lookup.flag, lookup.markSet)
                if (p < 0 || !matches(s, format, classes, u16(values + 2 * (k - 1)), glyphs[p].gid)) return null
                positions[k] = p
            }
            return positions
        }

        private fun around(lookup: Lookup, s: Int, from: Int, step: Int, count: Int, format: Int, classes: Int, values: Int): Boolean {
            var p = from
            for (k in 0 until count) {
                p = seek(p, step, lookup.flag, lookup.markSet)
                if (p < 0 || !matches(s, format, classes, u16(values + 2 * k), glyphs[p].gid)) return false
            }
            return true
        }

        private fun nested(positions: IntArray, count: Int, records: Int): Int {
            if (nesting < MAX_NESTING) {
                nesting++
                for (k in 0 until count) {
                    if (--budget < 0) break
                    val p = positions.getOrNull(u16(records + 4 * k)) ?: continue
                    apply(lookups.getOrNull(u16(records + 4 * k + 2)) ?: continue, p)
                }
                nesting--
            }
            return positions.last() + 1
        }

        /** Turns the offsets of attached glyphs, which count from the glyph they hang on, into offsets from the pen. */
        fun finish() {
            // The pen before each glyph, in logical order.
            val pen = IntArray(n + 1)
            for (i in 0 until n) pen[i + 1] = pen[i] + at.advance[i]
            val done = BooleanArray(n)
            val stack = ArrayList<Int>()
            for (start in 0 until n) {
                var i = start
                while (!done[i]) {
                    done[i] = true
                    stack += i
                    if (parent[i] == 0) break
                    i += parent[i]
                }
                while (stack.isNotEmpty()) {
                    val k = stack.removeAt(stack.size - 1)
                    val on = k + parent[k]
                    if (on == k) continue
                    at.yOffset[k] += at.yOffset[on]
                    if (cursive[k]) continue
                    at.xOffset[k] += at.xOffset[on]
                    // From the start of the mark back to the start of its base.
                    if (vertical) at.yOffset[k] += pen[k] - pen[on]
                    else at.xOffset[k] += if (rightToLeft) pen[k + 1] - pen[on + 1] else pen[on] - pen[k]
                }
            }
        }
    }

    public companion object {
        private const val SINGLE = 1
        private const val PAIR = 2
        private const val CURSIVE = 3
        private const val MARK_TO_BASE = 4
        private const val MARK_TO_LIGATURE = 5
        private const val MARK_TO_MARK = 6
        private const val CONTEXT = 7
        private const val CHAIN = 8
        private const val EXTENSION = 9

        /** The features that apply without being asked for. */
        private val FEATURES = setOf("kern", "dist", "curs", "mark", "mkmk", "abvm", "blwm")

        /** Those of [FEATURES] that place marks, which also apply to a line that goes down the page. */
        private val MARK_FEATURES = setOf("mark", "mkmk", "abvm", "blwm")

        /** Features that a caller turns on, which apply here only when a font requires them. */
        private val OPTIONAL = setOf("cpsp", "halt", "palt", "valt", "vhal", "vkrn", "vpal", "lfbd", "rtbd", "opbd")

        /** Nested lookups go no deeper, as HarfBuzz's HB_MAX_NESTING_LEVEL. */
        private const val MAX_NESTING = 64

        /** The GPOS table [table], or null when it has no lookup that reads. */
        public fun from(table: ByteArray?, gdef: Gdef): OpenTypeGpos? {
            table ?: return null
            return runCatching {
                val r = LayoutReader(table)
                r.seek(4)
                val scriptList = r.u16()
                val featureList = r.u16()
                val lookupList = r.u16()
                val l = r.at(lookupList)
                val lookups = l.u16s(l.count()).map { offset -> runCatching { lookup(r.at(lookupList + offset), lookupList + offset) }.getOrNull() }
                if (lookups.all { it == null }) null else OpenTypeGpos(r, LayoutPlanner.read(r, scriptList, featureList), lookups, gdef)
            }.getOrNull()
        }

        private fun lookup(r: LayoutReader, base: Int): Lookup {
            val type = r.u16()
            val flag = r.u16()
            val offsets = r.u16s(r.count())
            val markSet = if (flag and Gdef.USE_MARK_FILTERING_SET != 0) r.u16() else 0
            val types = IntArray(offsets.size) { type }
            for (k in offsets.indices) {
                offsets[k] += base
                if (type != EXTENSION) continue
                val e = r.at(offsets[k] + 2)
                types[k] = e.u16()
                offsets[k] += e.offset32()
            }
            return Lookup(flag, markSet, types, offsets)
        }
    }
}
