package io.github.yuroyami.kitefont

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** [GapList] does what an ArrayList does. */
class GapListTest {
    @Test
    fun randomChangesGiveTheSameList() {
        val random = Random(7)
        repeat(200) {
            val list = GapList<Int>(random.nextInt(40))
            val same = ArrayList<Int>()
            repeat(300) { step ->
                val at = random.nextInt(same.size + 1)
                when (random.nextInt(if (random.nextInt(60) == 0) 6 else 4)) {
                    0, 1 -> { list.add(at, step); same.add(at, step) }
                    2 -> if (at < same.size) assertEquals(same.removeAt(at), list.removeAt(at))
                    3 -> if (at < same.size) assertEquals(same.set(at, step), list.set(at, step))
                    4 -> { list.subList(at, same.size).reverse(); same.subList(at, same.size).reverse() }
                    5 -> { list.clear(); same.clear() }
                }
                assertEquals<List<Int>>(same, list)
            }
            assertFailsWith<IndexOutOfBoundsException> { list[same.size] }
            assertFailsWith<IndexOutOfBoundsException> { list.removeAt(-1) }
        }
    }
}
