package com.scancade.scanner.data

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class ListOrderTest {

    @Test
    fun namesAreSortedAsPeopleDo() {
        val sorted = listOf("", "2 plans", "10 plans", "Ate Rosa's list", "École", "ecology", "Page 1", "page 2", "Page 10", "Page 10 b", "Résumé", "resume 2", "Zoo")
        assertEquals(sorted, sorted.shuffled(Random(1)).sortedWith(byName))
        assertEquals("big numbers and leading zeros", listOf("Scan 007", "Scan 8", "Scan 99999999999999999999"), listOf("Scan 99999999999999999999", "Scan 8", "Scan 007").sortedWith(byName))
    }

    @Test
    fun namesAreComparedTheSameBothWays() {
        val random = Random(7)
        val letters = "aAbñÑé01 29·-"
        val names = List(60) { String(CharArray(random.nextInt(6)) { letters.random(random) }) }
        for (a in names) for (b in names) {
            assertEquals("$a | $b", Integer.signum(byName.compare(a, b)), -Integer.signum(byName.compare(b, a)))
            for (c in names.take(12)) if (byName.compare(a, b) <= 0 && byName.compare(b, c) <= 0) assertEquals("$a | $b | $c", true, byName.compare(a, c) <= 0)
        }
    }

    @Test
    fun whatIsNewComesFirstInAnOrderOfOnesOwn() {
        assertEquals(listOf(9, 8, 3, 1, 2), listOf(9, 1, 8, 2, 3).arranged(listOf(3, 77, 1, 2)) { it })
        assertEquals("nothing was arranged yet", listOf(4, 2, 3), listOf(4, 2, 3).arranged(emptyList<Int>()) { it })
    }

    @Test
    fun movingSomeLeavesTheOthersWhereTheyAre() {
        assertEquals(listOf("a", "D", "c", "B", "e"), rearranged(listOf("a", "B", "c", "D", "e"), listOf("D", "B")))
        assertEquals("one that is gone doesn't matter", listOf("b", "a"), rearranged(listOf("a", "b"), listOf("b", "gone", "a", "b")))
        val random = Random(3)
        repeat(200) {
            val all = (1..12).shuffled(random)
            val shown = all.filter { random.nextBoolean() }.shuffled(random)
            val after = rearranged(all, shown)
            assertEquals(all.toSet(), after.toSet())
            assertEquals(all.size, after.size)
            assertEquals(shown, after.filter { it in shown })
            all.forEachIndexed { place, item -> if (item !in shown) assertEquals(item, after[place]) }
        }
    }
}
