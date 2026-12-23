package com.scancade.scanner.desktop.receive

import java.io.EOFException
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress

/** The request could not be read as HTTP; answered with [status]. */
class BadRequest(val status: Int, message: String) : IOException(message)

class HttpRequest(
    val method: String,
    val path: String,
    /** Header names in lower case. */
    val headers: Map<String, String>,
    val contentLength: Long,
    /** Exactly [contentLength] bytes. */
    val body: InputStream,
    val remote: InetAddress,
) {
    fun header(name: String): String? = headers[name.lowercase()]
}

/**
 * Just enough HTTP/1.1 for the transfer protocol: one request per connection, bodies with a
 * Content-Length (what the phone sends), JSON answers. Written out so the receiver controls its
 * own timeouts and limits instead of trusting a general-purpose server's defaults.
 */
object MiniHttp {
    const val MAX_HEADER_BYTES = 16 * 1024

    /** Reads the request line and headers; returns null if the caller hung up before sending anything. */
    fun readRequest(input: InputStream, output: OutputStream, remote: InetAddress): HttpRequest? {
        val budget = intArrayOf(MAX_HEADER_BYTES)
        val requestLine = readLine(input, budget, allowEof = true) ?: return null
        val parts = requestLine.split(' ')
        if (parts.size != 3 || !parts[2].startsWith("HTTP/1.")) throw BadRequest(400, "Not an HTTP request")
        val headers = LinkedHashMap<String, String>()
        while (true) {
            val line = readLine(input, budget, allowEof = false)!!
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon <= 0) throw BadRequest(400, "Broken header")
            val name = line.substring(0, colon).trim().lowercase()
            val value = line.substring(colon + 1).trim()
            val earlier = headers.putIfAbsent(name, value)
            if (name == "content-length" && earlier != null && earlier != value) throw BadRequest(400, "Two lengths")
        }
        if (headers.containsKey("transfer-encoding")) throw BadRequest(411, "Send a Content-Length")
        val length = headers["content-length"]?.let { it.toLongOrNull() ?: throw BadRequest(400, "Bad length") } ?: 0L
        if (length < 0) throw BadRequest(400, "Bad length")
        if (headers["expect"].equals("100-continue", ignoreCase = true)) {
            output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            output.flush()
        }
        val path = parts[1].substringBefore('?')
        return HttpRequest(parts[0].uppercase(), path, headers, length, Limited(input, length), remote)
    }

    fun respond(output: OutputStream, status: Int, json: String) {
        val body = json.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $status ${reason(status)}\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        output.write(head.toByteArray(Charsets.ISO_8859_1))
        output.write(body)
        output.flush()
    }

    private fun reason(status: Int) = when (status) {
        100 -> "Continue"
        200 -> "OK"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        411 -> "Length Required"
        409 -> "Conflict"
        413 -> "Payload Too Large"
        415 -> "Unsupported Media Type"
        431 -> "Request Header Fields Too Large"
        500 -> "Internal Server Error"
        503 -> "Service Unavailable"
        507 -> "Insufficient Storage"
        else -> "Status"
    }

    private fun readLine(input: InputStream, budget: IntArray, allowEof: Boolean): String? {
        val line = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) {
                if (allowEof && line.isEmpty()) return null
                throw EOFException("Request ended early")
            }
            if (--budget[0] < 0) throw BadRequest(431, "Headers too long")
            if (c == '\n'.code) return line.toString().trimEnd('\r')
            line.append(c.toChar())
        }
    }

    /** Lets the handler read the body but never past it. */
    private class Limited(input: InputStream, private var left: Long) : FilterInputStream(input) {
        override fun read(): Int {
            if (left <= 0) return -1
            val c = super.read()
            if (c >= 0) left-- else throw EOFException("Upload ended early")
            return c
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = super.read(b, off, minOf(len.toLong(), left).toInt())
            if (n < 0) throw EOFException("Upload ended early")
            left -= n
            return n
        }

        override fun available(): Int = minOf(super.available().toLong(), left).toInt()
        override fun skip(n: Long): Long = super.skip(minOf(n, left)).also { left -= it }
        override fun markSupported() = false
        override fun close() {} // the connection is closed by the server
    }
}
