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
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.PublicKey
import javax.net.ssl.SSLException

/** What Scancade knows about newer versions of itself. */
sealed interface UpdateState {
    /** It hasn't looked yet. */
    data object Unknown : UpdateState
    data object Looking : UpdateState
    /** This is the newest version. */
    data object UpToDate : UpdateState
    /** [news]: what is new since the version that is here. Empty if that isn't known. */
    data class Available(val version: String, val news: List<News> = emptyList()) : UpdateState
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
    /** What came with it about its news, written like whats-new.txt. */
    var news: String?
    /** The version whose news the user has seen, or that was the first one here. */
    var seen: String?
    /** Until then the notice about a newer version stays away. */
    var quietUntil: Long
}

/**
 * Finds out whether there is a newer Scancade than this one, [current]. It only reads a small public file on
 * GitHub, the same for everybody: nothing about the user, the device or the scans is sent. UpdateDownload gets the
 * new version, once the user wants it.
 *
 * This file is the same in the phone app and the desktop app; [app] says which of the two is asking.
 */
class Updates(
    private val app: String,
    private val current: String,
    private val notes: UpdateNotes,
    private val now: () -> Long = System::currentTimeMillis,
    private val read: () -> String = ::fetchNewest,
    /** Only news that this key vouches for are shown. */
    private val key: () -> PublicKey = UpdateDownload::releaseKey,
    /** Reads the whats-new.txt that this version came with. */
    private val ownNews: () -> String = { "" },
) {
    private val busy = Mutex()

    private val _state = MutableStateFlow(remembered())
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _automatic = MutableStateFlow(notes.automatic)
    val automatic: StateFlow<Boolean> = _automatic.asStateFlow()

    private val _notice = MutableStateFlow(noticeNow())
    /** The newer version to tell the user about without being asked, or null for none. */
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _sinceLastTime = MutableStateFlow(notSeenYet())
    /** The news to show without being asked, once after each update. Empty for none. */
    val sinceLastTime: StateFlow<List<News>> = _sinceLastTime.asStateFlow()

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
            val (newest, news) = withContext(Dispatchers.IO) { read().let { versionIn(it) to newsIn(it) } }
            notes.newest = newest
            notes.news = news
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

    /** The user has read [sinceLastTime]. */
    fun newsSeen() {
        notes.seen = current
        _sinceLastTime.value = emptyList()
    }

    /** For somebody who asks what is new: in the newer version if there is one, otherwise in this one and those before. */
    fun news(): List<News> = when (val known = _state.value) {
        is UpdateState.Available -> known.news
        else -> own()
    }

    private fun own(): List<News> = try {
        News.read(ownNews())
    } catch (e: IOException) {
        emptyList()
    }

    private fun notSeenYet(): List<News> {
        val seen = notes.seen
        if (seen == current) return emptyList()
        val news = when {
            seen != null -> own().filter { isNewer(it.version, seen) }
            // Versions before 0.16.1 and 0.11.1 didn't remember this. But if one has been here, it has looked for updates.
            notes.lookedAt > 0 -> own().filter { it.version == current }
            else -> emptyList()
        }
        if (news.isEmpty()) notes.seen = current
        return news
    }

    private fun remembered(): UpdateState {
        val newest = notes.newest ?: return UpdateState.Unknown
        if (!isNewer(newest, current)) return UpdateState.UpToDate
        return UpdateState.Available(newest, News.read(notes.news.orEmpty()).filter { isNewer(it.version, current) && !isNewer(it.version, newest) })
    }

    private fun noticeNow(): String? =
        (_state.value as? UpdateState.Available)?.version?.takeIf { notes.automatic && notes.quietUntil - now() !in 1..QUIET_DAYS * DAY }

    private fun versionIn(answer: String): String {
        val version = try {
            JSONObject(answer).getString(app)
        } catch (e: JSONException) {
            throw IOException("The answer could not be understood.", e)
        } catch (e: StackOverflowError) {
            // Thousands of brackets in each other.
            throw IOException("The answer could not be understood.", e)
        }
        if (!isVersion(version)) throw IOException("The answer could not be understood.")
        return version
    }

    /** The update can do without its news, so nothing that is wrong with them matters. */
    private fun newsIn(answer: String): String? = try {
        UpdateDownload.signed(answer, key()).getJSONObject("news").getString(app)
    } catch (e: Exception) {
        null
    } catch (e: StackOverflowError) {
        null
    }

    private fun reason(e: Exception): String =
        connectionProblem(e) ?: "The newest version couldn't be found out. ${e.message ?: e.javaClass.simpleName}"

    companion object {
        /** What is wrong with the connection, in words for the user; null if it is something else. */
        fun connectionProblem(e: Exception): String? = when (e) {
            is UnknownHostException -> "There is no internet connection."
            is SocketTimeoutException -> "GitHub didn't answer in time. Try again later."
            is SSLException -> "A secure connection to GitHub wasn't possible. If this Wi-Fi asks you to sign in, do that first. The date and time must also be right."
            is SocketException -> "The connection to GitHub didn't work. Check your internet connection and try again."
            else -> null
        }

        /** The newest release: what changed, and every file. */
        const val NEWS = "https://github.com/Peripazine/Scancade/releases/latest"

        /** The address of a [file] of the newest release, for one that has the same name in every release. */
        fun download(file: String) = "$NEWS/download/$file"

        /** What [file] is called in a release: Scancade-Android.apk of 0.41.0 is Scancade-Android-0.41.0.apk. */
        fun named(file: String, version: String) = file.substringBeforeLast('.') + "-$version." + file.substringAfterLast('.')

        /** The address of a [file] of one release, by its [tag]: that never turns into another version meanwhile. */
        fun address(tag: String, file: String): String {
            require(tag.startsWith("v") && isVersion(tag.drop(1)))
            return "https://github.com/Peripazine/Scancade/releases/download/$tag/$file"
        }

        fun isVersion(text: String) = VERSION.matches(text)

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

        /** latest.json lies beside the downloads of each release: {"android": "0.12.0", "desktop": "0.7.0", …} */
        fun fetchNewest(): String = fetch(download("latest.json"))

        /** Asks for [address] without waiting forever. Whoever reads the answer also closes it. */
        fun open(address: String, patienceMs: Int = PATIENCE_MS): HttpURLConnection {
            val connection = URL(address).openConnection() as HttpURLConnection
            connection.connectTimeout = patienceMs
            connection.readTimeout = patienceMs
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", "Scancade")
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                connection.disconnect()
                throw IOException("GitHub answered with error $code.")
            }
            return connection
        }

        internal fun fetch(address: String, patienceMs: Int = PATIENCE_MS): String {
            val connection = open(address, patienceMs)
            try {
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
