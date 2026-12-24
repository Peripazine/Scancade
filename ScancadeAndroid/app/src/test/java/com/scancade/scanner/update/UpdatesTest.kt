package com.scancade.scanner.update

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.IOException
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class UpdatesTest {

    private class Notes : UpdateNotes {
        override var automatic = true
        override var lookedAt = 0L
        override var newest: String? = null
        override var news: String? = null
        override var seen: String? = null
        override var quietUntil = 0L
    }

    private val notes = Notes()
    private var time = 1_700_000_000_000L
    private var asked = 0
    private var answer: () -> String = { """{"android": "0.12.0", "desktop": "0.7.0"}""" }

    private fun updates(current: String = "0.11.1", app: String = "android") =
        Updates(app, current, notes, now = { time }, read = { asked++; answer() }, key = { TestRelease.keys.public }, ownNews = { ownNews() })

    /** The news in the app itself. */
    private var ownNews: () -> String = { "0.11.1\n- Four\n- Five\n\n0.11.0\n- Three\n\n0.10.0\n- Two\n\n0.9.0\n- One\n" }

    private fun release(version: String, news: String?) = TestRelease(version, "Scancade-Android.apk", ByteArray(10), news = news)

    private val day = 24 * 60 * 60 * 1000L

    @Test
    fun comparesVersionsByNumber() {
        assertTrue(Updates.isNewer("0.10.0", "0.9.9"))
        assertTrue(Updates.isNewer("1.0", "0.99.99"))
        assertTrue(Updates.isNewer("0.7.0.1", "0.7.0"))
        assertFalse(Updates.isNewer("0.7", "0.7.0"))
        assertFalse(Updates.isNewer("0.7.0", "0.7.0"))
        assertFalse(Updates.isNewer("0.6.9", "0.7.0"))
    }

    @Test
    fun looksOnceADayAndSaysWhatItFound() = runBlocking {
        val updates = updates()
        assertEquals(UpdateState.Unknown, updates.state.value)
        updates.lookIfDue()
        assertEquals(UpdateState.Available("0.12.0"), updates.state.value)
        assertEquals("0.12.0", updates.notice.value)
        time += day - 1
        updates.lookIfDue()
        assertEquals("not again on the same day", 1, asked)
        time += 1
        updates.lookIfDue()
        assertEquals(2, asked)
        // A clock that was wrong, and is put right.
        time -= 400 * day
        updates.lookIfDue()
        assertEquals(3, asked)
    }

    @Test
    fun readsTheNewsAndLeavesOutWhatItDoesNotKnow() {
        val text = "\uFEFFIntroduction\n- lost\n1.2.0\r\n-  A line \r\nsomething else\n- Another: 1×1\n\n1.1.0\n\n1.0.0\n- Old"
        assertEquals(listOf(News("1.2.0", listOf("A line", "Another: 1×1")), News("1.0.0", listOf("Old"))), News.read(text))
        assertEquals(emptyList<News>(), News.read(""))
    }

    /** However long the list grows, before and after an update and for whoever asks. */
    @Test
    fun onlyTheFiveLatestVersionsAreShown() = runBlocking {
        fun list(newest: Int) = (newest downTo 1).joinToString("\n\n") { "0.$it.0\n- News of $it" }
        fun shown(newest: Int) = (newest downTo newest - 4).map { News("0.$it.0", listOf("News of $it")) }
        ownNews = { list(9) }
        assertEquals(shown(9), updates("0.9.0").news())
        notes.seen = "0.2.0"
        assertEquals("after an update from long ago", shown(9), updates("0.9.0").sinceLastTime.value)
        answer = { release("0.30.0", list(30)).answer() }
        val before = updates("0.9.0").apply { look() }
        assertEquals("before an update to one much newer", shown(30), before.news())
    }

    @Test
    fun aNewerVersionBringsItsNewsAndTheyAreKept() = runBlocking {
        val updates = updates()
        answer = { release("0.13.0", "0.14.0\n- Not yet\n\n0.13.0\n- New\n\n0.12.0\n- Newer than here\n\n0.11.1\n- Known").answer() }
        updates.look()
        val news = listOf(News("0.13.0", listOf("New")), News("0.12.0", listOf("Newer than here")))
        assertEquals(news, updates.news())
        assertEquals("also after a restart", UpdateState.Available("0.13.0", news), updates().state.value)
        // Once it is installed, its own news count.
        ownNews = { "0.13.0\n- Own" }
        assertEquals(listOf(News("0.13.0", listOf("Own"))), updates("0.13.0").news())
    }

    /** The update itself is checked elsewhere; here it only goes without its news. */
    @Test
    fun newsThatAreNotFromTheRealScancadeAreNotShown() = runBlocking {
        val real = release("0.13.0", "0.13.0\n- Real")
        val answers = listOf(
            TestRelease("0.13.0", "Scancade-Android.apk", ByteArray(10), TestRelease.newKeys(), news = "0.13.0\n- Fake").answer(),
            real.answer(signed = real.text.replace("Real", "Fake")),
            release("0.13.0", null).answer(),
            """{"android": "0.13.0", "news": {"android": "0.13.0\n- Fake"}}""",
            """{"android": "0.13.0", "signed": 7, "signature": "?"}""",
        )
        for (each in answers) {
            answer = { each }
            val updates = updates()
            updates.look()
            assertEquals(each, UpdateState.Available("0.13.0"), updates.state.value)
            assertEquals(emptyList<News>(), updates.news())
        }
    }

    @Test
    fun showsTheNewsOnceAfterAnUpdate() = runBlocking {
        assertEquals("new here: everything is new", emptyList<News>(), updates("0.10.0").sinceLastTime.value)
        assertEquals("0.10.0", notes.seen)
        val updated = updates()
        val news = listOf(News("0.11.1", listOf("Four", "Five")), News("0.11.0", listOf("Three")))
        assertEquals(news, updated.sinceLastTime.value)
        assertEquals("until it is put away", news, updates().sinceLastTime.value)
        updated.newsSeen()
        assertEquals(emptyList<News>(), updated.sinceLastTime.value)
        assertEquals(emptyList<News>(), updates().sinceLastTime.value)
        assertEquals("still there for whoever asks", 4, updates().news().size)
    }

    @Test
    fun showsTheNewsAfterAnUpdateFromAVersionThatHadNone() {
        notes.lookedAt = time - day
        assertEquals(listOf(News("0.11.1", listOf("Four", "Five"))), updates().sinceLastTime.value)
    }

    @Test
    fun missingNewsDisturbNobody() {
        notes.seen = "0.10.0"
        ownNews = { throw IOException("gone") }
        assertEquals(emptyList<News>(), updates().sinceLastTime.value)
        assertEquals("0.11.1", notes.seen)
        assertEquals(emptyList<News>(), updates().news())
        // An older version on top of a newer one.
        assertEquals(emptyList<News>(), updates("0.9.0").sinceLastTime.value)
    }

    @Test
    fun eachAppReadsItsOwnVersion() = runBlocking {
        val desktop = updates("0.7.0", app = "desktop")
        desktop.look()
        assertEquals(UpdateState.UpToDate, desktop.state.value)
        assertNull(desktop.notice.value)
    }

    @Test
    fun remembersBetweenStartsAndForgetsOnceUpdated() = runBlocking {
        updates().lookIfDue()
        val later = updates()
        assertEquals("known without asking again", UpdateState.Available("0.12.0"), later.state.value)
        assertEquals("0.12.0", later.notice.value)
        val updated = updates(current = "0.12.0")
        assertEquals(UpdateState.UpToDate, updated.state.value)
        assertNull(updated.notice.value)
        assertEquals(1, asked)
    }

    @Test
    fun laterPutsTheNoticeAwayForAFewDays() = runBlocking {
        val updates = updates()
        updates.lookIfDue()
        updates.later()
        assertNull(updates.notice.value)
        time += 2 * day
        updates.lookIfDue()
        assertNull(updates.notice.value)
        assertEquals("the settings still say it", UpdateState.Available("0.12.0"), updates.state.value)
        time += 2 * day
        updates.lookIfDue()
        assertEquals("0.12.0", updates.notice.value)
        updates.later()
        updates.look()
        assertEquals("who asks is told", "0.12.0", updates.notice.value)
    }

    @Test
    fun switchedOffItNeverAsksByItself() = runBlocking {
        val updates = updates()
        updates.setAutomatic(false)
        updates.lookIfDue()
        assertEquals(0, asked)
        updates.look()
        assertEquals(UpdateState.Available("0.12.0"), updates.state.value)
        assertNull("only the settings say it", updates.notice.value)
        assertFalse(updates().automatic.value)
        updates.setAutomatic(true)
        assertEquals("0.12.0", updates.notice.value)
    }

    @Test
    fun beingOfflineOnlyMattersToSomebodyWhoAsked() = runBlocking {
        val updates = updates()
        answer = { throw UnknownHostException("github.com") }
        updates.lookIfDue()
        assertEquals(UpdateState.Unknown, updates.state.value)
        assertEquals("tries again next time", 0L, notes.lookedAt)
        updates.look()
        assertEquals(UpdateState.Failed("There is no internet connection."), updates.state.value)
        answer = { throw SocketTimeoutException() }
        updates.look()
        assertEquals(UpdateState.Failed("GitHub didn't answer in time. Try again later."), updates.state.value)
    }

    @Test
    fun oddAnswersAreRefused() = runBlocking {
        val updates = updates()
        val odd = listOf(
            "[".repeat(60_000), "{\"a\":".repeat(12_000), "\u0000\uFFFF", "", "<html>Not found</html>", "[]", "{}", """{"android": ""}""", """{"android": "newest"}""", """{"android": null}""",
            """{"android": "1"}""", """{"android": "1.2.3.4.5"}""", """{"android": "999999999999.0"}""", """{"android": "1.0; rm"}""", """{"desktop": "9.0"}""",
        )
        for (text in odd) {
            answer = { text }
            updates.look()
            assertEquals(text.take(50), UpdateState.Failed("The newest version couldn't be found out. The answer could not be understood."), updates.state.value)
        }
        assertNull(notes.newest)
        // What was written down by hand, or by a damaged disk, must not stop the app either.
        notes.newest = "nonsense"
        assertEquals(UpdateState.UpToDate, updates().state.value)
    }

    @Test
    fun askingTwiceAtOnceAsksOnce() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val go = CompletableDeferred<Unit>()
        answer = { started.complete(Unit); runBlocking { go.await() }; """{"android": "0.12.0"}""" }
        val updates = updates()
        val first = launch(Dispatchers.Default) { updates.look() }
        started.await()
        assertEquals(UpdateState.Looking, updates.state.value)
        updates.look()
        go.complete(Unit)
        first.join()
        assertEquals(1, asked)
        assertEquals(UpdateState.Available("0.12.0"), updates.state.value)
    }

    @Test
    fun askingDuringTheDailyLookStillGetsAnAnswer() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val go = CompletableDeferred<Unit>()
        answer = { started.complete(Unit); runBlocking { go.await() }; throw UnknownHostException("github.com") }
        val updates = updates()
        val daily = launch(Dispatchers.Default) { updates.lookIfDue() }
        started.await()
        val byHand = launch(Dispatchers.Default) { updates.look() }
        go.complete(Unit)
        daily.join()
        byHand.join()
        assertEquals(UpdateState.Failed("There is no internet connection."), updates.state.value)
    }

    /** Answers one request with [response], as a web server would. [atOnce]: without understanding what was asked. */
    private fun server(response: String, atOnce: Boolean = false): String {
        val socket = ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            socket.use { s ->
                s.accept().use { client ->
                    val input = client.getInputStream().bufferedReader()
                    if (atOnce) client.getInputStream().read() else while (!input.readLine().isNullOrEmpty()) Unit
                    runCatching { client.getOutputStream().apply { write(response.toByteArray()); flush() } }
                }
            }
        }
        return "http://127.0.0.1:${socket.localPort}/latest.json"
    }

    /** Every way a real connection can go wrong: it ends in a sentence for the user, never in a crash. */
    @Test
    fun noBadConnectionBringsTheAppDown() = runBlocking {
        val noInternet = "There is no internet connection."
        val broken = "The connection to GitHub didn't work. Check your internet connection and try again."
        val late = "GitHub didn't answer in time. Try again later."
        val insecure = "A secure connection to GitHub wasn't possible."
        val odd = "The newest version couldn't be found out."
        val closed = ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { it.localPort }
        val silent = ServerSocket(0, 5, java.net.InetAddress.getLoopbackAddress())
        val signIn = "<html><body>Sign in to this Wi-Fi</body></html>"
        val cases = listOf<Pair<String, () -> String>>(
            noInternet to { Updates.fetch("https://this-name-is-nowhere.invalid/latest.json") },
            broken to { Updates.fetch("http://127.0.0.1:$closed/latest.json") },
            late to { Updates.fetch("http://127.0.0.1:${silent.localPort}/latest.json", patienceMs = 300) },
            // The page of a hotel's Wi-Fi, answering instead of GitHub: without TLS, and as an ordinary page.
            insecure to { Updates.fetch(server("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n$signIn", atOnce = true).replace("http:", "https:")) },
            odd to { Updates.fetch(server("HTTP/1.1 200 OK\r\nContent-Length: ${signIn.length}\r\nConnection: close\r\n\r\n$signIn")) },
            odd to { Updates.fetch(server("HTTP/1.1 511 Network Authentication Required\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")) },
            // Cut off halfway.
            odd to { Updates.fetch(server("HTTP/1.1 200 OK\r\nContent-Length: 500\r\nConnection: close\r\n\r\n{\"andr")) },
            "" to { Updates.fetch(server("")) },
            "" to { Updates.fetch(server("nonsense\r\n\r\n")) },
            "" to { throw SecurityException("Permission denied (missing INTERNET permission?)") },
            "" to { throw IllegalStateException() },
        )
        for ((expected, connect) in cases) {
            answer = connect
            val updates = updates()
            updates.lookIfDue()
            assertEquals("the daily look stays quiet", UpdateState.Unknown, updates.state.value)
            assertNull(updates.notice.value)
        }
        for ((expected, connect) in cases) {
            answer = connect
            val updates = updates()
            updates.look()
            val state = updates.state.value
            assertTrue("$expected: $state", state is UpdateState.Failed && state.reason.startsWith(expected) && state.reason.length > 20)
        }
        silent.close()
        // Afterwards it works again.
        answer = { """{"android": "0.12.0"}""" }
        val updates = updates()
        updates.look()
        assertEquals(UpdateState.Available("0.12.0"), updates.state.value)
    }

    @Test
    fun readsTheFileAndFollowsGitHubToWhereItLies() {
        val body = """{"android": "0.12.0"}"""
        val file = server("HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body")
        assertEquals(body, Updates.fetch(server("HTTP/1.1 302 Found\r\nLocation: $file\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")))
    }

    @Test
    fun refusesErrorsAndEndlessAnswers() {
        val missing = assertThrows(IOException::class.java) { Updates.fetch(server("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")) }
        assertEquals("GitHub answered with error 404.", missing.message)
        val long = assertThrows(IOException::class.java) { Updates.fetch(server("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n" + "x".repeat(200_000))) }
        assertEquals("The answer was too long.", long.message)
    }

    @Test
    fun theDownloadsAreOnlyOnGitHub() {
        assertEquals("https://github.com/Peripazine/Scancade/releases/latest/download/latest.json", Updates.download("latest.json"))
        assertEquals("Scancade-Android-0.41.0.apk", Updates.named("Scancade-Android.apk", "0.41.0"))
        assertEquals("Scancade-Windows-Setup-1.10.exe", Updates.named("Scancade-Windows-Setup.exe", "1.10"))
    }
}
