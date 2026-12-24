package com.scancade.scanner.data

/** How the home screen sorts the scans, whichever type of them it shows. */
enum class ScanOrder(val label: String) {
    /** As they come out of the database. */
    CHANGED("Last changed first"),
    NAME("Name, A to Z"),
    NEWEST("Date, newest first"),
    OLDEST("Date, oldest first"),

    /** Where the user put them. */
    OWN("Your own order"),
}

/** [own] is where the user put them, by their ids. It is kept while they are sorted in another way. */
data class ScanSorting(val order: ScanOrder = ScanOrder.CHANGED, val own: List<Long> = emptyList()) {

    /** [docs] are given with the one that was changed last first. */
    fun sort(docs: List<DocumentSummary>): List<DocumentSummary> = when (order) {
        ScanOrder.CHANGED -> docs
        ScanOrder.NAME -> docs.sortedWith(compareBy(byName) { it.document.title })
        ScanOrder.NEWEST -> docs.sortedByDescending { it.document.shownDate }
        ScanOrder.OLDEST -> docs.sortedBy { it.document.shownDate }
        ScanOrder.OWN -> docs.arranged(own) { it.document.id }
    }

    companion object {
        fun of(order: String?, own: String?) = ScanSorting(
            ScanOrder.entries.firstOrNull { it.name == order } ?: ScanOrder.CHANGED,
            own.orEmpty().split(',').mapNotNull { it.toLongOrNull() },
        )
    }
}
