package com.scancade.scanner.ui.capture

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.scancade.scanner.data.FileStore
import com.scancade.scanner.data.reason
import com.scancade.scanner.imaging.BookPage
import com.scancade.scanner.imaging.BookShot
import com.scancade.scanner.imaging.BookWork
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.ocr.TextReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Where the photos of a book become pages, one photo after the other, while the next ones are being taken. What is
 * found is also noted beside each photo, so that nothing is done twice if Android closes the app in between.
 */
internal class BookBench(private val files: FileStore, private val reader: TextReader) {

    private val shots = mutableStateMapOf<String, BookShot>()
    /** Photos that can't be used, and why. */
    private val broken = mutableStateMapOf<String, String>()
    /** The photo that is being worked on. */
    var looking by mutableStateOf<String?>(null)
        private set
    private val seen = HashMap<String, Corners>()
    private val wanted = HashMap<String, Boolean>()

    fun shot(photo: String): BookShot? = shots[photo]

    fun problem(photo: String): String? = broken[photo]

    fun isDone(photos: List<String>) = photos.all { it in shots }

    /** Where the book was a moment before this photo was taken, and whether it is to become [one] page, whatever it shows. */
    fun saw(photo: String, book: Corners?, one: Boolean = false) {
        if (book != null) seen[photo] = book
        if (one) wanted[photo] = false
    }

    /** Works for as long as it is not stopped, on whichever of the [photos] is the next. */
    suspend fun work(photos: () -> List<String>) {
        while (true) open(snapshotFlow { photos().firstOrNull { it !in shots && it !in broken } }.filterNotNull().first(), photos)
    }

    private suspend fun open(photo: String, photos: () -> List<String>) {
        looking = photo
        try {
            val shot = withContext(Dispatchers.Default) {
                noted(photo) ?: BookWork.open(
                    photo, seen[photo], wanted[photo],
                    before = photos().takeWhile { it != photo }.mapNotNull { shots[it]?.turns }.lastOrNull(),
                    turnsOf = { picture ->
                        // Without its text, a page is taken to be the way up it was photographed.
                        try {
                            reader.quarterTurns(picture)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w("Book", "The text could not be read", e)
                            null
                        }
                    },
                    newFile = files::newCameraFile,
                )
            }
            if (photo in photos()) keep(photo, shot) else shot.pages.forEach { File(it.path).delete() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Book", "A photo could not be used", e)
            broken[photo] = e.reason()
        } finally {
            looking = null
        }
    }

    private fun notes(photo: String) = File("$photo.pages")

    private fun noted(photo: String): BookShot? = runCatching { notes(photo).takeIf { it.exists() }?.readText()?.let(BookShot::parse) }.getOrNull()

    private suspend fun keep(photo: String, shot: BookShot) {
        shots[photo] = shot
        withContext(Dispatchers.IO) { runCatching { notes(photo).writeText(shot.asText()) } }
    }

    /** Cuts the photo into two pages, or leaves it as one. */
    fun split(photo: String, inTwo: Boolean) {
        wanted[photo] = inTwo
        forget(photo)
    }

    /** Another page instead of one that was changed by hand. */
    suspend fun replace(photo: String, old: BookPage, new: BookPage) {
        val shot = shots[photo] ?: return
        keep(photo, BookShot(shot.pages.map { if (it === old) new else it }, shot.turns))
        File(old.path).delete()
    }

    /** Everything that was made of a photo is gone, but not the photo. */
    private fun forget(photo: String) {
        shots.remove(photo)?.pages?.forEach { File(it.path).delete() }
        broken -= photo
        notes(photo).delete()
    }

    fun delete(photo: String) {
        forget(photo)
        seen -= photo
        wanted -= photo
        File(photo).delete()
    }

    /** The pages of all [photos], in the order they are read. They are the caller's now; the photos are gone. */
    fun handOver(photos: List<String>, isRightFirst: Boolean = false): List<BookPage> {
        val pages = photos.flatMap { photo -> shots[photo]?.pages.orEmpty().let { if (isRightFirst) it.reversed() else it } }
        shots.clear()
        photos.forEach(::delete)
        return pages
    }

    companion object {
        /** Two pages each. More would be hard to look through, and take up too much of the phone's storage. */
        const val MOST_PHOTOS = 100
    }
}
