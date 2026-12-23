package com.scancade.scanner.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/** What Scancade knows about newer versions of itself. */
sealed interface UpdateState {
    /** It hasn't looked yet. */
    data object Unknown : UpdateState
    data object Looking : UpdateState
    /** This is the newest version. */
    data object UpToDate : UpdateState
    data class Available(val version: String) : UpdateState
    /** The user asked, and it couldn't be found out. */
    data class Failed(val reason: String) : UpdateState
}

/** What is remembered between two starts. */
interface UpdateNotes {
    /** Look once a day without being asked. */
    var automatic: Boolean
    /** When the newest version was last found out, and which it was. */
    var lookedAt: Long
    var newest: String?
    /** Until then the notice about a newer version stays away. */
    var quietUntil: Long
}

/**
 * Finds out whether there is a newer Scancade than this one, [current]. It only reads a small public file on
 * GitHub, the same for everybody: nothing about the user, the device or the scans is sent. Installing the update
 * is left to the user: Scancade only opens the download in the browser.
 *
 * This file is the same in the phone app and the desktop app; [app] says which of the two is asking.
 */
class Updates(
    private val app: String,
    private val current: String,
    private val notes: UpdateNotes,
    private val now: () -> Long = System::currentTimeMillis,
    private val read: () -> String = ::fetchNewest,
) {
    private val busy = Mutex()

    private val _state = MutableStateFlow(remembered())
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _automatic = MutableStateFlow(notes.automatic)
    val automatic: StateFlow<Boolean> = _automatic.asStateFlow()

    private val _notice = MutableStateFlow(noticeNow())
    /** The newer version to tell the user about without being asked, or null for none. */
    val notice: StateFlow<String?> = _notice.asStateFlow()

    /** Looks if that is allowed and the last time was a day ago. Not being able to is no reason to disturb anyone. */
    suspend fun lookIfDue() {
        // A clock that was set back must not stop it for good.
        if (notes.automatic && now() - notes.lookedAt !in 0 until DAY) look(asked = false)
        _notice.value = noticeNow()
    }

    /** Looks because the user wants to know, so the answer may also be that it didn't work. */
    suspend fun look() = look(asked = true)

    private suspend fun look(asked: Boolean) {
        if (asked) {
            // A second click changes nothing, but the daily look may be under way unseen: its turn first.
            if (_state.value == UpdateState.Looking) return
            busy.lock()
        } else if (!busy.tryLock()) {
            return
        }
        val before = _state.value
        try {
            if (asked) _state.value = UpdateState.Looking
            val newest = withContext(Dispatchers.IO) { versionIn(read()) }
            notes.newest = newest
            notes.lookedAt = now()
            // Somebody who asks wants to see it.
            if (asked) notes.quietUntil = 0
            _state.value = remembered()
            _notice.value = noticeNow()
        } catch (e: CancellationException) {
            _state.value = before
            throw e
        } catch (e: Exception) {
            _state.value = if (asked) UpdateState.Failed(reason(e)) else before
        } finally {
            busy.unlock()
        }
    }

    fun setAutomatic(on: Boolean) {
        notes.automatic = on
        _automatic.value = on
        _notice.value = noticeNow()
    }

    /** Puts the notice away for a few days. */
    fun later() {
        notes.quietUntil = now() + QUIET_DAYS * DAY
        _notice.value = null
    }

    private fun remembered(): UpdateState {
        val newest = notes.newest ?: return UpdateState.Unknown
        return if (isNewer(newest, current)) UpdateState.Available(newest) else UpdateState.UpToDate
    }

    private fun noticeNow(): String? =
        (_state.value as? UpdateState.Available)?.version?.takeIf { notes.automatic && notes.quietUntil - now() !in 1..QUIET_DAYS * DAY }

    private fun versionIn(answer: String): String {
        val version = try {
            JSONObject(answer).getString(app)
        } catch (e: JSONException) {
            throw IOException("The answer could not be understood.", e)
        }
        if (!VERSION.matches(version)) throw IOException("The answer could not be understood.")
        return version
    }

    private fun reason(e: Exception): String = when (e) {
        is UnknownHostException -> "There is no internet connection."
        is SocketTimeoutException -> "GitHub didn't answer in time. Try again later."
        else -> "The newest version couldn't be found out. ${e.message ?: e.javaClass.simpleName}"
    }

    companion object {
        /** The newest release: what changed, and every file. */
        const val NEWS = "https://github.com/Peripazine/Scancade/releases/latest"

        /** The address of a [file] of the newest release. The names never change. */
        fun download(file: String) = "$NEWS/download/$file"

        /** Whether [version] comes after [other]; 0.10.0 comes after 0.9.2. */
        fun isNewer(version: String, other: String): Boolean {
            val (a, b) = listOf(version, other).map { it.split('.').map { part -> part.toIntOrNull() ?: 0 } }
            for (i in 0 until maxOf(a.size, b.size)) {
                val difference = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
                if (difference != 0) return difference > 0
            }
            return false
        }

        private const val DAY = 24 * 60 * 60 * 1000L
        private const val QUIET_DAYS = 3
        private val VERSION = Regex("""\d{1,5}(\.\d{1,5}){1,3}""")
        private const val PATIENCE_MS = 10_000
        private const val MOST_BYTES = 64 * 1024

        /** latest.json lies beside the downloads of each release: {"android": "0.12.0", "desktop": "0.7.0"} */
        fun fetchNewest(): String = fetch(download("latest.json"))

        internal fun fetch(address: String): String {
            val connection = URL(address).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = PATIENCE_MS
                connection.readTimeout = PATIENCE_MS
                connection.useCaches = false
                connection.setRequestProperty("User-Agent", "Scancade")
                val code = connection.responseCode
                if (code != HttpURLConnection.HTTP_OK) throw IOException("GitHub answered with error $code.")
                val answer = ByteArrayOutputStream()
                connection.inputStream.use { input ->
                    val part = ByteArray(4096)
                    while (true) {
                        val n = input.read(part)
                        if (n < 0) break
                        answer.write(part, 0, n)
                        if (answer.size() > MOST_BYTES) throw IOException("The answer was too long.")
                    }
                }
                return answer.toString("UTF-8")
            } finally {
                connection.disconnect()
            }
        }
    }
}
