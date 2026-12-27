package io.github.yuroyami.kitefont

/** The pairs of the `kern` table (OpenType 1.9, "kern", format 0), which counts for a font whose GPOS does not kern. */
@KiteFontEngineApi
public class KernTable private constructor(private val pairs: Map<Int, Int>) {

    /** The change of the space between [left] and [right], as they stand on the line. */
    public fun between(left: Int, right: Int): Int = pairs[(left shl 16) or right] ?: 0

    public companion object {
        public fun from(table: ByteArray?): KernTable? {
            table ?: return null
            val pairs = HashMap<Int, Int>()
            runCatching {
                val r = LayoutReader(table)
                r.u16() // version
                var at = 4
                repeat(r.u16()) {
                    r.seek(at + 2)
                    val length = r.u16()
                    val coverage = r.u16()
                    // Format 0, horizontal, neither minimum values nor cross-stream.
                    if (coverage ushr 8 == 0 && coverage and 0x7 == 0x1) {
                        val count = r.u16()
                        r.seek(at + 14)
                        repeat(count) {
                            val pair = (r.u16() shl 16) or r.u16()
                            val value = r.s16()
                            // A later subtable adds to the earlier ones, unless it overrides them.
                            pairs[pair] = if (coverage and 0x8 != 0) value else (pairs[pair] ?: 0) + value
                        }
                    }
                    if (length < 6) return@runCatching
                    at += length
                }
            }
            return if (pairs.isEmpty()) null else KernTable(pairs)
        }
    }
}
