package com.scancade.scanner.imaging

import kotlin.math.min

// This file is the same in both apps.

/**
 * Divides places that lie side by side into two groups where that costs least: the way of Boykov and Kolmogorov. Each
 * place has up to four neighbours, in the directions 0 and 1, 2 and 3, which lead back to where one came from.
 */
internal class SeamCut(private val n: Int) {
    val beside = IntArray(4 * n) { -1 }
    private val room = IntArray(4 * n)
    private val end = IntArray(n)
    private val parent = IntArray(n) { NONE }
    private val inSecond = BooleanArray(n)
    private val seen = IntArray(n)
    private val far = IntArray(n)
    private val next = IntArray(n) { -1 }
    private var first = -1
    private var last = -1
    private val orphans = ArrayDeque<Int>()
    private var time = 0

    /** What it costs to have a place in the first group, and in the second one. */
    fun costs(place: Int, first: Int, second: Int) {
        end[place] += second - first
    }

    /** What it costs if this place is in the first group and the one [direction] of it in the second. */
    fun costsBetween(place: Int, direction: Int, cost: Int) {
        room[place * 4 + direction] += cost
    }

    fun isInSecond(place: Int) = parent[place] != NONE && inSecond[place]

    private fun back(way: Int) = beside[way] * 4 + (way and 3 xor 1)

    private fun wake(i: Int) {
        if (next[i] >= 0) return
        if (last >= 0) next[last] = i else first = i
        last = i
        next[i] = i
    }

    private fun nextAwake(): Int {
        while (first >= 0) {
            val i = first
            if (next[i] == i) { first = -1; last = -1 } else first = next[i]
            next[i] = -1
            if (parent[i] != NONE) return i
        }
        return -1
    }

    fun solve() {
        for (i in 0 until n) if (end[i] != 0) {
            inSecond[i] = end[i] < 0
            parent[i] = END
            far[i] = 1
            wake(i)
        }
        var now = -1
        while (true) {
            if (now < 0 || parent[now] == NONE) now = nextAwake()
            if (now < 0) return
            val way = grow(now)
            time++
            if (way < 0) {
                now = -1
                continue
            }
            push(way)
            while (orphans.isNotEmpty()) orphans.removeFirst().let { adopt(it) }
        }
    }

    /** Lets a group grow from a place, until it meets the other one: the way across, or -1. */
    private fun grow(i: Int): Int {
        for (way in i * 4 until i * 4 + 4) {
            val j = beside[way]
            if (j < 0) continue
            val back = back(way)
            if ((if (inSecond[i]) room[back] else room[way]) <= 0) continue
            if (parent[j] == NONE) {
                inSecond[j] = inSecond[i]
                parent[j] = back
                seen[j] = seen[i]
                far[j] = far[i] + 1
                wake(j)
            } else if (inSecond[j] != inSecond[i]) {
                return if (inSecond[i]) back else way
            } else if (seen[j] <= seen[i] && far[j] > far[i]) {
                parent[j] = back
                seen[j] = seen[i]
                far[j] = far[i] + 1
            }
        }
        return -1
    }

    /** Sends as much as possible from one end to the other by this way. */
    private fun push(way: Int) {
        val (from, to) = way / 4 to beside[way]
        var most = room[way]
        var i = from
        while (parent[i] != END) {
            most = min(most, room[back(parent[i])])
            i = beside[parent[i]]
        }
        most = min(most, end[i])
        i = to
        while (parent[i] != END) {
            most = min(most, room[parent[i]])
            i = beside[parent[i]]
        }
        most = min(most, -end[i])

        room[way] -= most
        room[back(way)] += most
        i = from
        while (parent[i] != END) {
            val up = parent[i]
            room[up] += most
            room[back(up)] -= most
            if (room[back(up)] == 0) orphan(i)
            i = beside[up]
        }
        end[i] -= most
        if (end[i] == 0) orphan(i)
        i = to
        while (parent[i] != END) {
            val up = parent[i]
            room[back(up)] += most
            room[up] -= most
            if (room[up] == 0) orphan(i)
            i = beside[up]
        }
        end[i] += most
        if (end[i] == 0) orphan(i)
    }

    private fun orphan(i: Int) {
        // Its old way is still needed until all of them are found.
        orphans.addFirst(i)
    }

    /** Finds another way to the same end for a place that lost its own. */
    private fun adopt(i: Int) {
        parent[i] = LOST
        val second = inSecond[i]
        var best = -1
        var shortest = Int.MAX_VALUE
        for (way in i * 4 until i * 4 + 4) {
            val start = beside[way]
            if (start < 0 || (if (second) room[way] else room[back(way)]) <= 0) continue
            if (inSecond[start] != second || parent[start] == NONE) continue
            // Does it still lead to the end?
            var length = 0
            var j = start
            while (true) {
                if (seen[j] == time) { length += far[j]; break }
                val up = parent[j]
                length++
                if (up == END) { seen[j] = time; far[j] = 1; break }
                if (up == LOST || up == NONE) { length = Int.MAX_VALUE; break }
                j = beside[up]
            }
            if (length == Int.MAX_VALUE) continue
            if (length < shortest) { shortest = length; best = way }
            j = start
            while (seen[j] != time) {
                seen[j] = time
                far[j] = length--
                j = beside[parent[j]]
            }
        }
        if (best >= 0) {
            parent[i] = best
            seen[i] = time
            far[i] = shortest + 1
            return
        }
        for (way in i * 4 until i * 4 + 4) {
            val j = beside[way]
            if (j < 0 || parent[j] == NONE || inSecond[j] != second) continue
            if ((if (second) room[way] else room[back(way)]) > 0) wake(j)
            if (parent[j] >= 0 && beside[parent[j]] == i) {
                parent[j] = LOST
                orphans.addLast(j)
            }
        }
        parent[i] = NONE
    }

    private companion object {
        const val NONE = -1
        const val END = -2
        const val LOST = -3
    }
}
