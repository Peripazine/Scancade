package com.scancade.scanner.update

import org.json.JSONObject
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.Base64

/** A made-up release, signed the way tools/SignRelease.java does it, with a key of the test's own. */
class TestRelease(
    val version: String,
    val file: String,
    val content: ByteArray,
    private val pair: KeyPair = keys,
    private val tag: String = "v$version",
    /** Written like whats-new.txt, the same for both apps. Null for a release from before there were any. */
    private val news: String? = null,
    private val sha256: String = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) },
    /** Releases have each file twice: with the version in its name, and without it for older versions of the app. */
    private val names: List<String> = listOf(Updates.named(file, version), file),
) {
    val text: String = JSONObject()
        .put("release", tag).put("android", version).put("desktop", version)
        .put("files", JSONObject().apply { names.forEach { put(it, JSONObject().put("size", content.size).put("sha256", sha256)) } })
        .apply { if (news != null) put("news", JSONObject().put("android", news).put("desktop", news)) }
        .toString()

    fun answer(signed: String = text): String = JSONObject()
        .put("android", version).put("desktop", version)
        .put("signed", signed)
        .put("signature", Signature.getInstance("SHA256withRSA").run {
            initSign(pair.private)
            update(text.toByteArray())
            Base64.getEncoder().encodeToString(sign())
        })
        .toString()

    companion object {
        fun newKeys(): KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val keys: KeyPair by lazy(::newKeys)
    }
}
