package com.scancade.scanner.desktop

import org.junit.After
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Starting Scancade while it is already running shows the open window instead of a second one. */
class OneCopyTest {

    private val home: Path = Files.createTempDirectory("scancade-one")
    private val copies = mutableListOf<OneCopy>()

    @After
    fun tearDown() {
        copies.forEach { it.close() }
        home.toFile().deleteRecursively()
    }

    private fun copy(folder: Path = home) = OneCopy(folder).also { copies += it }

    @Test
    fun aSecondCopyShowsTheFirstOnesWindow() {
        val first = copy()
        assertTrue(first.claim())
        val shown = CountDownLatch(2)
        first.onRequest { shown.countDown() }
        assertFalse(copy().claim(), "the first copy has the window")
        assertFalse(copy().claim(), "and again")
        assertTrue(shown.await(5, TimeUnit.SECONDS), "the window was asked for twice")
        assertFalse(Files.exists(home.resolve("show")))
    }

    @Test
    fun afterTheFirstClosesTheNextOneOpens() {
        val first = copy()
        assertTrue(first.claim())
        first.close()
        assertTrue(copy().claim())
    }

    @Test
    fun aCopyThatIsJustClosingIsWaitedFor() {
        val first = copy()
        assertTrue(first.claim())
        Thread { Thread.sleep(400); first.close() }.start()
        val second = copy()
        assertTrue(second.claim(patienceMs = 5_000))
        assertFalse(Files.exists(home.resolve("show")))
        // It has the lock now, and answers in turn.
        second.onRequest { }
        assertFalse(copy().claim())
    }

    @Test
    fun aCopyThatHangsDoesNotKeepScancadeFromStarting() {
        assertTrue(copy().claim())
        assertTrue(copy().claim(patienceMs = 300), "nobody answered, so it opens anyway")
    }

    @Test
    fun otherFoldersAreSeparate() {
        assertTrue(copy().claim())
        assertTrue(copy(home.resolve("another")).claim())
    }

    @Test
    fun aFolderThatCantBeUsedIsNoReasonNotToStart() {
        val file = Files.write(home.resolve("a file"), byteArrayOf(1))
        val copy = copy(file.resolve("inside"))
        assertTrue(copy.claim())
        copy.onRequest { }
    }
}
