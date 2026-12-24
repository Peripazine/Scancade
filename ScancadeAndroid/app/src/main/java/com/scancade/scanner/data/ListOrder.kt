package com.scancade.scanner.data

import java.text.Normalizer

/** Names as people sort them: "Page 2" before "Page 10", while capitals and accents don't matter. */
val byName: Comparator<String> = Comparator { a, b ->
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        if (a[i].isAsciiDigit() && b[j].isAsciiDigit()) {
            val first = a.substring(i).takeWhile { it.isAsciiDigit() }
            val second = b.substring(j).takeWhile { it.isAsciiDigit() }
            val (x, y) = first.trimStart('0') to second.trimStart('0')
            val order = if (x.length != y.length) x.length - y.length else x.compareTo(y)
            if (order != 0) return@Comparator order
            i += first.length
            j += second.length
        } else {
            val order = a[i].plain().compareTo(b[j].plain())
            if (order != 0) return@Comparator order
            i++
            j++
        }
    }
    val rest = (a.length - i) - (b.length - j)
    if (rest != 0) rest else a.compareTo(b)
}

private fun Char.isAsciiDigit() = this in '0'..'9'

private fun Char.plain(): Char = if (this < '\u0080') lowercaseChar() else Normalizer.normalize(toString(), Normalizer.Form.NFD).first().lowercaseChar()

/** As the user arranged them by hand: [own] is that order. Those that came since then are first, as they were. */
fun <T, K> List<T>.arranged(own: List<K>, key: (T) -> K): List<T> {
    val places = HashMap<K, Int>(own.size * 2)
    own.forEachIndexed { place, item -> places[item] = place }
    return sortedBy { places[key(it)] ?: -1 }
}

/** The order of [all], after those of them that can be seen were put in the order [shown]. The others stay where they are. */
fun <K> rearranged(all: List<K>, shown: List<K>): List<K> {
    val there = all.toHashSet()
    val next = shown.filter { it in there }.distinct()
    val moved = next.toHashSet()
    val turn = next.iterator()
    return all.map { if (it in moved) turn.next() else it }
}
