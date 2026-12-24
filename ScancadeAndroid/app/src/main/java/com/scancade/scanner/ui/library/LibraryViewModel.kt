package com.scancade.scanner.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scancade.scanner.AppContainer
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.data.DocumentSummary
import com.scancade.scanner.data.ScannedPage
import com.scancade.scanner.data.ScanOrder
import com.scancade.scanner.data.ScanSorting
import com.scancade.scanner.data.categoryEnum
import com.scancade.scanner.data.rearranged
import com.scancade.scanner.data.reason
import com.scancade.scanner.ui.Events
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Totals for the home banner. */
data class LibraryStats(val scans: Int = 0, val pages: Int = 0, val reminders: Int = 0)

class LibraryViewModel(private val container: AppContainer) : ViewModel() {

    private val repository = container.repository

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _category = MutableStateFlow<DocCategory?>(null)
    val category: StateFlow<DocCategory?> = _category.asStateFlow()

    /** How many scans are being saved right now. */
    private val _saving = MutableStateFlow(0)
    val saving: StateFlow<Int> = _saving.asStateFlow()

    val messages = Events<String>()
    val openDocument = Events<Long>()

    val processing: StateFlow<Set<Long>> = repository.processing

    val asList: StateFlow<Boolean> = container.settings.scansAsList

    fun setAsList(value: Boolean) = container.settings.setScansAsList(value)

    val sorting: StateFlow<ScanSorting> = container.settings.scanSorting

    /** The scans were sorted by hand, which took the place of another way to sort them: [undo] brings that one back. */
    val sortedByHand = Events<Unit>()
    private var before: ScanSorting? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    val documents: StateFlow<List<DocumentSummary>?> =
        combine(_query.flatMapLatest { repository.observeLibrary(it) }, _category, sorting) { docs, category, sorting ->
            sorting.sort(if (category == null) docs else docs.filter { it.document.categoryEnum == category })
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Counts everything, whatever is being searched for or filtered. Null until the first count. */
    val stats: StateFlow<LibraryStats?> =
        combine(repository.observeLibrary(""), repository.observeAllReminders()) { docs, reminders ->
            val now = System.currentTimeMillis()
            LibraryStats(docs.size, docs.sumOf { it.pageCount }, reminders.count { it.reminder.triggerAt > now })
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setQuery(value: String) {
        _query.value = value
    }

    fun setCategory(value: DocCategory?) {
        _category.value = value
    }

    /** The user's own order begins as the one that is there. */
    fun setOrder(value: ScanOrder) = sort { now, all -> now.copy(order = value, own = if (value == ScanOrder.OWN) now.own.ifEmpty { all } else now.own) }

    /** The user moved a scan: [shown] are those in the list in their new order. All others keep their places. */
    fun moved(shown: List<Long>) = sort { now, all ->
        if (now.order != ScanOrder.OWN) {
            before = now
            sortedByHand.send(Unit)
        }
        ScanSorting(ScanOrder.OWN, rearranged(all, shown))
    }

    fun undo() {
        before?.let(container.settings::setScanSorting)
        before = null
    }

    /** [change] gets every scan there is as well, in the order they have now. */
    private fun sort(change: (ScanSorting, List<Long>) -> ScanSorting) = act("Could not sort them.") {
        val docs = withContext(Dispatchers.Main) { repository.observeLibrary("").first() }
        container.settings.setScanSorting(change(sorting.value, sorting.value.sort(docs).map { it.document.id }))
    }

    fun createFromScan(pages: List<ScannedPage>, type: DocCategory? = null) {
        viewModelScope.launch {
            _saving.update { it + 1 }
            try {
                openDocument.send(repository.createFromScan(pages, type))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.send("Could not save the whole scan. ${e.reason()}")
            } finally {
                _saving.update { it - 1 }
            }
        }
    }

    fun rename(documentId: Long, title: String) = act("Could not rename it.") { repository.rename(documentId, title) }

    fun setCategory(scans: List<DocumentSummary>, category: DocCategory) = act("Could not change the type.") {
        repository.setCategory(scans.map { it.document.id }, category)
        if (scans.size > 1) messages.send("${scans.size} scans now have the type ${category.label}.")
    }

    fun delete(scans: List<DocumentSummary>) = act(if (scans.size == 1) "Could not delete it." else "Could not delete all of them.") {
        repository.deleteDocuments(scans.map { it.document.id })
        messages.send(scans.singleOrNull()?.let { "Deleted \"${it.document.title}\"." } ?: "Deleted ${scans.size} scans.")
    }

    /** How much room a document takes on this phone, in bytes; null if that can't be found out. Always answers in the main thread. */
    suspend fun sizeOf(documentId: Long): Long? = try {
        withContext(Dispatchers.Main) { repository.sizeOf(documentId) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private fun act(failure: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.send("$failure ${e.reason()}")
            }
        }
    }
}
