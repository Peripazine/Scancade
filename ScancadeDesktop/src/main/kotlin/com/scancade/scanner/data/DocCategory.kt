package com.scancade.scanner.data

/** What a scan is. Saved by name, so these names must not change. This file is the same in both apps. */
enum class DocCategory(val label: String) {
    RECEIPT("Receipt"),
    INVOICE("Invoice"),
    ID_CARD("ID / Card"),
    CONTRACT("Contract"),
    LETTER("Letter"),
    NOTES("Notes"),
    OTHER("Document"),
    /** Nobody has said what it is yet: Scancade couldn't tell, and the user hasn't chosen. The phone never saves this name. */
    UNKNOWN("Unrecognized");

    companion object {
        fun of(name: String?): DocCategory = entries.firstOrNull { it.name == name } ?: OTHER

        /** Those that a scan can be given. */
        val toChoose: List<DocCategory> get() = entries - UNKNOWN
    }
}
