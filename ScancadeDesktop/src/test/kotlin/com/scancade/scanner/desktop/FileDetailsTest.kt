package com.scancade.scanner.desktop

import com.scancade.scanner.desktop.edit.PdfPages
import com.scancade.scanner.desktop.receive.ReceivedFile
import org.junit.After
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a file's Properties say, about made-up files only. */
class FileDetailsTest {

    private val root: Path = Files.createTempDirectory("scancade-details")
    private val arrived = Instant.parse("2026-12-24T00:10:00Z")
    private val zone = ZoneId.of("Asia/Manila")

    @After
    fun tearDown() {
        root.toFile().deleteRecursively()
    }

    private fun file(name: String, bytes: ByteArray, mime: String, from: String = "Sample Phone"): ReceivedFile {
        val path = root.resolve(name)
        Files.write(path, bytes)
        Files.setLastModifiedTime(path, FileTime.from(arrived))
        return ReceivedFile(name, path, bytes.size.toLong(), mime, from, arrived)
    }

    private fun says(file: ReceivedFile) = propertiesOf(file, FileDetails.of(file.path), zone).toMap()

    @Test
    fun aPictureTellsItsSizeAndWhereItCameFrom() {
        val bytes = MadeUpScans.pageJpeg(1, 1240, 1754)
        val lines = says(file("Sample letter.jpg", bytes, "image/jpeg"))
        assertEquals(listOf("Name", "Kind", "Type", "Size", "Picture", "Received", "Sent from", "Folder"), lines.keys.toList())
        assertEquals("JPG picture", lines["Type"])
        assertEquals("1240 × 1754 pixels (2 MP)", lines["Picture"])
        assertEquals("${formatSize(bytes.size.toLong())} (${"%,d".format(java.util.Locale.ROOT, bytes.size)} bytes)", lines["Size"])
        assertEquals("Thursday, 24 December 2026, 08:10", lines["Received"])
        assertEquals("Sample Phone", lines["Sent from"])
        assertEquals(root.toString(), lines["Folder"])
    }

    @Test
    fun aPdfTellsItsPagesAndItsPaper() {
        val pdf = phonePdf(listOf(1, 2, 3).map { MadeUpScans.pageJpeg(it, 620, 877) }, 620, 877)
        val scan = says(file("Sample scan.pdf", pdf, "application/pdf"))
        assertEquals("PDF document", scan["Type"])
        assertEquals("3", scan["Pages"])
        assertTrue(scan.getValue("Paper").startsWith("A4 ("), scan["Paper"])
        // One that isn't made of pictures, so that it can't be edited, has pages all the same.
        val typed = says(file("Sample letter.pdf", MadeUpScans.pdf("Made-up letter"), "application/pdf"))
        assertEquals("1", typed["Pages"])
        assertEquals("Letter (21.6 × 27.9 cm)", typed["Paper"])
    }

    @Test
    fun turnedAndMixedPagesAreUnderstood() {
        val a4 = "/MediaBox [0 0 595 842]"
        assertEquals("A4, sideways (29.7 × 21 cm)", says(file("a.pdf", pdf("$a4 /Rotate 90"), "application/pdf"))["Paper"])
        assertEquals("Different sizes", says(file("b.pdf", pdf(a4, "/MediaBox [0 0 612 936]"), "application/pdf"))["Paper"])
        assertEquals("10 × 15 cm", says(file("c.pdf", pdf("/MediaBox [10 10 293.46 435.2]"), "application/pdf"))["Paper"])
        // Written once, for all pages.
        assertEquals("Long bond (21.6 × 33 cm)", says(file("d.pdf", pdf("", "", shared = "/MediaBox [0 0 612 936]"), "application/pdf"))["Paper"])
    }

    @Test
    fun otherFilesAndThoseMadeHere() {
        assertEquals("Excel workbook", says(file("Expense report.xlsx", ByteArray(3), "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))["Type"])
        assertEquals("Table (CSV, opens in Excel)", says(file("Sample expenses.csv", "a,b".toByteArray(), "text/csv"))["Type"])
        assertEquals("Text", says(file("Notes.txt", ByteArray(3), "text/plain"))["Type"])
        assertEquals("3 bytes", says(file("Notes.txt", ByteArray(3), "text/plain"))["Size"])
        assertEquals("File", says(file("Something", ByteArray(3), "application/octet-stream"))["Type"])
        val mine = says(file("Edited.png", ByteArray(3), "image/png", from = ReceiverModel.THIS_COMPUTER))
        assertEquals("PNG picture", mine["Type"])
        assertEquals("This computer", mine["Made on"])
        assertTrue("Saved" in mine && "Sent from" !in mine && "Received" !in mine, "$mine")
    }

    @Test
    fun aFileChangedLaterSaysSo() {
        val file = file("Notes.txt", ByteArray(3), "text/plain")
        assertNull(says(file)["Changed"])
        Files.write(file.path, ByteArray(2_000))
        Files.setLastModifiedTime(file.path, FileTime.from(arrived.plusSeconds(3_600)))
        assertEquals("Thursday, 24 December 2026, 09:10", says(file)["Changed"])
        assertEquals("2 KB (2,000 bytes)", says(file)["Size"])
    }

    @Test
    fun aFileThatIsGoneOrDamagedStillHasProperties() {
        val gone = file("Gone.pdf", ByteArray(3), "application/pdf").also { Files.delete(it.path) }
        assertNull(FileDetails.of(gone.path))
        assertEquals(listOf("Name", "Kind", "Type", "Size", "Received", "Sent from", "Folder"), propertiesOf(gone, null, zone).map { it.first })
        // Whatever is in it, nothing worse happens than a line that is missing.
        val whole = phonePdf(listOf(MadeUpScans.pageJpeg(1, 200, 280)), 200, 280)
        val random = Random(7)
        repeat(300) { i ->
            val broken = whole.copyOf(if (i % 3 == 0) random.nextInt(whole.size) else whole.size)
            repeat(1 + i % 20) { if (broken.isNotEmpty()) broken[if (i % 2 == 0) random.nextInt(broken.size) else maxOf(0, broken.size - 1 - random.nextInt(900))] = random.nextInt().toByte() }
            assertNotNull(FileDetails.of(file("broken.pdf", broken, "application/pdf").path))
            assertNotNull(FileDetails.of(file("broken.jpg", broken, "image/jpeg").path))
        }
        assertFailsWith<PdfPages.NotEditable> { PdfPages.sheets(ByteArray(0)) }
    }

    /** A PDF of empty pages, each described by one of [pages]; what is [shared] is written once, above them. */
    private fun pdf(vararg pages: String, shared: String = ""): ByteArray {
        val text = StringBuilder("%PDF-1.4\n")
        val offsets = mutableListOf<Int>()
        fun thing(says: String) {
            offsets += text.length
            text.append("${offsets.size} 0 obj\n<< $says >>\nendobj\n")
        }
        thing("/Type /Catalog /Pages 2 0 R")
        thing("/Type /Pages $shared /Kids [${pages.indices.joinToString(" ") { "${it + 3} 0 R" }}] /Count ${pages.size}")
        pages.forEach { thing("/Type /Page /Parent 2 0 R $it") }
        val xref = text.length
        text.append("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { text.append("%010d 00000 n \n".format(it)) }
        text.append("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return text.toString().toByteArray(Charsets.ISO_8859_1)
    }
}
