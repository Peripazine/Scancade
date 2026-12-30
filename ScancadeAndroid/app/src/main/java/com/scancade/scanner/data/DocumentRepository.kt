package com.scancade.scanner.data

import android.net.Uri
import android.util.Log
import com.scancade.scanner.expenses.Expense
import com.scancade.scanner.imaging.Corners
import com.scancade.scanner.imaging.ImageProcessor
import com.scancade.scanner.imaging.PageEdges
import com.scancade.scanner.imaging.PageShape
import com.scancade.scanner.ocr.TextReader
import com.scancade.scanner.reminders.ReminderAlarms
import com.scancade.scanner.smart.DateEdit
import com.scancade.scanner.smart.DateEdits
import com.scancade.scanner.smart.DateKind
import com.scancade.scanner.smart.DetectedDate
import com.scancade.scanner.smart.DocAnalyzer
import com.scancade.scanner.smart.PageText
import com.scancade.scanner.smart.TitleFixer
import com.scancade.scanner.smart.WordList
import com.scancade.scanner.imaging.SignWork
import com.scancade.scanner.sign.PlacedMark
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** A page to save, with the filter chosen for it (null for the usual one) and the background to hide around it. */
data class ScannedPage(
    val uri: Uri,
    val filter: PageFilter? = null,
    val edges: PageEdges? = null,
    /** What was signed and stamped on it, each with the full path of its picture. */
    val marks: List<PlacedMark> = emptyList(),
)

/** Some scanned pages could not be saved. The [saved] ones are in the document. */
class ImportException(val saved: Int, val total: Int, cause: Exception) : IOException(
    (if (saved == 0) "" else "Only $saved of $total pages were saved. ") + cause.reason(),
    cause,
)

class DocumentRepository(
    private val dao: ScancadeDao,
    private val files: FileStore,
    private val settings: Settings,
    private val ocr: TextReader,
    private val reminders: ReminderAlarms,
    /** The words Smart naming knows. Slow the first time. */
    private val words: () -> WordList,
) {
    /** Work here outlives the screen that started it. */
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> Log.e(TAG, "Background work failed", e) },
    )
    private val ocrLock = Mutex()

    /** One change to page files at a time, so two edits can't work from each other's old file. */
    private val editLock = Mutex()

    /** One at a time, so that a name made from older text can't replace a newer one. */
    private val analyzeLock = Mutex()

    private val reading = HashMap<Long, Int>()
    private val _processing = MutableStateFlow<Set<Long>>(emptySet())
    /** Documents whose pages are still being read (OCR). */
    val processing: StateFlow<Set<Long>> = _processing.asStateFlow()

    /**
     * Runs [block] to its end even if the caller is gone: leaving a screen half-way through saving
     * 20 scanned pages must not lose the rest of them.
     */
    private suspend fun <T> toTheEnd(block: suspend () -> T): T {
        underWay.update { it + 1 }
        return scope.async {
            try {
                block()
            } finally {
                underWay.update { it - 1 }
            }
        }.await()
    }

    /** How many changes are being made right now. */
    private val underWay = MutableStateFlow(0)

    /** Waits until every page and change is safely stored: Android closes the app to update it. */
    suspend fun allSaved() {
        underWay.first { it == 0 }
    }

    /** At app start: picks up whatever was left unfinished when the app was last closed. */
    fun resume(): Job = scope.launch {
        files.purgeTemporary()
        dao.getRemindersAfter(System.currentTimeMillis()).forEach(reminders::ensureScheduled)
        // After an update that reads better, earlier scans are read again: their totals and names improve too.
        val readAgain = settings.readingVersion < READING_VERSION
        val pages = if (readAgain) dao.getAllPages() else dao.getUnreadPages()
        pages.groupBy { it.documentId }.map { (documentId, its) -> readTextInBackground(documentId, its.map { it.id }) }.joinAll()
        if (readAgain) settings.readingVersion = READING_VERSION
    }

    // ------------------------------------------------------------------ reads

    fun observeLibrary(query: String): Flow<List<DocumentSummary>> =
        if (query.isBlank()) dao.observeSummaries() else dao.searchSummaries(searchText(query))

    fun observeDocument(id: Long): Flow<DocumentEntity?> = dao.observeDocument(id)
    fun observePages(documentId: Long): Flow<List<PageEntity>> = dao.observePages(documentId)
    fun observeReminders(documentId: Long): Flow<List<ReminderEntity>> = dao.observeRemindersOf(documentId)
    suspend fun getReminders(documentId: Long): List<ReminderEntity> = dao.getRemindersOf(documentId)
    fun observeAllReminders(): Flow<List<ReminderWithDoc>> = dao.observeAllReminders()

    suspend fun getDocument(id: Long): DocumentEntity? = dao.getDocument(id)
    suspend fun getPages(documentId: Long): List<PageEntity> = dao.getPages(documentId)
    /** All receipts and invoices, the newest first. */
    fun observeExpenseDocuments(): Flow<List<DocumentEntity>> = dao.observeExpenseDocuments()

    // ------------------------------------------------------------------ scanning

    /** Creates a document from scanner output and returns its id; its text is read afterwards. Its [type] may be known already. */
    suspend fun createFromScan(pages: List<ScannedPage>, type: DocCategory? = null): Long = toTheEnd {
        val now = System.currentTimeMillis()
        val id = dao.insertDocument(DocumentEntity(title = plainTitle(now), createdAt = now, updatedAt = now, category = (type ?: DocCategory.OTHER).name, typeChosen = type != null))
        try {
            importPages(id, pages)
        } catch (e: Exception) {
            if (dao.getPages(id).isEmpty()) {
                dao.deleteDocument(id)
                files.deleteDocument(id)
            }
            throw e
        }
        id
    }

    suspend fun addPages(documentId: Long, pages: List<ScannedPage>): Unit = toTheEnd { importPages(documentId, pages) }

    /**
     * First every page is safely stored as scanned, which is quick. Only then are the filters
     * applied, which is slow: closing the app during that part costs a filter, not a page.
     */
    private suspend fun importPages(documentId: Long, pages: List<ScannedPage>) {
        val saved = LinkedHashMap<Long, Look>()
        var problem: Exception? = null
        var unsigned: Exception? = null
        for (page in pages) {
            try {
                val id = editLock.withLock { storePage(documentId, page.uri) }
                saved[id] = Look(page.filter ?: settings.defaultFilter.value, page.edges, page.marks)
                files.discardScannerCopy(page.uri)
            } catch (e: Exception) {
                Log.w(TAG, "A scanned page could not be saved", e)
                problem = e
            }
        }
        if (saved.isNotEmpty()) {
            dao.touchDocument(documentId, System.currentTimeMillis())
            readTextInBackground(documentId, saved.keys.toList())
            for ((pageId, look) in saved) {
                // A page that can't be filtered is still a good page; it stays as scanned. But nobody may think it is signed.
                try {
                    withOwn(documentId, look.marks) { own -> changeLook(pageId) { look.copy(marks = own) } }
                    look.marks.forEach { files.discardCopy(it.file) }
                } catch (e: Exception) {
                    Log.w(TAG, "Filter failed for page $pageId", e)
                    if (look.marks.isNotEmpty()) unsigned = e
                }
            }
        }
        problem?.let { throw ImportException(saved.size, pages.size, it) }
        unsigned?.let { throw IOException("The pages are saved, but not every signature is on them: ${it.reason()} Open the scan and tap Sign.", it) }
    }

    private suspend fun storePage(documentId: Long, uri: Uri): Long {
        if (dao.getDocument(documentId) == null) throw IOException("The document was deleted.")
        val original = files.newPageFile(documentId, "orig")
        files.copyIn(uri, original)
        return orDelete(original.path) {
            dao.appendPage(PageEntity(documentId = documentId, position = 0, originalPath = original.path, imagePath = original.path))
        }
    }

    private fun readTextInBackground(documentId: Long, pageIds: List<Long>): Job {
        markReading(documentId, +1)
        return scope.launch {
            try {
                ocrLock.withLock {
                    for (pageId in pageIds) {
                        val page = dao.getPage(pageId) ?: continue
                        val read = runCatching { ocr.readFile(page.originalPath) }
                            .onFailure { Log.w(TAG, "OCR failed for page $pageId", it) }
                            .getOrNull()
                        // Text read earlier is better than none.
                        if (read != null || page.ocrText == null) dao.setPageText(pageId, read?.text.orEmpty(), read?.sure, read?.sizes)
                    }
                }
                analyze(documentId)
            } finally {
                markReading(documentId, -1)
            }
        }
    }

    /** Counts, because the same document can be read twice at once (two quick rotations). */
    private fun markReading(documentId: Long, change: Int) {
        synchronized(reading) {
            val count = (reading[documentId] ?: 0) + change
            if (count > 0) reading[documentId] = count else reading.remove(documentId)
            _processing.value = reading.keys.toSet()
        }
    }

    /** Smart naming, type, date and total from the text of all pages. */
    suspend fun analyze(documentId: Long, guessType: Boolean = true): Unit = withContext(Dispatchers.Default) {
        analyzeLock.withLock { analyzeNow(documentId, guessType) }
    }

    private suspend fun analyzeNow(documentId: Long, guessType: Boolean) {
        val doc = dao.getDocument(documentId) ?: return
        val pages = textOf(documentId)
        if (pages.all { it.text.isBlank() }) {
            dao.setDetails(documentId, null, null, null, null)
            return
        }
        // Once a type is set (by the user or a first scan) adding pages doesn't change it.
        val known = doc.categoryEnum.takeIf { it != DocCategory.UNKNOWN || !guessType }
        val insights = DocAnalyzer.analyze(pages, knownType = known, fixer = if (doc.autoNamed) titleFixer() else null, edits = DateEdits.read(doc.dateEdits))
        if (insights.category != DocCategory.UNKNOWN) dao.setCategoryIfUnset(documentId, insights.category.name)
        dao.setDetails(
            documentId,
            docDate = insights.mainDate?.let(::millisOf),
            total = insights.total?.amount,
            currency = insights.total?.currency,
            merchant = insights.merchant,
        )
        if (settings.autoName.value) dao.setAutoTitle(documentId, titleOf(documentId) ?: insights.suggestedTitle ?: plainTitle(doc.createdAt))
    }

    private suspend fun textOf(documentId: Long): List<PageText> = dao.getPages(documentId).map { PageText(it.ocrText.orEmpty(), it.ocrSure, it.ocrSizes) }

    /** The name of a receipt or invoice whose details were corrected: it says the same as they do. */
    private suspend fun titleOf(documentId: Long): String? =
        dao.getDocument(documentId)?.takeIf { it.corrected && (it.categoryEnum == DocCategory.RECEIPT || it.categoryEnum == DocCategory.INVOICE) }
            ?.let { DocAnalyzer.expenseTitle(it.categoryEnum, it.merchant, it.docDate?.let { _ -> it.day }) }

    private suspend fun titleFixer(): TitleFixer? {
        val languages = settings.namingLanguages.value
        if (languages.isEmpty()) return null
        return TitleFixer(words(), languages, dao.getTypedTitles())
    }

    /** The name of a scan that has no readable title. */
    private fun plainTitle(scannedAt: Long): String =
        "Scan " + DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH).format(Instant.ofEpochMilli(scannedAt).atZone(ZoneId.systemDefault()))

    private var renaming: Job? = null

    /** Names the scans the user hasn't named again, from the text that was read: after another language was chosen. */
    @Synchronized
    fun nameAgain(): Job {
        val before = renaming
        return scope.launch {
            before?.cancelAndJoin()
            if (settings.autoName.value) for (id in dao.getAutoNamed()) analyze(id)
        }.also { renaming = it }
    }

    // ------------------------------------------------------------------ page edits

    // Edits save the new file and point the database at it before deleting the old one,
    // so a crash part-way can leave a stray file but never lose a page.

    /** How a page is shown: everything that can be changed back, because the page as scanned is kept. */
    private data class Look(val filter: PageFilter, val edges: PageEdges?, val marks: List<PlacedMark> = emptyList())

    private val PageEntity.look get() = Look(filterEnum, PageEdges.parse(edges), PlacedMark.read(marks))

    suspend fun setFilter(pageId: Long, filter: PageFilter): Unit = toTheEnd { changeFilter(pageId, filter) }

    suspend fun applyFilterToAll(documentId: Long, filter: PageFilter): Unit = toTheEnd {
        dao.getPages(documentId).forEach { changeFilter(it.id, filter) }
    }

    private suspend fun changeFilter(pageId: Long, filter: PageFilter) = changeLook(pageId) { it.look.copy(filter = filter) }

    /**
     * Edits a saved page as if it were scanned again from the page as it was saved: cut along new corners,
     * turned or flattened as [shape] says, with [filter] and the background at [edges] hidden. What is
     * cut off is gone for good; hiding the background can always be undone.
     *
     * [marks] are what is signed on the page as it is then, each with the full path of its picture. Without them,
     * signatures stay where they are on the paper, and one that was cut off is gone with it.
     */
    suspend fun reshape(pageId: Long, shape: PageShape, filter: PageFilter, edges: PageEdges?, cleaned: String? = null, marks: List<PlacedMark>? = null): Unit = toTheEnd {
        editLock.withLock {
            val page = dao.getPage(pageId) ?: return@toTheEnd
            withOwn(page.documentId, marks.orEmpty()) { own -> reshape(page, shape, filter, edges, cleaned, own.takeIf { marks != null }) }
        }
        marks?.forEach { files.discardCopy(it.file) }
    }

    /** While the [editLock] is held. The pictures of the [marks] are in the document's folder already. */
    private suspend fun reshape(page: PageEntity, shape: PageShape, filter: PageFilter, edges: PageEdges?, cleaned: String?, marks: List<PlacedMark>?) {
        if (cleaned == null && shape.bend == null && shape.corners == Corners.WHOLE) {
            show(page, Look(filter, edges, marks ?: page.look.marks))
            return
        }
        val newOriginal = files.newPageFile(page.documentId, "orig")
        ImageProcessor.cutOut(cleaned ?: page.originalPath, shape, newOriginal)
        orDelete(newOriginal.path) {
            val (tall, tallNow) = tallOf(page.originalPath) to tallOf(newOriginal.path)
            val look = Look(filter, edges, marks ?: page.look.marks.mapNotNull { it.cutOut(shape.corners, tall, tallNow) })
            val newOutput = render(page.documentId, newOriginal.path, look)
            orDelete(newOutput) { dao.setPageImage(page.id, newOriginal.path, newOutput, filter.name, edges?.asText(), PlacedMark.write(look.marks)) }
            deleteUnused(page, look.marks)
        }
        if (page.imagePath != page.originalPath) files.delete(page.imagePath)
        files.delete(page.originalPath)
        dao.touchDocument(page.documentId, System.currentTimeMillis())
        // Lines that were bent are easier to read now, and what was hidden can be read at all.
        readTextInBackground(page.documentId, listOf(page.id))
    }

    /** How much room the pages of a document take on this phone, in bytes. */
    suspend fun sizeOf(documentId: Long): Long = withContext(Dispatchers.IO) {
        dao.getPages(documentId).flatMap { listOf(it.originalPath, it.imagePath) }.distinct().sumOf { File(it).length() }
    }

    private suspend fun changeLook(pageId: Long, newLook: (PageEntity) -> Look) {
        editLock.withLock {
            val page = dao.getPage(pageId) ?: return
            show(page, newLook(page))
        }
    }

    /** While the [editLock] is held. */
    private suspend fun show(page: PageEntity, look: Look) {
        if (page.filterEnum == look.filter && page.edges == look.edges?.asText() && page.look.marks == look.marks) return
        val newPath = render(page.documentId, page.originalPath, look)
        orDelete(newPath.takeIf { it != page.originalPath }) {
            dao.setPageImage(page.id, page.originalPath, newPath, look.filter.name, look.edges?.asText(), PlacedMark.write(look.marks))
        }
        if (page.imagePath != page.originalPath) files.delete(page.imagePath)
        deleteUnused(page, look.marks)
        dao.touchDocument(page.documentId, System.currentTimeMillis())
    }

    /** The pictures of signatures that were on a [page] and aren't any more. */
    private fun deleteUnused(page: PageEntity, marks: List<PlacedMark> = emptyList()) {
        val used = marks.map { it.file }.toSet()
        for (file in PlacedMark.read(page.marks).map { it.file }.toSet() - used) files.delete(File(files.folderOf(page.documentId), file).path)
    }

    private fun tallOf(path: String): Float = ImageProcessor.sizeOf(path)?.let { (w, h) -> h / w.toFloat() } ?: 1f

    /** The signatures and stamps on a page, each with the full path of its picture. */
    fun marksOf(page: PageEntity): List<PlacedMark> =
        PlacedMark.read(page.marks).map { it.copy(file = File(files.folderOf(page.documentId), it.file).path) }

    /**
     * Puts these signatures and stamps on a page, in place of those that were there. The page keeps its own copies of
     * their pictures. As with filters, the page as scanned is kept, so they can be moved or taken off again.
     */
    suspend fun sign(pageId: Long, marks: List<PlacedMark>): Unit = toTheEnd {
        editLock.withLock {
            val page = dao.getPage(pageId) ?: throw IOException("The page was deleted.")
            withOwn(page.documentId, marks) { own -> show(page, page.look.copy(marks = own)) }
        }
    }

    /** Copies the pictures of these [marks] into the document's folder for the [step] that needs them there. If it fails, the copies are gone. */
    private inline fun withOwn(documentId: Long, marks: List<PlacedMark>, step: (List<PlacedMark>) -> Unit) {
        val folder = files.folderOf(documentId)
        val copies = HashMap<String, File>()
        try {
            step(
                marks.map { mark ->
                    val picture = File(mark.file)
                    if (picture.parentFile == folder) mark.copy(file = picture.name)
                    else mark.copy(file = copies.getOrPut(mark.file) { files.newPageFile(documentId, "mark", "png").also { copies[mark.file] = it; picture.copyTo(it) } }.name)
                },
            )
        } catch (e: Exception) {
            copies.values.forEach { files.delete(it.path) }
            throw e
        }
    }

    suspend fun rotate(pageId: Long, degrees: Float = 90f): Unit = toTheEnd {
        editLock.withLock {
            val page = dao.getPage(pageId) ?: return@toTheEnd
            val source = ImageProcessor.decode(page.originalPath)
            val rotated = ImageProcessor.rotate(source, degrees)
            if (rotated !== source) source.recycle()
            val newOriginal = files.newPageFile(page.documentId, "orig")
            ImageProcessor.save(rotated, newOriginal, quality = 96)
            rotated.recycle()
            var edges = PageEdges.parse(page.edges)
            var marks = PlacedMark.read(page.marks)
            var tall = tallOf(page.originalPath)
            repeat((degrees / 90).roundToInt().mod(4)) {
                edges = edges?.turned()
                marks = marks.map { it.turned(tall) }
                tall = 1 / tall
            }
            orDelete(newOriginal.path) {
                val newOutput = render(page.documentId, newOriginal.path, Look(page.filterEnum, edges, marks))
                orDelete(newOutput) { dao.setPageImage(pageId, newOriginal.path, newOutput, page.filter, edges?.asText(), PlacedMark.write(marks)) }
            }
            if (page.imagePath != page.originalPath) files.delete(page.imagePath)
            files.delete(page.originalPath)
            dao.touchDocument(page.documentId, System.currentTimeMillis())
            readTextInBackground(page.documentId, listOf(pageId))
        }
    }

    suspend fun deletePage(pageId: Long): Unit = toTheEnd {
        val documentId = editLock.withLock {
            val page = dao.getPage(pageId) ?: return@toTheEnd
            dao.deletePage(pageId)
            deleteUnused(page)
            files.delete(page.imagePath)
            files.delete(page.originalPath)
            dao.touchDocument(page.documentId, System.currentTimeMillis())
            page.documentId
        }
        // The date or total may have come from the page that is gone.
        analyze(documentId)
    }

    /** Moves a page one step left (-1) or right (+1). */
    suspend fun movePage(pageId: Long, delta: Int): Unit = toTheEnd {
        editLock.withLock {
            val page = dao.getPage(pageId) ?: return@toTheEnd
            val ids = dao.getPages(page.documentId).map { it.id }.toMutableList()
            val from = ids.indexOf(pageId)
            val to = (from + delta).coerceIn(0, ids.lastIndex)
            if (from < 0 || from == to) return@toTheEnd
            ids.add(to, ids.removeAt(from))
            dao.setPageOrder(ids)
        }
    }

    // ------------------------------------------------------------------ documents

    suspend fun rename(documentId: Long, title: String): Unit = toTheEnd {
        dao.rename(documentId, title.trim(), System.currentTimeMillis())
    }

    suspend fun setCategory(documentId: Long, category: DocCategory) = setCategory(listOf(documentId), category)

    /** The scans that change come to the top of the list, and among themselves stay in the order given here. */
    suspend fun setCategory(documentIds: List<Long>, category: DocCategory): Unit = toTheEnd {
        val now = System.currentTimeMillis()
        documentIds.forEachIndexed { place, id -> dao.setCategory(id, category.name, now - place) }
        // A document marked as a receipt should now have its total and shop read.
        documentIds.forEach { analyze(it, guessType = false) }
    }

    /** Saves what the user says is on a receipt or invoice, in place of what was read. */
    suspend fun correct(expense: Expense): Unit = toTheEnd {
        analyzeLock.withLock {
            keepInStep(expense)
            dao.correct(
                expense.id,
                docDate = millisOf(expense.date),
                total = expense.amount?.toDouble(),
                currency = expense.currency,
                merchant = expense.shop.ifBlank { null },
                category = (if (expense.isInvoice) DocCategory.INVOICE else DocCategory.RECEIPT).name,
                now = System.currentTimeMillis(),
            )
            if (settings.autoName.value) titleOf(expense.id)?.let { dao.setAutoTitle(expense.id, it) }
        }
    }

    /** A date that was misread is then right in the list of dates too. One that is on the scan as well was only chosen instead. */
    private suspend fun keepInStep(expense: Expense) {
        val doc = dao.getDocument(expense.id) ?: return
        if (doc.docDate == null || doc.day == expense.date) return
        val read = DocAnalyzer.analyze(textOf(expense.id), knownType = doc.categoryEnum).dates
        val edits = DateEdits.read(doc.dateEdits)
        val shown = DateEdits.apply(read, edits)
        if (shown.any { it.date == expense.date }) return
        val main = shown.firstOrNull { it.date == doc.day && !it.kind.matters && it.kind != DateKind.BIRTH } ?: return
        dao.setDateEdits(expense.id, DateEdits.write(DateEdits.with(edits, read, main, expense.date, main.kind)), System.currentTimeMillis())
    }

    /**
     * Saves what the user says about a date: the one [shown] is really [date], a [kind], or doesn't belong there if that
     * is null. Without one that is shown, it is added. The name of the scan and its own date follow.
     */
    suspend fun correctDate(documentId: Long, shown: DetectedDate?, date: LocalDate?, kind: DateKind): Unit = toTheEnd {
        analyzeLock.withLock {
            val doc = dao.getDocument(documentId) ?: return@toTheEnd
            val text = textOf(documentId)
            val before = DateEdits.read(doc.dateEdits)
            val edits = DateEdits.with(before, DocAnalyzer.analyze(text, knownType = doc.categoryEnum).dates, shown, date, kind)
            dao.setDateEdits(documentId, DateEdits.write(edits), System.currentTimeMillis())
            if (doc.corrected && doc.docDate != null) {
                fun mainDate(edits: List<DateEdit>) = DocAnalyzer.analyze(text, knownType = doc.categoryEnum, edits = edits).mainDate
                if (doc.day == mainDate(before)) mainDate(edits)?.let { dao.setDocDate(documentId, millisOf(it)) }
            }
            analyzeNow(documentId, guessType = true)
        }
    }

    suspend fun deleteDocument(documentId: Long): Unit = toTheEnd {
        editLock.withLock {
            val alarms = dao.getRemindersOf(documentId)
            dao.deleteDocument(documentId)
            alarms.forEach { reminders.cancel(it.id) }
            files.deleteDocument(documentId)
        }
    }

    /** To the last one, even if the app's screen is closed meanwhile. */
    suspend fun deleteDocuments(documentIds: List<Long>): Unit = toTheEnd { documentIds.forEach { deleteDocument(it) } }

    // ------------------------------------------------------------------ reminders

    /** Returns false if the same reminder is already set. */
    suspend fun addReminder(documentId: Long, title: String, message: String, triggerAt: Long): Boolean = toTheEnd {
        if (dao.countReminders(documentId, triggerAt, message) > 0) return@toTheEnd false
        val reminder = ReminderEntity(documentId = documentId, title = title, message = message, triggerAt = triggerAt)
        reminders.schedule(reminder.copy(id = dao.insertReminder(reminder)))
        true
    }

    suspend fun deleteReminder(id: Long): Unit = toTheEnd {
        reminders.cancel(id)
        dao.deleteReminder(id)
    }

    // ------------------------------------------------------------------ helpers

    private fun render(documentId: Long, originalPath: String, look: Look): String {
        if (look.filter == PageFilter.ORIGINAL && look.edges == null && look.marks.isEmpty()) return originalPath
        val source = ImageProcessor.decode(originalPath)
        val filtered = ImageProcessor.applyFilter(source, look.filter, look.edges)
        if (filtered !== source) source.recycle()
        val signed = SignWork.signed(filtered, look.marks, files.folderOf(documentId))
        val out = files.newPageFile(documentId, if (look.filter == PageFilter.ORIGINAL) "clean" else look.filter.name.lowercase(Locale.ROOT))
        ImageProcessor.save(signed, out)
        signed.recycle()
        return out.path
    }

    private fun millisOf(day: LocalDate): Long = day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Removes a file that was just written if the step that needed it fails. */
    private inline fun <T> orDelete(path: String?, step: () -> T): T = try {
        step()
    } catch (e: Exception) {
        files.delete(path)
        throw e
    }

    private companion object {
        const val TAG = "DocumentRepository"

        /** Goes up whenever reading a page, or understanding its text, gets better. */
        const val READING_VERSION = 5
    }
}
