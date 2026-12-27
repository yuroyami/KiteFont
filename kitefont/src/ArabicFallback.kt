package io.github.yuroyami.kitefont

/**
 * The Arabic fallback for a font with no joining features: each letter takes the glyph of
 * its presentation form that the font maps in its cmap, Arabic Presentation Forms-A and -B
 * (U+FB50 to U+FDFF, U+FE70 to U+FEFF), and some letters and marks join into the ligatures
 * of those blocks, such as lam with alef. HarfBuzz's `hb-ot-shaper-arabic-fallback` builds
 * the same lookups from the same characters.
 */
internal object ArabicFallback {

    /** The stages of [table]. The joining forms reach only the letters that take them. */
    val STAGES: List<List<String>> = listOf(listOf("init"), listOf("medi"), listOf("fina"), listOf("isol"), listOf("rlig"))

    /** The lookups for a font that maps characters with [gidFor], or null when it has none of the presentation forms. */
    fun table(gidFor: (Int) -> Int, gdef: Gdef): OpenTypeGsub? {
        val forms = listOf("init" to 'I', "medi" to 'M', "fina" to 'F', "isol" to 'S').map { (feature, form) ->
            val rules = HashMap<Int, Int>()
            for ((key, presentation) in singles) {
                if ((key and 0xFF).toInt() != form.code) continue
                val from = gidFor((key ushr 8).toInt())
                val to = gidFor(presentation)
                if (from != 0 && to != 0 && from != to && from !in rules) rules[from] = to
            }
            feature to rules
        }
        val ligatures = listOf(THREE_LETTERS, TWO_LETTERS, MARKS).map { ligatures(it, gidFor) }
        if (forms.all { it.second.isEmpty() } && ligatures.all { it.isEmpty() }) return null
        // The ligatures of letters pass over the marks between them.
        return OpenTypeGsub.of(forms, ligatures.mapIndexed { k, rules -> rules to if (k < 2) Gdef.IGNORE_MARKS else 0 }, gdef)
    }

    /** The ligature rules of [table] that the font has all glyphs for, by their first glyph. */
    private fun ligatures(table: String, gidFor: (Int) -> Int): Map<Int, List<OpenTypeGsub.LigRule>> {
        val out = HashMap<Int, MutableList<OpenTypeGsub.LigRule>>()
        for (rule in table.split(' ')) {
            val glyphs = rule.chunked(4).map { gidFor(it.toInt(16)) }
            if (0 in glyphs) continue
            out.getOrPut(glyphs[0]) { ArrayList() } += OpenTypeGsub.LigRule(glyphs.subList(1, glyphs.size - 1).toIntArray(), glyphs.last())
        }
        return out
    }

    /** Ligatures of three letters, as HarfBuzz lists them: the presentation forms that join, and the ligature. */
    private const val THREE_LETTERS = "FEDFFEE4FEA4FD88 FEDFFEE0FEEAF201 FEDFFEE4FEA0F211"

    /** Ligatures of two letters, in the same way. */
    private const val TWO_LETTERS =
        "FE91FEE2FC08 FE91FEE4FC9F FE91FEA0FC9C FE91FEA4FC9D FE91FEA8FC9E FE92FEAEFC6A FE92FEE6FC6D FE92FEF2FC6F " +
        "FE97FEE2FC0E FE97FEE4FCA4 FE97FEA0FCA1 FE97FEA4FCA2 FE97FEA8FCA3 FE98FEAEFC70 FE98FEE6FC73 FE98FEF2FC75 " +
        "FE9BFEE2FC12 FE9FFEE4FCA8 FEA3FEE4FCAA FEA7FEE4FCAC FEB3FEE4FCB0 FEB7FEE4FD30 FED3FEF2FC32 FEDFFE9EFC3F " +
        "FEDFFEA0FCC9 FEDFFEA2FC40 FEDFFEA4FCCA FEDFFEA6FC41 FEDFFEA8FCCB FEDFFEE2FC42 FEDFFEE4FCCC FEDFFEF0FC43 " +
        "FEDFFEF2FC44 FEDFFEECFCCD FEDFFE82FEF5 FEDFFE84FEF7 FEDFFE88FEF9 FEDFFE8EFEFB FEE0FEF0FC86 FEE0FE82FEF6 " +
        "FEE0FE84FEF8 FEE0FE88FEFA FEE0FE8EFEFC FEE3FEA0FCCE FEE3FEA4FCCF FEE3FEA8FCD0 FEE3FEE4FCD1 FEE7FEE2FC4E " +
        "FEE7FEE4FCD5 FEE7FEA0FCD2 FEE7FEA4FCD3 FEE8FEF2FC8F FEF3FEA0FCDA FEF3FEA4FCDB FEF3FEA8FCDC FEF3FEE4FCDD " +
        "FEF4FEAEFC91 FEF4FEE6FC94"

    /** Ligatures of shadda and a vowel mark. */
    private const val MARKS = "0651064CFC5E 0651064EFC60 0651064FFC61 06510650FC62 0651064BF2EE"

    private fun key(cp: Int, form: Char): Long = (cp.toLong() shl 8) or form.code.toLong()

    private fun parse(table: String): Map<Long, Int> = table.trim().split(' ').associate { entry ->
        key(entry.substring(0, 4).toInt(16), entry[4]) to entry.substring(5).toInt(16)
    }

    /**
     * Each letter and form, with the presentation form that the Unicode Character Database 15.1
     * decomposes to it: the letter in hexadecimal, S, I, M or F for isolated, initial, medial or
     * final, and the presentation form. The first of two presentation forms wins, from U+FE70 on.
     */
    private val singles: Map<Long, Int> by lazy {
        parse(
            "0621SFE80 0622FFE82 0622SFE81 0623FFE84 0623SFE83 0624FFE86 0624SFE85 0625FFE88 0625SFE87 0626FFE8A 0626IFE8B " +
            "0626MFE8C 0626SFE89 0627FFE8E 0627SFE8D 0628FFE90 0628IFE91 0628MFE92 0628SFE8F 0629FFE94 0629SFE93 062AFFE96 " +
            "062AIFE97 062AMFE98 062ASFE95 062BFFE9A 062BIFE9B 062BMFE9C 062BSFE99 062CFFE9E 062CIFE9F 062CMFEA0 062CSFE9D " +
            "062DFFEA2 062DIFEA3 062DMFEA4 062DSFEA1 062EFFEA6 062EIFEA7 062EMFEA8 062ESFEA5 062FFFEAA 062FSFEA9 0630FFEAC " +
            "0630SFEAB 0631FFEAE 0631SFEAD 0632FFEB0 0632SFEAF 0633FFEB2 0633IFEB3 0633MFEB4 0633SFEB1 0634FFEB6 0634IFEB7 " +
            "0634MFEB8 0634SFEB5 0635FFEBA 0635IFEBB 0635MFEBC 0635SFEB9 0636FFEBE 0636IFEBF 0636MFEC0 0636SFEBD 0637FFEC2 " +
            "0637IFEC3 0637MFEC4 0637SFEC1 0638FFEC6 0638IFEC7 0638MFEC8 0638SFEC5 0639FFECA 0639IFECB 0639MFECC 0639SFEC9 " +
            "063AFFECE 063AIFECF 063AMFED0 063ASFECD 0641FFED2 0641IFED3 0641MFED4 0641SFED1 0642FFED6 0642IFED7 0642MFED8 " +
            "0642SFED5 0643FFEDA 0643IFEDB 0643MFEDC 0643SFED9 0644FFEDE 0644IFEDF 0644MFEE0 0644SFEDD 0645FFEE2 0645IFEE3 " +
            "0645MFEE4 0645SFEE1 0646FFEE6 0646IFEE7 0646MFEE8 0646SFEE5 0647FFEEA 0647IFEEB 0647MFEEC 0647SFEE9 0648FFEEE " +
            "0648SFEED 0649FFEF0 0649IFBE8 0649MFBE9 0649SFEEF 064AFFEF2 064AIFEF3 064AMFEF4 064ASFEF1 0671FFB51 0671SFB50 " +
            "0677SFBDD 0679FFB67 0679IFB68 0679MFB69 0679SFB66 067AFFB5F 067AIFB60 067AMFB61 067ASFB5E 067BFFB53 067BIFB54 " +
            "067BMFB55 067BSFB52 067EFFB57 067EIFB58 067EMFB59 067ESFB56 067FFFB63 067FIFB64 067FMFB65 067FSFB62 0680FFB5B " +
            "0680IFB5C 0680MFB5D 0680SFB5A 0683FFB77 0683IFB78 0683MFB79 0683SFB76 0684FFB73 0684IFB74 0684MFB75 0684SFB72 " +
            "0686FFB7B 0686IFB7C 0686MFB7D 0686SFB7A 0687FFB7F 0687IFB80 0687MFB81 0687SFB7E 0688FFB89 0688SFB88 068CFFB85 " +
            "068CSFB84 068DFFB83 068DSFB82 068EFFB87 068ESFB86 0691FFB8D 0691SFB8C 0698FFB8B 0698SFB8A 06A4FFB6B 06A4IFB6C " +
            "06A4MFB6D 06A4SFB6A 06A6FFB6F 06A6IFB70 06A6MFB71 06A6SFB6E 06A9FFB8F 06A9IFB90 06A9MFB91 06A9SFB8E 06ADFFBD4 " +
            "06ADIFBD5 06ADMFBD6 06ADSFBD3 06AFFFB93 06AFIFB94 06AFMFB95 06AFSFB92 06B1FFB9B 06B1IFB9C 06B1MFB9D 06B1SFB9A " +
            "06B3FFB97 06B3IFB98 06B3MFB99 06B3SFB96 06BAFFB9F 06BASFB9E 06BBFFBA1 06BBIFBA2 06BBMFBA3 06BBSFBA0 06BEFFBAB " +
            "06BEIFBAC 06BEMFBAD 06BESFBAA 06C0FFBA5 06C0SFBA4 06C1FFBA7 06C1IFBA8 06C1MFBA9 06C1SFBA6 06C5FFBE1 06C5SFBE0 " +
            "06C6FFBDA 06C6SFBD9 06C7FFBD8 06C7SFBD7 06C8FFBDC 06C8SFBDB 06C9FFBE3 06C9SFBE2 06CBFFBDF 06CBSFBDE 06CCFFBFD " +
            "06CCIFBFE 06CCMFBFF 06CCSFBFC 06D0FFBE5 06D0IFBE6 06D0MFBE7 06D0SFBE4 06D2FFBAF 06D2SFBAE 06D3FFBB1 06D3SFBB0 ",
        )
    }
}
