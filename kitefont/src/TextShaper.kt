package io.github.yuroyami.kitefont

/**
 * What the layout asks of GSUB for a word: the OpenType script of its text, and the
 * features HarfBuzz applies by default for that script, stage by stage. A stage applies all
 * of its lookups, in LookupList order, before the next stage starts.
 */
@KiteFontEngineApi
public object TextShaper {

    /** The joining forms of Arabic, which reach only the letters that take them. */
    internal val POSITIONAL: Set<String> = setOf("isol", "fina", "fin2", "fin3", "medi", "med2", "init")

    /**
     * The OpenType script of the first character in [cps] that belongs to one. A script with
     * two tags, such as Devanagari, takes the tag [gsub] has; text of no script is `DFLT`.
     */
    public fun script(cps: IntArray, gsub: OpenTypeGsub): String {
        for (cp in cps) {
            val tags = scriptTags(cp) ?: continue
            return tags.firstOrNull { gsub.hasScript(it) } ?: tags.first()
        }
        return "DFLT"
    }

    /** True for a script that runs from right to left. */
    internal fun isRightToLeft(script: String): Boolean = script in RTL

    /**
     * The GSUB stages of [script], after HarfBuzz's plan: the Arabic shaper puts each joining
     * form in a stage of its own, and every other script applies its features in one stage.
     * Without [optionalLigatures], as CSS asks of letter-spaced text, `liga` and `clig` stay off.
     */
    internal fun stages(script: String, optionalLigatures: Boolean): List<List<String>> {
        val ligatures = if (optionalLigatures) listOf("liga", "clig") else emptyList()
        if (script == "arab" || script == "syrc") return listOf(
            listOf("rvrn"), listOf("rtla") + MIRRORED + FRACTION, listOf("ccmp", "locl"),
            listOf("isol"), listOf("fina"), listOf("fin2"), listOf("fin3"), listOf("medi"), listOf("med2"), listOf("init"),
            listOf("rlig"), listOf("rclt", "calt"), listOf("mset") + ligatures,
        )
        val direction = if (isRightToLeft(script)) "rtla" else "ltra"
        val jamo = if (script == "hang") JAMO else emptyList()
        return listOf(listOf("rvrn"), listOf(direction) + MIRRORED + FRACTION + listOf("ccmp", "locl") + jamo + listOf("rlig", "rclt", "calt") + ligatures)
    }

    /** The features of the leading, vowel and trailing jamo, each of which reaches only the glyphs that list it. */
    internal val JAMO: List<String> = listOf("ljmo", "vjmo", "tjmo")

    /** The feature of a conjoining jamo that stays apart: `ljmo`, `vjmo` or `tjmo`, or null for any other character. */
    internal fun jamoFeature(cp: Int): String? = when (cp) {
        in 0x1100..0x115F, in 0xA960..0xA97C -> "ljmo"
        in 0x1160..0x11A7, in 0xD7B0..0xD7C6 -> "vjmo"
        in 0x11A8..0x11FF, in 0xD7CB..0xD7FB -> "tjmo"
        else -> null
    }

    /**
     * Joins conjoining jamo into precomposed Hangul syllables by the arithmetic of the Unicode
     * Standard, 3.12, where [hasGlyph] says the font has the syllable, as HarfBuzz's Hangul
     * shaper does: a leading consonant and a vowel make an LV syllable, a trailing consonant
     * after it makes an LVT one, and so does a trailing consonant after a precomposed LV
     * syllable. The characters that join share the source of the first. Null when nothing joins.
     */
    internal fun composeHangul(cps: IntArray, hasGlyph: (Int) -> Boolean): Normalizer.Result? {
        fun isL(c: Int) = c in L_BASE until L_BASE + L_COUNT
        fun isV(c: Int) = c in V_BASE until V_BASE + V_COUNT
        fun isT(c: Int) = c in T_BASE + 1 until T_BASE + T_COUNT
        fun isLV(c: Int) = c in S_BASE until S_BASE + S_COUNT && (c - S_BASE) % T_COUNT == 0
        val codes = ArrayList<Int>(cps.size)
        val srcs = ArrayList<Int>(cps.size)
        var changed = false
        var i = 0
        while (i < cps.size) {
            val c = cps[i]
            if (isL(c) && i + 1 < cps.size && isV(cps[i + 1])) {
                val lv = S_BASE + ((c - L_BASE) * V_COUNT + (cps[i + 1] - V_BASE)) * T_COUNT
                val t = cps.getOrNull(i + 2)
                if (t != null && isT(t) && hasGlyph(lv + (t - T_BASE))) {
                    codes += lv + (t - T_BASE); srcs += i; i += 3; changed = true; continue
                }
                if (hasGlyph(lv)) {
                    codes += lv; srcs += i; i += 2; changed = true; continue
                }
            } else if (isLV(c) && i + 1 < cps.size && isT(cps[i + 1]) && hasGlyph(c + (cps[i + 1] - T_BASE))) {
                codes += c + (cps[i + 1] - T_BASE); srcs += i; i += 2; changed = true; continue
            }
            codes += c; srcs += i; i++
        }
        return if (changed) Normalizer.Result(codes.toIntArray(), srcs.toIntArray()) else null
    }

    private const val S_BASE = 0xAC00
    private const val L_BASE = 0x1100
    private const val V_BASE = 0x1161
    private const val T_BASE = 0x11A7
    private const val L_COUNT = 19
    private const val V_COUNT = 21
    private const val T_COUNT = 28
    private const val S_COUNT = L_COUNT * V_COUNT * T_COUNT

    /** The mirrored forms, each of which reaches only the glyphs that list it. */
    internal val MIRRORED: List<String> = listOf("ltrm", "rtlm")

    /** The features of a fraction, which reach only the digits beside a fraction slash. */
    internal val FRACTION: List<String> = listOf("frac", "numr", "dnom")
    internal val FRACTION_SET: Set<String> = FRACTION.toSet()

    /**
     * Shapes the characters [codePoints] of one run in [script], whose glyphs before shaping are
     * [gids]: through [IndicShaper] for the scripts of India, [KhmerShaper] for Khmer,
     * [MyanmarShaper] for Myanmar, [UseShaper] for Sinhala, Tibetan and the other scripts of the
     * Universal Shaping Engine, and [Normalizer] and GSUB in the stages of [stages] for the rest.
     * [forms] are the Arabic joining forms of the run, when it has Arabic. The cluster of each
     * glyph is the index of its first character in [codePoints].
     *
     * [rtl] tells which characters sit at an odd bidi level, as the layout resolves them. Without
     * it, every character runs in the direction of [script], as a word does in `hb-shape`. A
     * right-to-left character that has a mirror, such as `(`, first becomes that mirror when the
     * font has a glyph for it, and the other right-to-left characters take `rtlm`, as HarfBuzz's
     * hb_ot_mirror_chars does in a right-to-left run. The left-to-right characters take `ltrm`.
     * [language] is an OpenType language system tag. Without a [markFeature] of the font, Hebrew letters
     * with points take their presentation forms.
     */
    public fun shape(
        face: KiteFont, gsub: OpenTypeGsub, script: String, codePoints: IntArray, gids: IntArray,
        forms: Array<ArabicJoining.Form?>?, optionalLigatures: Boolean, rtl: BooleanArray? = null,
        language: String? = null, markFeature: Boolean = true,
    ): MutableList<GsubGlyph> {
        val run = GsubRun(gsub, language, codePoints.size)
        val hasGlyph: (Int) -> Boolean = { face.gidFor(it) != 0 }
        val fractions = fractions(codePoints, rtl?.firstOrNull() ?: isRightToLeft(script))
        val glyphs = ArrayList<GsubGlyph>(codePoints.size)
        val ignorables = ArrayList<GsubGlyph>()
        var cps = codePoints
        var gs = gids
        // The mirrored form of each character: its mirror character, or `rtlm` or `ltrm`.
        val mirrored = arrayOfNulls<String>(codePoints.size)
        for ((i, cp) in codePoints.withIndex()) {
            if (!(rtl?.get(i) ?: isRightToLeft(script))) { mirrored[i] = "ltrm"; continue }
            val mirror = BidiMirroring.of(cp)
            val gid = if (mirror != cp) face.gidFor(mirror) else 0
            if (gid == 0) { mirrored[i] = "rtlm"; continue }
            if (cps === codePoints) { cps = codePoints.copyOf(); gs = gids.copyOf() }
            cps[i] = mirror
            gs[i] = gid
        }
        // A character followed by a variation selector takes the glyph the font maps the pair to,
        // before any substitution, as HarfBuzz's hb_font_get_variation_glyph runs (cmap format 14).
        // A pair the font does not list keeps the base glyph, and the selector stays invisible.
        for (i in 0 until cps.size - 1) {
            if (!isVariationSelector(cps[i + 1])) continue
            val variant = face.variationGidFor(cps[i], cps[i + 1])
            if (variant == 0 || variant == gs[i]) continue
            if (gs === gids) gs = gids.copyOf()
            gs[i] = variant
        }
        fun add(glyph: GsubGlyph, cp: Int) {
            mirrored[glyph.cluster]?.let { glyph.features += it }
            fractions?.get(glyph.cluster)?.let { glyph.features += it }
            // A space that the font lacks is the ASCII space with a width of its own.
            if (glyph.gid == 0 && Spaces.isSpace(cp)) { glyph.gid = face.gidFor(' '.code); glyph.space = cp }
            glyphs += glyph
            if (isDefaultIgnorable(cp)) ignorables += glyph
        }
        // The glyphs of characters that a shaper of its own prepared, each with its source.
        fun addPrepared(prepared: Normalizer.Result) {
            for ((j, cp) in prepared.codePoints.withIndex()) {
                val source = prepared.sources[j]
                val gid = if (cp == cps[source]) gs[source] else face.gidFor(cp)
                add(GsubGlyph(gid, source, isMark = isMark(cp), ignorable = ignorable(prepared.codePoints, j)), cp)
            }
        }
        if (IndicShaper.handles(script, gsub)) {
            val prepared = IndicShaper.prepare(script, cps, hasGlyph)
            addPrepared(prepared)
            IndicShaper.shape(run, script, glyphs, prepared.codePoints, face::gidFor, optionalLigatures)
        } else if (KhmerShaper.handles(script)) {
            val prepared = KhmerShaper.prepare(cps, hasGlyph)
            addPrepared(prepared)
            KhmerShaper.shape(run, script, glyphs, prepared.codePoints, face::gidFor, optionalLigatures)
        } else if (MyanmarShaper.handles(script, gsub)) {
            val prepared = MyanmarShaper.prepare(cps, hasGlyph)
            addPrepared(prepared)
            MyanmarShaper.shape(run, script, glyphs, prepared.codePoints, face::gidFor, optionalLigatures)
        } else if (UseShaper.handles(script, gsub)) {
            val prepared = UseShaper.prepare(script, cps, hasGlyph)
            addPrepared(prepared)
            UseShaper.shape(run, script, glyphs, prepared.codePoints, face::gidFor, optionalLigatures, forms)
        } else {
            val arabic = script == "arab" || script == "syrc"
            val hangul = script == "hang"
            // Thai and Lao split sara am before normalization, as HarfBuzz's Thai shaper does, and
            // Korean jamo join into the syllable the font has a glyph for, as its Hangul shaper does.
            val split = when {
                script == "thai" || script == "lao " -> decomposeSaraAm(cps)
                hangul -> composeHangul(cps, hasGlyph)
                else -> null
            }
            // A word of whole letters that the font has needs no normalization.
            val normal = if (split == null && gs.none { it == 0 } && cps.none { Normalizer.isMark(it) }) null else {
                Normalizer.normalize(
                    split?.codePoints ?: cps, split?.sources ?: IntArray(cps.size) { it },
                    hasGlyph, arabicMarks = arabic,
                    compose = if (script == "hebr" && !markFeature) ::composeHebrew else Normalizer::composition,
                )
            }
            // The characters and joining forms of the glyphs, for the fallback of a font with no joining features.
            val glyphCodes = ArrayList<Int>()
            val glyphForms = ArrayList<ArabicJoining.Form?>()
            val codes = normal?.codePoints ?: cps
            for ((j, cp) in codes.withIndex()) {
                val source = normal?.sources?.get(j) ?: j
                val gid = if (cp == cps[source]) gs[source] else face.gidFor(cp)
                // A letter takes the joining form of the character it came from; a mark takes none.
                val form = forms?.get(source)?.takeIf { ArabicJoining.type(cp) != ArabicJoining.Jt.T }
                // A jamo that stays apart takes its own feature, for a font that joins them itself.
                val jamo = if (hangul) jamoFeature(cp) else null
                val features = form?.let { setOf(ArabicJoining.feature(it)) } ?: jamo?.let { setOf(it) } ?: emptySet()
                add(GsubGlyph(gid, source, features, isMark(cp), ignorable(codes, j)), cp)
                glyphCodes += cp
                glyphForms += form
            }
            // A font with no init, medi or fina takes the presentation forms its cmap maps, as HarfBuzz falls back.
            if (script == "arab" && forms != null && !gsub.hasArabicJoining) ArabicFallback.apply(glyphs, glyphCodes, glyphForms, face::gidFor)
            // A font with no GSUB for Thai takes the Private Use Area variants of its marks, as HarfBuzz falls back.
            if (script == "thai" && !gsub.hasScript("thai")) ThaiPuaFallback.apply(glyphs, glyphCodes, face::gidFor)
            val manualZwj = if (arabic) ARABIC_MANUAL_ZWJ else emptySet()
            run.substitute(glyphs, script, stages(script, optionalLigatures), POSITIONAL + MIRRORED + JAMO + FRACTION, manualZwj = manualZwj)
        }
        hideIgnorables(face, ignorables)
        return glyphs
    }

    /** When the marks of a run lose their advance. A mark is a glyph of the class [Gdef.MARK]. */
    public enum class MarkAdvance {
        /** The marks keep their advances. */
        KEPT,

        /** The advances are 0 before [OpenTypeGpos.position] runs. */
        CLEARED_BEFORE,

        /** The advances are 0 in the last step of [OpenTypeGpos.position], its `beforeFinish`. */
        CLEARED_AFTER,
    }

    /** What the shaper of [script] does with the advances of marks, as HarfBuzz does. [script] and [gsub] are those that [shape] takes. */
    public fun markAdvance(script: String, gsub: OpenTypeGsub): MarkAdvance = when {
        MyanmarShaper.handles(script, gsub) || UseShaper.handles(script, gsub) -> MarkAdvance.CLEARED_BEFORE
        IndicShaper.handles(script, gsub) || KhmerShaper.handles(script) || script == "hang" -> MarkAdvance.KEPT
        else -> MarkAdvance.CLEARED_AFTER
    }

    /**
     * HarfBuzz's preprocessing of Thai and Lao: sara am decomposes into nikhahit and
     * sara aa, and the nikhahit moves back over the above-base marks before it, as Uniscribe
     * orders them. The characters that move share the source of the first of them. Null when
     * the run has no sara am.
     */
    internal fun decomposeSaraAm(cps: IntArray): Normalizer.Result? {
        if (cps.none { it == 0x0E33 || it == 0x0EB3 }) return null
        val codes = ArrayList<Int>(cps.size + 2)
        val srcs = ArrayList<Int>(cps.size + 2)
        for ((k, u) in cps.withIndex()) {
            if (u != 0x0E33 && u != 0x0EB3) { codes += u; srcs += k; continue }
            codes += u - 0x0E33 + 0x0E4D
            codes += u - 1
            srcs += k
            srcs += k
            val end = codes.size
            var start = end - 2
            while (start > 0 && isAboveBaseMark(codes[start - 1])) start--
            if (start + 2 < end) {
                codes.add(start, codes.removeAt(end - 2))
                srcs.add(start, srcs.removeAt(end - 2))
            }
            // The letter before the marks joins their cluster.
            val from = maxOf(start - 1, 0)
            val first = srcs.subList(from, end).min()
            for (j in from until end) srcs[j] = first
        }
        return Normalizer.Result(codes.toIntArray(), srcs.toIntArray())
    }

    /** The Thai and Lao marks above the base that a nikhahit from sara am moves past. */
    private fun isAboveBaseMark(cp: Int): Boolean {
        val u = cp and 0x0080.inv()
        return u == 0x0E31 || u in 0x0E34..0x0E37 || u == 0x0E3B || u in 0x0E47..0x0E4E
    }

    /** The ligating features of Arabic, for which HarfBuzz lets a ZWJ break a ligature as a ZWNJ does. */
    private val ARABIC_MANUAL_ZWJ = setOf("rlig", "rclt", "calt")

    /**
     * The bit of [GsubGlyph.shaperData] of a glyph that draws nothing and takes no advance, such as a zero width joiner.
     * [shape] sets it.
     */
    public const val INVISIBLE: Int = 1 shl 30

    /**
     * A default ignorable that no lookup substituted, such as a ZWJ, becomes the space glyph
     * with no advance, as HarfBuzz hides it. A font may draw a placeholder for its own glyph.
     */
    private fun hideIgnorables(face: KiteFont, ignorables: List<GsubGlyph>) {
        if (ignorables.isEmpty()) return
        val space = face.gidFor(' '.code)
        for (g in ignorables) {
            if (g.substituted) continue
            if (space != 0) g.gid = space
            g.shaperData = g.shaperData or INVISIBLE
        }
    }

    /** The variation selectors, U+FE00 to U+FE0F and U+E0100 to U+E01EF, and the Mongolian ones. */
    internal fun isVariationSelector(cp: Int): Boolean = cp in 0xFE00..0xFE0F || cp in 0xE0100..0xE01EF || cp in 0x180B..0x180D || cp == 0x180F

    /**
     * True for a character HarfBuzz treats as default ignorable, which draws nothing. HarfBuzz
     * leaves out the Hangul fillers, which fonts draw as spacing glyphs.
     */
    internal fun isDefaultIgnorable(cp: Int): Boolean =
        cp == 0x00AD || cp == 0x034F || cp == 0x061C || cp in 0x17B4..0x17B5 || cp in 0x180B..0x180F ||
            cp in 0x200B..0x200F || cp in 0x202A..0x202E || cp in 0x2060..0x206F ||
            cp in 0xFE00..0xFE0F || cp == 0xFEFF || cp in 0xFFF0..0xFFF8 ||
            cp in 0x1D173..0x1D17A || cp in 0xE0000..0xE0FFF

    /**
     * How a lookup passes over [cp], or null for a character it does not pass over. CGJ, the
     * Mongolian free variation selectors and the tag characters stay visible to GSUB, as
     * HarfBuzz keeps them.
     */
    internal fun ignorable(cp: Int): GsubGlyph.Ignorable? = when {
        cp == 0x200C -> GsubGlyph.Ignorable.ZWNJ
        cp == 0x200D -> GsubGlyph.Ignorable.ZWJ
        cp == 0x034F || cp in 0x180B..0x180D || cp == 0x180F || cp in 0xE0020..0xE007F -> null
        isDefaultIgnorable(cp) -> GsubGlyph.Ignorable.OTHER
        else -> null
    }


    /**
     * True for a non-spacing mark that is not default ignorable, the glyph class HarfBuzz gives
     * a mark when the font has no GDEF classes.
     */
    public fun isMark(cp: Int): Boolean = GeneralCategory.of(cp) == CharCategory.NON_SPACING_MARK && !isDefaultIgnorable(cp)

    /**
     * How a lookup passes over character [j] of [cps]. It passes over a CGJ that kept no two marks
     * from changing places, as HarfBuzz lets it.
     */
    private fun ignorable(cps: IntArray, j: Int): GsubGlyph.Ignorable? {
        if (cps[j] != 0x034F || j == 0 || j == cps.size - 1) return ignorable(cps[j])
        val after = CombiningClass.modified(cps[j + 1])
        return if (after == 0 || CombiningClass.modified(cps[j - 1]) <= after) GsubGlyph.Ignorable.OTHER else null
    }

    /** The features of the digits around each fraction slash (U+2044), or null when no fraction is there. */
    private fun fractions(cps: IntArray, rightToLeft: Boolean): Array<Set<String>?>? {
        var out: Array<Set<String>?>? = null
        for (i in 1 until cps.size - 1) {
            if (cps[i] != 0x2044) continue
            var start = i
            while (start > 0 && isDigit(cps[start - 1])) start--
            var end = i + 1
            while (end < cps.size && isDigit(cps[end])) end++
            if (start == i || end == i + 1) continue
            val features = out ?: arrayOfNulls<Set<String>>(cps.size).also { out = it }
            for (k in start until i) features[k] = if (rightToLeft) DENOMINATOR else NUMERATOR
            features[i] = setOf("frac")
            for (k in i + 1 until end) features[k] = if (rightToLeft) NUMERATOR else DENOMINATOR
        }
        return out
    }

    private val NUMERATOR = setOf("numr", "frac")
    private val DENOMINATOR = setOf("frac", "dnom")

    private fun isDigit(cp: Int): Boolean = GeneralCategory.of(cp) == CharCategory.DECIMAL_DIGIT_NUMBER

    /** [Normalizer.composition], and the Hebrew presentation forms that Unicode keeps out of it, for a font that places no marks. */
    private fun composeHebrew(a: Int, b: Int): Int? = Normalizer.composition(a, b) ?: when (b) {
        0x05B4 -> 0xFB1D.takeIf { a == 0x05D9 }
        0x05B7 -> when (a) { 0x05F2 -> 0xFB1F; 0x05D0 -> 0xFB2E; else -> null }
        0x05B8 -> 0xFB2F.takeIf { a == 0x05D0 }
        0x05B9 -> 0xFB4B.takeIf { a == 0x05D5 }
        0x05BC -> when (a) {
            // Het, final mem, final nun, ayin and final tsadi have no form with a dagesh.
            0x05D7, 0x05DD, 0x05DF, 0x05E2, 0x05E5 -> null
            in 0x05D0..0x05EA -> 0xFB30 + (a - 0x05D0)
            0xFB2A -> 0xFB2C
            0xFB2B -> 0xFB2D
            else -> null
        }
        0x05BF -> when (a) { 0x05D1 -> 0xFB4C; 0x05DB -> 0xFB4D; 0x05E4 -> 0xFB4E; else -> null }
        0x05C1 -> when (a) { 0x05E9 -> 0xFB2A; 0xFB49 -> 0xFB2C; else -> null }
        0x05C2 -> when (a) { 0x05E9 -> 0xFB2B; 0xFB49 -> 0xFB2D; else -> null }
        else -> null
    }

    /** The scripts that HarfBuzz runs from right to left, by their OpenType tags. */
    private val RTL = setOf(
        "adlm", "arab", "armi", "avst", "chrs", "cprt", "elym", "gara", "hatr", "hebr", "khar", "lydi", "mand", "mani",
        "mend", "merc", "mero", "narb", "nbat", "nko ", "orkh", "ougr", "palm", "phli", "phlp", "phnx", "prti", "rohg",
        "samr", "sarb", "sidt", "sogd", "sogo", "syrc", "thaa", "yezi",
    )

    /**
     * The OpenType tags of the script of [cp], the newer tag first, or null for a Common or
     * Inherited character. HarfBuzz's rule: the ISO 15924 code in lower case, with a
     * newer tag for the scripts of India and Myanmar, and a few older exceptions.
     */
    private fun scriptTags(cp: Int): List<String>? {
        val code = UnicodeScript.of(cp) ?: return null
        return NEW_TAGS[code] ?: listOf(OLD_TAGS[code] ?: code.lowercase())
    }

    /** The scripts that HarfBuzz gives a newer tag first, as OpenType's second Indic specification names them. */
    private val NEW_TAGS = mapOf(
        "Beng" to listOf("bng2", "beng"), "Deva" to listOf("dev2", "deva"), "Gujr" to listOf("gjr2", "gujr"),
        "Guru" to listOf("gur2", "guru"), "Knda" to listOf("knd2", "knda"), "Mlym" to listOf("mlm2", "mlym"),
        "Orya" to listOf("ory2", "orya"), "Taml" to listOf("tml2", "taml"), "Telu" to listOf("tel2", "telu"),
        "Mymr" to listOf("mym2", "mymr"),
    )

    /** The tags that name the script of [tag], [tag] first: `dev2` also stands as `deva`. */
    internal fun sameScript(tag: String): List<String> = listOf(tag) + NEW_TAGS.values.firstOrNull { tag in it }.orEmpty().filter { it != tag }

    /** The scripts whose tag is not their ISO 15924 code in lower case. */
    private val OLD_TAGS = mapOf("Hira" to "kana", "Laoo" to "lao ", "Nkoo" to "nko ", "Vaii" to "vai ", "Yiii" to "yi  ")
}

/** The space characters, and their widths in a font that has no glyph for them. */
internal object Spaces {
    fun isSpace(cp: Int): Boolean = cp == 0x20 || cp == 0xA0 || cp in 0x2000..0x200A || cp == 0x202F || cp == 0x205F || cp == 0x3000

    /** The width of [cp] in font units, as HarfBuzz gives it to a space that the font lacks. */
    fun width(cp: Int, face: KiteFont): Int {
        val em = face.unitsPerEm
        val space = face.advance(face.gidFor(' '.code))
        fun part(n: Int) = (em + n / 2) / n
        fun like(vararg codes: Char): Int = codes.map { face.gidFor(it.code) }.firstOrNull { it != 0 }?.let { face.advance(it) } ?: space
        return when (cp) {
            0x2001, 0x2003, 0x3000 -> em
            0x2000, 0x2002 -> part(2)
            0x2004 -> part(3)
            0x2005 -> part(4)
            0x2006 -> part(6)
            0x2007 -> like('0', '1', '2', '3', '4', '5', '6', '7', '8', '9')
            0x2008 -> like('.', ',')
            0x2009 -> part(5)
            0x200A -> part(16)
            0x202F -> space / 2
            0x205F -> em * 4 / 18
            else -> space
        }
    }
}
