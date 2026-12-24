package com.scancade.scanner.ui

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.ViewRootForTest
import org.robolectric.shadows.ShadowDialog

/**
 * A phone lays every window out again before it draws the next frame. Robolectric draws none, so a small window
 * with a text field in it would be waited for until the test gives up. This does what the next frame would do,
 * whenever nothing else is left to do. Call it on the main thread.
 */
fun layOutWindowsWhenIdle() = Looper.myQueue().addIdleHandler {
    for (dialog in ShadowDialog.getShownDialogs()) if (dialog.isShowing) dialog.window?.decorView?.let(::layOut)
    true
}

@OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
private fun layOut(view: View) {
    if (view is ViewRootForTest && view.isAttachedToWindow && view.hasPendingMeasureOrLayout) view.measureAndLayoutForTest()
    if (view is ViewGroup) for (i in 0 until view.childCount) layOut(view.getChildAt(i))
}
