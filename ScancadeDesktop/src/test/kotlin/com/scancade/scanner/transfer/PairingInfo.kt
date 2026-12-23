package com.scancade.scanner.transfer

import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

/**
 * What the desktop app puts in its QR code (see docs/TRANSFER_PROTOCOL.md):
 *
 * {"app":"scancade","v":1,"name":"Office PC","hosts":["192.168.1.20"],"port":53317,
 *  "token":"<random>","key":"<base64url 32-byte AES key>"}
 */
data class PairingInfo(
    val name: String,
    val hosts: List<String>,
    val port: Int,
    val token: String,
    /** Base64url (no padding) AES-256 key. It never leaves the QR code / this phone. */
    val keyB64: String,
    /** Set when the desktop said it remembers this phone, so the QR can be skipped next time. */
    val trusted: Boolean = false,
) {
    val key: ByteArray get() = Base64.getUrlDecoder().decode(keyB64)

    fun toJson(): String = JSONObject()
        .put("app", APP)
        .put("v", VERSION)
        .put("name", name)
        .put("hosts", JSONArray(hosts))
        .put("port", port)
        .put("token", token)
        .put("key", keyB64)
        .put("trusted", trusted)
        .toString()

    companion object {
        const val APP = "scancade"
        const val VERSION = 1

        /** Parses a scanned QR payload; returns null if it is not a Scancade pairing code. */
        fun fromJson(raw: String?): PairingInfo? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val json = JSONObject(raw)
                require(json.optString("app") == APP) { "Not a Scancade QR code" }
                require(json.optInt("v", 0) == VERSION) { "Unsupported version" }
                val hostsJson = json.getJSONArray("hosts")
                val hosts = (0 until hostsJson.length()).map { hostsJson.getString(it) }.filter { it.isNotBlank() }
                val keyB64 = json.getString("key")
                require(Base64.getUrlDecoder().decode(keyB64).size == 32) { "Key must be 32 bytes" }
                require(hosts.isNotEmpty())
                PairingInfo(
                    name = json.optString("name", "Computer"),
                    hosts = hosts,
                    port = json.getInt("port"),
                    token = json.getString("token"),
                    keyB64 = keyB64,
                    trusted = json.optBoolean("trusted", false),
                )
            }.getOrNull()
        }
    }
}
