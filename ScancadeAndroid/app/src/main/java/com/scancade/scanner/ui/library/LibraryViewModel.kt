package com.scancade.scanner.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scancade.scanner.AppContainer
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.data.DocumentSummary
import com.scancade.scanner.data.ScannedPage
import com.scancade.scanner.data.categoryEnum
import com.scancade.scanner.data.reason
import com.scancade.scanner.export.ExportResult
import com.scancade.scanner.ui.Events
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
    val share = Events<ExportResult>()

    val processing: StateFlow<Set<Long>> = repository.processing

    @OptIn(ExperimentalCoroutinesApi::class)
    val documents: StateFlow<List<DocumentSummary>?> =
        combine(_query.flatMapLatest { repository.observeLibrary(it) }, _category) { docs, category ->
            if (category == null) docs else docs.filter { it.document.categoryEnum == category }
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

    fun setCategory(documentId: Long, category: DocCategory) = act("Could not change the type.") { repository.setCategory(documentId, category) }

    fun delete(documentId: Long, title: String) = act("Could not delete it.") {
        repository.deleteDocument(documentId)
        messages.send("Deleted \"$title\".")
    }

    /** How much room a document takes on this phone, in bytes; null if that can't be found out. */
    suspend fun sizeOf(documentId: Long): Long? = try {
        repository.sizeOf(documentId)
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

    fun shareExpenses() = expenses("Export failed.") { share.send(it) }

    /** Saves the spreadsheet in the phone's Downloads. */
    fun downloadExpenses() = expenses("The spreadsheet could not be saved.") { sheet -> messages.send(container.downloads.finish { sheet }) }

    private var expenses: Job? = null

    private fun expenses(whenItFails: String, use: suspend (ExportResult) -> Unit) {
        // A second tap right after the first would only make a second copy.
        if (expenses?.isActive == true) return
        expenses = viewModelScope.launch {
            try {
                val docs = repository.getExpenseDocuments()
                if (docs.isEmpty()) {
                    messages.send("No receipts or invoices yet. Scan one and Scancade reads the total for you.")
                } else {
                    use(ExportResult(listOf(container.exporter.exportExpensesCsv(docs)), "text/csv", 0))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.send("$whenItFails ${e.reason()}")
            }
        }
    }
}
