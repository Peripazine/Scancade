package com.scancade.scanner.transfer

import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.min

/**
 * Chunked AES-256-GCM, so files of any size stream with constant memory.
 *
 * - The file is split into 1 MiB chunks (the last may be shorter; an empty file is one empty chunk).
 * - Chunk i uses nonce = 8-byte random prefix (sent in X-Scancade-Nonce) || 4-byte big-endian i.
 * - AAD = UTF-8 file name || 0x01 for the last chunk, 0x00 otherwise, so names can't be
 *   swapped and a truncated upload is detected.
 * - Each encrypted chunk = ciphertext || 16-byte tag.
 *
 * Pure JVM code: the desktop app can reuse it as-is (Kotlin/JVM, Compose Desktop).
 */
object TransferCrypto {
    const val CHUNK_SIZE = 1 shl 20
    const val TAG_BYTES = 16
    private const val TAG_BITS = 128
    private val random = SecureRandom()

    fun chunkCount(size: Long): Long = if (size == 0L) 1L else (size + CHUNK_SIZE - 1) / CHUNK_SIZE

    fun encryptedLength(size: Long): Long = size + chunkCount(size) * TAG_BYTES

    fun newNoncePrefix(): ByteArray = ByteArray(8).also { random.nextBytes(it) }

    fun newKey(): ByteArray = ByteArray(32).also { random.nextBytes(it) }

    fun nonce(prefix: ByteArray, index: Long): ByteArray {
        require(prefix.size == 8)
        return ByteBuffer.allocate(12).put(prefix).putInt(index.toInt()).array()
    }

    fun aad(name: ByteArray, last: Boolean): ByteArray = name + byteArrayOf(if (last) 1 else 0)

    fun encrypt(
        input: InputStream,
        output: OutputStream,
        size: Long,
        key: ByteArray,
        prefix: ByteArray,
        name: ByteArray,
        onProgress: (Long) -> Unit = {},
    ) {
        val secret = SecretKeySpec(key, "AES")
        val chunks = chunkCount(size)
        val buffer = ByteArray(CHUNK_SIZE)
        var done = 0L
        for (i in 0 until chunks) {
            val length = min(CHUNK_SIZE.toLong(), size - done).toInt()
            readFully(input, buffer, length)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secret, GCMParameterSpec(TAG_BITS, nonce(prefix, i)))
            cipher.updateAAD(aad(name, i == chunks - 1))
            output.write(cipher.doFinal(buffer, 0, length))
            done += length
            onProgress(done)
        }
        output.flush()
    }

    /** Reverse of [encrypt]; throws AEADBadTagException if anything was altered. */
    fun decrypt(
        input: InputStream,
        output: OutputStream,
        size: Long,
        key: ByteArray,
        prefix: ByteArray,
        name: ByteArray,
    ) {
        val secret = SecretKeySpec(key, "AES")
        val chunks = chunkCount(size)
        val buffer = ByteArray(CHUNK_SIZE + TAG_BYTES)
        var done = 0L
        for (i in 0 until chunks) {
            val plain = min(CHUNK_SIZE.toLong(), size - done).toInt()
            readFully(input, buffer, plain + TAG_BYTES)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(TAG_BITS, nonce(prefix, i)))
            cipher.updateAAD(aad(name, i == chunks - 1))
            output.write(cipher.doFinal(buffer, 0, plain + TAG_BYTES))
            done += plain
        }
        output.flush()
    }

    private fun readFully(input: InputStream, buffer: ByteArray, length: Int) {
        var read = 0
        while (read < length) {
            val n = input.read(buffer, read, length - read)
            if (n < 0) throw EOFException("Stream ended early")
            read += n
        }
    }
}
