package io.github.yuroyami.kitefont

/**
 * Shapes text in one font: it turns a string into glyphs with their places.
 *
 * [shape] resolves the bidi levels of the text by UAX #9 and splits it into runs of one script and
 * one direction. Each run goes through the font's GSUB with the shaper of its script, Arabic
 * joining forms included. GPOS then places the marks and kerns the glyphs. The glyphs come back
 * from the left, each at its place on the line, with the text it stands for.
 *
 * ```kotlin
 * val shaper = KiteShaper(KiteFont.parse(fontBytes))
 * val line = shaper.shape("سلام", size = 16.0)       // four glyphs, joined, drawn right to left
 * ```
 *
 * Threads can share one shaper.
 */
public class KiteShaper(
    /** The font that gives the glyphs. */
    public val font: KiteFont,
) {
    /**
     * [text] as one line of glyphs at the font size [size]. All numbers of the result are in the
     * unit of [size]. A line break or a tab is drawn as a space.
     *
     * ```kotlin
     * shaper.shape("ţară", size = 16.0) { language = "ro" }
     * ```
     */
    public fun shape(text: String, size: Double, options: ShapeOptions.() -> Unit = {}): ShapedLine {
        val asked = ShapeOptions().apply(options)
        // One rounding for each number, so that 2071 units at size 100 are 207.1.
        val em = font.unitsPerEm
        fun scaled(units: Double) = units * size / em
        fun scaled(units: Long) = units * size / em
        val cps = codePoints(text)
        val starts = IntArray(cps.size + 1)
        for (i in cps.indices) starts[i + 1] = starts[i] + if (cps[i] >= 0x10000) 2 else 1
        val paraLevel = when (asked.rightToLeft) { true -> 1; false -> 0; null -> Bidi.baseLevel(cps) }
        val levels = if (cps.isEmpty()) IntArray(0) else Bidi.lineLevels(cps, Bidi.resolveLevels(cps, paraLevel), paraLevel)
        for (i in cps.indices) if (cps[i] == '\t'.code || cps[i] == '\n'.code || cps[i] == '\r'.code) cps[i] = ' '.code

        val logical = ArrayList<Placed>(cps.size)
        val scripts = scripts(cps)
        val language = asked.language?.let { OpenTypeLanguage.tagOf(it) }
        var i = 0
        while (i < cps.size) {
            var end = i + 1
            while (end < cps.size && levels[end] == levels[i] && scripts[end] == scripts[i]) end++
            shapeRun(cps.copyOfRange(i, end), i, levels[i], language, asked.ligatures, logical)
            i = end
        }
        // The text of a character that draws nothing goes with the glyph before it, or at the start of the line with the one after it.
        val told = logical.filter { !it.invisible && it.textEnd > it.textStart }.sortedBy { it.textStart }
        for ((k, g) in told.withIndex()) {
            if (k == 0) g.textStart = 0
            g.textEnd = if (k + 1 < told.size) told[k + 1].textStart else cps.size
        }

        val order = Bidi.reorderVisually(IntArray(logical.size) { logical[it].level })
        val out = ArrayList<ShapedGlyph>(logical.size)
        // Font units, so that rounding does not add up along the line.
        var pen = 0L
        for (k in order) {
            val g = logical[k]
            if (!g.invisible) {
                val from = starts[g.textStart]
                val to = starts[g.textEnd]
                out += ShapedGlyph(g.gid, scaled(pen + g.dx), scaled(g.dy.toLong()), scaled(g.advance.toLong()), from, to, text.substring(from, to), g.level % 2 == 1)
            }
            pen += g.advance
        }
        return ShapedLine(text, out, scaled(pen), scaled(font.ascent), scaled(font.descent), paraLevel == 1)
    }

    /** A glyph in logical order while the line is shaped, in font units. */
    private class Placed(
        val gid: Int, val dx: Int, val dy: Int, val advance: Int, var textStart: Int, var textEnd: Int, val level: Int, val invisible: Boolean,
    )

    /** Shapes [run], characters of one script and one direction that start at [start] of the line, into [out]. */
    private fun shapeRun(run: IntArray, start: Int, level: Int, language: String?, ligatures: Boolean, out: MutableList<Placed>) {
        val gsub = font.gsub ?: OpenTypeGsub.EMPTY
        val gpos = font.gpos
        val script = TextShaper.script(run, gsub)
        val forms = if (ArabicJoining.hasArabic(run)) ArabicJoining.forms(run) else null
        val rtl = level % 2 == 1
        val glyphs: List<GsubGlyph> = TextShaper.shape(
            font, gsub, script, run, IntArray(run.size) { font.gidFor(run[it]) }, forms, ligatures, BooleanArray(run.size) { rtl },
            language, markFeature = gpos?.hasFeature("mark", script, language) == true,
        )
        val at = place(glyphs, gsub, gpos, script, language, rtl)

        // Each cluster runs to the start of the next one that has a visible glyph, and its first glyph stands for its text.
        val visible = glyphs.filterNot(::invisible)
        val clusters = visible.map { it.cluster }.distinct().sorted()
        val end = HashMap<Int, Int>()
        for ((k, c) in clusters.withIndex()) end[c] = clusters.getOrElse(k + 1) { run.size }
        for ((k, g) in glyphs.withIndex()) {
            val hidden = invisible(g)
            val to = if (hidden) null else end.remove(g.cluster)
            val from = if (to != null && g.cluster == clusters[0]) 0 else g.cluster
            out += Placed(g.gid, at.xOffset[k], at.yOffset[k], at.advance[k], start + from, start + (to ?: from), level, hidden)
        }
    }

    private fun invisible(g: GsubGlyph): Boolean = g.shaperData and TextShaper.INVISIBLE != 0

    /** The places of [glyphs]: their advances, kerned, with the marks on their letters. */
    private fun place(glyphs: List<GsubGlyph>, gsub: OpenTypeGsub, gpos: OpenTypeGpos?, script: String, language: String?, rtl: Boolean): OpenTypeGpos.Placement {
        val n = glyphs.size
        val at = OpenTypeGpos.Placement(IntArray(n), IntArray(n), IntArray(n) { k ->
            val g = glyphs[k]
            if (g.space != 0 && !g.ligated) Spaces.width(g.space, font) else font.advance(g.gid)
        })
        val syllabic = IndicShaper.handles(script, gsub) || KhmerShaper.handles(script)
        val universal = MyanmarShaper.handles(script, gsub) || UseShaper.handles(script, gsub)
        // Marks take no room of their own. HarfBuzz clears their advances before GPOS for some scripts, after it for others, and never for a few.
        fun clearMarks() {
            for ((k, g) in glyphs.withIndex()) {
                if (font.gdef.classOf(g) != Gdef.MARK) continue
                // With no GPOS to place it, the mark moves back over the letter before it.
                if (gpos == null && !rtl) at.xOffset[k] -= at.advance[k]
                at.advance[k] = 0
            }
        }
        val marks = TextShaper.markAdvance(script, gsub)
        fun finishAdvances() {
            if (marks == TextShaper.MarkAdvance.CLEARED_AFTER) clearMarks()
            for ((k, g) in glyphs.withIndex()) if (invisible(g)) { at.advance[k] = 0; at.xOffset[k] = 0; at.yOffset[k] = 0 }
        }
        if (marks == TextShaper.MarkAdvance.CLEARED_BEFORE) clearMarks()
        val kern = font.kernTable?.takeIf { !syllabic && !universal && script != "thai" && script != "lao " && gpos?.kerns(script, language) != true }
        gpos?.position(glyphs, at, script, language, rtl) {
            if (kern != null) kern(glyphs, at, kern, rtl)
            finishAdvances()
        }
        if (gpos == null) {
            if (kern != null) kern(glyphs, at, kern, rtl)
            finishAdvances()
        }
        return at
    }

    /** The pairs of the `kern` table, which are pairs of neighbours on the line, marks and hidden characters aside. */
    private fun kern(glyphs: List<GsubGlyph>, at: OpenTypeGpos.Placement, table: KernTable, rtl: Boolean) {
        var before = -1
        for (step in glyphs.indices) {
            val k = if (rtl) glyphs.size - 1 - step else step
            if (invisible(glyphs[k]) || font.gdef.classOf(glyphs[k]) == Gdef.MARK) continue
            if (before >= 0) {
                val value = table.between(glyphs[before].gid, glyphs[k].gid)
                // HarfBuzz gives half of the space to each glyph.
                at.advance[before] += value shr 1
                at.advance[k] += value - (value shr 1)
                at.xOffset[k] += value - (value shr 1)
            }
            before = k
        }
    }

    private companion object {
        /**
         * The script of each character (UAX #24). A character of no script of its own, such as a digit or
         * a space, goes with the text before it, or at the start of the line with the text after it. A
         * closing bracket takes the script of its opening bracket.
         */
        fun scripts(cps: IntArray): Array<String?> {
            val out = arrayOfNulls<String>(cps.size)
            var current: String? = null
            val closers = ArrayList<Pair<Int, String?>>()
            for ((i, cp) in cps.withIndex()) {
                UnicodeScript.of(cp)?.let { current = it }
                val closer = Bidi.closingBracket(cp)
                if (closer != 0) { if (closers.size < 64) closers += closer to current }
                else if (closers.isNotEmpty()) {
                    val k = closers.indexOfLast { it.first == cp }
                    if (k >= 0) {
                        current = closers[k].second ?: current
                        while (closers.size > k) closers.removeAt(closers.size - 1)
                    }
                }
                out[i] = current
            }
            val first = out.firstOrNull { it != null }
            var i = 0
            while (i < out.size && out[i] == null) out[i++] = first
            return out
        }

        fun codePoints(s: String): IntArray {
            val out = IntArray(s.length)
            var n = 0
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) {
                    out[n++] = 0x10000 + ((c.code - 0xD800) shl 10) + (s[i + 1].code - 0xDC00); i += 2
                } else { out[n++] = c.code; i++ }
            }
            return out.copyOf(n)
        }
    }
}

/** What [KiteShaper.shape] can be told about a text. */
public class ShapeOptions internal constructor() {
    /** The direction of the paragraph, or null to take it from the first letter (UAX #9, rules P2 and P3). */
    public var rightToLeft: Boolean? = null

    /** The language of the text as a BCP 47 tag, such as `ro` or `zh-Hant`. Some fonts have forms of their own for it. */
    public var language: String? = null

    /** Whether letters can join into the usual ligatures, such as fi. Letter-spaced text looks better without them. */
    public var ligatures: Boolean = true
}

/**
 * One line of shaped text: its glyphs from the left, its [width], and the [ascent] above and the
 * [descent] below the baseline, all in the unit of the font size.
 */
public class ShapedLine internal constructor(
    public val text: String,
    public val glyphs: List<ShapedGlyph>,
    public val width: Double,
    public val ascent: Double,
    /** A positive number. */
    public val descent: Double,
    /** The direction of the paragraph. */
    public val rightToLeft: Boolean,
) {
    /** The text of the glyphs in display order. It differs from [text] where the line was reordered or a cluster split. */
    public val visualText: String get() = glyphs.joinToString("") { it.text }
}

/**
 * One glyph of a [ShapedLine]: glyph [gid] at [x] along the line and [y] above the baseline, with
 * its own [advance], in the unit of the font size.
 *
 * It stands for the characters [textStart] until [textEnd] of the line, which [text] holds. A
 * ligature stands for all its letters. When several glyphs draw one letter, the later ones stand
 * for no text.
 */
public class ShapedGlyph internal constructor(
    public val gid: Int,
    public val x: Double,
    public val y: Double,
    public val advance: Double,
    public val textStart: Int,
    public val textEnd: Int,
    public val text: String,
    /** True in text that runs from right to left. */
    public val rightToLeft: Boolean,
)
