package com.scancade.scanner.desktop.expenses

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.desktop.Memory
import com.scancade.scanner.desktop.edit.EditPage
import com.scancade.scanner.desktop.edit.Editor
import com.scancade.scanner.desktop.edit.NewFiles
import com.scancade.scanner.desktop.edit.Opening
import com.scancade.scanner.desktop.receive.FileNames
import com.scancade.scanner.desktop.windows.PageReader
import com.scancade.scanner.expenses.Currencies
import com.scancade.scanner.expenses.Expense
import com.scancade.scanner.expenses.ExpenseReport
import com.scancade.scanner.expenses.ReportFormat
import com.scancade.scanner.expenses.ReportType
import com.scancade.scanner.imaging.Raster
import com.scancade.scanner.smart.DocAnalyzer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.time.ZoneId

/** One file, which is one receipt or invoice: its pages, and what was read from them or typed instead. */
data class Receipt(
    val id: Long,
    val file: Path,
    val pages: List<EditPage>,
    val shop: String,
    val date: LocalDate,
    val amount: BigDecimal?,
    /** Null if none was read. */
    val currency: String?,
    val isInvoice: Boolean,
    val reading: Boolean = true,
    /** The user says what is on it, so reading it doesn't change that any more. */
    val corrected: Boolean = false,
)

/**
 * The receipts for a report. They stay until they are taken off the list or Scancade closes. Changed on the window's
 * thread; the slow work goes to the background by itself.
 */
class Receipts(
    /** Pages taken out of PDFs wait here; the folder goes with the list. */
    val work: Path,
    /** Reads text, if this computer can. Only asked for once there is something to read. */
    private val reader: () -> PageReader?,
) {
    var all by mutableStateOf<List<Receipt>>(emptyList())
        private set

    /** What the user has unticked. */
    var left by mutableStateOf<Set<Long>>(emptySet())
    var title by mutableStateOf(ExpenseReport.USUAL_TITLE)
    var format by mutableStateOf(ReportFormat.EXCEL)

    /** There is something here that would be lost, because no report has been made of it. */
    var unsaved by mutableStateOf(false)
        private set

    /** This computer has nothing to read text with. */
    var blind by mutableStateOf(false)
        private set

    val expenses: List<Expense>
        get() {
            val usual = Currencies.usual(all.map { it.currency })
            return all.map { Expense(it.id, it.date, it.shop, it.isInvoice, it.amount, it.currency ?: usual, it.file.fileName.toString()) }
        }

    val report: ExpenseReport get() = ExpenseReport(title, expenses.filter { it.id !in left })

    /** Draws and reads the pages; it holds none itself. */
    private val pages by lazy { Editor(title = "", suggestedName = "", pages = emptyList(), work = work, reader = reader()) }
    private val oneAtATime = Mutex()

    /** Puts these files on the list, each as one receipt. Returns what went wrong, or null. [readNew] then reads them. */
    suspend fun add(files: List<Path>): String? {
        val known = all.map { it.file }.toSet()
        val new = files.distinct().filter { it !in known }
        if (new.isEmpty()) return if (files.size == 1) "\"${files.single().fileName}\" is on the list already." else "These are on the list already."
        val problems = mutableListOf<String>()
        val opened = withContext(Dispatchers.IO) {
            new.mapNotNull { file ->
                val opened = Opening.finished(file, work)
                problems += opened.problems
                if (opened.pages.isEmpty()) null else unread(file, opened.pages)
            }
        }
        if (opened.isNotEmpty()) {
            all = all + opened
            unsaved = true
        }
        return Opening.Opened(emptyList(), problems).problem
    }

    /** Before anything is read: a scan from the phone says in its name what it is, as it may have been corrected there. */
    private fun unread(file: Path, pages: List<EditPage>): Receipt {
        val said = fromName(file.fileName.toString().substringBeforeLast('.'))
        val day = runCatching { Files.getLastModifiedTime(file).toInstant().atZone(ZoneId.systemDefault()).toLocalDate() }.getOrElse { LocalDate.now() }
        return Receipt(EditPage.newId(), file, pages, said?.shop.orEmpty(), said?.date ?: day, null, null, said?.isInvoice ?: false)
    }

    /** Reads one after another what hasn't been read yet. */
    suspend fun readNew() = oneAtATime.withLock {
        while (true) {
            val next = all.firstOrNull { it.reading } ?: break
            val read = withContext(Dispatchers.Default) {
                try {
                    read(next)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    next // Then everything is typed.
                }
            }
            blind = !pages.canRead
            all = all.map { if (it.id != next.id) it else (if (it.corrected) it else read).copy(reading = false) }
        }
        Memory.freeSoon()
    }

    private fun read(receipt: Receipt): Receipt {
        val texts = pages.read(receipt.pages.take(MOST_PAGES))
        if (texts.isEmpty()) return receipt
        val paid = setOf(DocCategory.RECEIPT, DocCategory.INVOICE)
        val found = DocAnalyzer.analyze(texts).let { if (it.category in paid) it else DocAnalyzer.analyze(texts, knownType = DocCategory.RECEIPT) }
        val said = fromName(receipt.file.fileName.toString().substringBeforeLast('.'))
        return receipt.copy(
            shop = said?.shop ?: found.merchant.orEmpty(),
            date = said?.date ?: found.mainDate ?: receipt.date,
            amount = found.total?.amount?.takeIf { it.isFinite() }?.let { BigDecimal.valueOf(it).setScale(2, RoundingMode.HALF_UP) },
            currency = found.total?.currency,
            isInvoice = said?.isInvoice ?: (found.category == DocCategory.INVOICE),
        )
    }

    fun correct(expense: Expense) {
        all = all.map {
            if (it.id != expense.id) it
            else it.copy(shop = expense.shop, date = expense.date, amount = expense.amount, currency = expense.currency, isInvoice = expense.isInvoice, corrected = true)
        }
        unsaved = true
    }

    /** Off the list. The file itself stays where it is. */
    fun remove(id: Long) {
        all = all.filter { it.id != id }
        left = left - id
        if (all.isEmpty()) unsaved = false
    }

    fun clear() {
        all = emptyList()
        left = emptySet()
        title = ExpenseReport.USUAL_TITLE
        unsaved = false
    }

    /** A page for the screen, its longer side at most [maxDim]. Slow: call it off the window's thread. */
    fun draw(page: EditPage, maxDim: Int): Raster = pages.render(page, maxDim)

    /** Makes the file in [folder], never over an existing one. */
    suspend fun save(folder: Path, letters: () -> ReportType): List<Path> {
        val report = report
        val format = format
        // A title such as "Costs 10/2026" is no path.
        val name = FileNames.sanitize("${format.nameOf(report)}.${format.ending}".replace(Regex("""[/\\]"""), "-"), format.mime)
        val made = withContext(Dispatchers.Default) {
            NewFiles.all(folder) { write(name) { format.write(report, letters(), it) } }
        }
        unsaved = false
        return made
    }

    internal class Said(val shop: String, val date: LocalDate, val isInvoice: Boolean)

    companion object {
        private const val MOST_PAGES = 10

        private val phonesName = Regex("""(Receipt|Invoice) - (.+) - (\d{1,2} \p{L}{3} \d{4})(?: \(\d+\))?""")

        /** What the phone calls the file of a receipt: "Receipt - Corner Shop - 18 Dec 2026". */
        internal fun fromName(name: String): Said? {
            val (type, shop, day) = phonesName.matchEntire(name)?.destructured ?: return null
            val date = runCatching { LocalDate.parse(day, DocAnalyzer.displayDate) }.getOrNull() ?: return null
            return Said(shop, date, type == DocCategory.INVOICE.label)
        }
    }
}
