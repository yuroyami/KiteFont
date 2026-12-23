package io.github.yuroyami.kitefont

import io.github.yuroyami.kitecanvas.vector.KitePath

/**
 * One parsed font: glyph ids, advances, outlines and kerning. Numbers are in font units, where an em is
 * [unitsPerEm] units and y points up.
 *
 * It reads TrueType (`glyf`) and OpenType with CFF outlines. Threads can share one font.
 *
 * ```kotlin
 * val font = KiteFont.parse(fontBytes)
 * val outline = font.outline(font.glyphId('A'.code))
 * ```
 */
public class KiteFont private constructor(
    /** The tables of the font file, for a caller that needs more than this class gives. */
    public val tables: TrueTypeFont,
    /** The CFF outlines, or null for a font with TrueType outlines. */
    public val cff: CffFont?,
    private val kern: OpenTypeKern?,
    internal val gsub: OpenTypeGsub?,
    private val marks: OpenTypeMarks?,
) {
    public val unitsPerEm: Int get() = tables.unitsPerEm

    public val glyphCount: Int get() = tables.numGlyphs

    /** The height above the baseline from the `hhea` table, or 0.8 em when the table gives no usable value. */
    public val ascent: Double

    /** The depth below the baseline as a positive number, or 0.2 em when the table gives no usable value. */
    public val descent: Double

    init {
        val a = tables.hhea.ascent.toDouble()
        val d = -tables.hhea.descent.toDouble()
        val usable = a > 0.0 && d >= 0.0 && (a + d) / unitsPerEm in 0.5..3.0
        ascent = if (usable) a else unitsPerEm * 0.8
        descent = if (usable) d else unitsPerEm * 0.2
    }

    /** The glyph of [codePoint], or 0 when the font has none. */
    public fun glyphId(codePoint: Int): Int = tables.glyphIdForCodePoint(codePoint)

    /** The width that [glyph] takes on the line. */
    public fun advance(glyph: Int): Int = tables.advanceWidth(glyph)

    /** The shape of [glyph], or null for a glyph with no outline, such as a space, and for a broken one. */
    public fun outline(glyph: Int): KitePath? = tables.outlinePath(glyph) ?: cff?.outline(glyph)

    /** The change of the space between [left] and [right], from the `kern` or `GPOS` table. */
    public fun kerning(left: Int, right: Int): Int = kern?.between(left, right) ?: 0

    /** The kerning of two letters that skips the marks between them, see [OpenTypeKern.pastMarks]. */
    internal fun kerningPastMarks(left: Int, right: Int): Int = kern?.pastMarks(left, right) ?: 0

    /** The kerning of two neighbours, marks included, see [OpenTypeKern.withMarks]. */
    internal fun kerningWithMarks(left: Int, right: Int): Int = kern?.withMarks(left, right) ?: 0

    internal fun isMark(glyph: Int): Boolean = marks?.isMark(glyph) == true

    internal fun gidFor(codePoint: Int): Int = glyphId(codePoint)

    /** The glyph of [codePoint] followed by the variation selector [selector], or 0 when the font lists none. */
    internal fun variationGidFor(codePoint: Int, selector: Int): Int = tables.glyphIdForVariation(codePoint, selector)

    /** Where [mark] goes on [base], or null. */
    internal fun markOffset(base: Int, mark: Int, plan: OpenTypeMarks.Plan?): Pair<Double, Double>? = marks?.offset(base, mark, plan)

    /** The mark lookups for a text of [script] and [language]. */
    internal fun marksPlan(script: String?, language: String?): OpenTypeMarks.Plan? = marks?.plan(script, language)

    /** The offset of [mark] and the index in [below], nearest first, of the mark it stacks on. */
    internal fun markStack(below: IntArray, mark: Int, plan: OpenTypeMarks.Plan?): Pair<Pair<Double, Double>, Int>? =
        marks?.stackOffset(below, mark, plan)

    /** Where [mark] goes on [component] of the ligature [lig], or null. */
    internal fun markLigatureOffset(lig: Int, mark: Int, component: Int, plan: OpenTypeMarks.Plan?): Pair<Double, Double>? =
        marks?.ligatureOffset(lig, mark, component, plan)

    public companion object {
        /**
         * Reads a `.ttf` or `.otf` file. A collection (`.ttc`) gives face [faceIndex]. WOFF files are not supported.
         *
         * @throws FontFormatException when [bytes] are no font.
         */
        public fun parse(bytes: ByteArray, faceIndex: Int = 0): KiteFont {
            val face = if (isCollection(bytes)) TrueTypeFont.extractFace(bytes, faceIndex) else bytes
            val tables = TrueTypeFont.parse(face)
            val cff = if (tables.rawTable("glyf") != null) null else (tables.rawTable("CFF ") ?: tables.rawTable("CFF2"))?.let(CffFont::parse)
            val gpos = tables.rawTable("GPOS")
            val gdef = tables.rawTable("GDEF")
            return KiteFont(
                tables, cff,
                kern = OpenTypeKern.from(tables.rawTable("kern"), gpos),
                gsub = OpenTypeGsub.from(tables.rawTable("GSUB"), gdef),
                marks = OpenTypeMarks.from(gpos, gdef),
            )
        }

        private fun isCollection(bytes: ByteArray): Boolean =
            bytes.size >= 4 && bytes.decodeToString(0, 4) == "ttcf"
    }
}
