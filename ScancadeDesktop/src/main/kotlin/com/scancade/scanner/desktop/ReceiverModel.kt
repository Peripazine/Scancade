package com.scancade.scanner.desktop

import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.desktop.receive.FileNames
import com.scancade.scanner.desktop.receive.LocalNetwork
import com.scancade.scanner.desktop.receive.Problem
import com.scancade.scanner.desktop.receive.ReceiveListener
import com.scancade.scanner.desktop.receive.ReceiveServer
import com.scancade.scanner.desktop.receive.ReceivedFile
import com.scancade.scanner.desktop.receive.ServerConfig
import com.scancade.scanner.imaging.ImageProcessor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Executors

/** Whether the computer can be reached, and the QR code that says how. */
sealed interface Status {
    data object Starting : Status
    data class Ready(val payload: String, val hosts: List<String>, val port: Int) : Status
    data class Unavailable(val reason: String) : Status
}

/** What is happening with the phone right now. */
sealed interface Activity {
    data object Waiting : Activity
    data class Connected(val device: String) : Activity
    data class Receiving(val device: String, val number: Int, val name: String, val received: Long, val size: Long) : Activity {
        val progress: Float get() = if (size == 0L) 1f else (received.toFloat() / size).coerceIn(0f, 1f)
    }
    data class Done(val device: String, val files: List<ReceivedFile>) : Activity
    data class Failed(val reason: String) : Activity
}

/**
 * Runs the receiver and turns what the phone does into screen states. Server callbacks arrive on
 * network threads; everything here is safe to call from any thread.
 */
class ReceiverModel(
    private val store: SettingsStore,
    private val history: HistoryStore,
    private val scope: CoroutineScope,
    private val loopbackOnly: Boolean = false,
    private val addresses: () -> List<String> = { LocalNetwork.addresses() },
    /** After the last file, how long to wait for the phone's "done" before calling it finished. */
    private val quietMs: Long = 8_000,
    /** How long a phone may be connected without sending anything before it counts as gone. */
    private val helloMs: Long = 60_000,
    /** Where Delete sends a file: the Recycle Bin, except in tests. */
    private val recycle: (Path) -> Unit = Platform::moveToRecycleBin,
    /** How often to look for files that were deleted or moved away in Explorer. */
    private val checkMs: Long = 1_500,
    /** Finds out what kind of document these files are, which are its pages. Null if that can't be told now. */
    private val typeOf: ((List<Path>) -> DocCategory?)? = null,
) : ReceiveListener {

    private val _prefs = MutableStateFlow(store.load().prefs)
    val prefs: StateFlow<Prefs> = _prefs.asStateFlow()

    private val _status = MutableStateFlow<Status>(Status.Starting)
    val status: StateFlow<Status> = _status.asStateFlow()

    private val _activity = MutableStateFlow<Activity>(Activity.Waiting)
    val activity: StateFlow<Activity> = _activity.asStateFlow()

    private val _received = MutableStateFlow<List<ReceivedFile>>(emptyList())
    /** The history: every file received and still in its place, newest first, kept across restarts. */
    val received: StateFlow<List<ReceivedFile>> = _received.asStateFlow()
    /** The order the user gave the entries of the history, by their ids. */
    private val _ownOrder = MutableStateFlow<List<String>>(emptyList())
    val ownOrder: StateFlow<List<String>> = _ownOrder.asStateFlow()
    private val historyLock = Any()

    /** How many documents are still to be read, to find out what they are. */
    private val _toRead = MutableStateFlow(0)
    val toRead: StateFlow<Int> = _toRead.asStateFlow()

    /** Pages are being edited: that needs the computer more. */
    private val busy = MutableStateFlow(false)

    @Volatile private var pairing: Pairing = Pairing.random()
    @Volatile private var preferredPort = ReceiveServer.DEFAULT_PORT
    private val server = ReceiveServer(::config, this, loopbackOnly)

    private var batch = mutableListOf<ReceivedFile>()
    private var batchDevice = "Phone"
    private var batchId = newBatchId()
    private var quietJob: Job? = null
    private var watchJob: Job? = null
    private var historyJob: Job? = null
    private var typeJob: Job? = null

    /** Whatever else the computer does comes before this. */
    private val inTheBackground by lazy {
        Executors.newSingleThreadExecutor { job -> Thread(job, "scancade-types").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }.asCoroutineDispatcher()
    }

    val port: Int get() = server.port

    private fun config() = _prefs.value.let { ServerConfig(pairing.token, pairing.key, it.name, it.remember, it.folder) }

    fun start() {
        val saved = store.load()
        _prefs.value = saved.prefs
        if (saved.prefs.remember) {
            Pairing.restore(saved.token, saved.key)?.let { pairing = it }
            saved.port?.let { preferredPort = it }
        }
        synchronized(historyLock) {
            _received.value = history.load().map { withItsType(withItsScan(it, saved.prefs.folder)) }
            _ownOrder.value = history.loadOrder()
        }
        pruneGone()
        listen()
        persist()
        scope.launch(Dispatchers.IO) { FileNames.removeUnfinished(saved.prefs.folder) }
        watchJob?.cancel()
        // Wi-Fi can change while the window is open; keep the addresses in the QR code current.
        watchJob = scope.launch {
            while (isActive) {
                delay(5_000)
                refresh()
            }
        }
        historyJob?.cancel()
        // A file deleted or moved in Explorer leaves the history by itself.
        historyJob = scope.launch(Dispatchers.IO) {
            var from = 0
            while (isActive) {
                delay(checkMs)
                // A long history is gone through a part at a time.
                val all = _received.value
                if (from >= all.size) from = 0
                val part = all.subList(from, minOf(from + CHECK_AT_ONCE, all.size))
                from += part.size - prune(part)
            }
        }
        typeJob?.cancel()
        if (typeOf != null) typeJob = scope.launch(inTheBackground) { findTypes(typeOf) }
    }

    fun stop() {
        watchJob?.cancel()
        historyJob?.cancel()
        typeJob?.cancel()
        quietJob?.cancel()
        server.stop()
    }

    // ------------------------------------------------------------------ history

    /** Up to 0.30.1 nothing was kept about what came together. The pictures in a scan's own folder did. */
    private fun withItsScan(file: ReceivedFile, saveFolder: Path): ReceivedFile {
        val folder = file.path.parent
        return if (file.batch == null && folder?.parent == saveFolder) file.copy(batch = folder.toString()) else file
    }

    fun delete(file: ReceivedFile, onDeleted: () -> Unit = {}, onError: (String) -> Unit = {}) = delete(listOf(file), onDeleted, onError)

    /** Moves the files to the Recycle Bin and takes them off the list. Runs in the background. */
    fun delete(files: List<ReceivedFile>, onDeleted: () -> Unit = {}, onError: (String) -> Unit = {}) {
        scope.launch(Dispatchers.IO) {
            val problems = mutableListOf<String>()
            for (file in files) {
                try {
                    // One of several can have been deleted in Explorer while the question was open.
                    if (files.size == 1 || !isGone(file)) recycle(file.path)
                } catch (e: Exception) {
                    problems += "Windows couldn't delete \"${file.name}\" (${e.message ?: e.javaClass.simpleName})"
                    continue
                }
                removeIfEmpty(file.path.parent)
                changeHistory { list -> list.filterNot { it.id == file.id } }
            }
            when (problems.size) {
                0 -> onDeleted()
                1 -> onError("${problems[0]}. If it's open in another program, close it and try again.")
                else -> onError("${problems[0]}, nor ${problems.size - 1} more. If they're open in another program, close it and try again.")
            }
        }
    }

    /** The folder of a scan's pictures goes with the last of them. One with anything left in it stays. */
    private fun removeIfEmpty(folder: Path?) {
        if (folder?.parent == _prefs.value.folder) runCatching { Files.delete(folder) }
    }

    /** Files made on this computer (edited or imported pages) join the history like received ones, in their order. */
    fun addSaved(paths: List<Path>, device: String = THIS_COMPUTER, type: DocCategory? = null) {
        val now = Instant.now()
        val together = if (paths.size > 1) newBatchId() else null
        val files = paths.map { path ->
            val mime = FileNames.kindOf(path.fileName.toString()) ?: "application/octet-stream"
            ReceivedFile(path.fileName.toString(), path, runCatching { Files.size(path) }.getOrDefault(0L), mime, device, now, together, type).let(::withItsType)
        }
        changeHistory { files + it }
    }

    /** Takes files off the list; the files themselves stay where they are. */
    fun forget(files: List<ReceivedFile>) = files.mapTo(HashSet()) { it.id }.let { those -> changeHistory { list -> list.filterNot { it.id in those } } }

    /** The user says what these files are. */
    fun setType(files: List<ReceivedFile>, type: DocCategory) = files.mapTo(HashSet()) { it.id }.let { those ->
        changeHistory { list -> list.map { if (it.id in those) it.copy(type = type) else it } }
    }

    /** What a scan is stands in the name that the phone gave it. */
    private fun withItsType(file: ReceivedFile): ReceivedFile = if (file.type != null) file else file.copy(type = DocumentTypes.fromName(file.name))

    /** While pages are being edited, no others are read to find out what they are. */
    fun setBusy(on: Boolean) {
        busy.value = on
    }

    /**
     * Finds out what the files are that nobody has said it of, such as those of phones up to 0.42: one after another,
     * the newest first, and only while the computer isn't needed for something else.
     */
    private suspend fun findTypes(typeOf: (List<Path>) -> DocCategory?) {
        val tried = HashSet<String>()
        // Written down a few at a time: each time, the whole History is saved.
        val found = HashMap<String, DocCategory>()
        var hasRead = false
        var keptAt = System.nanoTime()
        // Not in this slow thread: the window may be waiting for the History, too.
        suspend fun keep() = withContext(Dispatchers.IO) {
            keptAt = System.nanoTime()
            // Only where the user hasn't said it meanwhile.
            changeHistory { list -> list.map { if (it.type == null) it.copy(type = found[it.id]) else it } }
            found.clear()
        }
        fun documents(files: List<ReceivedFile>): List<Map.Entry<String, List<ReceivedFile>>> {
            val folder = _prefs.value.folder
            return if (files.none { it.type == null }) emptyList()
            else files.groupBy { DocumentTypes.documentOf(it, folder) }.entries.filter { (id, pages) ->
                // A page that comes after its document was read is the same as the others.
                pages.any { it.type == null && it.id !in found } && (id !in tried || pages.any { it.type != null || it.id in found })
            }
        }
        while (true) {
            var left = documents(_received.value)
            _toRead.value = left.size
            if (left.isEmpty()) {
                keep()
                if (hasRead) {
                    hasRead = false
                    if (!busy.value) ImageProcessor.forget()
                    Memory.freeSoon(deep = true)
                }
                _received.first { documents(it).isNotEmpty() }
            }
            combine(busy, _activity) { editing, now -> editing || now is Activity.Receiving }.first { !it }
            left = documents(_received.value)
            _toRead.value = left.size
            val (id, pages) = left.firstOrNull() ?: continue
            tried += id
            val start = System.nanoTime()
            val type = pages.firstNotNullOfOrNull { it.type ?: found[it.id] } ?: try {
                hasRead = true
                typeOf(pages.sortedBy { it.receivedAt }.map { it.path })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                null // Too little memory, say. It is tried again when Scancade starts the next time.
            }
            if (type != null) pages.forEach { found[it.id] = type }
            if (System.nanoTime() - keptAt > KEEP_AFTER_NS) keep()
            // It rests as long as it has worked.
            delay((System.nanoTime() - start) / 1_000_000)
        }
    }

    /** Empties the list; the files themselves stay where they are. */
    fun clearHistory() = changeHistory { emptyList() }

    /** Takes files that were deleted or moved away (in Explorer, say) off the list. Returns how many. */
    fun pruneGone(): Int = prune(_received.value)

    private fun prune(files: List<ReceivedFile>): Int {
        val gone = files.filter(::isGone).toSet()
        if (gone.isNotEmpty()) changeHistory { list -> list.filterNot { it in gone } }
        return gone.size
    }

    /**
     * Gone means the file's drive is there but the file isn't. A file on an unplugged USB stick or a
     * network drive that is offline stays listed (as not found) until the drive is back.
     */
    private fun isGone(file: ReceivedFile): Boolean {
        val root = file.path.root ?: return false
        return !Files.exists(file.path) && Files.exists(root)
    }

    private fun changeHistory(change: (List<ReceivedFile>) -> List<ReceivedFile>) {
        synchronized(historyLock) {
            val before = _received.value
            val after = change(before).take(HistoryStore.LIMIT)
            if (after == before) return
            _received.value = after
            val left = after.mapTo(HashSet()) { it.entryId }
            _ownOrder.update { order -> order.filter { it in left } }
            history.save(after, _ownOrder.value)
        }
    }

    /** Remembers the order the user gave the entries. */
    fun arrange(ids: List<String>) = synchronized(historyLock) {
        _ownOrder.value = ids
        history.save(_received.value, ids)
    }

    /** "Try again" after the receiver could not start. */
    fun retry() {
        if (server.isRunning) refresh() else listen()
    }

    private fun listen() {
        _status.value = Status.Starting
        try {
            preferredPort = server.start(preferredPort)
            refresh()
        } catch (e: Exception) {
            _status.value = Status.Unavailable(
                "Scancade couldn't start listening for your phone (${e.message ?: e.javaClass.simpleName}). " +
                    "Close any other copy of Scancade, then try again.",
            )
        }
    }

    /** Rebuilds the QR code from the current addresses, name and code. */
    fun refresh() {
        if (!server.isRunning) return
        val hosts = if (loopbackOnly) listOf("127.0.0.1") else addresses()
        _status.value = if (hosts.isEmpty()) {
            Status.Unavailable(
                "This computer isn't connected to a network. Connect it to the same Wi-Fi as your phone; " +
                    "the code appears here as soon as it is connected.",
            )
        } else {
            Status.Ready(pairing.qrPayload(_prefs.value.name, hosts, server.port), hosts, server.port)
        }
    }

    /** A fresh token and key: any phone that saw the old code can no longer send. */
    fun newCode() {
        pairing = Pairing.random()
        persist()
        refresh()
        _activity.value = Activity.Waiting
    }

    fun setRemember(on: Boolean) {
        _prefs.update { it.copy(remember = on) }
        // Turning it off must lock out a phone that remembered this computer.
        if (!on) pairing = Pairing.random()
        persist()
        refresh()
    }

    fun setName(name: String) {
        val clean = name.filter { it >= ' ' }.take(40)
        if (clean.isBlank()) return
        _prefs.update { it.copy(name = clean) }
        persist()
        refresh()
    }

    fun setFolder(folder: Path) {
        _prefs.update { it.copy(folder = folder) }
        persist()
    }

    /** Remembers what was chosen on one of the screens. */
    fun remember(change: (Prefs) -> Prefs) {
        if (change(_prefs.value) == _prefs.value) return
        _prefs.update(change)
        persist()
    }

    /** Back to waiting after a finished or failed send. */
    fun dismiss() {
        _activity.update { if (it is Activity.Done || it is Activity.Failed) Activity.Waiting else it }
    }

    private fun persist() {
        store.save(_prefs.value, pairing, server.port.takeIf { it > 0 } ?: preferredPort)
    }

    // ------------------------------------------------------------------ from the server

    @Synchronized
    override fun onHello(device: String) {
        quietJob?.cancel()
        newBatch()
        batchDevice = device
        _activity.value = Activity.Connected(device)
        quietJob = scope.launch {
            delay(helloMs)
            synchronized(this@ReceiverModel) { if (isActive) _activity.update { if (it is Activity.Connected) Activity.Waiting else it } }
        }
    }

    @Synchronized
    override fun onFileStarted(device: String, name: String, size: Long) {
        quietJob?.cancel()
        // A phone that paired earlier may send without saying hello again.
        if (_activity.value is Activity.Done || _activity.value is Activity.Failed || _activity.value == Activity.Waiting) {
            newBatch()
        }
        batchDevice = device
        _activity.value = Activity.Receiving(device, batch.size + 1, name, 0, size)
    }

    override fun onFileProgress(name: String, received: Long, size: Long) {
        _activity.update { if (it is Activity.Receiving && it.name == name) it.copy(received = received) else it }
    }

    @Synchronized
    override fun onFileSaved(file: ReceivedFile) {
        // The history keeps thousandths of a second, and small files can come faster than that: their order must not get lost.
        val next = batch.lastOrNull()?.receivedAt?.toEpochMilli()?.plus(1)?.let(Instant::ofEpochMilli)
        val kept = withItsType(file.copy(batch = batchId, receivedAt = if (next != null && file.receivedAt < next) next else file.receivedAt))
        batch += kept
        changeHistory { listOf(kept) + it }
        _activity.update { if (it is Activity.Receiving) it.copy(received = it.size) else it }
        // If the phone's "done" never comes (it was closed, say), still say the files are here.
        quietJob?.cancel()
        quietJob = scope.launch {
            delay(quietMs)
            // The next file may have started in this very moment; it has cancelled this then.
            synchronized(this@ReceiverModel) { if (isActive) finishBatch() }
        }
    }

    @Synchronized
    override fun onFileFailed(name: String, size: Long, problem: Problem) {
        quietJob?.cancel()
        _activity.value = Activity.Failed(explain(problem, name, size, _prefs.value.folder))
    }

    @Synchronized
    override fun onBatchDone(device: String, count: Int) {
        quietJob?.cancel()
        finishBatch()
    }

    private fun newBatch() {
        batch = mutableListOf()
        batchId = newBatchId()
    }

    private fun newBatchId() = UUID.randomUUID().toString()

    @Synchronized
    private fun finishBatch() {
        val current = _activity.value
        if (current is Activity.Failed || batch.isEmpty()) return
        if (current is Activity.Done && current.files == batch) return
        _activity.value = Activity.Done(batchDevice, batch.toList())
    }

    companion object {
        /** Shown in the history for files saved by the editor. */
        const val THIS_COMPUTER = "This computer"
        private const val CHECK_AT_ONCE = 100
        private const val KEEP_AFTER_NS = 3_000_000_000L

        fun explain(problem: Problem, name: String, size: Long, folder: Path): String = when (problem) {
            Problem.NOT_UNLOCKED ->
                "\"$name\" couldn't be unlocked with this QR code's key, so it was not saved. " +
                    "If the phone scanned an older code, scan the one on this screen and send again."
            Problem.CONNECTION_LOST ->
                "The phone stopped sending \"$name\" partway through, so it was not saved. " +
                    "Keep the phone on the same Wi-Fi with Scancade open, then send again."
            Problem.DISK_FULL ->
                "There isn't enough free space in $folder for \"$name\" (${formatSize(size)}). " +
                    "Free up some space or choose another folder in Settings, then send again."
            Problem.FOLDER_NOT_WRITABLE ->
                "Scancade can't save files in $folder. Choose another folder in Settings, then send again."
            Problem.TOO_LARGE ->
                "\"$name\" is ${formatSize(size)}, more than the 4 GB Scancade can receive at once."
            Problem.NOT_UNDERSTOOD ->
                "The phone sent \"$name\" in a way this version of Scancade doesn't understand. " +
                    "Update both apps, then send again."
        }
    }
}
