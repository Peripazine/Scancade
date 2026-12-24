package com.scancade.scanner.export

import android.Manifest
import android.app.Application
import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import com.scancade.scanner.PretendDownloads
import com.scancade.scanner.data.reason
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PhoneDownloadsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val phone = PretendDownloads.install()
    private val downloads = PhoneDownloads(app) { false }
    private val older = PhoneDownloads(app) { true }
    private val pdf = "application/pdf"

    private fun made(vararg names: String, mime: String = pdf): ExportResult {
        val folder = File(app.cacheDir, "exports/${UUID.randomUUID()}").apply { mkdirs() }
        return ExportResult(names.map { name -> File(folder, name).apply { writeText("this is $name") } }, mime, 0)
    }

    @Suppress("DEPRECATION")
    private val ourFolder get() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Scancade")
    private fun inOurFolder() = ourFolder.walk().filter { it.isFile }.map { it.relativeTo(ourFolder).invariantSeparatorsPath }.toSet()

    private val temporary get() = File(app.cacheDir, "exports").listFiles().orEmpty().toList()

    @Test
    fun oneFileLandsInTheScancadeFolder() = runBlocking {
        assertFalse(downloads.needsPermission)
        assertEquals("\"Letter.pdf\" is now in Downloads › Scancade.", downloads.keep(made("Letter.pdf")))
        assertEquals("this is Letter.pdf", phone.seen.getValue("Download/Scancade/Letter.pdf").readText())
        assertEquals(pdf, phone.entries.values.single().mime)
        assertEquals("the temporary copy is gone", emptyList<File>(), temporary)
    }

    @Test
    fun aSecondCopyReplacesNothing() = runBlocking {
        downloads.keep(made("Letter.pdf"))
        assertEquals("\"Letter (1).pdf\" is now in Downloads › Scancade.", downloads.keep(made("Letter.pdf")))
        assertEquals(setOf("Download/Scancade/Letter.pdf", "Download/Scancade/Letter (1).pdf"), phone.seen.keys)
    }

    @Test
    fun severalPicturesGetTheirOwnFolder() = runBlocking {
        assertEquals("2 pictures are now in Downloads › Scancade › Letter.", downloads.keep(made("Letter_1.jpg", "Letter_2.jpg", mime = "image/jpeg")))
        assertEquals(setOf("Download/Scancade/Letter/Letter_1.jpg", "Download/Scancade/Letter/Letter_2.jpg"), phone.seen.keys)
        downloads.keep(made(".._1.jpg", ".._2.jpg", mime = "image/jpeg"))
        assertTrue("never outside of our folder: ${phone.seen.keys}", phone.seen.keys.all { it.startsWith("Download/Scancade/") && "/../" !in it })
    }

    @Test
    fun withManyCopiesTheTimeIsAdded() = runBlocking {
        phone.refuses = { it == "Letter.pdf" }
        val said = downloads.keep(made("Letter.pdf"))
        assertTrue(said, Regex("\"Letter \\d{4}-\\d\\d-\\d\\d \\d{6}\\.pdf\" is now in Downloads › Scancade\\.").matches(said))
    }

    @Test
    fun whenItIsFullNothingIsLeftHalfDone() = runBlocking {
        phone.fullAfter = 1
        try {
            downloads.keep(made("Letter_1.jpg", "Letter_2.jpg", mime = "image/jpeg"))
            fail("There was no room for it")
        } catch (e: Exception) {
            assertEquals("The phone's storage is full.", e.reason())
        }
        assertTrue(phone.entries.isEmpty())
        assertEquals(emptyList<File>(), temporary)
    }

    @Test
    fun aClosedFolderIsExplained() = runBlocking {
        phone.refuses = { true }
        try {
            downloads.keep(made("Letter.pdf"))
            fail("It was refused")
        } catch (e: Exception) {
            assertEquals("The Downloads folder can't be opened.", e.reason())
        }
        assertEquals(emptyList<File>(), temporary)
    }

    /** Going back while a long scan is being made must not lose it without a word. */
    @Test
    fun itIsFinishedEvenIfTheScreenIsClosed() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val goOn = CompletableDeferred<Unit>()
        val screen = launch {
            try {
                downloads.finish {
                    started.complete(Unit)
                    goOn.await()
                    made("Letter.pdf")
                }
                fail("The screen was closed")
            } catch (_: CancellationException) {
            }
        }
        started.await()
        screen.cancelAndJoin()
        assertTrue(phone.seen.isEmpty())
        goOn.complete(Unit)
        val end = System.currentTimeMillis() + 10_000
        while (phone.seen.isEmpty() && System.currentTimeMillis() < end) Thread.sleep(10)
        assertEquals(setOf("Download/Scancade/Letter.pdf"), phone.seen.keys)
    }

    @Test
    fun whatFailsDoesNotStopTheNextOne() = runBlocking {
        try {
            downloads.finish { throw IllegalStateException("The document was deleted.") }
            fail("It was deleted")
        } catch (e: IllegalStateException) {
            assertEquals("The document was deleted.", e.reason())
        }
        assertEquals("\"Letter.pdf\" is now in Downloads › Scancade.", downloads.finish { made("Letter.pdf") })
    }

    /** Two different scans can have the same name. */
    @Test
    fun picturesOfTwoScansAreNotMixed() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        ourFolder.deleteRecursively()
        for ((way, seen) in listOf(downloads to { phone.seen.keys.map { it.removePrefix("Download/Scancade/") }.toSet() }, older to ::inOurFolder)) {
            assertEquals("2 pictures are now in Downloads › Scancade › Letter.", way.keep(made("Letter_1.jpg", "Letter_2.jpg", mime = "image/jpeg")))
            assertEquals("2 pictures are now in Downloads › Scancade › Letter (1).", way.keep(made("Letter_1.jpg", "Letter_2.jpg", mime = "image/jpeg")))
            assertEquals(setOf("Letter/Letter_1.jpg", "Letter/Letter_2.jpg", "Letter (1)/Letter_1.jpg", "Letter (1)/Letter_2.jpg"), seen())
        }
    }

    /** Back, while the last file is being written: nothing turns up afterwards. */
    @Test
    fun whatIsStoppedAtTheLastMomentLeavesNothing() = runBlocking {
        var written = 0
        lateinit var saving: Job
        phone.whileWriting = {
            assertTrue("nobody sees half of it", phone.seen.isEmpty())
            if (++written == 2) saving.cancel()
        }
        saving = launch(Dispatchers.Default, CoroutineStart.LAZY) { downloads.keep(made("Letter_1.jpg", "Letter_2.jpg", mime = "image/jpeg")) }
        saving.join()
        assertEquals(2, written)
        assertTrue(phone.entries.isEmpty())
        assertEquals(emptyList<File>(), temporary)
    }

    /** One of the files can't be read: nothing of the others stays, on older phones neither, nor an empty folder. */
    @Test
    fun olderPhonesLeaveNothingHalfDone() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        ourFolder.deleteRecursively()
        for (way in listOf(downloads, older)) {
            try {
                way.keep(made("Letter_1.jpg", "Letter_2.jpg", mime = "image/jpeg").also { it.files[1].delete() })
                fail("The second file is gone")
            } catch (_: IOException) {
            }
            assertTrue(phone.entries.isEmpty())
            assertEquals(emptyList<String>(), ourFolder.list().orEmpty().toList())
            assertEquals(emptyList<File>(), temporary)
        }
    }

    /** The phone switched off while it was saving. What another download is writing right now stays. */
    @Test
    fun olderPhonesClearWhatWasLeftBehind() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        ourFolder.deleteRecursively()
        ourFolder.mkdirs()
        val left = File(ourFolder, ".scancade-part-old").apply { writeText("half"); setLastModified(System.currentTimeMillis() - 2 * 3_600_000) }
        val now = File(ourFolder, ".scancade-part-now").apply { writeText("half") }
        val own = File(ourFolder, "Mine.pdf").apply { writeText("mine"); setLastModified(System.currentTimeMillis() - 2 * 3_600_000) }
        older.keep(made("Letter.pdf"))
        assertFalse(left.exists())
        assertTrue(now.exists() && own.exists())
        assertEquals(setOf(".scancade-part-now", "Mine.pdf", "Letter.pdf"), inOurFolder())
    }

    @Test
    fun aFullPhoneIsNamedInEveryWay() {
        for (said in listOf("write failed: ENOSPC (No space left on device)", "No space left on device")) {
            assertEquals("The phone's storage is full.", IOException("The Downloads folder can't be opened.", IOException(said)).reason())
        }
    }

    /** Android 8 and 9: into the folder itself, once people have allowed it. */
    @Test
    fun olderPhonesSaveItThemselves() = runBlocking {
        assertTrue(older.needsPermission)
        shadowOf(app).grantPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        assertFalse(older.needsPermission)
        ourFolder.deleteRecursively()

        assertEquals("\"Letter.pdf\" is now in Downloads › Scancade.", older.keep(made("Letter.pdf")))
        assertEquals("\"Letter (1).pdf\" is now in Downloads › Scancade.", older.keep(made("Letter.pdf")))
        assertEquals("\"_.hidden.pdf\" is now in Downloads › Scancade.", older.keep(made(".hidden.pdf")))
        older.keep(made("Letter_1.jpg", "Letter_2.jpg", mime = "image/jpeg"))
        assertEquals(
            setOf("Letter.pdf", "Letter (1).pdf", "_.hidden.pdf", "Letter/Letter_1.jpg", "Letter/Letter_2.jpg"),
            inOurFolder(),
        )
        assertEquals("this is Letter.pdf", File(ourFolder, "Letter (1).pdf").readText())
        assertEquals(emptyList<File>(), temporary)
        assertTrue("nothing went the new way", phone.entries.isEmpty())
    }
}
