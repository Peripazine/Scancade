package com.scancade.scanner.desktop.receive

import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.transfer.TransferCrypto
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Instant
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import javax.crypto.AEADBadTagException
import kotlin.concurrent.thread

/** What the receiver needs to know for each request; read fresh every time, so changes apply at once. */
data class ServerConfig(
    val token: String,
    val key: ByteArray,
    val name: String,
    val trusted: Boolean,
    val folder: Path,
)

data class ReceivedFile(
    val name: String,
    val path: Path,
    val size: Long,
    val mime: String,
    val device: String,
    val receivedAt: Instant,
    /** The same for all files that were sent, or saved, in one go. Null if nothing is known about that. */
    val batch: String? = null,
    /** What kind of document it is; null until somebody has said, or found out. */
    val type: DocCategory? = null,
)

/** Why a file did not arrive, in a form the screen turns into plain words. */
enum class Problem {
    /** Decryption failed: wrong key (an old QR code) or the data was changed on the way. */
    NOT_UNLOCKED,
    /** The upload stopped partway through. */
    CONNECTION_LOST,
    DISK_FULL,
    FOLDER_NOT_WRITABLE,
    TOO_LARGE,
    /** Headers this version does not understand. */
    NOT_UNDERSTOOD,
}

interface ReceiveListener {
    fun onHello(device: String) {}
    fun onFileStarted(device: String, name: String, size: Long) {}
    fun onFileProgress(name: String, received: Long, size: Long) {}
    fun onFileSaved(file: ReceivedFile) {}
    fun onFileFailed(name: String, size: Long, problem: Problem) {}
    fun onBatchDone(device: String, count: Int) {}
}

/**
 * The desktop side of docs/TRANSFER_PROTOCOL.md: GET /api/v1/hello, POST /api/v1/files and
 * POST /api/v1/done, each checked against the token from the QR code, with files decrypted as
 * they stream in and written under a hidden temporary name until they are complete.
 */
class ReceiveServer(
    private val config: () -> ServerConfig,
    private val listener: ReceiveListener,
    /** Listen on 127.0.0.1 only: for tests, and for trying the app without the firewall asking. */
    private val loopbackOnly: Boolean = false,
    /** A phone that sends nothing for this long has gone; its half-sent file is thrown away. */
    private val stallTimeoutMs: Int = 45_000,
    private val maxFileSize: Long = MAX_FILE_SIZE,
) {
    companion object {
        const val DEFAULT_PORT = 48613
        const val MAX_FILE_SIZE = 4L shl 30 // 4 GiB
        private const val MAX_NAME_BYTES = 1024
        /** Room left on the disk after a file, so receiving never fills it to the last byte. */
        private const val SPARE_BYTES = 32L shl 20
        private const val MAX_CONNECTIONS = 6
    }

    private var socket: ServerSocket? = null
    private val uploads = ReentrantLock()
    /** The nonces of files saved since Scancade opened: an upload recorded on the network can't be sent again. */
    private val received = HashSet<Long>()
    /** Where the pictures of the scan being sent go, by phone and by the folder they ask for. */
    private val together = ConcurrentHashMap<Pair<String, String>, Path>()
    private val workers = ThreadPoolExecutor(0, MAX_CONNECTIONS, 30, TimeUnit.SECONDS, SynchronousQueue()) { r ->
        Thread(r, "scancade-receive").apply { isDaemon = true }
    }

    val port: Int get() = socket?.localPort ?: -1
    val isRunning: Boolean get() = socket?.isClosed == false

    /**
     * Starts listening on [preferred] if it is free, else on any free port. Returns the port.
     * The same port across restarts lets a remembered phone find the computer again.
     */
    @Synchronized
    fun start(preferred: Int = DEFAULT_PORT): Int {
        stop()
        val bindTo = if (loopbackOnly) InetAddress.getLoopbackAddress() else null
        val server = listOf(preferred, 0).firstNotNullOf { port ->
            runCatching {
                ServerSocket().apply {
                    reuseAddress = false
                    bind(if (bindTo != null) InetSocketAddress(bindTo, port) else InetSocketAddress(port), 16)
                }
            }.getOrElse { if (port == 0) throw it else null }
        }
        socket = server
        thread(isDaemon = true, name = "scancade-accept") { acceptLoop(server) }
        return server.localPort
    }

    @Synchronized
    fun stop() {
        socket?.close()
        socket = null
    }

    private fun acceptLoop(server: ServerSocket) {
        while (!server.isClosed) {
            val client = try {
                server.accept()
            } catch (e: IOException) {
                if (server.isClosed) return else continue
            }
            try {
                workers.execute { client.use(::serve) }
            } catch (e: RejectedExecutionException) {
                client.close() // too many at once; the real phone only ever opens one.
            }
        }
    }

    private fun serve(client: Socket) {
        client.soTimeout = stallTimeoutMs
        client.tcpNoDelay = true
        val input = BufferedInputStream(client.getInputStream(), 64 * 1024)
        val output = BufferedOutputStream(client.getOutputStream())
        val remote = client.inetAddress
        try {
            if (!LocalNetwork.isLocal(remote)) {
                MiniHttp.respond(output, 403, """{"ok":false,"error":"not on this network"}""")
                return
            }
            val request = MiniHttp.readRequest(input, output, remote) ?: return
            val (status, body) = handle(request)
            MiniHttp.respond(output, status, body.toString())
            finish(client, request)
        } catch (e: BadRequest) {
            runCatching { MiniHttp.respond(output, e.status, error(e.message)) }
        } catch (e: IOException) {
            // The caller went away; nothing to answer.
        }
    }

    /**
     * After refusing an upload, reads what is left of it (up to 1 MiB) before closing. Closing with
     * unread data resets the connection, and the phone could lose the answer saying why.
     */
    private fun finish(client: Socket, request: HttpRequest) {
        runCatching {
            client.shutdownOutput()
            client.soTimeout = 2_000
            val buffer = ByteArray(64 * 1024)
            var left = 1 shl 20
            while (left > 0) {
                val n = request.body.read(buffer, 0, minOf(buffer.size, left))
                if (n < 0) break
                left -= n
            }
        }
    }

    private fun handle(request: HttpRequest): Pair<Int, JSONObject> {
        val cfg = config()
        val route = request.method to request.path
        if (route.second !in setOf("/api/v1/hello", "/api/v1/files", "/api/v1/done")) return 404 to fail("not found")
        if (!tokenMatches(request.header("X-Scancade-Token"), cfg.token)) {
            Thread.sleep(300) // slows down anyone guessing
            return 401 to fail("bad token")
        }
        val device = (request.header("X-Scancade-Device") ?: "").filter { it in ' '..'~' }.trim().take(60).ifEmpty { "Phone" }
        return when (route) {
            "GET" to "/api/v1/hello" -> {
                scanEnds(device)
                listener.onHello(device)
                200 to JSONObject().put("app", "scancade-desktop").put("v", 1).put("name", cfg.name).put("trusted", cfg.trusted)
                    .put("accepts", JSONArray(FileNames.kinds))
            }
            "POST" to "/api/v1/files" -> receiveFile(request, cfg, device)
            "POST" to "/api/v1/done" -> {
                val text = String(request.body.readNBytes(4096), Charsets.UTF_8)
                val count = runCatching { JSONObject(text).optInt("count", -1) }.getOrDefault(-1)
                scanEnds(device)
                listener.onBatchDone(device, count)
                200 to JSONObject().put("ok", true)
            }
            else -> 405 to fail("method not allowed")
        }
    }

    /** The next pictures from this phone are another scan, even one with the same name. */
    private fun scanEnds(device: String) {
        together.keys.removeIf { it.first == device }
    }

    /** Puts a finished file in [folder], or with the other pictures of its scan in a folder of their own there. */
    private fun putAway(partial: Path, folder: Path, name: String, device: String, scan: String?): Path {
        if (scan == null) return FileNames.moveToFreeName(partial, folder, name)
        val key = device to scan
        together[key]?.takeIf { it.parent == folder && Files.isDirectory(it) }?.let { return FileNames.moveToFreeName(partial, it, name) }
        val made = FileNames.newFolder(folder, scan)
        try {
            return FileNames.moveToFreeName(partial, made, name).also { together[key] = made }
        } catch (e: IOException) {
            runCatching { Files.deleteIfExists(made) }
            throw e
        }
    }

    private fun tokenMatches(given: String?, expected: String): Boolean =
        given != null && MessageDigest.isEqual(given.toByteArray(Charsets.UTF_8), expected.toByteArray(Charsets.UTF_8))

    private fun receiveFile(request: HttpRequest, cfg: ServerConfig, device: String): Pair<Int, JSONObject> {
        val decoder = Base64.getUrlDecoder()
        val nameBytes = request.header("X-Scancade-Name")?.let { runCatching { decoder.decode(it) }.getOrNull() }
        val sentName = nameBytes?.toString(Charsets.UTF_8) ?: "a file"
        val shownName = sentName.substringAfterLast('/')
        val size = request.header("X-Scancade-Size")?.toLongOrNull()
        val prefix = request.header("X-Scancade-Nonce")?.let { runCatching { decoder.decode(it) }.getOrNull() }
        val chunk = request.header("X-Scancade-Chunk")?.toIntOrNull() ?: TransferCrypto.CHUNK_SIZE
        val mime = request.header("X-Scancade-Mime") ?: "application/octet-stream"
        // Phones up to 0.42 don't say.
        val type = request.header("X-Scancade-Type")?.let { said -> DocCategory.entries.firstOrNull { it.name == said } }

        fun refuse(status: Int, problem: Problem, why: String): Pair<Int, JSONObject> {
            listener.onFileFailed(shownName, size ?: 0, problem)
            return status to fail(why)
        }

        if (nameBytes == null || nameBytes.isEmpty() || nameBytes.size > MAX_NAME_BYTES || size == null || size < 0 ||
            prefix == null || prefix.size != 8 || chunk != TransferCrypto.CHUNK_SIZE
        ) return refuse(400, Problem.NOT_UNDERSTOOD, "unsupported request")
        if (!FileNames.isFromThePhone(mime)) return refuse(415, Problem.NOT_UNDERSTOOD, "unsupported kind of file")
        if (size > maxFileSize) return refuse(413, Problem.TOO_LARGE, "file too large")
        if (request.contentLength != TransferCrypto.encryptedLength(size)) return refuse(400, Problem.NOT_UNDERSTOOD, "length mismatch")

        // One file at a time: the phone sends them one after another anyway.
        if (!uploads.tryLock(60, TimeUnit.SECONDS)) return 503 to fail("busy")
        try {
            val nonce = ByteBuffer.wrap(prefix).long
            if (nonce in received) return 409 to fail("already received")
            val folder = cfg.folder
            try {
                Files.createDirectories(folder)
            } catch (e: IOException) {
                return refuse(500, Problem.FOLDER_NOT_WRITABLE, "cannot save here")
            }
            val free = freeSpace(folder)
            if (free != null && free < size + SPARE_BYTES) return refuse(507, Problem.DISK_FULL, "disk full")

            val name = FileNames.sanitize(sentName, mime)
            listener.onFileStarted(device, name, size)
            val partial = try {
                Files.createTempFile(folder, ".scancade-", ".part")
            } catch (e: IOException) {
                return refuse(500, Problem.FOLDER_NOT_WRITABLE, "cannot save here")
            }
            FileNames.setHidden(partial, true)
            try {
                val counted = Progress(request.body, request.contentLength) { read ->
                    listener.onFileProgress(name, if (request.contentLength == 0L) size else read * size / request.contentLength, size)
                }
                WriteGuard(writing { Files.newOutputStream(partial) }).use { out ->
                    TransferCrypto.decrypt(counted, out, size, cfg.key, prefix, nameBytes)
                }
                FileNames.setHidden(partial, false)
                val saved = writing { putAway(partial, folder, name, device, FileNames.folderOf(sentName)) }
                received += nonce
                listener.onFileSaved(ReceivedFile(saved.fileName.toString(), saved, size, mime, device, Instant.now(), type = type))
                return 200 to JSONObject().put("ok", true).put("savedAs", saved.fileName.toString())
            } catch (e: AEADBadTagException) {
                return refuse(400, Problem.NOT_UNLOCKED, "decryption failed")
            } catch (e: WriteFailed) {
                val full = (freeSpace(folder) ?: Long.MAX_VALUE) < SPARE_BYTES
                return refuse(507, if (full) Problem.DISK_FULL else Problem.FOLDER_NOT_WRITABLE, "could not write")
            } catch (e: IOException) {
                // EOF, timeout or reset while reading: the phone stopped sending.
                listener.onFileFailed(name, size, Problem.CONNECTION_LOST)
                throw e
            } finally {
                runCatching { Files.deleteIfExists(partial) }
            }
        } finally {
            uploads.unlock()
        }
    }

    /** Null when the drive does not say (some network drives). */
    private fun freeSpace(folder: Path): Long? = runCatching { Files.getFileStore(folder).usableSpace }.getOrNull()

    private fun fail(why: String?) = JSONObject().put("ok", false).put("error", why ?: "error")
    private fun error(why: String?) = fail(why).toString()

    /** Reports how much has been read, a few times a second at most. */
    private class Progress(input: InputStream, private val total: Long, private val report: (Long) -> Unit) : java.io.FilterInputStream(input) {
        private var read = 0L
        private var lastReport = 0L

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) {
                read += n
                val now = System.nanoTime()
                if (read == total || now - lastReport > 80_000_000) {
                    lastReport = now
                    report(read)
                }
            }
            return n
        }

        override fun read(): Int = super.read().also { if (it >= 0) read++ }
    }

    /** Marks errors from the disk, so they are not mistaken for the phone going away. */
    private class WriteFailed(cause: IOException) : IOException(cause.message, cause)

    private inline fun <T> writing(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw WriteFailed(e)
    }

    private class WriteGuard(out: OutputStream) : FilterOutputStream(out) {
        override fun write(b: ByteArray, off: Int, len: Int) = guard { out.write(b, off, len) }
        override fun write(b: Int) = guard { out.write(b) }
        override fun flush() = guard { out.flush() }
        override fun close() = guard { out.close() }

        private inline fun guard(block: () -> Unit) {
            try {
                block()
            } catch (e: IOException) {
                throw WriteFailed(e)
            }
        }
    }
}
