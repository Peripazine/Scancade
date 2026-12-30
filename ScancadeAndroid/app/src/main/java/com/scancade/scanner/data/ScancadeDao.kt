package com.scancade.scanner.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ScancadeDao {

    // ---- Documents ----

    @Query(
        """
        SELECT d.*,
            (SELECT p.imagePath FROM pages p WHERE p.documentId = d.id ORDER BY p.position LIMIT 1) AS coverPath,
            (SELECT COUNT(*) FROM pages p WHERE p.documentId = d.id) AS pageCount
        FROM documents d
        ORDER BY d.updatedAt DESC
        """
    )
    fun observeSummaries(): Flow<List<DocumentSummary>>

    /** Offline full-text search: title, merchant and the text of every page. Pass [query] through [searchText]. */
    @Query(
        """
        SELECT d.*,
            (SELECT p.imagePath FROM pages p WHERE p.documentId = d.id ORDER BY p.position LIMIT 1) AS coverPath,
            (SELECT COUNT(*) FROM pages p WHERE p.documentId = d.id) AS pageCount
        FROM documents d
        WHERE d.title LIKE '%' || :query || '%' ESCAPE '\'
           OR d.merchant LIKE '%' || :query || '%' ESCAPE '\'
           OR d.id IN (SELECT documentId FROM pages WHERE ocrText LIKE '%' || :query || '%' ESCAPE '\')
        ORDER BY d.updatedAt DESC
        """
    )
    fun searchSummaries(query: String): Flow<List<DocumentSummary>>

    @Insert
    suspend fun insertDocument(document: DocumentEntity): Long

    // Updates touch only their own columns: naming and reading a scan runs in the background,
    // and must not undo a rename or a type the user picked a moment earlier.

    @Query("UPDATE documents SET title = :title, autoNamed = 0, updatedAt = :now WHERE id = :id")
    suspend fun rename(id: Long, title: String, now: Long)

    @Query("UPDATE documents SET title = :title WHERE id = :id AND autoNamed = 1")
    suspend fun setAutoTitle(id: Long, title: String)

    @Query("UPDATE documents SET category = :category, typeChosen = 1, updatedAt = :now WHERE id = :id")
    suspend fun setCategory(id: Long, category: String, now: Long)

    @Query("UPDATE documents SET category = :category WHERE id = :id AND category = 'OTHER' AND typeChosen = 0")
    suspend fun setCategoryIfUnset(id: Long, category: String)

    @Query("UPDATE documents SET docDate = :docDate, totalAmount = :total, currency = :currency, merchant = :merchant WHERE id = :id AND corrected = 0")
    suspend fun setDetails(id: Long, docDate: Long?, total: Double?, currency: String?, merchant: String?)

    /** What the user says is on it, which counts from now on. */
    @Query(
        "UPDATE documents SET docDate = :docDate, totalAmount = :total, currency = :currency, merchant = :merchant, corrected = 1, " +
            "category = :category, typeChosen = 1, updatedAt = :now WHERE id = :id"
    )
    suspend fun correct(id: Long, docDate: Long, total: Double?, currency: String, merchant: String?, category: String, now: Long)

    @Query("UPDATE documents SET dateEdits = :edits, updatedAt = :now WHERE id = :id")
    suspend fun setDateEdits(id: Long, edits: String?, now: Long)

    @Query("UPDATE documents SET docDate = :docDate WHERE id = :id")
    suspend fun setDocDate(id: Long, docDate: Long)

    /** The newest titles the user has typed: words they use. */
    @Query("SELECT title FROM documents WHERE autoNamed = 0 ORDER BY updatedAt DESC LIMIT 200")
    suspend fun getTypedTitles(): List<String>

    @Query("SELECT id FROM documents WHERE autoNamed = 1")
    suspend fun getAutoNamed(): List<Long>

    @Query("SELECT * FROM documents WHERE id = :id")
    fun observeDocument(id: Long): Flow<DocumentEntity?>

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun getDocument(id: Long): DocumentEntity?

    /** Its pages and reminders go with it (foreign keys). */
    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun deleteDocument(id: Long)

    @Query("UPDATE documents SET updatedAt = :now WHERE id = :id")
    suspend fun touchDocument(id: Long, now: Long)

    @Query("SELECT * FROM documents WHERE category = 'RECEIPT' OR category = 'INVOICE' ORDER BY COALESCE(docDate, createdAt) DESC")
    fun observeExpenseDocuments(): Flow<List<DocumentEntity>>

    // ---- Pages ----

    @Insert
    suspend fun insertPage(page: PageEntity): Long

    @Transaction
    suspend fun appendPage(page: PageEntity): Long = insertPage(page.copy(position = maxPosition(page.documentId) + 1))

    @Query("UPDATE pages SET ocrText = :text, ocrSure = :sure, ocrSizes = :sizes WHERE id = :id")
    suspend fun setPageText(id: Long, text: String, sure: String?, sizes: String? = null)

    @Query("UPDATE pages SET originalPath = :originalPath, imagePath = :imagePath, filter = :filter, edges = :edges, marks = :marks WHERE id = :id")
    suspend fun setPageImage(id: Long, originalPath: String, imagePath: String, filter: String, edges: String?, marks: String?)

    @Query("UPDATE pages SET position = :position WHERE id = :id")
    suspend fun setPagePosition(id: Long, position: Int)

    @Transaction
    suspend fun setPageOrder(pageIds: List<Long>) {
        pageIds.forEachIndexed { position, id -> setPagePosition(id, position) }
    }

    @Query("DELETE FROM pages WHERE id = :id")
    suspend fun deletePage(id: Long)

    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY position")
    fun observePages(documentId: Long): Flow<List<PageEntity>>

    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY position")
    suspend fun getPages(documentId: Long): List<PageEntity>

    /** Pages whose text was never read, because the app was closed too early. */
    @Query("SELECT * FROM pages WHERE ocrText IS NULL ORDER BY documentId, position")
    suspend fun getUnreadPages(): List<PageEntity>

    @Query("SELECT * FROM pages ORDER BY documentId, position")
    suspend fun getAllPages(): List<PageEntity>

    @Query("SELECT * FROM pages WHERE id = :id")
    suspend fun getPage(id: Long): PageEntity?

    @Query("SELECT COALESCE(MAX(position), -1) FROM pages WHERE documentId = :documentId")
    suspend fun maxPosition(documentId: Long): Int

    // ---- Reminders ----

    @Insert
    suspend fun insertReminder(reminder: ReminderEntity): Long

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun deleteReminder(id: Long)

    @Query("SELECT COUNT(*) FROM reminders WHERE documentId = :documentId AND triggerAt = :triggerAt AND message = :message")
    suspend fun countReminders(documentId: Long, triggerAt: Long, message: String): Int

    @Query("SELECT * FROM reminders WHERE id = :id")
    suspend fun getReminder(id: Long): ReminderEntity?

    @Query("SELECT * FROM reminders WHERE triggerAt > :now")
    suspend fun getRemindersAfter(now: Long): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE documentId = :documentId ORDER BY triggerAt")
    fun observeRemindersOf(documentId: Long): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE documentId = :documentId")
    suspend fun getRemindersOf(documentId: Long): List<ReminderEntity>

    @Query(
        """
        SELECT r.*, d.title AS documentTitle
        FROM reminders r INNER JOIN documents d ON d.id = r.documentId
        ORDER BY r.triggerAt
        """
    )
    fun observeAllReminders(): Flow<List<ReminderWithDoc>>
}

/** Makes "%" and "_" mean themselves in a search, instead of "anything". */
fun searchText(typed: String): String = typed.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
