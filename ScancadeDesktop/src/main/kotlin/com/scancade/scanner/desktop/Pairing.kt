package com.scancade.scanner.desktop

import com.scancade.scanner.transfer.TransferCrypto
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64

/**
 * The secret half of the QR code (protocol section 1): a token the phone sends with every request,
 * and the AES-256 key, which never travels over the network.
 */
class Pairing(val token: String, val key: ByteArray) {

    val keyText: String get() = b64(key)

    /** The QR code's text, as the phone's PairingInfo.fromJson reads it. */
    fun qrPayload(name: String, hosts: List<String>, port: Int): String = JSONObject()
        .put("app", "scancade")
        .put("v", 1)
        .put("name", name)
        .put("hosts", JSONArray(hosts))
        .put("port", port)
        .put("token", token)
        .put("key", keyText)
        .toString()

    companion object {
        private val random = SecureRandom()

        fun random(): Pairing = Pairing(b64(ByteArray(16).also(random::nextBytes)), TransferCrypto.newKey())

        /** A pairing saved by "Remember this phone", or null if it is missing or damaged. */
        fun restore(token: String?, key: String?): Pairing? {
            if (token == null || token.length < 22 || key == null) return null
            val bytes = runCatching { Base64.getUrlDecoder().decode(key) }.getOrNull() ?: return null
            return if (bytes.size == 32) Pairing(token, bytes) else null
        }

        private fun b64(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
