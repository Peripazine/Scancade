package com.scancade.scanner.desktop

import com.scancade.scanner.smart.WordList
import java.io.IOException
import java.lang.ref.SoftReference

/** The words Scancade knows, the same as on the phone. They are let go of when memory runs short, and read again when needed. */
internal object KnownWords {
    private var kept = SoftReference<WordList>(null)

    @Synchronized
    fun get(): WordList = kept.get() ?: run {
        val file = javaClass.getResourceAsStream("/words.txt") ?: throw IOException("The word list is missing.")
        file.use(WordList::read).also { kept = SoftReference(it) }
    }
}
