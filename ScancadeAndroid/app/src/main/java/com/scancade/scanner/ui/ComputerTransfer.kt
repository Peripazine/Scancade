package com.scancade.scanner.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.scancade.scanner.AppContainer
import com.scancade.scanner.data.reason
import com.scancade.scanner.export.ExportResult
import com.scancade.scanner.transfer.PairingInfo
import com.scancade.scanner.ui.pixel.ButtonKind
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.Px
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface TransferState {
    data object Idle : TransferState
    data object Preparing : TransferState
    data class Connecting(val computer: String) : TransferState
    data class Sending(val computer: String, val index: Int, val count: Int, val progress: Float) : TransferState
    data class Done(val computer: String, val count: Int, val redacted: Int) : TransferState
    data class Failed(val message: String) : TransferState
}

/** Makes files and sends them to the user's computer, one transfer at a time, for as long as [scope] lives. */
class ComputerTransfer(private val container: AppContainer, private val scope: CoroutineScope) {

    private val settings = container.settings
    private val _state = MutableStateFlow<TransferState>(TransferState.Idle)
    val state: StateFlow<TransferState> = _state.asStateFlow()
    private var job: Job? = null

    fun send(info: PairingInfo, prepare: suspend () -> ExportResult) {
        job?.cancel()
        _state.value = TransferState.Preparing
        job = scope.launch {
            var exported: ExportResult? = null
            try {
                val result = prepare()
                exported = result

                _state.value = TransferState.Connecting(info.name)
                val connection = container.transfer.connect(info)
                val count = result.files.size
                result.files.forEachIndexed { index, file ->
                    container.transfer.sendFile(connection, info, file, result.mime, result.folder, result.type) { sent, total ->
                        val progress = if (total == 0L) 1f else sent.toFloat() / total
                        // Comes from another thread; after "Cancel" it must not bring the window back.
                        _state.update { state ->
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
                _state.value = TransferState.Done(connection.name, count, result.redactedCount)
            } catch (e: CancellationException) {
                // Whoever cancelled (the user, or a newer transfer) has already set the state.
                throw e
            } catch (e: Exception) {
                _state.value = TransferState.Failed(e.reason())
            } finally {
                exported?.delete()
            }
        }
    }

    fun cancel() {
        job?.cancel()
        _state.value = TransferState.Idle
    }

    fun dismiss() {
        _state.value = TransferState.Idle
    }

    fun forgetComputer() = settings.setPairedComputer(null)
}

/** Asks which computer to send something to that needs no other choices. */
@Composable
internal fun ComputerSheet(paired: PairingInfo?, about: String, onDismiss: () -> Unit, onSend: (PairingInfo) -> Unit, onScanQr: () -> Unit, onForget: () -> Unit) {
    PixelSheet("Send to computer", onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(about, style = MaterialTheme.typography.bodySmall, color = Px.Muted)
            ComputerChoice(paired, enabled = true, onSend, onScanQr, onForget)
        }
    }
}

/** Which computer to send to: the one this phone knows, or another one by its QR code. */
@Composable
fun ComputerChoice(paired: PairingInfo?, enabled: Boolean, onSend: (PairingInfo) -> Unit, onScanQr: () -> Unit, onForget: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (paired != null) {
            PixelButton("Send to ${paired.name}", { onSend(paired) }, Modifier.fillMaxWidth(), icon = PixelIcons.Computer, enabled = enabled)
        }
        PixelButton(
            "Scan QR code on computer",
            onScanQr,
            Modifier.fillMaxWidth(),
            icon = PixelIcons.QrCode,
            enabled = enabled,
            kind = if (paired == null) ButtonKind.PRIMARY else ButtonKind.SECONDARY,
        )
        if (paired != null) {
            PixelButton("Forget ${paired.name}", onForget, Modifier.fillMaxWidth(), kind = ButtonKind.SECONDARY)
        }
        Text(
            "Open the Scancade desktop app and choose Receive. Your phone and computer must be on the same Wi-Fi. " +
                "Files go straight to the computer, encrypted, never through the internet.",
            style = MaterialTheme.typography.bodySmall,
            color = Px.Muted,
        )
    }
}
