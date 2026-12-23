package com.scancade.scanner.ui.document

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scancade.scanner.AppContainer
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.data.DocumentEntity
import com.scancade.scanner.data.PageEntity
import com.scancade.scanner.data.PageFilter
import com.scancade.scanner.data.ReminderEntity
import com.scancade.scanner.data.ScannedPage
import com.scancade.scanner.data.categoryEnum
import com.scancade.scanner.data.reason
import com.scancade.scanner.export.ExportOptions
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.export.ExportResult
import com.scancade.scanner.export.Exporter
import com.scancade.scanner.reminders.ReminderScheduler
import com.scancade.scanner.smart.DetectedDate
import com.scancade.scanner.smart.DocAnalyzer
import com.scancade.scanner.smart.DocInsights
import com.scancade.scanner.transfer.PairingInfo
import com.scancade.scanner.ui.Events
import com.scancade.scanner.ui.formatDayTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

sealed interface TransferState {
    data object Idle : TransferState
    data object Preparing : TransferState
    data class Connecting(val computer: String) : TransferState
    data class Sending(val computer: String, val index: Int, val count: Int, val progress: Float) : TransferState
    data class Done(val computer: String, val count: Int, val redacted: Int) : TransferState
    data class Failed(val message: String) : TransferState
}

class DocumentViewModel(
    private val documentId: Long,
    private val container: AppContainer,
) : ViewModel() {

    private val repository = container.repository
    private val settings = container.settings

    val document: StateFlow<DocumentEntity?> = repository.observeDocument(documentId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** True once we know the document doesn't exist (any more), as opposed to still loading. */
    val missing: StateFlow<Boolean> = repository.observeDocument(documentId)
        .map { it == null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val pages: StateFlow<List<PageEntity>> = repository.observePages(documentId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val reminders: StateFlow<List<ReminderEntity>> = repository.observeReminders(documentId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val processing: StateFlow<Boolean> = repository.processing
        .map { documentId in it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Recomputed whenever page text or the document's type changes: dates, totals, personal data. */
    val insights: StateFlow<DocInsights?> = combine(
        repository.observePages(documentId).map { pages -> pages.joinToString("\n\n") { it.ocrText.orEmpty() } }.distinctUntilChanged(),
        repository.observeDocument(documentId)
            .map { doc -> doc?.categoryEnum?.takeIf { it != DocCategory.OTHER || doc.typeChosen } }.distinctUntilChanged(),
    ) { text, type ->
        if (text.isBlank()) null else DocAnalyzer.analyze(text, knownType = type)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val pairedComputer: StateFlow<PairingInfo?> = settings.pairedComputer
    val paperSize: StateFlow<PaperSize> = settings.paperSize

    private val running = MutableStateFlow(0)
    val busy: StateFlow<Boolean> = running.map { it > 0 }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _transfer = MutableStateFlow<TransferState>(TransferState.Idle)
    val transfer: StateFlow<TransferState> = _transfer.asStateFlow()
    private var transferJob: Job? = null

    val messages = Events<String>()
    val share = Events<ExportResult>()

    // ------------------------------------------------------------------ document

    fun rename(title: String) {
        if (title.isNotBlank()) work("Could not rename it.") { repository.rename(documentId, title) }
    }

    fun setCategory(category: DocCategory) = work("Could not change the type.") { repository.setCategory(documentId, category) }

    /** The screen closes by itself when the document is gone. */
    fun delete() = work("Could not delete it.") { repository.deleteDocument(documentId) }

    // ------------------------------------------------------------------ pages

    fun addPages(scanned: List<ScannedPage>) = work("Could not add every page.") { repository.addPages(documentId, scanned) }

    fun movePage(pageId: Long, delta: Int) = work("Could not move the page.") { repository.movePage(pageId, delta) }

    fun deletePage(pageId: Long) = work("Could not delete the page.") { repository.deletePage(pageId) }

    fun applyFilterToAll(filter: PageFilter) = work("Could not apply the filter.") {
        repository.applyFilterToAll(documentId, filter)
        messages.send("${filter.label} applied to all pages")
    }

    // ------------------------------------------------------------------ reminders

    fun addSuggestedReminder(date: DetectedDate) {
        val time = ReminderScheduler.suggestTime(date)
        if (time == null) {
            messages.send("That date has already passed.")
            return
        }
        val what = "${date.kind.label} ${date.date.format(DocAnalyzer.displayDate)}"
        addReminder(time, "$what. Open the scan in Scancade to check it.")
    }

    fun addReminderOn(day: LocalDate) {
        val time = day.atTime(LocalTime.of(9, 0))
        if (!time.isAfter(LocalDateTime.now())) {
            messages.send("Pick a date in the future.")
            return
        }
        addReminder(time, "Reminder for this document.")
    }

    private fun addReminder(time: LocalDateTime, message: String) = work("Could not set the reminder.") {
        val title = document.value?.title ?: "Scancade document"
        val millis = ReminderScheduler.toEpochMillis(time)
        val added = repository.addReminder(documentId, title, message, millis)
        messages.send(if (added) "Reminder set for ${formatDayTime(millis)}" else "That reminder is already set.")
    }

    fun deleteReminder(id: Long) = work("Could not delete the reminder.") { repository.deleteReminder(id) }

    // ------------------------------------------------------------------ export & transfer

    fun setPaperSize(value: PaperSize) = settings.setPaperSize(value)

    fun export(options: ExportOptions) = work("Export failed.") {
        val doc = repository.getDocument(documentId) ?: return@work
        val result = container.exporter.export(doc, repository.getPages(documentId), options)
        if (options.redact.isNotEmpty()) messages.send(hiddenMessage(result.redactedCount))
        share.send(result)
    }

    private fun hiddenMessage(count: Int): String = when (count) {
        0 -> "No personal info was found, so nothing was hidden. Check the copy before sending it."
        1 -> "1 piece of personal info was hidden. Check the copy before sending it."
        else -> "$count pieces of personal info were hidden. Check the copy before sending it."
    }

    fun onPairingScanned(raw: String, options: ExportOptions) {
        val info = PairingInfo.fromJson(raw)
        if (info == null) messages.send("That is not a Scancade desktop QR code.") else sendToComputer(options, info)
    }

    fun sendToComputer(options: ExportOptions, info: PairingInfo) {
        transferJob?.cancel()
        _transfer.value = TransferState.Preparing
        transferJob = viewModelScope.launch {
            var exported: ExportResult? = null
            try {
                val doc = repository.getDocument(documentId) ?: throw IllegalStateException("The document was deleted.")
                val result = container.exporter.export(doc, repository.getPages(documentId), options)
                exported = result

                _transfer.value = TransferState.Connecting(info.name)
                val connection = container.transfer.connect(info)
                val count = result.files.size
                result.files.forEachIndexed { index, file ->
                    container.transfer.sendFile(connection, info, file, result.mime, result.folder) { sent, total ->
                        val progress = if (total == 0L) 1f else sent.toFloat() / total
                        // Comes from another thread; after "Cancel" it must not bring the window back.
                        _transfer.update { state ->
                            if (state == TransferState.Idle) state else TransferState.Sending(connection.name, index + 1, count, progress)
                        }
                    }
                }
                container.transfer.finish(connection, info, count)

                // Remember the computer only if it said it trusts this phone.
                if (connection.trusted) {
                    val hosts = listOf(connection.host) + info.hosts.filter { it != connection.host }
                    settings.setPairedComputer(info.copy(name = connection.name, hosts = hosts, trusted = true))
                }
                _transfer.value = TransferState.Done(connection.name, count, result.redactedCount)
            } catch (e: CancellationException) {
                // Whoever cancelled (the user, or a newer transfer) has already set the state.
                throw e
            } catch (e: Exception) {
                _transfer.value = TransferState.Failed(e.reason())
            } finally {
                exported?.delete()
            }
        }
    }

    fun cancelTransfer() {
        transferJob?.cancel()
        _transfer.value = TransferState.Idle
    }

    fun dismissTransfer() {
        _transfer.value = TransferState.Idle
    }

    fun forgetComputer() {
        settings.setPairedComputer(null)
    }

    private fun work(whenItFails: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            running.update { it + 1 }
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.send("$whenItFails ${e.reason()}")
            } finally {
                running.update { it - 1 }
            }
        }
    }
}
