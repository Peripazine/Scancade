package com.scancade.scanner.export

/** The [jpeg] with a note of how many pixels go to an inch, so that programs print it in its real size. */
fun withResolution(jpeg: ByteArray, dpi: Int): ByteArray {
    val note = byteArrayOf(
        0xFF.toByte(), 0xE0.toByte(), 0, 16, 'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 0, 1, 1,
        1, (dpi shr 8).toByte(), dpi.toByte(), (dpi shr 8).toByte(), dpi.toByte(), 0, 0,
    )
    // Right after the first two bytes of the file: in place of such a note, if there is one already.
    val old = if (jpeg.size > 20 && jpeg[2] == note[0] && jpeg[3] == note[1] && (6..9).all { jpeg[it] == note[it - 2] }) {
        2 + ((jpeg[4].toInt() and 0xFF) shl 8) + (jpeg[5].toInt() and 0xFF)
    } else 0
    return jpeg.copyOfRange(0, 2) + note + jpeg.copyOfRange(2 + old, jpeg.size)
}
