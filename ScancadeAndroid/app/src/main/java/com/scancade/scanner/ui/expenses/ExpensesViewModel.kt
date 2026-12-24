package com.scancade.scanner.ui.expenses

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scancade.scanner.AppContainer
import com.scancade.scanner.data.PageEntity
import com.scancade.scanner.data.asExpense
import com.scancade.scanner.data.reason
import com.scancade.scanner.expenses.Currencies
import com.scancade.scanner.expenses.Expense
import com.scancade.scanner.expenses.ExpenseReport
import com.scancade.scanner.expenses.ReportFormat
import com.scancade.scanner.expenses.ReportType
import com.scancade.scanner.export.ExportResult
import com.scancade.scanner.transfer.PairingInfo
import com.scancade.scanner.ui.ComputerTransfer
import com.scancade.scanner.ui.Events
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** All receipts and invoices, the corrections to them, and the report they make. */
class ExpensesViewModel(private val container: AppContainer) : ViewModel() {

    private val repository = container.repository

    /** The newest first; null until they have been looked up. */
    val expenses: StateFlow<List<Expense>?> = repository.observeExpenseDocuments().map { docs ->
        val usual = Currencies.usual(docs.map { it.currency })
        docs.map { it.asExpense(usual) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** How many of them are being read at the moment: what is on them can still change. */
    val reading: StateFlow<Int> = combine(expenses, repository.processing) { all, busy -> all.orEmpty().count { it.id in busy } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val pairedComputer: StateFlow<PairingInfo?> = container.settings.pairedComputer
    val computer = ComputerTransfer(container, viewModelScope)

    val messages = Events<String>()
    val share = Events<ExportResult>()

    private var making: Job? = null
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    fun type(): ReportType = container.reportMaker.type

    fun pagesOf(expense: Expense): Flow<List<PageEntity>> = repository.observePages(expense.id)

    fun correct(expense: Expense) {
        viewModelScope.launch {
            try {
                repository.correct(expense)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.send("Could not save the change. ${e.reason()}")
            }
        }
    }

    fun share(report: ExpenseReport, format: ReportFormat) = make(report, format, "The report could not be made.") { share.send(it) }

    /** Saves the report in the phone's Downloads. */
    fun download(report: ExpenseReport, format: ReportFormat) =
        make(report, format, "The report could not be saved.") { messages.send(container.downloads.keep(it)) }

    private fun make(report: ExpenseReport, format: ReportFormat, whenItFails: String, use: suspend (ExportResult) -> Unit) {
        // A second tap right after the first would only make a second copy.
        if (_busy.value) return
        _busy.value = true
        making = viewModelScope.launch {
            try {
                use(container.reportMaker.make(report, format))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.send("$whenItFails ${e.reason()}")
            } finally {
                _busy.value = false
            }
        }
    }

    fun send(report: ExpenseReport, format: ReportFormat, info: PairingInfo) = computer.send(info) { container.reportMaker.make(report, format) }

    fun onPairingScanned(raw: String, report: ExpenseReport, format: ReportFormat) {
        val info = PairingInfo.fromJson(raw)
        if (info == null) messages.send("That is not a Scancade desktop QR code.") else send(report, format, info)
    }
}
