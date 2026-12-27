package io.github.yuroyami.kitefont

/**
 * An INDEX of a CFF program: a list of byte strings, such as the charstrings or the subroutines (Adobe Technical Note
 * 5176, 5). It keeps only the places of its entries in [bytes]. Entry i runs from `starts[i]` up to `starts[i + 1]`.
 */
internal class CffIndex(val bytes: ByteArray, private val starts: IntArray) : AbstractList<ByteArray>() {

    override val size: Int get() = starts.size - 1

    fun start(i: Int): Int = starts[i]
    fun end(i: Int): Int = starts[i + 1]
    fun isEmpty(i: Int): Boolean = starts[i] == starts[i + 1]

    /** A copy of entry [index]. */
    override fun get(index: Int): ByteArray = bytes.copyOfRange(starts[index], starts[index + 1])

    companion object {
        val EMPTY: CffIndex = CffIndex(ByteArray(0), IntArray(1))
    }
}
