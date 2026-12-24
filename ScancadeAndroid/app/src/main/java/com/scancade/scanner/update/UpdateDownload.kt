package com.scancade.scanner.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.net.UnknownHostException
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.SignatureException
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import kotlin.coroutines.coroutineContext

/** How far getting the new version is. */
sealed interface DownloadState {
    data object Idle : DownloadState
    /** [total] is 0 until it is known. */
    data class Working(val done: Long, val total: Long) : DownloadState {
        val progress: Float? get() = if (total <= 0) null else (done.toFloat() / total).coerceIn(0f, 1f)
    }
    /** Downloaded and checked. */
    data class Ready(val version: String) : DownloadState
    /** [byHand]: getting it with the browser instead may help. */
    data class Failed(val reason: String, val byHand: Boolean) : DownloadState
}

/**
 * Downloads the newest Scancade into [folder] and makes sure that it is the real one. Nothing happens until the
 * user asks for it, and installing is left to the app.
 *
 * latest.json says how large each file of a release is and what its SHA-256 is, signed with the same key as the
 * phone app (ScancadeAndroid/tools/SignRelease.java). So a file that arrived damaged, or that somebody else put
 * there, is never installed, and neither is an older version. This file is the same in both apps.
 */
class UpdateDownload(
    /** "android" or "desktop". */
    private val app: String,
    /** The file of the release that this app wants, without the version in its name. */
    private val file: String,
    private val current: String,
    private val folder: File,
    private val scope: CoroutineScope,
    private val read: () -> String = Updates::fetchNewest,
    private val open: (String) -> InputStream = { Updates.open(it).inputStream },
    private val key: () -> PublicKey = ::releaseKey,
) {
    private class Release(val version: String, val address: String, val size: Long, val sha256: String)

    /** Why it can't go on, in words for the user. */
    private class Problem(message: String, val byHand: Boolean = true) : IOException(message)

    private val _state = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val state: StateFlow<DownloadState> = _state.asStateFlow()

    // Guarded by this: a download that was cancelled may still be finishing its last bytes, and has no say any more.
    private var run = 0
    private var job: Job? = null
    private var release: Release? = null
    private var untouched = false

    @Synchronized
    fun start() {
        if (_state.value is DownloadState.Working) return
        val mine = ++run
        val before = job
        untouched = false
        _state.value = DownloadState.Working(0, 0)
        job = scope.launch(Dispatchers.IO) {
            before?.cancelAndJoin()
            try {
                val found = get { done, total -> show(mine, DownloadState.Working(done, total)) }
                show(mine, DownloadState.Ready(found.version), found)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                show(mine, failed(e))
            }
        }
    }

    @Synchronized
    fun cancel() {
        run++
        job?.cancel()
        _state.value = DownloadState.Idle
    }

    @Synchronized
    private fun show(mine: Int, state: DownloadState, found: Release? = null) {
        if (mine != run) return
        release = found
        untouched = found != null
        _state.value = state
    }

    /** True once for each finished download: then the app goes on to install it without being asked again. */
    @Synchronized
    fun takeUntouched(): Boolean = untouched.also { untouched = false }

    /** For when the finished download can't be installed from here. */
    @Synchronized
    fun couldNotInstall(reason: String) {
        run++
        untouched = false
        _state.value = DownloadState.Failed(reason, byHand = true)
    }

    /** The downloaded file, looked at once more just before it is installed. Null if something happened to it. */
    suspend fun checked(): File? {
        val (mine, found) = synchronized(this) { run to (release ?: return null) }
        val ready = place(found)
        if (withContext(Dispatchers.IO) { isWhole(ready, found) }) return ready
        show(mine, DownloadState.Failed("The downloaded file is gone or was changed. Try again.", byHand = true))
        return null
    }

    /**
     * Clears away what is no longer needed: updates that were installed, and downloads that were cut short. A newer
     * version stays, because Android may close the app while it asks the user about it. False if a file is still in use.
     */
    @Synchronized
    fun tidy(): Boolean {
        if (_state.value is DownloadState.Working) return true
        val old = folder.listFiles().orEmpty().filter { !(it.name.endsWith("-$file") && Updates.isNewer(it.name.removeSuffix("-$file"), current)) }
        return old.map { it.delete() }.all { it }
    }

    private fun place(release: Release) = File(folder, "${release.version}-$file")

    private suspend fun get(progress: (Long, Long) -> Unit): Release {
        val found = releaseIn(read())
        if (!Updates.isNewer(found.version, current)) throw Problem("You have the newest version already.", byHand = false)
        val ready = place(found)
        if (isWhole(ready, found)) return found

        if (!folder.isDirectory && !folder.mkdirs()) throw Problem("The update couldn't be saved.")
        folder.listFiles()?.forEach { it.delete() }
        if (folder.usableSpace < found.size + ROOM_TO_INSTALL) {
            throw Problem("There isn't enough free space. The update needs about ${megabytes(found.size + ROOM_TO_INSTALL)} MB.", byHand = false)
        }
        val part = File(folder, ready.name + ".part")
        try {
            progress(0, found.size)
            val hash = MessageDigest.getInstance("SHA-256")
            var done = 0L
            open(found.address).use { input ->
                part.outputStream().use { output ->
                    val bytes = ByteArray(64 * 1024)
                    var shown = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(bytes)
                        if (n < 0) break
                        done += n
                        if (done > found.size) throw notReal()
                        output.write(bytes, 0, n)
                        hash.update(bytes, 0, n)
                        if (done - shown >= found.size / 100) {
                            shown = done
                            progress(done, found.size)
                        }
                    }
                }
            }
            if (done < found.size) throw Problem("The connection was lost. Try again.")
            if (hash.digest().hex() != found.sha256) throw notReal()
            if (!part.renameTo(ready)) throw Problem("The update couldn't be saved.")
            return found
        } finally {
            part.delete()
        }
    }

    private fun releaseIn(answer: String): Release {
        try {
            val signed = signed(answer, key())
            val version = signed.getString(app).also { require(Updates.isVersion(it)) }
            val tag = signed.getString("release")
            val files = signed.getJSONObject("files")
            // Versions before 0.41.0 and 0.31.0 know only the plain names, which releases have as well.
            val name = Updates.named(file, version).takeIf { files.has(it) } ?: file
            val about = files.getJSONObject(name)
            return Release(version, Updates.address(tag, name), about.getLong("size"), about.getString("sha256"))
        } catch (e: JSONException) {
            throw notReal()
        } catch (e: StackOverflowError) {
            // Thousands of brackets in each other.
            throw notReal()
        } catch (e: GeneralSecurityException) {
            throw notReal()
        } catch (e: IllegalArgumentException) {
            throw notReal()
        }
    }

    private fun notReal() = Problem("The update couldn't be confirmed as the real Scancade, so it won't be installed. Try again later.", byHand = false)

    private fun failed(e: Exception): DownloadState.Failed = when (e) {
        is Problem -> DownloadState.Failed(e.message!!, e.byHand)
        is UnknownHostException -> DownloadState.Failed(Updates.connectionProblem(e)!!, byHand = false)
        else -> DownloadState.Failed(Updates.connectionProblem(e) ?: "The download didn't work (${e.message ?: e.javaClass.simpleName}). Try again.", byHand = true)
    }

    private fun isWhole(file: File, release: Release): Boolean = try {
        file.length() == release.size && FileInputStream(file).use { input ->
            val hash = MessageDigest.getInstance("SHA-256")
            val bytes = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(bytes)
                if (n < 0) break
                hash.update(bytes, 0, n)
            }
            hash.digest().hex() == release.sha256
        }
    } catch (e: IOException) {
        false
    }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    companion object {
        /** Unpacked, an update takes more room than its download. */
        private const val ROOM_TO_INSTALL = 100L * 1024 * 1024

        /** The part of latest.json that is signed with [key]. Anything else is an error of one kind or another. */
        internal fun signed(answer: String, key: PublicKey): JSONObject {
            val all = JSONObject(answer)
            val text = all.getString("signed")
            val real = Signature.getInstance("SHA256withRSA").run {
                initVerify(key)
                update(text.toByteArray())
                verify(Base64.getDecoder().decode(all.getString("signature")))
            }
            if (!real) throw SignatureException("The signature is not from the release key.")
            return JSONObject(text)
        }

        fun megabytes(bytes: Long): Long = (bytes + 1024 * 1024 - 1) / (1024 * 1024)

        /** The public half of the key that signs the releases. It can only check a signature, not make one. */
        fun releaseKey(): PublicKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(RELEASE_KEY)))

        private const val RELEASE_KEY =
            "MIICIjANBgkqhkiG9w0BAQEFAAOCAg8AMIICCgKCAgEA7C2fLV1rYrUsjXuBg8bBlbPbdgytUJ4DyxNQ5ast5tquXdIXQd51Mkb2" +
            "QB5mdUg0o+bu+Pd7m3l5MaVeLX6hfc9dytZBiU/C8GXG0W/o2oQo4HcJPxHzHF9Kf+OhlpQvE67FqhHkXwTekLmadZHZ8OiO2keb" +
            "LnxWUEfeyDbhiuanmJRxkAV2/mpDAeRosyo4DclxkVYJsvCJa5nKUcfOUFxKWRRH+ltFx35S6hfDeBLXKyxToPbjuXKpz2X6Q0d8" +
            "Ed3K+RJveG9wYsSvOeHFkbkXXc91VGT1wWX/eImuIgVqxvNrMXk9hhj9cB24jVu2CNGdA0wxtQIZwADYDXeUSBLq+NAGzFlnIvH7" +
            "qP4/OkB4DMTmNxviJVLK4Ss+DPPtX+kMqkczCD2Egve61Vxy8XU+R4wwsB7zTLWxiUe/oIIt21fq8vqVWU1WI4WggzzR0ldI28Cv" +
            "wsRHWb57eej0lc7jv8TE7KHGtab8xP1Z7bHSkQfaBYHza0ePBFBPUK/PrvqUryXH5wjE1kfWHo1zAqf1QMU5vInAENHsQtF7cHO9" +
            "v0eNfqarC2IvyIszIlEOtOISLKNysRZf5cSt6K0BykIxxN0jaGfI7GVwJG4ZgCWB1HxA1sdQo9QNWXHr3qAaOjvrITue8ufHP4Yk" +
            "zLufi1Rph1g4ZVD05Brvg7VjIAUCAwEAAQ=="
    }
}
