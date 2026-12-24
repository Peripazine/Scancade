package com.scancade.scanner.update

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class UpdateDownloadTest {

    @get:Rule val temp = TemporaryFolder()
    private val folder get() = File(temp.root, "updates")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val content = Random(1).nextBytes(500_000)
    private val real = TestRelease("0.14.0", "Scancade-Android.apk", content)
    private var answer: () -> String = { real.answer() }
    private var served: () -> InputStream = { ByteArrayInputStream(content) }
    private val asked = mutableListOf<String>()

    private fun download(current: String = "0.13.0") = UpdateDownload(
        "android", "Scancade-Android.apk", current, folder, scope,
        read = { answer() }, open = { synchronized(asked) { asked += it }; served() }, key = { TestRelease.keys.public },
    )

    private fun UpdateDownload.finish(): DownloadState {
        start()
        return end()
    }

    private fun UpdateDownload.end(): DownloadState = runBlocking {
        withTimeout(20_000) { state.first { it is DownloadState.Ready || it is DownloadState.Failed } }
    }

    private fun kept() = folder.list().orEmpty().toList()

    private fun assertRefused(why: String, state: DownloadState) {
        assertTrue("$why: $state", state is DownloadState.Failed && "couldn't be confirmed as the real Scancade" in state.reason && !state.byHand)
        assertEquals(why, emptyList<String>(), kept())
    }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun getsTheFileOfThatReleaseAndChecksIt() = runBlocking {
        val download = download()
        assertEquals(DownloadState.Idle, download.state.value)
        assertEquals(DownloadState.Ready("0.14.0"), download.finish())
        assertEquals(listOf("https://github.com/Peripazine/Scancade/releases/download/v0.14.0/Scancade-Android-0.14.0.apk"), asked)
        assertEquals(listOf("0.14.0-Scancade-Android.apk"), kept())
        assertArrayEquals(content, download.checked()!!.readBytes())
        assertTrue("goes on by itself", download.takeUntouched())
        assertFalse("but only once", download.takeUntouched())
        // Asked for again, or after a restart, it is here already.
        assertEquals(DownloadState.Ready("0.14.0"), download.finish())
        assertEquals(DownloadState.Ready("0.14.0"), download().finish())
        assertEquals(1, asked.size)
    }

    /** As in releases before 0.41.0, or with only the new names once nobody has an older version any more. */
    @Test
    fun findsTheFileWithAndWithoutTheVersionInItsName() {
        listOf("Scancade-Android.apk", "Scancade-Android-0.14.0.apk").forEach { name ->
            answer = { TestRelease("0.14.0", "Scancade-Android.apk", content, names = listOf(name)).answer() }
            assertEquals(DownloadState.Ready("0.14.0"), download().finish())
            assertEquals("https://github.com/Peripazine/Scancade/releases/download/v0.14.0/$name", asked.last())
            folder.deleteRecursively()
        }
        answer = { TestRelease("0.14.0", "Scancade-Android.apk", content, names = listOf("Scancade-Android-0.13.0.apk")).answer() }
        assertRefused("only another version's file", download().finish())
        assertEquals(2, asked.size)
    }

    @Test
    fun refusesAFileThatIsNotTheRealOne() {
        served = { ByteArrayInputStream(content.copyOf().also { it[123_456] = (it[123_456] + 1).toByte() }) }
        assertRefused("one byte is different", download().finish())
        served = { ByteArrayInputStream(content + 0) }
        assertRefused("longer", download().finish())
        // A server that never stops sending can't fill the disk.
        served = { object : InputStream() { override fun read() = 0 } }
        assertRefused("endless", download().finish())
    }

    @Test
    fun refusesWhatTheReleaseKeyHasNotSigned() {
        val other = TestRelease("0.14.0", "Scancade-Android.apk", content, pair = TestRelease.newKeys())
        val fake = TestRelease("0.14.0", "Scancade-Android.apk", "something else".toByteArray())
        val cases = mapOf<String, () -> String>(
            "somebody else's key" to { other.answer() },
            "changed after signing" to { real.answer(signed = fake.text) },
            "nothing signed, as before 0.14.0" to { """{"android": "0.14.0", "desktop": "0.9.0"}""" },
            "signature is no Base64" to { """{"signed": "{}", "signature": "?!"}""" },
            "signature is too short" to { """{"signed": "{}", "signature": "AAAA"}""" },
            "brackets without end" to { "[".repeat(60_000) },
            "no JSON" to { "<html>Sign in to this Wi-Fi</html>" },
            "a tag that leads elsewhere" to { TestRelease("0.14.0", "Scancade-Android.apk", content, tag = "v1/../../other").answer() },
            "a tag of dots" to { TestRelease("0.14.0", "Scancade-Android.apk", content, tag = "v..").answer() },
            "a version that is a path" to { TestRelease("9.0/../../x", "Scancade-Android.apk", content, tag = "v9.0").answer() },
            "without this file" to { TestRelease("0.14.0", "Scancade-Windows-Setup.exe", content).answer() },
        )
        cases.forEach { (why, text) ->
            answer = text
            assertRefused(why, download().finish())
        }
        assertEquals("nothing was even downloaded", emptyList<String>(), asked)
    }

    @Test
    fun neverGoesBackToAnOlderVersion() {
        listOf("0.14.0", "0.14.1", "1.0.0").forEach { current ->
            val state = download(current).finish()
            assertTrue("$state", state is DownloadState.Failed && state.reason == "You have the newest version already.")
        }
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun saysWhatWentWrongAndCanTryAgain() {
        val download = download()
        answer = { throw UnknownHostException("github.com") }
        assertEquals(DownloadState.Failed("There is no internet connection.", byHand = false), download.finish())
        answer = { real.answer() }
        served = { throw SocketTimeoutException() }
        assertEquals(DownloadState.Failed("GitHub didn't answer in time. Try again later.", byHand = true), download.finish())
        served = { ByteArrayInputStream(content.copyOf(100_000)) }
        assertEquals(DownloadState.Failed("The connection was lost. Try again.", byHand = true), download.finish())
        served = {
            object : InputStream() {
                private var left = 100_000
                override fun read() = if (left-- > 0) 1 else throw IOException("Connection reset")
            }
        }
        assertEquals(DownloadState.Failed("The download didn't work (Connection reset). Try again.", byHand = true), download.finish())
        served = { throw SecurityException("not allowed") }
        assertEquals("nothing brings the app down", DownloadState.Failed("The download didn't work (not allowed). Try again.", byHand = true), download.finish())
        assertEquals("no half files", emptyList<String>(), kept())
        assertFalse(download.takeUntouched())
        served = { ByteArrayInputStream(content) }
        assertEquals(DownloadState.Ready("0.14.0"), download.finish())
    }

    @Test
    fun aFolderThatCannotBeMadeIsNoCrash() {
        folder.writeText("a file with the name of the folder")
        assertEquals(DownloadState.Failed("The update couldn't be saved.", byHand = true), download().finish())
    }

    @Test
    fun canBeCancelledAndStartedAgain() {
        val halfway = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        served = {
            object : ByteArrayInputStream(content) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (pos > 200_000) {
                        halfway.countDown()
                        goOn.await(10, TimeUnit.SECONDS)
                    }
                    return super.read(b, off, len)
                }
            }
        }
        val download = download()
        download.start()
        assertTrue(halfway.await(10, TimeUnit.SECONDS))
        val working = download.state.value as DownloadState.Working
        assertEquals(500_000, working.total)
        assertTrue("${working.progress}", working.progress!! in 0.3f..0.9f)
        download.start()
        assertEquals("a second tap changes nothing", 1, asked.size)
        download.cancel()
        assertEquals(DownloadState.Idle, download.state.value)
        served = { ByteArrayInputStream(content) }
        download.start()
        goOn.countDown()
        assertEquals("the cancelled one has no say any more", DownloadState.Ready("0.14.0"), download.end())
        assertArrayEquals(content, runBlocking { download.checked() }!!.readBytes())
        assertEquals(listOf("0.14.0-Scancade-Android.apk"), kept())
    }

    /** The app was closed, or the battery ran out, in the middle of a download: the next start knows nothing of it. */
    @Test
    fun startsAfreshAfterTheAppWasClosedInTheMiddle() {
        val name = "0.14.0-Scancade-Android.apk"
        val leftovers = mapOf(
            "half a download" to { File(folder, "$name.part").writeBytes(content.copyOf(200_000)) },
            "half a file under its final name" to { File(folder, name).writeBytes(content.copyOf(200_000)) },
            "a file that never reached the disk" to { File(folder, name).writeBytes(ByteArray(content.size)) },
            "both" to { File(folder, name).writeBytes(ByteArray(0)); File(folder, "$name.part").writeBytes(content) },
        )
        for ((what, leave) in leftovers) for (tidied in listOf(true, false)) {
            folder.deleteRecursively()
            folder.mkdirs()
            leave()
            asked.clear()
            val download = download()
            assertEquals(what, DownloadState.Idle, download.state.value)
            assertNull("$what is never installed", runBlocking { download.checked() })
            // Usually it is cleared away first, but the user may be quicker.
            if (tidied) assertTrue(download.tidy())
            assertTrue(what, kept().none { tidied && it.endsWith(".part") })
            assertEquals(what, DownloadState.Ready("0.14.0"), download.finish())
            assertArrayEquals(what, content, runBlocking { download.checked() }!!.readBytes())
            assertEquals(what, listOf(name), kept())
            assertEquals("$what: got again", 1, asked.size)
        }
        // Closed when the download was complete: it is checked and used, without getting it a second time.
        assertEquals(DownloadState.Ready("0.14.0"), download().finish())
        assertEquals(1, asked.size)
    }

    @Test
    fun looksAtTheFileOnceMoreBeforeInstalling() = runBlocking {
        val download = download()
        assertNull("nothing is downloaded yet", download.checked())
        download.finish()
        val file = download.checked()!!
        file.writeBytes(content.copyOf().also { it[0] = (it[0] + 1).toByte() })
        assertNull(download.checked())
        assertTrue(download.state.value is DownloadState.Failed)
        assertEquals("gets a good one again", DownloadState.Ready("0.14.0"), download.finish())
        file.delete()
        assertNull(download.checked())
    }

    @Test
    fun clearsAwayWhatWasInstalled() {
        assertTrue("no folder yet", download().tidy())
        download().finish()
        File(folder, "0.15.0-Scancade-Android.apk.part").writeText("cut short")
        assertTrue(download().tidy())
        assertEquals("a newer one is kept, for when Android closed the app", listOf("0.14.0-Scancade-Android.apk"), kept())
        assertTrue(download(current = "0.14.0").tidy())
        assertEquals(emptyList<String>(), kept())
    }

    @Test
    fun knowsTheKeyOfTheReleases() {
        val key = UpdateDownload.releaseKey()
        assertNotNull(key)
        assertEquals("RSA", key.algorithm)
        assertEquals(550, key.encoded.size)
    }

    @Test
    fun roundsMegabytesUp() {
        assertEquals(listOf(0L, 1L, 1L, 2L), listOf(0L, 1L, 1024L * 1024, 1024L * 1024 + 1).map(UpdateDownload::megabytes))
    }
}
