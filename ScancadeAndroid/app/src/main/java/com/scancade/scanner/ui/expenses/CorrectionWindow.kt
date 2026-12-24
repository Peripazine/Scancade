package com.scancade.scanner.ui.expenses

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.scancade.scanner.data.PageEntity
import com.scancade.scanner.expenses.Expense
import com.scancade.scanner.expenses.ExpenseDraft
import com.scancade.scanner.ui.FullScreenDialog
import com.scancade.scanner.ui.page.ZoomableImage
import com.scancade.scanner.ui.pixel.PixelButton
import com.scancade.scanner.ui.pixel.PixelIconButton
import com.scancade.scanner.ui.pixel.PixelIcons
import com.scancade.scanner.ui.pixel.PixelTag
import com.scancade.scanner.ui.pixel.PixelTopBar
import com.scancade.scanner.ui.pixel.pixelPanel
import java.io.File
import java.time.LocalDate

private val draftSaver = listSaver<ExpenseDraft, Any>(
    save = { listOf(it.shop, it.date.toEpochDay(), it.amount, it.currency, it.isInvoice) },
    restore = { ExpenseDraft(it[0] as String, LocalDate.ofEpochDay(it[1] as Long), it[2] as String, it[3] as String, it[4] as Boolean) },
)

/** Puts right what was read from a receipt or invoice. */
@Composable
internal fun CorrectionWindow(expense: Expense, pages: List<PageEntity>, onSave: (Expense) -> Unit, onDismiss: () -> Unit) {
    var draft by rememberSaveable(expense.id, stateSaver = draftSaver) { mutableStateOf(ExpenseDraft(expense)) }
    val save = {
        if (!draft.wrong) {
            val changed = draft.of(expense)
            if (changed != expense) onSave(changed)
            onDismiss()
        }
    }
    BesideScan("Correct it", pages, save, canSave = !draft.wrong, onDismiss) { ExpenseFields(draft, { draft = it }, onDone = {}) }
}

/** The scan above and the [fields] with what was read from it below, so that both can be compared while it is put right. */
@Composable
internal fun BesideScan(title: String, pages: List<PageEntity>, onSave: () -> Unit, canSave: Boolean, onDismiss: () -> Unit, fields: @Composable () -> Unit) {
    // On a small phone with large letters the title needs the room of the picture on the button.
    val tight = LocalConfiguration.current.run { screenWidthDp / fontScale < 230 }
    FullScreenDialog(onDismiss) {
        Column(Modifier.fillMaxSize()) {
            PixelTopBar(title, onBack = onDismiss) { PixelButton("Save", onSave, icon = if (tight) null else PixelIcons.Check, enabled = canSave) }
            BoxWithConstraints(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                val below: @Composable (Modifier) -> Unit = { modifier -> Column(modifier.verticalScroll(rememberScrollState()).padding(bottom = 4.dp)) { fields() } }
                if (maxWidth > maxHeight * 1.2f && maxWidth > 480.dp) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        ScanPicture(pages, Modifier.weight(1f).fillMaxHeight())
                        below(Modifier.weight(1f))
                    }
                } else {
                    // Above the keyboard there is little room left; the scan then keeps a part of it.
                    val most = maxHeight * 0.62f
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        ScanPicture(pages, Modifier.weight(1f).fillMaxWidth())
                        below(Modifier.fillMaxWidth().heightIn(max = most))
                    }
                }
            }
        }
    }
}

@Composable
private fun ScanPicture(pages: List<PageEntity>, modifier: Modifier) {
    var at by rememberSaveable { mutableIntStateOf(0) }
    BoxWithConstraints(modifier.pixelPanel().padding(4.dp), contentAlignment = Alignment.Center) {
        val small = maxHeight < 240.dp
        val page = pages.getOrNull(at.coerceIn(0, (pages.size - 1).coerceAtLeast(0))) ?: return@BoxWithConstraints
        var zoomed by rememberSaveable(page.id) { mutableStateOf(false) }
        key(page.imagePath) { ZoomableImage(File(page.imagePath), { zoomed = it }, Modifier.fillMaxSize()) }
        if (!zoomed && !small) PixelTag("Pinch to zoom", Modifier.align(Alignment.BottomCenter).padding(6.dp))
        if (pages.size > 1) {
            if (at > 0) PixelIconButton(PixelIcons.Back, "Previous page", { at-- }, Modifier.align(Alignment.CenterStart))
            if (at < pages.size - 1) PixelIconButton(PixelIcons.Back, "Next page", { at++ }, Modifier.align(Alignment.CenterEnd).graphicsLayer { scaleX = -1f })
        }
    }
}
