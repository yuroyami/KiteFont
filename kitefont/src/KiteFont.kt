package io.github.yuroyami.kitefont

import io.github.yuroyami.kitecanvas.vector.KiteMatrix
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
    /** The tables of the font file. */
    @property:KiteFontEngineApi public val tables: TrueTypeFont,
    /** The CFF outlines, or null for a font with TrueType outlines. */
    @property:KiteFontEngineApi public val cff: CffFont?,
    /** The substitutions, or null for a font with none. */
    @property:KiteFontEngineApi public val gsub: OpenTypeGsub?,
    /** The `GPOS` table, or null for a font with none. */
    @property:KiteFontEngineApi public val gpos: OpenTypeGpos?,
    /** The `kern` table, or null for a font with none. It counts where [gpos] does not kern. */
    @property:KiteFontEngineApi public val kernTable: KernTable?,
    /** The glyph classes, which [gsub] and [gpos] read. */
    @property:KiteFontEngineApi public val gdef: Gdef,
) {
    public val unitsPerEm: Int get() = tables.unitsPerEm

    public val glyphCount: Int get() = tables.numGlyphs

    /** The height above the baseline from the `hhea` table, or 0.8 em when the table gives no usable value. */
    public val ascent: Double

    /** The depth below the baseline as a positive number, or 0.2 em when the table gives no usable value. */
    public val descent: Double

    /** The extra space between two lines from the `hhea` table, 0 or more. Lines stand [ascent] + [descent] + [lineGap] apart. */
    public val lineGap: Double

    init {
        val a = tables.hhea.ascent.toDouble()
        val d = -tables.hhea.descent.toDouble()
        val usable = a > 0.0 && d >= 0.0 && (a + d) / unitsPerEm in 0.5..3.0
        ascent = if (usable) a else unitsPerEm * 0.8
        descent = if (usable) d else unitsPerEm * 0.2
        val gap = tables.hhea.lineGap.toDouble()
        // More than 3 em is damage, as for the height.
        lineGap = if (usable && gap / unitsPerEm in 0.0..3.0) gap else 0.0
    }

    /** The joining rules for Arabic of a font whose `GSUB` has none, see [ArabicFallback]. */
    internal val arabicFallback: OpenTypeGsub? by lazy { ArabicFallback.table(::gidFor, gdef) }

    private val description by lazy {
        FontDescription(table("name"), table("OS/2"), table("post"), table("head")?.takeIf { it.size > 45 }?.let { ((it[44].toInt() and 0xFF) shl 8) or (it[45].toInt() and 0xFF) } ?: 0)
    }

    /** The name of the family, such as `Noto Serif`, in English when the font has it. Null when the font tells none. */
    public val familyName: String? get() = description.family

    /** The name of the style in its family, such as `Bold Italic`. Null when the font tells none. */
    public val styleName: String? get() = description.style

    /** The weight from 1 to 1000. 400 is regular and 700 is bold. */
    public val weight: Int get() = description.weight

    /** True for an italic or oblique font. */
    public val isItalic: Boolean get() = description.isItalic

    /** The height of a flat capital letter such as H, or null when the font tells none. */
    public val capHeight: Double? get() = description.capHeight?.toDouble()

    /** The height of the small letter x, or null when the font tells none. */
    public val xHeight: Double? get() = description.xHeight?.toDouble()

    /** The place of the top of an underline. It is negative below the baseline. Null when the font tells none. */
    public val underlinePosition: Double? get() = description.underlinePosition?.toDouble()

    /** The thickness of an underline, or null when the font tells none. */
    public val underlineThickness: Double? get() = description.underlineThickness?.toDouble()

    /** The glyph of [codePoint], or 0 when the font has none. */
    public fun glyphId(codePoint: Int): Int = tables.glyphIdForCodePoint(codePoint)

    /** The width that [glyph] takes on the line. */
    public fun advance(glyph: Int): Int = tables.advanceWidth(glyph)

    /** The shape of [glyph], or null for a glyph with no outline, such as a space, and for a broken one. */
    public fun outline(glyph: Int): KitePath? = (if (cff != null) cff.outline(glyph) else tables.outlinePath(glyph))?.takeUnless { it.isEmpty() }

    /** [outline] at the font size [size], in the unit of [size]. */
    public fun outline(glyph: Int, size: Double): KitePath? {
        val scale = size / unitsPerEm
        return outline(glyph)?.mappedBy(KiteMatrix(scale, 0.0, 0.0, scale, 0.0, 0.0))
    }

    /**
     * A smaller font that holds only [glyphs], for a file that embeds the font, such as a PDF. Glyph
     * ids change, see [FontSubset.glyphIds].
     *
     * @throws FontFormatException when the font has no outlines, as some emoji fonts, or damaged ones.
     */
    @Throws(FontFormatException::class)
    public fun subset(glyphs: Set<Int>): FontSubset {
        if (cff != null) return CffSubsetter.subset(cff, glyphs) { advance(it).toDouble() }.let { FontSubset(it.cff, FontSubset.Format.CFF, it.oldToNew) }
        if (!tables.hasTable("glyf")) throw FontFormatException("the font has no outlines")
        return TrueTypeSubsetter.subset(tables, glyphs).let { FontSubset(it.fontBytes, FontSubset.Format.TRUE_TYPE, it.oldToNew) }
    }

    /** The bytes of the table [tag] of the file, such as `name` or `OS/2`, or null when the font has none. */
    public fun table(tag: String): ByteArray? = tables.optionalTable(tag)

    /**
     * The change of the space between the glyphs [left] and [right], from the `GPOS` or the `kern`
     * table. The `kern` table counts only for a font whose `GPOS` has no kerning for Latin text.
     *
     * The value holds for any script of the font. [KiteShaper] applies the kerning of the script of the text, and the kerning
     * that depends on more than two glyphs.
     */
    public fun kerning(left: Int, right: Int): Int {
        val value = gpos?.kerning(left, right) ?: 0
        return if (value != 0 || gpos?.kerns("latn", null) == true) value else kernTable?.between(left, right) ?: 0
    }

    internal fun gidFor(codePoint: Int): Int = glyphId(codePoint)

    /** The glyph of [codePoint] followed by the variation selector [selector], or 0 when the font lists none. */
    internal fun variationGidFor(codePoint: Int, selector: Int): Int = tables.glyphIdForVariation(codePoint, selector)

    public companion object {
        /**
         * Reads a `.ttf` or `.otf` file. A collection (`.ttc`) gives face [faceIndex], see [faceCount].
         * WOFF files are not supported. The font keeps [bytes], so do not change the array afterwards.
         *
         * @throws FontFormatException when [bytes] are no font, or have no face [faceIndex].
         */
        @Throws(FontFormatException::class)
        public fun parse(bytes: ByteArray, faceIndex: Int = 0): KiteFont = parse(bytes, faceIndex, allowCutGlyphs = false)

        /**
         * [parse] that with [allowCutGlyphs] also opens a font whose `glyf` table runs past the end of the file, as
         * [TrueTypeFont.parse] does. The glyphs that are cut off have no outline.
         */
        @KiteFontEngineApi
        @Throws(FontFormatException::class)
        public fun parse(bytes: ByteArray, faceIndex: Int, allowCutGlyphs: Boolean): KiteFont {
            val tables = TrueTypeFont.parse(bytes, faceIndex, allowCutGlyphs)
            // The bounds of the outlines count, the glyphs are read when they are drawn.
            val cff = if (tables.hasTable("glyf")) null else (tables.tableReader("CFF ") ?: tables.tableReader("CFF2"))?.let { CffFont.parse(it, tables.unitsPerEm) }
            val gdef = Gdef.from(tables.optionalTable("GDEF"))
            return KiteFont(
                tables, cff,
                gsub = OpenTypeGsub.from(tables.optionalTable("GSUB"), gdef),
                gpos = OpenTypeGpos.from(tables.optionalTable("GPOS"), gdef),
                kernTable = KernTable.from(tables.optionalTable("kern")),
                gdef = gdef,
            )
        }

        /** [parse], or null when [bytes] are no font. */
        public fun parseOrNull(bytes: ByteArray, faceIndex: Int = 0): KiteFont? = try {
            parse(bytes, faceIndex)
        } catch (e: FontFormatException) {
            null
        }

        /** The number of fonts in [bytes]: 1 for a `.ttf` or `.otf` file, more for a collection. */
        public fun faceCount(bytes: ByteArray): Int = TrueTypeFont.faceCount(bytes)
    }
}

/** The font that [KiteFont.subset] makes. */
public class FontSubset internal constructor(
    /** The font, in [format]. */
    public val bytes: ByteArray,
    public val format: Format,
    /** The glyph id in the subset of each glyph id of the original font. The missing glyph, 0, stays 0. */
    public val glyphIds: Map<Int, Int>,
) {
    /** What [bytes] hold. */
    public enum class Format {
        /** A `.ttf` file, from a font with TrueType outlines. A PDF embeds it as `FontFile2`. */
        TRUE_TYPE,

        /** A CID-keyed CFF program with no font file around it. A PDF embeds it as `FontFile3` of the subtype `CIDFontType0C`. */
        CFF,
    }
}
