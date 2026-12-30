package com.scancade.scanner.desktop.receive

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class FileNamesTest {

    private val folder = Files.createTempDirectory("scancade-names")

    @After
    fun clean() {
        folder.toFile().deleteRecursively()
    }

    @Test
    fun keepsOrdinaryNames() {
        assertEquals("Receipt - Café ₱190 - 21 Dec 2026.pdf", FileNames.sanitize("Receipt - Café ₱190 - 21 Dec 2026.pdf", "application/pdf"))
        assertEquals("Page 1.jpg", FileNames.sanitize("Page 1.jpg", "image/jpeg"))
        assertEquals("Page 1.jpeg", FileNames.sanitize("Page 1.jpeg", "image/jpeg"))
    }

    @Test
    fun stripsFoldersAndIllegalCharacters() {
        assertEquals("evil.pdf", FileNames.sanitize("..\\..\\Windows\\evil.pdf", "application/pdf"))
        assertEquals("evil.pdf", FileNames.sanitize("/etc/evil.pdf", "application/pdf"))
        assertEquals("a_b_c_d_e_f_g.txt", FileNames.sanitize("a<b>c:d\"e|f?g.txt", "text/plain"))
        assertEquals("tab_name.txt", FileNames.sanitize("tab\tname.txt", "text/plain"))
        assertEquals("Notes.txt", FileNames.sanitize("  Notes.txt. . ", "text/plain"))
    }

    @Test
    fun whatPeopleTypedIsNoPath() {
        assertEquals("Notes 12-30.pdf", FileNames.ofTitle("Notes 12/30", "pdf", "application/pdf"))
        assertEquals("A-B.png", FileNames.ofTitle("A\\B", "png", "image/png"))
        val name = FileNames.ofTitle("../../x", "png", "image/png")
        assertTrue(name, '/' !in name && '\\' !in name && name.endsWith("x.png"))
    }

    @Test
    fun onlyAPlainFolderNameIsAFolder() {
        assertEquals("Garden plan", FileNames.folderOf("Garden plan/Garden plan_1.jpg"))
        assertEquals("a_b", FileNames.folderOf("a:b/1.jpg"))
        for (path in listOf("scan.jpg", "/etc/passwd", "../evil.jpg", "./evil.jpg", "a/b/evil.jpg", "C:\\Windows/evil.jpg", "/evil.jpg", " . /evil.jpg")) {
            assertEquals(path, null, FileNames.folderOf(path))
        }
    }

    @Test
    fun newFoldersNeverMixWithOldOnes() {
        val parent = java.nio.file.Files.createTempDirectory("scancade-names")
        try {
            assertEquals("Receipt 3.50", FileNames.newFolder(parent, "Receipt 3.50").fileName.toString())
            assertEquals("Receipt 3.50 (1)", FileNames.newFolder(parent, "Receipt 3.50").fileName.toString())
            assertEquals("_CON", FileNames.newFolder(parent, "CON").fileName.toString())
            assertEquals("Scancade file", FileNames.newFolder(parent, " .. ").fileName.toString())
            assertEquals(80, FileNames.newFolder(parent, "x".repeat(300)).fileName.toString().length)
        } finally {
            parent.toFile().deleteRecursively()
        }
    }

    @Test
    fun avoidsDeviceNamesAndEmptyNames() {
        assertEquals("_CON.pdf", FileNames.sanitize("CON.pdf", "application/pdf"))
        assertEquals("_com1.txt", FileNames.sanitize("com1.txt", "text/plain"))
        assertEquals("Scancade file.pdf", FileNames.sanitize("..", "application/pdf"))
        assertEquals("Scancade file", FileNames.sanitize("", null))
    }

    @Test
    fun extensionMatchesWhatTheFileIs() {
        assertEquals("Receipt.exe.pdf", FileNames.sanitize("Receipt.exe", "application/pdf"))
        assertEquals("Scan.jpg", FileNames.sanitize("Scan", "image/jpeg"))
        // Reversed-text tricks are removed, so the name reads as what it is.
        assertEquals("Invoicefdp.exe.pdf", FileNames.sanitize("Invoice\u202Efdp.exe", "application/pdf"))
    }

    @Test
    fun longNamesAreCutButKeepTheirExtension() {
        val name = FileNames.sanitize("x".repeat(300) + ".pdf", "application/pdf")
        assertEquals(FileNames.MAX_LENGTH, name.length)
        assertTrue(name.endsWith("x.pdf"))
        // An emoji is never split in half.
        val emoji = FileNames.sanitize("😀".repeat(100) + ".pdf", "application/pdf")
        assertTrue(emoji.endsWith(".pdf"))
        assertEquals("no half characters", emoji, String(emoji.toByteArray(Charsets.UTF_8), Charsets.UTF_8))
        assertFalse(Character.isHighSurrogate(emoji[emoji.length - 5]))
    }

    @Test
    fun neverOverwrites() {
        Files.writeString(folder.resolve("Receipt.pdf"), "first")
        Files.writeString(folder.resolve("Receipt (1).pdf"), "second")
        val incoming = Files.writeString(folder.resolve("incoming.part"), "third")
        val saved = FileNames.moveToFreeName(incoming, folder, "Receipt.pdf")
        assertEquals("Receipt (2).pdf", saved.fileName.toString())
        assertEquals("first", Files.readString(folder.resolve("Receipt.pdf")))
        assertEquals("second", Files.readString(folder.resolve("Receipt (1).pdf")))
        assertEquals("third", Files.readString(saved))
    }

    @Test
    fun numbersBeforeTheExtension() {
        assertEquals("Scan (3).jpg", FileNames.numbered("Scan.jpg", 3))
        assertEquals("README (1)", FileNames.numbered("README", 1))
        assertEquals("a.tar (1).gz", FileNames.numbered("a.tar.gz", 1))
    }

    @Test
    fun aFileHeldByAVirusScannerIsMovedWhenItIsLetGo() {
        val part = Files.write(folder.resolve(".scancade-1.part"), byteArrayOf(1))
        // Java's older way of opening files doesn't let others rename them meanwhile, as a scanner may not.
        val scanner = java.io.RandomAccessFile(part.toFile(), "r")
        Thread { Thread.sleep(300); scanner.close() }.start()
        assertEquals("Receipt.pdf", FileNames.moveToFreeName(part, folder, "Receipt.pdf").fileName.toString())
        assertFalse(Files.exists(part))
    }
}
