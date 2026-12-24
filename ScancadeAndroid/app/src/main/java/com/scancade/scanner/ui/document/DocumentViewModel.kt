package com.scancade.scanner.ui.document

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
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
import com.scancade.scanner.export.CardSize
import com.scancade.scanner.export.PageLayout
import com.scancade.scanner.export.PaperSize
import com.scancade.scanner.export.Placement
import com.scancade.scanner.expenses.Expense
import com.scancade.scanner.export.ExportResult
import com.scancade.scanner.export.Exporter
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.reminders.ReminderScheduler
import com.scancade.scanner.smart.DateEdits
import com.scancade.scanner.smart.DateKind
import com.scancade.scanner.smart.DetectedDate
import com.scancade.scanner.smart.DocAnalyzer
import com.scancade.scanner.smart.DocInsights
import com.scancade.scanner.smart.PageText
import com.scancade.scanner.transfer.PairingInfo
import com.scancade.scanner.ui.ComputerTransfer
import com.scancade.scanner.ui.Events
import com.scancade.scanner.ui.TransferState
import com.scancade.scanner.ui.formatDayTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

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
            .map { doc -> doc?.categoryEnum?.takeIf { it != DocCategory.UNKNOWN } to doc?.dateEdits }.distinctUntilChanged(),
    ) { text, (type, edits) ->
        if (text.isBlank()) null else DocAnalyzer.analyze(listOf(PageText(text)), knownType = type, edits = DateEdits.read(edits))
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val pairedComputer: StateFlow<PairingInfo?> = settings.pairedComputer
    val paperSize: StateFlow<PaperSize> = settings.paperSize
    val ownPaper: StateFlow<PaperSize?> = settings.ownPaper
    val idLayout: StateFlow<PageLayout> = settings.idLayout
    val idPlacement: StateFlow<Placement?> = settings.idPlacement
    val cardSize: StateFlow<CardSize> = settings.cardSize

    private val running = MutableStateFlow(0)
    val busy: StateFlow<Boolean> = running.map { it > 0 }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val computer = ComputerTransfer(container, viewModelScope)
    val transfer: StateFlow<TransferState> = computer.state

    val messages = Events<String>()
    val share = Events<ExportResult>()
    /** Files for the Google Drive app. */
    val drive = Events<ExportResult>()

    // ------------------------------------------------------------------ document

    fun rename(title: String) {
        if (title.isNotBlank()) work("Could not rename it.") { repository.rename(documentId, title) }
    }

    fun setCategory(category: DocCategory) = work("Could not change the type.") { repository.setCategory(documentId, category) }

    /** What is on a receipt or invoice, as the user says. */
    fun correct(expense: Expense) = work("Could not save the change.") { repository.correct(expense) }

    /** The date [shown] is really [date], a [kind], or doesn't belong there if that is null. Without one that is shown, it is added. */
    fun correctDate(shown: DetectedDate?, date: LocalDate?, kind: DateKind) = work("Could not save the change.") {
        repository.correctDate(documentId, shown, date, kind)
        // A reminder for a date that was misread comes at the wrong time.
        val old = if (shown == null) emptyList() else repository.getReminders(documentId).filter { it.message == reminderFor(shown) }
        if (old.isEmpty()) return@work
        old.forEach { repository.deleteReminder(it.id) }
        val new = date?.let { DetectedDate(it, kind, "") }?.takeIf { it.kind.matters }
        val time = new?.let(ReminderScheduler::suggestTime)
        if (new != null && time != null) addReminder(time, reminderFor(new)) else messages.send("Its reminder is gone too.")
    }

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
        addReminder(time, reminderFor(date))
    }

    private fun reminderFor(date: DetectedDate) = "${date.kind.label} ${date.date.format(DocAnalyzer.displayDate)}. Open the scan in Scancade to check it."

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

    fun setIdLayout(value: PageLayout) = settings.setIdLayout(value)

    fun setIdPlacement(value: Placement) = settings.setIdPlacement(value)

    fun setCardSize(value: CardSize) = settings.setCardSize(value)

    fun export(options: ExportOptions, toDrive: Boolean = false) = work("Export failed.") {
        (if (toDrive) drive else share).send(make(options))
    }

    /** Saves the file in the phone's Downloads. */
    fun download(options: ExportOptions) = work("The file could not be saved.") {
        messages.send(container.downloads.finish { make(options) })
    }

    private suspend fun make(options: ExportOptions): ExportResult {
        val doc = repository.getDocument(documentId) ?: throw IllegalStateException("The document was deleted.")
        val result = container.exporter.export(doc, repository.getPages(documentId), options)
        if (options.redact.isNotEmpty()) messages.send(hiddenMessage(result.redactedCount))
        return result
    }

    /** What [pages] will look like in the file, for the preview. Texts are read once and only if something is to be hidden. */
    fun previewOf(title: String, pages: List<PageEntity>): PreviewSource = object : PreviewSource {
        override val key: Any = pages.map { Triple(it.imagePath, it.originalPath, it.ocrText) }
        override val count = pages.size
        private val one = Mutex()
        private val texts = HashMap<Int, Exporter.ReadPage>()

        override fun name(options: ExportOptions): String {
            val base = Exporter.baseName(title, options.redact)
            return base + (if (pages.size > 1 && options.format.isPicture) "_1" else "") + "." + options.format.extension
        }

        override suspend fun sizes() = withContext(Dispatchers.IO) { pages.map { ImageProcessor.sizeOf(it.imagePath) ?: throw IOException("A page could not be read.") } }

        override suspend fun picture(scan: Int, options: ExportOptions, maxDim: Int): ImageBitmap {
            // One after the other, so that a long document never fills the memory.
            val read = if (options.redact.isEmpty()) null else one.withLock { texts.getOrPut(scan) { container.exporter.read(pages[scan]) } }
            return container.exporter.preview(pages[scan], maxDim, options.redact, read).asImageBitmap()
        }

        override suspend fun text(options: ExportOptions) = one.withLock { container.exporter.text(pages, options.redact).first }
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

    fun sendToComputer(options: ExportOptions, info: PairingInfo) = computer.send(info) {
        val doc = repository.getDocument(documentId) ?: throw IllegalStateException("The document was deleted.")
        container.exporter.export(doc, repository.getPages(documentId), options)
    }

    fun cancelTransfer() = computer.cancel()

    fun dismissTransfer() = computer.dismiss()

    fun forgetComputer() = computer.forgetComputer()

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
