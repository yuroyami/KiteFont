package io.github.yuroyami.kitefont

/**
 * A list whose free room sits where the last element went in or out. Substitutions change the glyphs of a run from its
 * start to its end, so each change moves only the few elements since the change before it.
 */
internal class GapList<T>(capacity: Int) : AbstractMutableList<T>() {
    private var items = arrayOfNulls<Any?>(maxOf(capacity, 16))
    private var gap = 0
    private var room = items.size

    override val size: Int get() = items.size - room

    override fun get(index: Int): T {
        checkIndex(index, size)
        return at(if (index < gap) index else index + room)
    }

    override fun set(index: Int, element: T): T {
        checkIndex(index, size)
        val place = if (index < gap) index else index + room
        return at(place).also { items[place] = element }
    }

    override fun add(index: Int, element: T) {
        checkIndex(index, size + 1)
        if (room == 0) grow()
        moveGap(index)
        items[gap++] = element
        room--
        modCount++
    }

    override fun removeAt(index: Int): T {
        checkIndex(index, size)
        moveGap(index)
        val place = gap + room
        return at(place).also { items[place] = null; room++; modCount++ }
    }

    @Suppress("UNCHECKED_CAST")
    private fun at(place: Int): T = items[place] as T

    private fun checkIndex(index: Int, end: Int) {
        if (index !in 0 until end) throw IndexOutOfBoundsException("index $index, size $size")
    }

    private fun moveGap(to: Int) {
        if (to < gap) items.copyInto(items, to + room, to, gap) else items.copyInto(items, gap, gap + room, to + room)
        // An element that left must not stay in memory.
        if (to < gap) items.fill(null, to, minOf(gap, to + room)) else items.fill(null, maxOf(to, gap + room), to + room)
        gap = to
    }

    private fun grow() {
        val old = items
        val end = gap
        items = arrayOfNulls(old.size * 2)
        room = items.size - old.size
        old.copyInto(items, 0, 0, end)
        old.copyInto(items, end + room, end, old.size)
    }
}
