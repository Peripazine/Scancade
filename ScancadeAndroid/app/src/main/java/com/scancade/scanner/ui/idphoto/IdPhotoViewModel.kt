package com.scancade.scanner.ui.idphoto

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scancade.scanner.AppContainer
import com.scancade.scanner.data.reason
import com.scancade.scanner.export.ExportFormat
import com.scancade.scanner.export.ExportResult
import com.scancade.scanner.idphoto.PhotoFrame
import com.scancade.scanner.idphoto.SheetPlan
import com.scancade.scanner.transfer.PairingInfo
import com.scancade.scanner.ui.ComputerTransfer
import com.scancade.scanner.ui.Events
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Makes the print sheet that the screen describes, and hands it on. */
class IdPhotoViewModel(private val container: AppContainer) : ViewModel() {

    val plan: StateFlow<SheetPlan> = container.settings.sheetPlan
    val pairedComputer: StateFlow<PairingInfo?> = container.settings.pairedComputer
    val computer = ComputerTransfer(container, viewModelScope)

    val messages = Events<String>()
    val share = Events<ExportResult>()

    private var making: Job? = null
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    fun setPlan(value: SheetPlan) = container.settings.setSheetPlan(value)

    fun share(photo: String, frame: PhotoFrame, format: ExportFormat) =
        make(photo, frame, format, "The sheet could not be made.") { share.send(it) }

    /** Saves the sheet in the phone's Downloads. */
    fun download(photo: String, frame: PhotoFrame, format: ExportFormat) =
        make(photo, frame, format, "The sheet could not be saved.") { messages.send(container.downloads.keep(it)) }

    private fun make(photo: String, frame: PhotoFrame, format: ExportFormat, whenItFails: String, use: suspend (ExportResult) -> Unit) {
        if (_busy.value) return
        _busy.value = true
        making = viewModelScope.launch {
            try {
                use(container.sheetMaker.make(photo, frame, plan.value, format))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages.send("$whenItFails ${e.reason()}")
            } finally {
                _busy.value = false
            }
        }
    }

    /** Stops making the sheet; with very many photos that can take a while. */
    fun stop() {
        making?.cancel()
    }

    fun send(photo: String, frame: PhotoFrame, format: ExportFormat, info: PairingInfo) {
        val chosen = plan.value
        computer.send(info) { container.sheetMaker.make(photo, frame, chosen, format) }
    }

    fun onPairingScanned(raw: String, photo: String, frame: PhotoFrame, format: ExportFormat) {
        val info = PairingInfo.fromJson(raw)
        if (info == null) messages.send("That is not a Scancade desktop QR code.") else send(photo, frame, format, info)
    }
}
