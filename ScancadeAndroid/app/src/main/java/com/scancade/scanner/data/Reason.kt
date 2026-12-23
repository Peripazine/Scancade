package com.scancade.scanner.data

import android.database.sqlite.SQLiteFullException

/** Why something failed, in words a person can act on. */
fun Throwable.reason(): String {
    val causes = generateSequence(this) { it.cause }.take(5).toList()
    return when {
        causes.any { it is SQLiteFullException || it.message.orEmpty().contains("ENOSPC") } -> "The phone's storage is full."
        else -> message?.takeIf { it.isNotBlank() } ?: "Something went wrong. Please try again."
    }
}
