package com.scancade.scanner.data

import java.util.Locale
import kotlin.math.abs

/**
 * How large photos are taken in the live view. Documents fit a 4:3 photo better than a wide one, so the names stand
 * for its longer side. Saved by name, so these names must not change.
 */
enum class PhotoQuality(val label: String, val longSide: Int) {
    HD("HD", 1280),
    FULL_HD("FHD", 1920),
    FOUR_K("4K", 3840),
    /** All that the camera has, where that is clearly less or more than 4K. */
    MAX("Max", Int.MAX_VALUE);

    companion object {
        val USUAL = FOUR_K

        fun of(name: String?): PhotoQuality = entries.firstOrNull { it.name == name } ?: USUAL
    }
}

/** A size of photos that a camera offers. */
data class PictureSize(val w: Int, val h: Int) {
    val pixels: Long get() = w.toLong() * h

    /** Such as 50 MP: takes longer, needs a lot of memory, and not every camera manages it beside a live view. */
    val isHuge: Boolean get() = pixels > 20_000_000
}

data class PhotoChoice(val quality: PhotoQuality, val size: PictureSize) {
    /** Such as "4K · 12 MP". */
    val label: String get() {
        val millions = size.pixels / 1e6
        return quality.label + " · " + String.format(Locale.ROOT, if (millions < 9.95) "%.1f" else "%.0f", millions).removeSuffix(".0") + " MP"
    }

    companion object {
        /** Sizes that differ by less than this are as good as the same; the larger one is taken. */
        private const val ALIKE = 1.25

        /** A size is only called by a name if its longer side isn't more than this many times what the name says. */
        private const val NEAR = 1.3f

        /** Pages are kept with fewer pixels than this, so photos of 108 or 200 MP would only be slow. */
        private const val MOST = 70_000_000L

        /** What there is to choose from on a phone whose camera offers these [sizes]: nothing that it doesn't have. */
        fun from(sizes: List<PictureSize>): List<PhotoChoice> {
            val usable = sizes.filter { it.h > 0 && abs(it.w / it.h.toFloat() - 4 / 3f) < 0.02f && it.pixels <= MOST }.distinct().sortedBy { it.pixels }
            val largest = usable.lastOrNull() ?: return emptyList()
            val choices = ArrayList<PhotoChoice>()
            for (quality in PhotoQuality.entries - PhotoQuality.MAX) {
                val least = usable.firstOrNull { it.w >= quality.longSide && it.w <= quality.longSide * NEAR } ?: continue
                choices += PhotoChoice(quality, usable.last { it.pixels <= least.pixels * ALIKE })
            }
            if (choices.isEmpty() || largest.pixels > choices.last().size.pixels * ALIKE) choices += PhotoChoice(PhotoQuality.MAX, largest)
            return choices
        }
    }
}

/** The one that was asked for, or what comes closest to it on this phone. A huge one only if nothing less is asked for. */
fun List<PhotoChoice>.pick(wanted: PhotoQuality): PhotoChoice? {
    val fitting = filter { !it.size.isHuge || wanted == PhotoQuality.MAX }.ifEmpty { this }
    return fitting.firstOrNull { it.quality >= wanted } ?: fitting.lastOrNull()
}
