package com.scancade.scanner.export

import android.content.res.Resources
import com.scancade.scanner.R
import com.scancade.scanner.data.FileStore
import com.scancade.scanner.expenses.ExpenseReport
import com.scancade.scanner.expenses.PixelType
import com.scancade.scanner.expenses.ReportFormat
import com.scancade.scanner.expenses.ReportType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Turns an expense report into a file to share, download or send. */
class ReportMaker(private val files: FileStore, private val resources: Resources) {

    /** The app's own letters, which are put into the PDF as well. */
    val type: ReportType by lazy { ReportType(letters("ScancadePixel", R.font.scancade_pixel), letters("ScancadeTitle", R.font.scancade_title)) }

    private fun letters(name: String, font: Int) = PixelType(name, resources.openRawResource(font).use { it.readBytes() })

    suspend fun make(report: ExpenseReport, format: ReportFormat): ExportResult = withContext(Dispatchers.IO) {
        val file = File(files.newExportFolder(), "${Exporter.safeFileName(format.nameOf(report))}.${format.ending}")
        file.outputStream().buffered().use { format.write(report, type, it) }
        ExportResult(listOf(file), format.mime, 0)
    }
}
