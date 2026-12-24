package com.scancade.scanner.transfer

import com.scancade.scanner.expenses.ReportFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * Sends files over a real local connection to a minimal desktop stand-in that follows
 * docs/TRANSFER_PROTOCOL.md, and checks they arrive decrypted and unchanged.
 */
class TransferClientTest {

    private val token = "test-token"
    private val key = TransferCrypto.newKey()
    private val received = ConcurrentHashMap<String, ByteArray>()
    @Volatile private var doneBody: String? = null
    @Volatile private var accepts = ""

    private lateinit var server: ServerSocket
    private lateinit var folder: File

    @Before
    fun start() {
        folder = Files.createTempDirectory("scancade-test").toFile()
        server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { socket.use { runCatching { handle(it) } } }
            }
        }
    }

    @After
    fun stop() {
        server.close()
        folder.deleteRecursively()
    }

    private fun pairing(withToken: String = token, hosts: List<String> = listOf("127.0.0.1")) = PairingInfo(
        name = "Test PC",
        hosts = hosts,
        port = server.localPort,
        token = withToken,
        keyB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(key),
    )

    @Test
    fun sendsFilesEndToEnd() = runBlocking<Unit> {
        val small = File(folder, "Receipt - Café ₱190.pdf").apply { writeBytes(Random(1).nextBytes(12_345)) }
        val large = File(folder, "scan.jpg").apply { writeBytes(Random(2).nextBytes(2 * TransferCrypto.CHUNK_SIZE + 99)) }
        val info = PairingInfo.fromJson(pairing().toJson())!! // through the QR text, as on the phone
        val client = TransferClient()

        val connection = client.connect(info)
        assertEquals("Test PC", connection.name)
        assertTrue(connection.trusted)

        var lastProgress = 0L
        client.sendFile(connection, info, small, "application/pdf") { _, _ -> }
        client.sendFile(connection, info, large, "image/jpeg") { sent, _ -> lastProgress = sent }
        client.sendFile(connection, info, large, "image/jpeg", folder = "Café plan") { _, _ -> }
        client.finish(connection, info, 2)

        assertArrayEquals(small.readBytes(), received[small.name])
        assertArrayEquals(large.readBytes(), received["Café plan/scan.jpg"])
        assertArrayEquals(large.readBytes(), received[large.name])
        assertEquals(large.length(), lastProgress)
        assertEquals("""{"count":2}""", doneBody)
    }

    @Test
    fun sendsPngOnlyToComputersThatTakeIt() = runBlocking<Unit> {
        val file = File(folder, "scan.png").apply { writeBytes(Random(3).nextBytes(500)) }
        val client = TransferClient()
        // Before 0.6.0 the desktop doesn't say what it takes, and PNG isn't part of it.
        val old = runCatching { client.sendFile(client.connect(pairing()), pairing(), file, "image/png") { _, _ -> } }.exceptionOrNull()
        assertTrue("$old", old is TransferException && "Test PC is too old for PNG files" in old.message!!)
        val report = File(folder, "report.xlsx").apply { writeBytes(byteArrayOf(1)) }
        val none = runCatching { client.sendFile(client.connect(pairing()), pairing(), report, ReportFormat.EXCEL.mime) { _, _ -> } }.exceptionOrNull()
        assertTrue("$none", none is TransferException && "Test PC is too old for Excel files. Update it, or choose PDF." in none.message!!)
        assertTrue(received.isEmpty())
        accepts = ""","accepts":["application/pdf","image/jpeg","image/png","text/plain"]"""
        client.sendFile(client.connect(pairing()), pairing(), file, "image/png") { _, _ -> }
        assertArrayEquals(file.readBytes(), received["scan.png"])
    }

    @Test
    fun triesEveryAddressOfTheComputer() = runBlocking<Unit> {
        // On this network the first address belongs to another device, which answers "not found".
        ServerSocket(server.localPort, 10, InetAddress.getByName("127.0.0.2")).use { other ->
            thread(isDaemon = true) {
                runCatching {
                    other.accept().use {
                        readLine(it.getInputStream())
                        it.getOutputStream().write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    }
                }
            }
            assertEquals("127.0.0.1", TransferClient().connect(pairing(hosts = listOf("127.0.0.2", "127.0.0.1"))).host)
        }
    }

    @Test
    fun cancellingStopsALargeFileAtOnce() = runBlocking<Unit> {
        val file = File(folder, "large.pdf").apply { writeBytes(ByteArray(40 * TransferCrypto.CHUNK_SIZE)) }
        val client = TransferClient()
        val connection = client.connect(pairing())
        var sentSoFar = 0L
        val sending = launch(Dispatchers.IO) {
            client.sendFile(connection, pairing(), file, "application/pdf") { sent, _ ->
                sentSoFar = sent
                Thread.sleep(50)
            }
        }
        while (sentSoFar == 0L) delay(10)
        withTimeout(2_000) { sending.cancelAndJoin() }
        assertTrue("sent $sentSoFar", sentSoFar < file.length())
        assertNull(received[file.name])
    }

    @Test
    fun saysWhenTheConnectionIsLost() = runBlocking<Unit> {
        val file = File(folder, "scan.pdf").apply { writeBytes(ByteArray(100)) }
        val connection = TransferClient().connect(pairing())
        server.close()
        val error = runCatching { TransferClient().sendFile(connection, pairing(), file, "application/pdf") { _, _ -> } }.exceptionOrNull()
        assertTrue("$error", error is TransferException && error.message!!.contains("lost"))
    }

    @Test
    fun explainsARejectedCode() {
        val error = runCatching { runBlocking { TransferClient().connect(pairing(withToken = "wrong")) } }.exceptionOrNull()
        assertTrue("$error", error is TransferException && error.message!!.contains("did not accept"))
    }

    @Test
    fun ignoresOtherQrCodes() {
        assertNull(PairingInfo.fromJson("https://example.com"))
        assertNull(PairingInfo.fromJson("""{"app":"other","v":1}"""))
        assertNull(PairingInfo.fromJson(null))
    }

    // ------------------------------------------------------------------ desktop stand-in

    private fun handle(socket: Socket) {
        val input = BufferedInputStream(socket.getInputStream())
        val (method, path) = readLine(input).split(" ")
        val headers = generateSequence { readLine(input).ifEmpty { null } }
            .associate { it.substringBefore(":").lowercase() to it.substringAfter(":").trim() }
        val body = ByteArray(headers["content-length"]?.toInt() ?: 0)
        var read = 0
        while (read < body.size) {
            val n = input.read(body, read, body.size - read)
            if (n < 0) return
            read += n
        }

        val (status, reply) = when {
            headers["x-scancade-token"] != token -> "401 Unauthorized" to """{"ok":false}"""
            method == "GET" && path == "/api/v1/hello" ->
                "200 OK" to """{"app":"scancade-desktop","v":1,"name":"Test PC","trusted":true$accepts}"""
            method == "POST" && path == "/api/v1/files" -> {
                val decoder = Base64.getUrlDecoder()
                val name = decoder.decode(headers.getValue("x-scancade-name"))
                val plain = ByteArrayOutputStream()
                TransferCrypto.decrypt(
                    ByteArrayInputStream(body), plain, headers.getValue("x-scancade-size").toLong(),
                    key, decoder.decode(headers.getValue("x-scancade-nonce")), name,
                )
                received[String(name, Charsets.UTF_8)] = plain.toByteArray()
                "200 OK" to """{"ok":true}"""
            }
            method == "POST" && path == "/api/v1/done" -> {
                doneBody = String(body, Charsets.UTF_8)
                "200 OK" to """{"ok":true}"""
            }
            else -> "404 Not Found" to "{}"
        }
        socket.getOutputStream().apply {
            write("HTTP/1.1 $status\r\nContent-Length: ${reply.length}\r\nConnection: close\r\n\r\n$reply".toByteArray())
            flush()
        }
    }

    private fun readLine(input: InputStream): String {
        val line = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0 || c == '\n'.code) return line.toString().trimEnd('\r')
            line.append(c.toChar())
        }
    }
}
