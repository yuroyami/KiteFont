package io.github.yuroyami.kitefont

import kotlin.math.max
import kotlin.math.min

/**
 * Where the characters of a [ShapedLine] stand, for a caret and for a point on the line. The unit is a grapheme cluster, so
 * a caret never stands between a letter and its marks. The glyphs come as [cells], each a piece of the line with its text.
 */
internal class LineCarets(text: String, private val width: Double, private val rightToLeft: Boolean, cells: List<Cell>) {

    /**
     * The glyphs of one cluster, from [left] to [right], which draw the characters [start] until [end]. [splits] gives the places
     * between the letters of a ligature that its font lists, from the left, for a number of places, or null.
     */
    class Cell(val start: Int, val end: Int, val left: Double, val right: Double, val rightToLeft: Boolean, val splits: (Int) -> DoubleArray?)

    /** The first index of each grapheme cluster. */
    private val starts: IntArray
    private val left: DoubleArray
    private val right: DoubleArray
    private val backward: BooleanArray

    /** True for a cluster of characters that draw nothing, such as a direction mark. It takes no room from a letter. */
    private val hidden: BooleanArray

    init {
        val cps = codePoints(text)
        val breaks = GraphemeBreaks.starts(cps)
        var at = 0
        val found = ArrayList<Int>(cps.size)
        val drawn = ArrayList<Boolean>(cps.size)
        for ((i, cp) in cps.withIndex()) {
            if (breaks[i]) { found += at; drawn += false }
            if (!TextShaper.isDefaultIgnorable(cp)) drawn[drawn.size - 1] = true
            at += if (cp >= 0x10000) 2 else 1
        }
        starts = found.toIntArray()
        hidden = BooleanArray(starts.size) { !drawn[it] }
        left = DoubleArray(starts.size) { Double.NaN }
        right = DoubleArray(starts.size) { Double.NaN }
        backward = BooleanArray(starts.size) { rightToLeft }
        for (cell in cells.sortedBy { it.start }) place(cell)
        shareRoom()
        // A character without a glyph takes no room after the one before it.
        for (k in starts.indices) if (left[k].isNaN()) {
            val x = if (k == 0) (if (rightToLeft) width else 0.0) else if (backward[k - 1]) left[k - 1] else right[k - 1]
            left[k] = x
            right[k] = x
            if (k > 0) backward[k] = backward[k - 1]
        }
    }

    private fun place(cell: Cell) {
        val first = firstFrom(cell.start)
        val end = firstFrom(cell.end)
        val count = (first until end).count { !hidden[it] }
        // The glyph of a hidden character takes no room, but one that starts inside a letter belongs to that letter.
        if (first < end && count == 0 && starts[first] == cell.start) return
        if (count == 0) {
            // A mark with a glyph of its own belongs to the letter before it.
            val k = first - 1
            if (k < 0) return
            left[k] = if (left[k].isNaN()) cell.left else min(left[k], cell.left)
            right[k] = if (right[k].isNaN()) cell.right else max(right[k], cell.right)
            return
        }
        val splits = if (count > 1) cell.splits(count - 1) else null
        fun edge(i: Int) = when (i) {
            0 -> cell.left
            count -> cell.right
            else -> splits?.get(i - 1) ?: (cell.left + (cell.right - cell.left) * i / count)
        }
        var i = 0
        for (k in first until end) if (!hidden[k]) {
            val slot = if (cell.rightToLeft) count - 1 - i else i
            left[k] = edge(slot)
            right[k] = edge(slot + 1)
            backward[k] = cell.rightToLeft
            i++
        }
    }

    /**
     * A font can give all the room of a pair to its first letter, as for lam and alef in Noto Naskh Arabic. The letters then
     * share it, so that a point can find each of them.
     */
    private fun shareRoom() {
        var k = 0
        while (k < starts.size) {
            var end = k + 1
            if (left[k] < right[k]) {
                val edge = if (backward[k]) left[k] else right[k]
                while (end < starts.size && backward[end] == backward[k] && left[end] == edge && right[end] == edge) end++
                val from = left[k]
                val room = (right[k] - from) / (end - k)
                if (end - k > 1) for (i in k until end) {
                    val slot = if (backward[k]) end - 1 - i else i - k
                    left[i] = from + room * slot
                    right[i] = from + room * (slot + 1)
                }
            }
            k = end
        }
    }

    /** The first cluster that starts at [index] or later. */
    private fun firstFrom(index: Int): Int = starts.binarySearch(index).let { if (it < 0) -it - 1 else it }

    fun indexAt(x: Double): Int? {
        if (!(x >= 0.0 && x < width)) return null
        var best = -1
        var distance = Double.POSITIVE_INFINITY
        for (k in starts.indices) {
            if (left[k] <= x && x < right[k]) return starts[k]
            // Kerning can leave a gap between two letters.
            val d = if (x < left[k]) left[k] - x else x - right[k]
            if (d < distance) { distance = d; best = k }
        }
        return starts.getOrNull(best)
    }

    /** The place of the caret before the character [index], which is in the text. */
    fun caretX(index: Int): Double {
        val k = firstFrom(index + 1) - 1
        return if (backward[k]) right[k] else left[k]
    }

    private fun IntArray.binarySearch(value: Int): Int {
        var lo = 0
        var hi = size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (this[mid] < value) lo = mid + 1 else if (this[mid] > value) hi = mid - 1 else return mid
        }
        return -lo - 1
    }
}

/** The characters of [s]. A lone surrogate counts as one. */
internal fun codePoints(s: String): IntArray {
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
