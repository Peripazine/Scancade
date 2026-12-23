package com.scancade.scanner.transfer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.crypto.AEADBadTagException
import kotlin.random.Random

class TransferCryptoTest {

    private val key = TransferCrypto.newKey()
    private val name = "Receipt - Golden Bakery.pdf".toByteArray()

    private fun encrypt(data: ByteArray, prefix: ByteArray, fileName: ByteArray = name): ByteArray {
        val out = ByteArrayOutputStream()
        TransferCrypto.encrypt(ByteArrayInputStream(data), out, data.size.toLong(), key, prefix, fileName)
        return out.toByteArray()
    }

    private fun decrypt(body: ByteArray, size: Int, prefix: ByteArray, fileName: ByteArray = name): ByteArray {
        val out = ByteArrayOutputStream()
        TransferCrypto.decrypt(ByteArrayInputStream(body), out, size.toLong(), key, prefix, fileName)
        return out.toByteArray()
    }

    @Test
    fun roundTripsAllSizes() {
        val chunk = TransferCrypto.CHUNK_SIZE
        for (size in listOf(0, 1, 1000, chunk - 1, chunk, chunk + 1, 2 * chunk + 17)) {
            val data = Random(size).nextBytes(size)
            val prefix = TransferCrypto.newNoncePrefix()
            val body = encrypt(data, prefix)
            assertEquals("length for $size", TransferCrypto.encryptedLength(size.toLong()), body.size.toLong())
            assertArrayEquals("data for $size", data, decrypt(body, size, prefix))
        }
    }

    @Test(expected = AEADBadTagException::class)
    fun detectsTampering() {
        val data = ByteArray(5000) { it.toByte() }
        val prefix = TransferCrypto.newNoncePrefix()
        val body = encrypt(data, prefix)
        body[42] = (body[42].toInt() xor 1).toByte()
        decrypt(body, data.size, prefix)
    }

    @Test(expected = AEADBadTagException::class)
    fun bindsTheFileName() {
        val data = ByteArray(100)
        val prefix = TransferCrypto.newNoncePrefix()
        val body = encrypt(data, prefix)
        decrypt(body, data.size, prefix, fileName = "other.pdf".toByteArray())
    }

    @Test(expected = AEADBadTagException::class)
    fun detectsTruncation() {
        val chunk = TransferCrypto.CHUNK_SIZE
        val data = ByteArray(2 * chunk)
        val prefix = TransferCrypto.newNoncePrefix()
        val body = encrypt(data, prefix)
        // Keep only the first chunk and claim the file was one chunk long:
        // that chunk was not sealed as "last", so it must fail.
        val firstChunk = body.copyOfRange(0, chunk + TransferCrypto.TAG_BYTES)
        decrypt(firstChunk, chunk, prefix)
    }
}
