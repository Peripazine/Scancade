package com.scancade.scanner.transfer

import android.os.Build
import com.scancade.scanner.data.DocCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

class TransferException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Phone side of "Send to computer". The desktop app runs a small HTTP server on the local
 * network and shows a QR code ([PairingInfo]); the phone scans it and uploads encrypted files.
 * Full protocol: docs/TRANSFER_PROTOCOL.md.
 */
class TransferClient {

    data class Connection(
        val host: String,
        val port: Int,
        val name: String,
        val trusted: Boolean,
        /** The kinds of file this computer takes. */
        val accepts: Set<String> = ALWAYS_ACCEPTED,
    )

    /**
     * Finds which of the computer's addresses is reachable and checks the token. A computer often
     * has several addresses, and on this network one of them may belong to something else
     * entirely (a router, say), so every address is tried before giving up.
     */
    suspend fun connect(info: PairingInfo): Connection = withContext(Dispatchers.IO) {
        var refused: TransferException? = null
        var lastError: Exception? = null
        for (host in info.hosts) {
            try {
                return@withContext hello(host, info)
            } catch (e: CancellationException) {
                throw e
            } catch (e: TransferException) {
                refused = e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw refused ?: TransferException(
            "Could not reach ${info.name}. Check that the phone and the computer are on the same Wi-Fi and the Scancade desktop app is open.",
            lastError,
        )
    }

    private suspend fun hello(host: String, info: PairingInfo): Connection =
        open(host, info.port, "/api/v1/hello", "GET", info.token, timeoutMs = 2500, readTimeoutMs = 6000).useUntilCancelled { conn ->
            when (val code = conn.responseCode) {
                200 -> {
                    val json = JSONObject(conn.inputStream.bufferedReader().readText())
                    if (json.optString("app") != "scancade-desktop") throw IOException("$host is not a Scancade computer")
                    Connection(
                        host = host,
                        port = info.port,
                        name = json.optString("name", info.name),
                        trusted = json.optBoolean("trusted", false),
                        accepts = json.optJSONArray("accepts")?.let { kinds -> List(kinds.length()) { kinds.optString(it) }.toSet() } ?: ALWAYS_ACCEPTED,
                    )
                }
                401, 403 -> throw TransferException("The computer did not accept this code. Show a new QR code on the computer and scan again.")
                else -> throw IOException("$host answered with error $code")
            }
        }

    /** Files with the same [folder] are put together in a folder of that name on the computer. */
    suspend fun sendFile(
        connection: Connection,
        info: PairingInfo,
        file: File,
        mime: String,
        folder: String? = null,
        /** What the document is, for the computer's History. Computers before 0.40 take no notice of it. */
        type: DocCategory? = null,
        onProgress: (sent: Long, total: Long) -> Unit,
    ): Unit = withContext(Dispatchers.IO) {
        if (mime !in connection.accepts) {
            val kind = if (file.extension == "xlsx") "Excel" else file.extension.uppercase()
            throw TransferException("The Scancade on ${connection.name} is too old for $kind files. Update it, or choose PDF.")
        }
        val name = (if (folder == null) file.name else "$folder/${file.name}").toByteArray(Charsets.UTF_8)
        val size = file.length()
        val prefix = TransferCrypto.newNoncePrefix()
        val caller = currentCoroutineContext()
        val code = try {
            open(connection.host, connection.port, "/api/v1/files", "POST", info.token, timeoutMs = 10_000).useUntilCancelled { conn ->
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(TransferCrypto.encryptedLength(size))
                conn.setRequestProperty("Content-Type", "application/octet-stream")
                conn.setRequestProperty("X-Scancade-Name", b64(name))
                conn.setRequestProperty("X-Scancade-Mime", mime)
                if (type != null) conn.setRequestProperty("X-Scancade-Type", type.name)
                conn.setRequestProperty("X-Scancade-Size", size.toString())
                conn.setRequestProperty("X-Scancade-Nonce", b64(prefix))
                conn.setRequestProperty("X-Scancade-Chunk", TransferCrypto.CHUNK_SIZE.toString())
                conn.outputStream.use { out ->
                    file.inputStream().buffered().use { input ->
                        TransferCrypto.encrypt(input, out, size, info.key, prefix, name) { sent ->
                            caller.ensureActive()
                            onProgress(sent, size)
                        }
                    }
                }
                conn.responseCode
            }
        } catch (e: IOException) {
            throw TransferException("The connection to ${connection.name} was lost while sending ${file.name}. Please try again.", e)
        }
        if (code != 200) throw TransferException("The computer refused ${file.name} (error $code).")
    }

    /** Tells the computer the batch is complete (it can then show a notification / open the folder). */
    suspend fun finish(connection: Connection, info: PairingInfo, count: Int): Unit = withContext(Dispatchers.IO) {
        try {
            open(connection.host, connection.port, "/api/v1/done", "POST", info.token, timeoutMs = 3000, readTimeoutMs = 6000)
                .useUntilCancelled { conn ->
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.outputStream.use { it.write(JSONObject().put("count", count).toString().toByteArray()) }
                    conn.responseCode
                }
        } catch (e: IOException) {
            // The files have all arrived; this message is only a courtesy.
        }
    }

    private fun open(
        host: String,
        port: Int,
        path: String,
        method: String,
        token: String,
        timeoutMs: Int,
        readTimeoutMs: Int = 30_000,
    ): HttpURLConnection {
        val hostPart = if (host.contains(':')) "[$host]" else host // IPv6 literal
        val conn = URL("http://$hostPart:$port$path").openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = timeoutMs
        conn.readTimeout = readTimeoutMs
        conn.useCaches = false
        conn.setRequestProperty("X-Scancade-Token", token)
        // Headers may only hold plain characters; a phone name with others would break every request.
        conn.setRequestProperty("X-Scancade-Device", "${Build.MANUFACTURER} ${Build.MODEL}".filter { it in ' '..'~' }.trim())
        return conn
    }

    /**
     * Runs blocking network code, and closes the connection the moment the user cancels.
     * Without this, "Cancel" would only take effect after the whole file had been sent.
     */
    private suspend fun <T> HttpURLConnection.useUntilCancelled(block: (HttpURLConnection) -> T): T {
        val connection = this
        return coroutineScope {
            val closer = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    connection.disconnect()
                }
            }
            try {
                block(connection)
            } catch (e: Exception) {
                // Closing the connection makes the network call fail; report that as the cancellation it is.
                ensureActive()
                throw e
            } finally {
                closer.cancel()
            }
        }
    }

    private fun b64(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    companion object {
        /** What every Scancade Desktop takes. Those before 0.6.0 take nothing else, and don't say so. */
        val ALWAYS_ACCEPTED = setOf("application/pdf", "image/jpeg", "text/plain")
    }
}
