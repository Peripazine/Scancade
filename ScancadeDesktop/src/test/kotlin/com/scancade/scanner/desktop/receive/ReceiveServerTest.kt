package com.scancade.scanner.desktop.receive

import com.scancade.scanner.expenses.ReportFormat
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.transfer.TransferCrypto
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.Socket
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random

/**
 * The receiver against docs/TRANSFER_PROTOCOL.md, byte for byte, over a real connection on this
 * computer. Every request is written out by hand here so broken and hostile ones can be sent too.
 */
class ReceiveServerTest {

    private val token = "test-token-0123456789ab"
    private val key = TransferCrypto.newKey()
    private lateinit var folder: Path
    private lateinit var server: ReceiveServer
    private var trusted = false
    private val events = CopyOnWriteArrayList<String>()
    private val problems = CopyOnWriteArrayList<Problem>()
    private val saved = CopyOnWriteArrayList<ReceivedFile>()
    private val progress = CopyOnWriteArrayList<Long>()

    private val listener = object : ReceiveListener {
        override fun onHello(device: String) { events += "hello $device" }
        override fun onFileStarted(device: String, name: String, size: Long) { events += "start $name" }
        override fun onFileProgress(name: String, received: Long, size: Long) { progress += received }
        override fun onFileSaved(file: ReceivedFile) { events += "saved ${file.name}"; saved += file }
        override fun onFileFailed(name: String, size: Long, problem: Problem) { events += "failed $name $problem"; problems += problem }
        override fun onBatchDone(device: String, count: Int) { events += "done $count" }
    }

    @Before
    fun start() {
        folder = Files.createTempDirectory("scancade-receive")
        server = newServer()
        server.start(0)
    }

    private fun newServer(stallMs: Int = 10_000, maxSize: Long = ReceiveServer.MAX_FILE_SIZE) = ReceiveServer(
        config = { ServerConfig(token, key, "Test PC", trusted, folder) },
        listener = listener,
        loopbackOnly = true,
        stallTimeoutMs = stallMs,
        maxFileSize = maxSize,
    )

    @After
    fun stop() {
        server.stop()
        folder.toFile().deleteRecursively()
    }

    // ------------------------------------------------------------------ hello and done

    @Test
    fun helloNamesTheComputer() {
        val reply = request("GET", "/api/v1/hello", mapOf("X-Scancade-Token" to token, "X-Scancade-Device" to "Sample Phone"))
        assertEquals(200, reply.status)
        val json = JSONObject(reply.body)
        assertEquals("scancade-desktop", json.getString("app"))
        assertEquals(1, json.getInt("v"))
        assertEquals("Test PC", json.getString("name"))
        assertEquals(setOf("application/pdf", "image/jpeg", "image/png", "text/plain", ReportFormat.EXCEL.mime), json.getJSONArray("accepts").toSet())
        assertFalse(json.getBoolean("trusted"))
        assertEquals(listOf("hello Sample Phone"), events)
    }

    @Test
    fun helloSaysWhenThePhoneIsRemembered() {
        trusted = true
        assertTrue(JSONObject(request("GET", "/api/v1/hello", mapOf("X-Scancade-Token" to token)).body).getBoolean("trusted"))
    }

    @Test
    fun refusesAWrongOrMissingToken() {
        assertEquals(401, request("GET", "/api/v1/hello", mapOf("X-Scancade-Token" to "wrong")).status)
        assertEquals(401, request("GET", "/api/v1/hello", emptyMap()).status)
        assertEquals(401, request("POST", "/api/v1/done", mapOf("X-Scancade-Token" to token.dropLast(1)), """{"count":1}""".toByteArray()).status)
        val upload = encrypted("Receipt.pdf", Random(1).nextBytes(500))
        assertEquals(401, send(upload, tokenValue = "wrong").status)
        assertTrue(events.isEmpty())
        assertEquals(0, filesIn(folder).size)
    }

    @Test
    fun doneReportsTheCount() {
        val reply = request("POST", "/api/v1/done", mapOf("X-Scancade-Token" to token, "Content-Type" to "application/json"), """{"count":3}""".toByteArray())
        assertEquals(200, reply.status)
        assertEquals(listOf("done 3"), events)
    }

    @Test
    fun unknownPathsAndMethods() {
        assertEquals(404, request("GET", "/", mapOf("X-Scancade-Token" to token)).status)
        assertEquals(404, request("GET", "/api/v1/../secret", mapOf("X-Scancade-Token" to token)).status)
        assertEquals(405, request("GET", "/api/v1/files", mapOf("X-Scancade-Token" to token)).status)
    }

    // ------------------------------------------------------------------ files

    @Test
    fun savesAFileExactlyAsSent() {
        val plain = Random(2).nextBytes(2 * TransferCrypto.CHUNK_SIZE + 12_345) // three chunks
        val reply = send(encrypted("Receipt - Café ₱190 - 21 Dec 2026.pdf", plain))
        assertEquals(200, reply.status)
        val json = JSONObject(reply.body)
        assertTrue(json.getBoolean("ok"))
        assertEquals("Receipt - Café ₱190 - 21 Dec 2026.pdf", json.getString("savedAs"))
        assertArrayEquals(plain, Files.readAllBytes(folder.resolve("Receipt - Café ₱190 - 21 Dec 2026.pdf")))
        assertEquals(listOf("Receipt - Café ₱190 - 21 Dec 2026.pdf"), filesIn(folder))
        assertEquals(plain.size.toLong(), saved.single().size)
        assertEquals("application/pdf", saved.single().mime)
        assertEquals(plain.size.toLong(), progress.last())
    }

    @Test
    fun savesAnEmptyFile() {
        assertEquals(200, send(encrypted("Empty.txt", ByteArray(0), mime = "text/plain")).status)
        assertEquals(0L, Files.size(folder.resolve("Empty.txt")))
    }

    private fun below(folder: Path): List<String> = Files.walk(folder).use { all ->
        all.filter { Files.isRegularFile(it) }.map { folder.relativize(it).toString().replace('\\', '/') }.sorted().toList()
    }

    @Test
    fun thePicturesOfOneScanGetAFolderOfTheirOwn() {
        fun picture(name: String) = assertEquals(200, send(encrypted(name, Random(5).nextBytes(400), mime = "image/jpeg")).status)
        fun done() = request("POST", "/api/v1/done", mapOf("X-Scancade-Token" to token, "X-Scancade-Device" to "Sample Phone"), """{"count":2}""".toByteArray())
        picture("Garden plan/Garden plan_1.jpg")
        picture("Garden plan/Garden plan_2.jpg")
        done()
        // The same scan sent again is kept apart from the first.
        picture("Garden plan/Garden plan_1.jpg")
        // A phone that was closed partway says hello again.
        request("GET", "/api/v1/hello", mapOf("X-Scancade-Token" to token, "X-Scancade-Device" to "Sample Phone"))
        picture("Garden plan/Garden plan_1.jpg")
        picture("Alone.jpg")
        assertEquals(
            listOf(
                "Alone.jpg", "Garden plan (1)/Garden plan_1.jpg", "Garden plan (2)/Garden plan_1.jpg",
                "Garden plan/Garden plan_1.jpg", "Garden plan/Garden plan_2.jpg",
            ),
            below(folder),
        )
        assertEquals(folder.resolve("Garden plan"), saved.first().path.parent)
    }

    @Test
    fun aPictureThatFailsLeavesNoEmptyFolder() {
        val upload = encrypted("Garden plan/Garden plan_1.jpg", Random(6).nextBytes(400), mime = "image/jpeg", withKey = TransferCrypto.newKey())
        assertEquals(400, send(upload).status)
        assertEquals(0L, Files.list(folder).use { it.count() })
    }

    /** Anyone on the Wi-Fi can connect; whatever they send, the phone must still get through. */
    @Test
    fun noiseFromTheNetworkChangesNothing() {
        val random = Random(21)
        val starts = listOf("", "GET ", "POST /api/v1/files HTTP/1.1\r\n", "GET /api/v1/hello HTTP/1.1\r\nX-Scancade-Token: ", "POST /api/v1/files HTTP/1.1\r\nContent-Length: -5\r\n\r\n",
            "POST /api/v1/files HTTP/1.1\r\nX-Scancade-Token: $token\r\nContent-Length: 99999999999999999999\r\n\r\n", "POST /api/v1/done HTTP/1.1\r\nX-Scancade-Token: $token\r\nContent-Length: 40\r\n\r\n",
            "POST /api/v1/files HTTP/1.1\r\nX-Scancade-Token: $token\r\nX-Scancade-Name: ****\r\nX-Scancade-Size: x\r\nX-Scancade-Nonce: AAAA\r\nContent-Length: 60\r\n\r\n")
        repeat(200) {
            java.net.Socket("127.0.0.1", server.port).use { socket ->
                runCatching {
                    socket.getOutputStream().write(starts.random(random).toByteArray() + random.nextBytes(random.nextInt(0, 400)))
                    socket.shutdownOutput()
                }
            }
        }
        assertEquals(200, send(encrypted("Receipt.pdf", Random(22).nextBytes(500))).status)
        assertEquals(listOf("Receipt.pdf"), filesIn(folder, includeHidden = true))
    }

    @Test
    fun foldersOutsideTheChosenOneAreOutOfReach() {
        for (name in listOf("../out.jpg", "../../out.jpg", "/out.jpg", "C:/Windows/out.jpg", "..\\x/out.jpg")) {
            assertEquals(name, 200, send(encrypted(name, Random(7).nextBytes(50), mime = "image/jpeg")).status)
        }
        assertEquals(5, below(folder).size)
        assertTrue(below(folder).all { it.startsWith("out") })
    }

    @Test
    fun neverOverwritesAnExistingFile() {
        Files.writeString(folder.resolve("Scan.jpg"), "already here")
        assertEquals("Scan (1).jpg", JSONObject(send(encrypted("Scan.jpg", byteArrayOf(1, 2, 3), mime = "image/jpeg")).body).getString("savedAs"))
        assertEquals("Scan (2).jpg", JSONObject(send(encrypted("Scan.jpg", byteArrayOf(4, 5), mime = "image/jpeg")).body).getString("savedAs"))
        assertEquals("already here", Files.readString(folder.resolve("Scan.jpg")))
    }

    @Test
    fun keepsFilesInsideTheFolder() {
        val reply = send(encrypted("..\\..\\Windows\\System32\\evil.pdf", byteArrayOf(9)))
        assertEquals(200, reply.status)
        assertEquals(listOf("evil.pdf"), filesIn(folder))
    }

    @Test
    fun takesOnlyTheKindsOfFileThePhoneSends() {
        assertEquals(415, send(encrypted("Setup.exe", byteArrayOf(77, 90), mime = "application/octet-stream")).status)
        assertEquals(listOf(Problem.NOT_UNDERSTOOD), problems)
        assertEquals(emptyList<String>(), filesIn(folder, includeHidden = true))
        assertEquals("Setup.exe.txt", JSONObject(send(encrypted("Setup.exe", byteArrayOf(77, 90), mime = "text/plain")).body).getString("savedAs"))
    }

    @Test
    fun anUploadSomeoneRecordedCantBeSentAgain() {
        val upload = encrypted("Receipt.pdf", Random(11).nextBytes(500))
        assertEquals(200, send(upload).status)
        assertEquals(409, send(upload).status)
        assertEquals(listOf("Receipt.pdf"), filesIn(folder, includeHidden = true))
        assertEquals(1, saved.size)
    }

    @Test
    fun rejectsATamperedFileAndKeepsNothing() {
        val upload = encrypted("Receipt.pdf", Random(3).nextBytes(3_000))
        upload.body[upload.body.size / 2] = (upload.body[upload.body.size / 2].toInt() xor 1).toByte()
        assertEquals(400, send(upload).status)
        assertEquals(listOf(Problem.NOT_UNLOCKED), problems)
        assertEquals(emptyList<String>(), filesIn(folder, includeHidden = true))
    }

    @Test
    fun rejectsTheWrongKey() {
        val upload = encrypted("Receipt.pdf", Random(4).nextBytes(100), withKey = TransferCrypto.newKey())
        assertEquals(400, send(upload).status)
        assertEquals(listOf(Problem.NOT_UNLOCKED), problems)
        assertEquals(emptyList<String>(), filesIn(folder, includeHidden = true))
    }

    @Test
    fun rejectsARenameOnTheWay() {
        // The name is bound into every chunk, so changing the header breaks decryption.
        val upload = encrypted("Receipt.pdf", Random(5).nextBytes(100))
        assertEquals(400, send(upload.copy(name = "Invoice.pdf")).status)
        assertEquals(emptyList<String>(), filesIn(folder, includeHidden = true))
    }

    @Test
    fun rejectsACutOffFile() {
        // Two chunks sent, but only the first, claiming that was all: its "last chunk" mark is missing.
        val plain = Random(6).nextBytes(TransferCrypto.CHUNK_SIZE + 10)
        val upload = encrypted("Long.pdf", plain)
        val firstChunk = upload.body.copyOf(TransferCrypto.CHUNK_SIZE + TransferCrypto.TAG_BYTES)
        assertEquals(400, send(upload.copy(body = firstChunk, size = TransferCrypto.CHUNK_SIZE.toLong())).status)
        assertEquals(listOf(Problem.NOT_UNLOCKED), problems)
        assertEquals(emptyList<String>(), filesIn(folder, includeHidden = true))
    }

    @Test
    fun rejectsLengthsThatDoNotAddUp() {
        val upload = encrypted("Receipt.pdf", Random(7).nextBytes(100))
        assertEquals(400, send(upload.copy(size = 99)).status)
        assertEquals(listOf(Problem.NOT_UNDERSTOOD), problems)
    }

    @Test
    fun rejectsOtherChunkSizes() {
        val upload = encrypted("Receipt.pdf", Random(8).nextBytes(100))
        assertEquals(400, send(upload, extra = mapOf("X-Scancade-Chunk" to "65536")).status)
    }

    @Test
    fun rejectsFilesThatAreTooLarge() {
        server.stop()
        server = newServer(maxSize = 1_000)
        server.start(0)
        assertEquals(413, send(encrypted("Big.pdf", ByteArray(1_001))).status)
        assertEquals(listOf(Problem.TOO_LARGE), problems)
    }

    @Test
    fun throwsAwayAFileWhenThePhoneHangsUp() {
        val upload = encrypted("Half.pdf", Random(9).nextBytes(3 * TransferCrypto.CHUNK_SIZE))
        Socket(InetAddress.getLoopbackAddress(), server.port).use { socket ->
            socket.getOutputStream().apply {
                write(headers("POST", "/api/v1/files", upload.headers(token), upload.body.size.toLong()))
                write(upload.body, 0, upload.body.size / 2)
                flush()
            }
            waitFor { progress.isNotEmpty() }
        }
        waitFor { problems.isNotEmpty() && filesIn(folder, includeHidden = true).isEmpty() }
        assertEquals(listOf(Problem.CONNECTION_LOST), problems)
    }

    @Test
    fun throwsAwayAFileWhenThePhoneGoesQuiet() {
        server.stop()
        server = newServer(stallMs = 400)
        server.start(0)
        val upload = encrypted("Stuck.pdf", Random(10).nextBytes(2 * TransferCrypto.CHUNK_SIZE))
        Socket(InetAddress.getLoopbackAddress(), server.port).use { socket ->
            socket.getOutputStream().apply {
                write(headers("POST", "/api/v1/files", upload.headers(token), upload.body.size.toLong()))
                write(upload.body, 0, 1000)
                flush()
            }
            // Keep the connection open but send nothing more.
            waitFor(5_000) { problems.isNotEmpty() }
        }
        assertEquals(listOf(Problem.CONNECTION_LOST), problems)
        waitFor { filesIn(folder, includeHidden = true).isEmpty() }
    }

    @Test
    fun answersEveryFileOfABatch() {
        val names = listOf("Page 1.jpg", "Page 2.jpg", "Page 3.jpg")
        names.forEachIndexed { i, name ->
            assertEquals(200, send(encrypted(name, Random(20 + i).nextBytes(50_000), mime = "image/jpeg")).status)
        }
        request("POST", "/api/v1/done", mapOf("X-Scancade-Token" to token), """{"count":3}""".toByteArray())
        assertEquals(names, filesIn(folder))
        assertEquals("done 3", events.last())
    }

    /** Only a type that this version knows counts. Whatever else is said there, the file arrives. */
    @Test
    fun thePhoneCanSayWhatADocumentIs() {
        val said = listOf("RECEIPT", "UNKNOWN", null, "PASSPORT", "", "receipt", "../../RECEIPT", "x".repeat(4_000))
        said.forEachIndexed { i, type ->
            val extra = if (type == null) emptyMap() else mapOf("X-Scancade-Type" to type)
            assertEquals(200, send(encrypted("File $i.pdf", ByteArray(20)), extra = extra).status)
        }
        assertEquals(listOf(DocCategory.RECEIPT, DocCategory.UNKNOWN) + List(6) { null }, saved.map { it.type })
    }

    // ------------------------------------------------------------------ helpers

    data class Upload(val name: String, val mime: String, val size: Long, val prefix: ByteArray, val body: ByteArray) {
        fun headers(token: String): Map<String, String> {
            val b64 = Base64.getUrlEncoder().withoutPadding()
            return mapOf(
                "X-Scancade-Token" to token,
                "X-Scancade-Device" to "Sample Phone",
                "Content-Type" to "application/octet-stream",
                "X-Scancade-Name" to b64.encodeToString(name.toByteArray(Charsets.UTF_8)),
                "X-Scancade-Mime" to mime,
                "X-Scancade-Size" to size.toString(),
                "X-Scancade-Nonce" to b64.encodeToString(prefix),
                "X-Scancade-Chunk" to TransferCrypto.CHUNK_SIZE.toString(),
            )
        }
    }

    private fun encrypted(name: String, plain: ByteArray, mime: String = "application/pdf", withKey: ByteArray = key): Upload {
        val prefix = TransferCrypto.newNoncePrefix()
        val out = ByteArrayOutputStream()
        TransferCrypto.encrypt(ByteArrayInputStream(plain), out, plain.size.toLong(), withKey, prefix, name.toByteArray(Charsets.UTF_8))
        return Upload(name, mime, plain.size.toLong(), prefix, out.toByteArray())
    }

    private fun send(upload: Upload, tokenValue: String = token, extra: Map<String, String> = emptyMap()) =
        request("POST", "/api/v1/files", upload.headers(tokenValue) + extra, upload.body)

    class Reply(val status: Int, val body: String)

    private fun headers(method: String, path: String, headers: Map<String, String>, length: Long): ByteArray {
        val text = StringBuilder("$method $path HTTP/1.1\r\nHost: 127.0.0.1:${server.port}\r\n")
        headers.forEach { (k, v) -> text.append("$k: $v\r\n") }
        text.append("Content-Length: $length\r\nConnection: close\r\n\r\n")
        return text.toString().toByteArray(Charsets.ISO_8859_1)
    }

    private fun request(method: String, path: String, headers: Map<String, String>, body: ByteArray = ByteArray(0)): Reply =
        Socket(InetAddress.getLoopbackAddress(), server.port).use { socket ->
            socket.soTimeout = 20_000
            val out = socket.getOutputStream()
            out.write(headers(method, path, headers, body.size.toLong()))
            // The server may answer early (a bad token) and close; that is fine.
            runCatching { out.write(body); out.flush() }
            readReply(socket.getInputStream())
        }

    private fun readReply(input: InputStream): Reply {
        val raw = input.readBytes().toString(Charsets.UTF_8)
        val status = raw.substringAfter(' ').substringBefore(' ').toInt()
        return Reply(status, raw.substringAfter("\r\n\r\n"))
    }

    private fun filesIn(dir: Path, includeHidden: Boolean = false): List<String> =
        Files.list(dir).use { s -> s.map { it.fileName.toString() }.filter { includeHidden || !it.startsWith(".") }.sorted().toList() }

    private fun waitFor(ms: Long = 5_000, check: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!check()) {
            if (System.currentTimeMillis() > end) throw AssertionError("timed out; events: $events, files: ${filesIn(folder, true)}")
            Thread.sleep(20)
        }
    }
}
