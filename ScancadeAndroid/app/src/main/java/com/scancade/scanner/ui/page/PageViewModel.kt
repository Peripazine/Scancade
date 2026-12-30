package com.scancade.scanner.ui.page

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scancade.scanner.AppContainer
import com.scancade.scanner.data.PageEntity
import com.scancade.scanner.data.reason
import com.scancade.scanner.ui.capture.ChosenPage
import com.scancade.scanner.ui.Events
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

class PageViewModel(private val documentId: Long, container: AppContainer) : ViewModel() {

    private val repository = container.repository

    val pages: StateFlow<List<PageEntity>?> = repository.observePages(documentId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val processing: StateFlow<Boolean> = repository.processing
        .map { documentId in it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _working = MutableStateFlow(false)
    val working: StateFlow<Boolean> = _working.asStateFlow()

    val messages = Events<String>()

    private val _editProblem = MutableStateFlow<String?>(null)
    /** Why the last edit could not be saved; shown on the edit screen, which stays open. */
    val editProblem: StateFlow<String?> = _editProblem.asStateFlow()

    /** The id of each page whose edit was saved. */
    val edited = Events<Long>()

    fun startEditing() {
        _editProblem.value = null
    }

    /** [cleaned] is the page as a new file, if something was taken off it. */
    internal fun reshape(pageId: Long, cleaned: String?, chosen: ChosenPage) {
        if (_working.value) return
        _working.value = true
        _editProblem.value = null
        viewModelScope.launch {
            try {
                repository.reshape(pageId, chosen.shape, chosen.filter, chosen.edges, cleaned, chosen.marks)
                cleaned?.let { File(it).delete() }
                edited.send(pageId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _editProblem.value = e.reason()
            } finally {
                _working.value = false
            }
        }
    }

    fun rotate(pageId: Long) = work { repository.rotate(pageId) }

    fun delete(pageId: Long) = work { repository.deletePage(pageId) }

    private fun work(block: suspend () -> Unit) {
        // The buttons are off while working, but two taps can arrive before that shows.
        if (_working.value) return
        _working.value = true
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.send(e.reason())
            } finally {
                _working.value = false
            }
        }
    }
}
