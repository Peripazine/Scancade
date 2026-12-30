package com.scancade.scanner.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlin.concurrent.thread

class OwnFileTest {

    @get:Rule val folder = TemporaryFolder()

    @Test
    fun keepsWhatIsWritten() {
        val file = folder.root.toPath().resolve("new/settings.txt")
        assertNull("not there yet", OwnFile.read(file))
        OwnFile.write(file, "Größe ₱")
        OwnFile.write(file, "Größe ₱ 2")
        assertEquals("Größe ₱ 2", OwnFile.read(file))
        assertEquals("nothing else is left", listOf("settings.txt"), Files.list(file.parent).use { all -> all.map { it.fileName.toString() }.toList() })
    }

    /** As a virus scanner does: for a moment nobody else can read or replace the file. */
    @Test
    fun waitsWhileAnotherProgramHoldsIt() {
        val file = folder.root.toPath().resolve("history.json")
        OwnFile.write(file, "before")
        fun held(work: () -> Unit) = RandomAccessFile(file.toFile(), "rw").use { open ->
            val lock = open.channel.lock()
            val other = thread(block = work)
            Thread.sleep(80)
            lock.release()
            other
        }.join()
        var read: String? = null
        held { read = OwnFile.read(file) }
        assertEquals("before", read)
        held { OwnFile.write(file, "after") }
        assertEquals("after", OwnFile.read(file))
    }

    @Test
    fun givesUpInTheEnd() {
        val file = folder.root.toPath().resolve("history.json")
        Files.createDirectories(file.resolve("a folder in its place"))
        val start = System.nanoTime()
        assertNull(OwnFile.read(file))
        assertTrue(runCatching { OwnFile.write(file, "text") }.exceptionOrNull() is IOException)
        assertFalse("nobody waits long for it", System.nanoTime() - start > 3_000_000_000)
    }

    /** Somebody reads all the time while it is replaced: the old text or the new one, and never none. */
    @Test
    fun isAlwaysThereWhileItIsReplaced() {
        val file = folder.root.toPath().resolve("history.json")
        OwnFile.write(file, "0".repeat(20_000))
        val writer = thread { for (i in 1..150) OwnFile.write(file, (i % 10).toString().repeat(20_000)) }
        var reads = 0
        while (writer.isAlive) {
            val text = OwnFile.read(file)
            assertTrue("after $reads reads: ${text?.length}", text != null && text.length == 20_000 && text.all { it == text[0] })
            reads++
        }
        writer.join()
        assertEquals("0".repeat(20_000), OwnFile.read(file))
        assertTrue(reads > 5)
    }
}
