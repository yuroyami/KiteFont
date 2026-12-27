package io.github.yuroyami.kitefont

import io.github.yuroyami.kitecanvas.vector.KiteMatrix
import io.github.yuroyami.kitecanvas.vector.KitePath

/**
 * Shapes text: it turns a string into glyphs with their places.
 *
 * [shape] resolves the bidi levels of the text by UAX #9 and splits it into runs of one script and
 * one direction. Each run goes through the GSUB of its font with the shaper of its script, Arabic
 * joining forms included. GPOS then places the marks and kerns the glyphs. The glyphs come back
 * from the left, each at its place on the line, with the text it stands for.
 *
 * ```kotlin
 * val shaper = KiteShaper(KiteFont.parse(fontBytes))
 * val line = shaper.shape("سلام", size = 16.0)       // four glyphs, joined, drawn right to left
 * ```
 *
 * With several fonts, each character takes the first font that has it, and [ShapedGlyph.font] names the font of a
 * glyph:
 *
 * ```kotlin
 * val shaper = KiteShaper(listOf(latin, arabic, devanagari))
 * ```
 *
 * A letter stays in one font with its marks and joiners, and a space goes with the text before it. A character that no
 * font has becomes the missing glyph of the first one.
 *
 * Threads can share one shaper.
 */
public class KiteShaper(fonts: List<KiteFont>) {
    public constructor(font: KiteFont) : this(listOf(font))

    /** The fonts that give the glyphs, the preferred one first. */
    public val fonts: List<KiteFont> = fonts.toList()

    init {
        require(fonts.isNotEmpty()) { "a shaper needs a font" }
    }

    /** The first of the [fonts]. */
    public val font: KiteFont get() = fonts[0]

    /**
     * [text] as one line of glyphs at the font size [size]. All numbers of the result are in the
     * unit of [size]. A line break or a tab is drawn as a space.
     *
     * ```kotlin
     * shaper.shape("ţară", size = 16.0) { language = "ro" }
     * ```
     */
    public fun shape(text: String, size: Double, options: ShapeOptions.() -> Unit = {}): ShapedLine {
        val paragraph = Paragraph(text, ShapeOptions().apply(options))
        return line(paragraph, 0, paragraph.cps.size, size)
    }

    /**
     * [text] as lines of at most [width], in the unit of [size]. [ShapedLine.start] tells where in [text] each line starts.
     *
     * A line ends where the rules of UAX #14 let it, after a space or a hyphen or between two Chinese characters, for example. A
     * word that is wider than [width] breaks between two letters, and a line holds at least one letter. The spaces where a
     * line ends belong to no line, and neither do invisible characters between or after them. A line feed always ends a line,
     * and so does the end of [text], so that a text of no characters gives one empty line.
     *
     * Each paragraph, a text between two line feeds, has one direction for all its lines. [options] are those of [shape].
     *
     * Thai, Lao, Khmer and Burmese put no space between words. Finding the words takes a dictionary, which the library does
     * not have, so such a text breaks at its spaces, and else between two letters.
     *
     * ```kotlin
     * val lines = shaper.wrap(text, size = 16.0, width = 300.0)
     * ```
     *
     * @throws IllegalArgumentException when [width] is not a number, or [size] is not a finite one.
     */
    public fun wrap(text: String, size: Double, width: Double, options: ShapeOptions.() -> Unit = {}): List<ShapedLine> {
        require(!width.isNaN()) { "the width is not a number" }
        require(size.isFinite()) { "the size is $size" }
        val asked = ShapeOptions().apply(options)
        val out = ArrayList<ShapedLine>()
        var start = 0
        while (true) {
            var end = start
            while (end < text.length && !(LineBreaks.isNewline(text[end].code) && Bidi.classify(text[end].code) == Bidi.B)) end++
            wrap(Paragraph(text.substring(start, end), asked, start), size, width.coerceAtLeast(0.0), out)
            if (end == text.length) return out
            start = if (text.startsWith("\r\n", end)) end + 2 else end + 1
        }
    }

    /** Adds the lines of [paragraph], which holds no line feed, to [out]. */
    private fun wrap(paragraph: Paragraph, size: Double, width: Double, out: MutableList<ShapedLine>) {
        val cps = paragraph.cps
        val breaks = LineBreaks.of(cps)
        val letters = GraphemeBreaks.starts(cps)
        // Where a line can start: at each letter, and at an invisible character after a space, which is one letter with the space.
        val places = BooleanArray(cps.size) { letters[it] || it > 0 && TextShaper.isDefaultIgnorable(cps[it]) && isBreakingSpace(cps[it - 1]) }
        // The place after each index where a line can end, first by the rules, then between any two letters.
        val nextBreak = IntArray(cps.size + 1) { cps.size }
        val nextLetter = IntArray(cps.size + 1) { cps.size }
        for (i in cps.size - 1 downTo 0) {
            nextBreak[i] = if (i + 1 < cps.size && places[i + 1] && breaks[i + 1].toInt() != LineBreaks.NONE) i + 1 else nextBreak[i + 1]
        }
        // The first character from each index on that can draw something.
        val nextDrawn = IntArray(cps.size + 1) { cps.size }
        for (i in cps.size - 1 downTo 0) nextDrawn[i] = if (TextShaper.isDefaultIgnorable(cps[i])) nextDrawn[i + 1] else i
        // Invisible characters get no line of their own. They stay with the letter before them, or else with the one after.
        val cuts = places.copyOf()
        var k = 0
        while (k < cps.size) {
            val drawn = nextDrawn[k]
            if (!places[k] || drawn == k) { k++; continue }
            val alone = k == 0 || isBreakingSpace(cps[k - 1]) || LineBreaks.isNewline(cps[k - 1])
            for (i in k + 1 until drawn) cuts[i] = false
            if (!alone) cuts[k] = false else if (drawn < cps.size && !isBreakingSpace(cps[drawn]) && !LineBreaks.isNewline(cps[drawn])) cuts[drawn] = false
            k = drawn
        }
        for (i in cps.size - 1 downTo 0) nextLetter[i] = if (i + 1 == cps.size || cuts[i + 1]) i + 1 else nextLetter[i + 1]
        // The end of the text before each index without the spaces at its end, and the invisible characters after those.
        val solid = IntArray(cps.size + 1)
        for (i in cps.indices) solid[i + 1] = if (isBreakingSpace(cps[i]) || solid[i] < i && TextShaper.isDefaultIgnorable(cps[i])) solid[i] else i + 1
        var start = 0
        while (true) {
            // A line separator or a form feed ends a line, and the paragraph goes on.
            var end = start
            while (end < cps.size && !LineBreaks.isNewline(cps[end])) end++
            val before = widths(paragraph, start, end, size, letters)
            var from = start
            do from = addLine(paragraph, from, start, end, before, nextBreak, nextLetter, nextDrawn, solid, size, width, out) while (from < end)
            if (end == cps.size) return
            start = end + 1
        }
    }

    /**
     * Adds the line that starts at [from] to [out], and gives the start of the next one, or [end]. [before] holds the width of the
     * text from [first] to each character, when it is shaped as one line. A line that is cut out of it can differ a little,
     * so each line is measured again. [solid] is the end of the text before each index without the spaces at its end,
     * and [nextDrawn] the first character from each index on that is not invisible.
     */
    private fun addLine(
        paragraph: Paragraph, from: Int, first: Int, end: Int, before: DoubleArray, nextBreak: IntArray, nextLetter: IntArray,
        nextDrawn: IntArray, solid: IntArray,
        size: Double, width: Double, out: MutableList<ShapedLine>,
    ): Int {
        fun trimmed(to: Int) = maxOf(from, solid[to])
        var line: ShapedLine? = null
        fun fits(to: Int): Boolean {
            val l = line(paragraph, from, trimmed(to), size)
            return (l.width <= width).also { if (it) line = l }
        }
        fun longest(next: IntArray): Int {
            val places = ArrayList<Int>()
            var to = from
            while (to < end) {
                to = minOf(next[to], end)
                if (to < end && to <= nextDrawn[from]) continue
                // Half an em is more than the kerning and the joins at the ends of a line can change.
                if (before[trimmed(to) - first] - before[from - first] > width + size / 2) break
                places += to
            }
            // The last place that fits is nearly always one of the last few.
            var k = places.size - 1
            while (k >= 0 && k >= places.size - 4) { if (fits(places[k])) return places[k]; k-- }
            var low = 0
            var found = -1
            while (low <= k) {
                val mid = (low + k) ushr 1
                if (fits(places[mid])) { found = places[mid]; low = mid + 1 } else k = mid - 1
            }
            return found
        }
        var to = longest(nextBreak)
        if (to < 0) to = longest(nextLetter)
        if (to < 0) {
            to = minOf(nextLetter[from], end)
            line = line(paragraph, from, trimmed(to), size)
            // The spaces after a letter that is too wide would start the next line.
            while (to < end && nextLetter[to] == to + 1 && isBreakingSpace(paragraph.cps[to])) to++
        }
        out += line!!
        // Invisible characters after the space where the line ends would make a line that shows nothing.
        if (to < end && isBreakingSpace(paragraph.cps[to - 1])) {
            var next = to
            while (next < end && (isBreakingSpace(paragraph.cps[next]) || TextShaper.isDefaultIgnorable(paragraph.cps[next]))) {
                next++
                // Before a letter, they go with the letter.
                if (next == end || isBreakingSpace(paragraph.cps[next - 1])) to = next
            }
        }
        return to
    }

    /**
     * The width of the text before each of the characters [from] until [to], and before [to], in one line. The letters of a
     * ligature share its width, and [letters] tells where a letter starts.
     */
    private fun widths(paragraph: Paragraph, from: Int, to: Int, size: Double, letters: BooleanArray): DoubleArray {
        val clusters = DoubleArray(to - from) { Double.NaN }
        for (g in glyphs(paragraph, from, to)) {
            val width = g.advance * size / fonts[g.font].unitsPerEm
            clusters[g.cluster] = if (clusters[g.cluster].isNaN()) width else clusters[g.cluster] + width
        }
        val out = DoubleArray(to - from + 1)
        var start = 0
        while (start < clusters.size) {
            var end = start + 1
            while (end < clusters.size && clusters[end].isNaN()) end++
            val count = (start until end).count { letters[from + it] }
            val whole = if (clusters[start].isNaN()) 0.0 else clusters[start]
            for (i in start until end) out[i + 1] = out[i] + if (letters[from + i]) whole / count else if (count == 0 && i == start) whole else 0.0
            start = end
        }
        return out
    }

    /** A space that a line can end with. */
    private fun isBreakingSpace(cp: Int): Boolean = cp == '\t'.code || cp == 0x1680 || Spaces.isSpace(cp) && cp != 0xA0 && cp != 0x2007 && cp != 0x202F

    /** What a text needs to know before its lines are shaped. It starts at [start] of the text of the caller. */
    private inner class Paragraph(val text: String, options: ShapeOptions, val start: Int = 0) {
        val cps = codePoints(text)
        /** The index in [text] of each character, and the length of the text. */
        val starts = IntArray(cps.size + 1)
        val level = when (options.rightToLeft) { true -> 1; false -> 0; null -> Bidi.baseLevel(cps) }
        val levels = if (cps.isEmpty()) IntArray(0) else Bidi.resolveLevels(cps, level)
        val scripts = scripts(cps)
        /** The index in [fonts] of the font of each character. */
        val fontOf = if (fonts.size == 1) IntArray(cps.size) else fontsOf(cps)
        val language = options.language?.let { OpenTypeLanguage.tagOf(it) }
        val ligatures = options.ligatures

        init {
            for (i in cps.indices) starts[i + 1] = starts[i] + if (cps[i] >= 0x10000) 2 else 1
        }
    }

    /** The glyphs of the characters [from] until [to] of [paragraph], in logical order, as one line. */
    private fun glyphs(paragraph: Paragraph, from: Int, to: Int): List<Placed> {
        val cps = paragraph.cps.copyOfRange(from, to)
        val levels = if (cps.isEmpty()) IntArray(0) else Bidi.lineLevels(cps, paragraph.levels.copyOfRange(from, to), paragraph.level)
        for (i in cps.indices) if (cps[i] == '\t'.code || LineBreaks.isNewline(cps[i])) cps[i] = ' '.code

        // Letters join by the letters around them, whatever the script and the font of those.
        val forms = if (ArabicJoining.hasArabic(cps)) ArabicJoining.forms(cps) else null
        val logical = ArrayList<Placed>(cps.size)
        var i = 0
        while (i < cps.size) {
            var end = i + 1
            while (end < cps.size && levels[end] == levels[i] && paragraph.scripts[from + end] == paragraph.scripts[from + i]) end++
            shapeRun(cps.copyOfRange(i, end), i, levels[i], forms?.copyOfRange(i, end), paragraph, from + i, logical)
            i = end
        }
        return logical
    }

    /** The characters [from] until [to] of [paragraph] as one line. */
    private fun line(paragraph: Paragraph, from: Int, to: Int, size: Double): ShapedLine {
        val logical = glyphs(paragraph, from, to)
        // The text of a character that draws nothing goes with the glyph before it, or at the start of the line with the one after it.
        val told = logical.filter { !it.invisible && it.textEnd > it.textStart }.sortedBy { it.textStart }
        for ((k, g) in told.withIndex()) {
            if (k == 0) g.textStart = 0
            g.textEnd = if (k + 1 < told.size) told[k + 1].textStart else to - from
        }

        val text = paragraph.text.substring(paragraph.starts[from], paragraph.starts[to])
        fun index(character: Int) = paragraph.starts[from + character] - paragraph.starts[from]
        val order = Bidi.reorderVisually(IntArray(logical.size) { logical[it].level })
        val out = ArrayList<ShapedGlyph>(logical.size)
        val pen = Pen(size)
        // The room of the glyphs of each cluster, by the first character of the cluster.
        val left = HashMap<Int, Double>()
        val right = HashMap<Int, Double>()
        for (k in order) {
            val g = logical[k]
            val before = pen.at(0, 0)
            if (!g.invisible) {
                val start = index(g.textStart)
                val end = index(g.textEnd)
                out += ShapedGlyph(
                    g.gid, pen.at(g.font, g.dx), pen.scaled(g.font, g.dy.toLong()), pen.scaled(g.font, g.advance.toLong()),
                    start, end, text.substring(start, end), g.level % 2 == 1, fonts[g.font],
                )
            }
            pen.move(g.font, g.advance)
            if (g.cluster !in left) left[g.cluster] = before
            right[g.cluster] = pen.at(0, 0)
        }
        val cells = told.map { g ->
            val x = left.getValue(g.cluster)
            val splits = { count: Int ->
                fonts[g.font].gdef.ligatureCarets(g.gid, count)?.let { c -> DoubleArray(count) { x + c[it] * size / fonts[g.font].unitsPerEm } }
            }
            LineCarets.Cell(index(g.textStart), index(g.textEnd), x, right.getValue(g.cluster), g.level % 2 == 1, splits)
        }
        // The fonts of the line decide its height, and the first one always counts, so that a line does not shrink without it.
        val used = logical.mapTo(mutableSetOf(0)) { it.font }.map { fonts[it] }
        fun height(of: (KiteFont) -> Double) = used.maxOf { of(it) * size / it.unitsPerEm }
        return ShapedLine(text, out, pen.at(0, 0), height { it.ascent }, height { it.descent }, paragraph.level == 1, paragraph.start + paragraph.starts[from], size, cells)
    }

    /**
     * The place on the line where the next glyph starts. It counts in font units, so that rounding does not add up along
     * the line, and apart for the fonts of each size of em. One rounding for each number, so that 2071 units at size 100 are 207.1.
     */
    private inner class Pen(private val size: Double) {
        private val ems = fonts.map { it.unitsPerEm }.distinct()
        private val units = LongArray(ems.size)

        fun move(font: Int, advance: Int) { units[ems.indexOf(fonts[font].unitsPerEm)] += advance.toLong() }

        /** The place [dx] units of [font] after the pen. */
        fun at(font: Int, dx: Int): Double {
            val own = ems.indexOf(fonts[font].unitsPerEm)
            var x = scaled(font, units[own] + dx)
            for (k in ems.indices) if (k != own) x += units[k] * size / ems[k]
            return x
        }

        fun scaled(font: Int, units: Long): Double = units * size / fonts[font].unitsPerEm
    }

    /** The font of each character of [cps], an index in [fonts]. */
    private fun fontsOf(cps: IntArray): IntArray {
        val out = IntArray(cps.size)
        val starts = GraphemeBreaks.starts(cps)
        var start = 0
        while (start < cps.size) {
            var end = start + 1
            while (!starts[end]) end++
            val cluster = cps.copyOfRange(start, end)
            val before = if (start == 0) 0 else out[start - 1]
            val follows = cluster.all { Spaces.isSpace(it) || TextShaper.isDefaultIgnorable(it) || it == '\t'.code || LineBreaks.isNewline(it) }
            val font = if (follows && hasAll(fonts[before], cluster)) before else {
                fonts.indices.firstOrNull { hasAll(fonts[it], cluster) } ?: fonts.indices.firstOrNull { fonts[it].glyphId(cluster[0]) != 0 } ?: 0
            }
            out.fill(font, start, end)
            start = end
        }
        return out
    }

    /** Whether [font] can draw [cluster], a letter with its marks. A letter can be split into parts or joined from them, as the shapers do. */
    private fun hasAll(font: KiteFont, cluster: IntArray): Boolean {
        val hasGlyph: (Int) -> Boolean = { font.glyphId(it) != 0 }
        fun draws(cp: Int) = hasGlyph(cp) || TextShaper.isDefaultIgnorable(cp) ||
            // The shapers draw a space that the font lacks, and a tab or a line break, with its space.
            (Spaces.isSpace(cp) || cp == '\t'.code || LineBreaks.isNewline(cp)) && hasGlyph(' '.code)
        if (cluster.all(::draws)) return true
        val split = TextShaper.composeHangul(cluster, hasGlyph) ?: TextShaper.decomposeSaraAm(cluster)
        val codes = split?.codePoints ?: cluster
        return Normalizer.normalize(codes, IntArray(codes.size) { it }, hasGlyph).codePoints.all(::draws)
    }

    /** A glyph in logical order while the line is shaped, in units of the font of index [font]. */
    private class Placed(
        val font: Int, val gid: Int, val dx: Int, val dy: Int, val advance: Int, var textStart: Int, var textEnd: Int, val level: Int, val invisible: Boolean,
        /** The first character of the cluster. */
        val cluster: Int,
    )

    /**
     * Shapes [run], characters of one script and one direction, into [out]. They start at [start] of the line and at [at]
     * of [paragraph].
     */
    private fun shapeRun(run: IntArray, start: Int, level: Int, forms: Array<ArabicJoining.Form?>?, paragraph: Paragraph, at: Int, out: MutableList<Placed>) {
        val script = TextShaper.scriptTags(run)
        var i = 0
        while (i < run.size) {
            val font = paragraph.fontOf[at + i]
            var end = i + 1
            while (end < run.size && paragraph.fontOf[at + end] == font) end++
            val before = if (at + i == 0) -1 else paragraph.cps[at + i - 1]
            if (i == 0 && end == run.size) shapeRun(run, script, start, level, font, forms, paragraph, before, out)
            else shapeRun(run.copyOfRange(i, end), script, start + i, level, font, forms?.copyOfRange(i, end), paragraph, before, out)
            i = end
        }
    }

    /** Shapes [run], which the font of index [fontIndex] draws, in the script of the tags [scripts]. [before] is the character before it, or -1. */
    private fun shapeRun(
        run: IntArray, scripts: List<String>, start: Int, level: Int, fontIndex: Int, forms: Array<ArabicJoining.Form?>?, paragraph: Paragraph,
        before: Int, out: MutableList<Placed>,
    ) {
        val font = fonts[fontIndex]
        val language = paragraph.language
        val gsub = font.gsub ?: OpenTypeGsub.EMPTY
        val gpos = font.gpos
        val script = TextShaper.script(scripts, gsub)
        val rtl = level % 2 == 1
        val glyphs = TextShaper.shape(
            font, gsub, script, run, IntArray(run.size) { font.gidFor(run[it]) }, forms, paragraph.ligatures, BooleanArray(run.size) { rtl },
            language, markFeature = gpos?.hasFeature("mark", script, language) == true, before = before,
        )
        val at = TextShaper.stretch(font, glyphs, place(font, glyphs, gsub, gpos, script, language, rtl), script, rtl)

        // Each cluster runs to the start of the next one that has a visible glyph, and its first glyph stands for its text.
        val visible = glyphs.filterNot(::invisible)
        val clusters = visible.map { it.cluster }.distinct().sorted()
        val end = HashMap<Int, Int>()
        for ((k, c) in clusters.withIndex()) end[c] = clusters.getOrElse(k + 1) { run.size }
        for ((k, g) in glyphs.withIndex()) {
            val hidden = invisible(g)
            val to = if (hidden) null else end.remove(g.cluster)
            val from = if (to != null && g.cluster == clusters[0]) 0 else g.cluster
            out += Placed(fontIndex, g.gid, at.xOffset[k], at.yOffset[k], at.advance[k], start + from, start + (to ?: from), level, hidden, start + g.cluster)
        }
    }

    private fun invisible(g: GsubGlyph): Boolean = g.shaperData and TextShaper.INVISIBLE != 0

    /** The places of [glyphs]: their advances, kerned, with the marks on their letters. */
    private fun place(font: KiteFont, glyphs: List<GsubGlyph>, gsub: OpenTypeGsub, gpos: OpenTypeGpos?, script: String, language: String?, rtl: Boolean): OpenTypeGpos.Placement {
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
            if (kern != null) kern(font, glyphs, at, kern, rtl)
            finishAdvances()
        }
        if (gpos == null) {
            if (kern != null) kern(font, glyphs, at, kern, rtl)
            finishAdvances()
        }
        return at
    }

    /** The pairs of the `kern` table, which are pairs of neighbours on the line, marks and hidden characters aside. */
    private fun kern(font: KiteFont, glyphs: List<GsubGlyph>, at: OpenTypeGpos.Placement, table: KernTable, rtl: Boolean) {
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
 * [descent] below the baseline, all in the unit of the font size. With several fonts, the height is the largest of the
 * first font and of those that the line uses.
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
    /** The index of the first character of the line in the text that [KiteShaper.wrap] took. It is 0 for a line of [KiteShaper.shape]. */
    public val start: Int,
    private val size: Double,
    cells: List<LineCarets.Cell>,
) {
    private val carets by lazy { LineCarets(text, width, rightToLeft, cells) }

    /** The text of the glyphs in display order. It differs from [text] where the line was reordered or a cluster split. */
    public val visualText: String get() = glyphs.joinToString("") { it.text }

    /**
     * The index in [text] of the character at [x], which counts from the left end of the line, or null outside the line.
     *
     * It is where the character starts, a letter with its marks or an emoji of several parts. A ligature is split at the
     * places that the font lists, or else into equal parts.
     */
    public fun indexAt(x: Double): Int? = carets.indexAt(x)

    /**
     * The place of a caret before the character [index] of [text], counted from the left end of the line. In text that runs from
     * right to left, that is the right side of the character. The length of the text gives the end of the line: its
     * right end, or its left end for a paragraph from right to left. An index inside a character gives the start of it.
     *
     * @throws IndexOutOfBoundsException when [index] is not in 0..text.length.
     */
    public fun caretX(index: Int): Double {
        if (index !in 0..text.length) throw IndexOutOfBoundsException("index $index of a text of ${text.length}")
        return if (index < text.length) carets.caretX(index) else if (rightToLeft) 0.0 else width
    }

    /**
     * The outlines of all glyphs as one path for a canvas or an SVG picture, where y grows downward. The line starts at
     * [x], and its baseline is at [baseline]. By default, the top left corner of the line is at 0, 0.
     *
     * Fill it with the nonzero rule. The path is empty when no glyph has an outline.
     *
     * ```kotlin
     * val path = shaper.shape("office", size = 32.0).outline()
     * ```
     */
    public fun outline(x: Double = 0.0, baseline: Double = ascent): KitePath {
        // The contours of TrueType fonts turn clockwise and those of CFF fonts the other way, so glyphs of both would leave a hole
        // where they overlap, as joined letters do. In a line of several fonts, all glyphs turn one way.
        val mixed = glyphs.any { it.font !== glyphs[0].font }
        return KitePath(
            glyphs.flatMap { glyph ->
                val scale = size / glyph.font.unitsPerEm
                val outline = glyph.font.outline(glyph.gid)?.mappedBy(KiteMatrix(scale, 0.0, 0.0, -scale, x + glyph.x, baseline - glyph.y))
                (if (mixed && outline != null && outline.turn() > 0) outline.reversed() else outline)?.segments.orEmpty()
            },
        )
    }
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
    /** The font that [gid] belongs to, one of [KiteShaper.fonts]. */
    public val font: KiteFont,
)
