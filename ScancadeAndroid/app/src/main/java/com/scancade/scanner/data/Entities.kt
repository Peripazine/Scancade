package com.scancade.scanner.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.scancade.scanner.expenses.Expense
import com.scancade.scanner.smart.DocAnalyzer
import com.scancade.scanner.smart.DocInsights
import com.scancade.scanner.smart.Money
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Saved by name, so these names must not change. */
enum class PageFilter(val label: String) {
    ORIGINAL("Original"),
    MAGIC("Magic color"),
    NO_SHADOWS("No shadows"),
    LIGHTEN("Lighten"),
    SHARPEN("Sharpen"),
    GRAYSCALE("Grayscale"),
    BLACK_WHITE("B&W"),
    WARM_PAPER("Warm paper"),
    INVERT("Invert"),
    PIXEL_ART("Pixel art");

    companion object {
        fun of(name: String?): PageFilter = entries.firstOrNull { it.name == name } ?: ORIGINAL
    }
}

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val category: String = DocCategory.OTHER.name,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** True until the user renames the document; while true, smart naming may update the title. */
    val autoNamed: Boolean = true,
    /** Main date printed on the document (receipt date, issue date...), epoch millis. */
    val docDate: Long? = null,
    val totalAmount: Double? = null,
    val currency: String? = null,
    val merchant: String? = null,
    /** The user picked the type, so reading the text again doesn't change it, not even from "Document". */
    @ColumnInfo(defaultValue = "0") val typeChosen: Boolean = false,
    /** The user corrected the shop, the date or the total, so reading the text again doesn't change them. */
    @ColumnInfo(defaultValue = "0") val corrected: Boolean = false,
    /** What the user said about the dates on it ([com.scancade.scanner.smart.DateEdits]), or null if nothing. */
    val dateEdits: String? = null,
)

/** Kept outside the entity so Room never tries to store it. */
/** A scan is saved as "Document" until its type is known; it only is one if the user says so. */
val DocumentEntity.categoryEnum: DocCategory get() = DocCategory.of(category).let { if (it == DocCategory.OTHER && !typeChosen) DocCategory.UNKNOWN else it }

/** The shop as read from a receipt, or as the user corrected it, there or by renaming the receipt. */
val DocumentEntity.shop: String? get() = if (autoNamed || corrected) merchant else DocAnalyzer.shopInTitle(title, merchant) ?: merchant

/** The date on it, or else when it was scanned. */
val DocumentEntity.shownDate: Long get() = docDate ?: createdAt

val DocumentEntity.day: LocalDate get() = Instant.ofEpochMilli(shownDate).atZone(ZoneId.systemDefault()).toLocalDate()

/** As it goes into the expense report; [usual] is the currency if none was read. */
fun DocumentEntity.asExpense(usual: String) = Expense(
    id = id,
    date = day,
    shop = shop.orEmpty(),
    isInvoice = categoryEnum == DocCategory.INVOICE,
    amount = totalAmount?.takeIf { it.isFinite() }?.let { BigDecimal.valueOf(it).setScale(2, RoundingMode.HALF_UP) },
    currency = currency ?: usual,
    scan = title,
)

/** With what the user corrected in place of what was read. */
fun DocInsights.correctedBy(doc: DocumentEntity?): DocInsights =
    if (doc?.corrected != true) this else copy(total = doc.totalAmount?.let { Money(it, doc.currency) }, mainDate = doc.docDate?.let { doc.day }, merchant = doc.merchant)

@Entity(
    tableName = "pages",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("documentId")],
)
data class PageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val documentId: Long,
    val position: Int,
    /** The cropped page as it came out of the scanner (or after rotation). */
    val originalPath: String,
    /** The page with the current filter applied. This is what is shown and exported. */
    val imagePath: String,
    val filter: String = PageFilter.ORIGINAL.name,
    val ocrText: String? = null,
    /** How sure the reader was of each word of [ocrText] ([com.scancade.scanner.smart.PageText]). */
    val ocrSure: String? = null,
    /** How large the letters of each line of [ocrText] are beside the rest, which tells a title from other text. */
    val ocrSizes: String? = null,
    /** Where the background is hidden around the page ([com.scancade.scanner.imaging.PageEdges]), or null if it isn't. */
    val edges: String? = null,
    /** The signatures and stamps on it ([com.scancade.scanner.sign.PlacedMark]). Their pictures are in the document's folder. */
    val marks: String? = null,
)

val PageEntity.filterEnum: PageFilter get() = PageFilter.of(filter)

@Entity(
    tableName = "reminders",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("documentId")],
)
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val documentId: Long,
    val title: String,
    val message: String,
    val triggerAt: Long,
)

data class DocumentSummary(
    @Embedded val document: DocumentEntity,
    val coverPath: String?,
    val pageCount: Int,
)

data class ReminderWithDoc(
    @Embedded val reminder: ReminderEntity,
    val documentTitle: String,
)
