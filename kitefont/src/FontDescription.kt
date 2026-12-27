package io.github.yuroyami.kitefont

/** What the `name`, `OS/2`, `post` and `head` tables tell about a font. A damaged table tells nothing. */
internal class FontDescription(name: ByteArray?, private val os2: ByteArray?, private val post: ByteArray?, private val macStyle: Int) {
    private val names = runCatching { read(name) }.getOrDefault(emptyMap())

    val family: String? = name(16, 1)
    val style: String? = name(17, 2)

    /** The [typographic] name comes before the one of a family with at most four styles, [old], unless only that one is in English. */
    private fun name(typographic: Int, old: Int): String? {
        val first = names[typographic] ?: return names[old]?.second
        val second = names[old]
        return if (second != null && first.first > LAST_ENGLISH && second.first <= LAST_ENGLISH) second.second else first.second
    }

    val weight: Int = when (val w = u16(os2, 4) ?: 0) {
        // Some old fonts count from 1 to 9.
        in 1..9 -> w * 100
        in 10..1000 -> w
        // The bold bits of `fsSelection` and of the head table.
        else -> if (macStyle and 1 != 0 || (u16(os2, 62) ?: 0) and 0x20 != 0) 700 else 400
    }

    /** Bit 0 of `fsSelection` is italic, and bit 9 oblique since version 4. */
    val isItalic: Boolean = u16(os2, 62)?.let { it and 1 != 0 || (it and 0x200 != 0 && u16(os2, 0)!! >= 4) } ?: (macStyle and 2 != 0)

    val xHeight: Int? = height(86)
    val capHeight: Int? = height(88)
    val underlineThickness: Int? = s16(post, 10)?.takeIf { it > 0 }
    val underlinePosition: Int? = if (underlineThickness == null) null else s16(post, 8)

    /** Version 2 of `OS/2` brought the heights. A font that does not know them writes 0. */
    private fun height(at: Int): Int? = if ((u16(os2, 0) ?: 0) < 2) null else s16(os2, at)?.takeIf { it > 0 }

    private companion object {
        fun u16(table: ByteArray?, at: Int): Int? =
            if (table == null || at + 2 > table.size) null else ((table[at].toInt() and 0xFF) shl 8) or (table[at + 1].toInt() and 0xFF)

        fun s16(table: ByteArray?, at: Int): Int? = u16(table, at)?.toShort()?.toInt()

        /** The best text of each of the four names, with its rank. */
        fun read(table: ByteArray?): Map<Int, Pair<Int, String>> {
            val count = u16(table, 2) ?: return emptyMap()
            val storage = u16(table, 4) ?: return emptyMap()
            val best = HashMap<Int, Pair<Int, String>>()
            for (i in 0 until count) {
                val at = 6 + 12 * i
                val offset = u16(table, at + 10) ?: break
                val id = u16(table, at + 6)!!
                if (id != 1 && id != 2 && id != 16 && id != 17) continue
                val platform = u16(table, at)!!
                val encoding = u16(table, at + 2)!!
                val rank = rank(platform, encoding, u16(table, at + 4)!!)
                if (rank >= (best[id]?.first ?: NO_RANK)) continue
                val from = storage + offset
                val length = u16(table, at + 8)!!
                val end = from + length
                // No font has a name this long, and a damaged one can list it again and again.
                if (end > table!!.size || length > 2000) continue
                val text = (if (platform == 1) macRoman(table, from, end) else utf16(table, from, end)).trim { it <= ' ' }
                if (text.isNotEmpty()) best[id] = rank to text
            }
            return best
        }

        const val NO_RANK = 9
        const val LAST_ENGLISH = 3

        /** American English first, then any other English, then the records of no language, then the rest. */
        fun rank(platform: Int, encoding: Int, language: Int): Int = when (platform) {
            // The codes of the other Windows encodings, such as Shift JIS, are no UTF-16.
            3 -> if (encoding != 0 && encoding != 1 && encoding != 10) NO_RANK else if (language == 0x409) 0 else if (language and 0x3FF == 9) 1 else 4
            0 -> 2
            1 -> if (encoding != 0) NO_RANK else if (language == 0) 3 else 5
            else -> NO_RANK
        }

        fun utf16(b: ByteArray, from: Int, end: Int): String =
            CharArray((end - from) / 2) { u16(b, from + 2 * it)!!.toChar() }.concatToString()

        fun macRoman(b: ByteArray, from: Int, end: Int): String =
            CharArray(end - from) { TtfCMap.macRomanChar(b[from + it].toInt() and 0xFF) }.concatToString()
    }
}
