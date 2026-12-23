package com.scancade.scanner.data

// The phone app's filters, copied from its data/Entities.kt (SharedCodeTest checks they stay the same).

/** Saved by name, so these names must not change. */
enum class PageFilter(val label: String) {
    ORIGINAL("Original"),
    MAGIC("Magic color"),
    NO_SHADOWS("No shadows"),
    LIGHTEN("Lighten"),
    SHARPEN("Sharpen"),
    GRAYSCALE("Grayscale"),
    BLACK_WHITE("B&W"),
    WARM_PAPER("Warm paper"),
    INVERT("Invert"),
    PIXEL_ART("Pixel art");

    companion object {
        fun of(name: String?): PageFilter = entries.firstOrNull { it.name == name } ?: ORIGINAL
    }
}
