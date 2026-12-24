package com.scancade.scanner.ui

import android.os.Build
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.activity.addCallback
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.scancade.scanner.R
import com.scancade.scanner.ui.pixel.Px
import java.util.UUID

/**
 * A window over everything else, as large as the screen, with its content clear of the bars and of the camera.
 *
 * Compose's own dialog isn't used for this: it makes itself as tall as the whole screen, and since Android 15 it is then
 * moved down to below the status bar, so that its end is under the edge of the screen, out of reach. This window is laid
 * out like the main one: Android makes it exactly as large as there is room, on every screen.
 */
@Composable
fun FullScreenDialog(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val owner = LocalView.current
    val parent = rememberCompositionContext()
    val shown by rememberUpdatedState(content)
    val dismiss by rememberUpdatedState(onDismiss)
    // What is in the window is kept under this name while the phone is turned.
    val name = rememberSaveable { "FullScreen:${UUID.randomUUID()}" }
    val window = remember(owner) {
        FullScreenWindow(owner, parent, name, onBack = { dismiss() }) {
            Box(Modifier.fillMaxSize().background(Px.Night).safeDrawingPadding()) { shown() }
        }
    }
    DisposableEffect(window) {
        window.show()
        onDispose {
            window.dismiss()
            window.view.disposeComposition()
        }
    }
}

private class FullScreenWindow(owner: View, parent: CompositionContext, name: String, onBack: () -> Unit, content: @Composable () -> Unit) :
    ComponentDialog(owner.context, R.style.Theme_Scancade_FullScreen) {

    val view = ComposeView(context)

    init {
        window?.let {
            WindowCompat.setDecorFitsSystemWindows(it, false)
            // Older phones don't say how high the keyboard is without this.
            @Suppress("DEPRECATION")
            it.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            if (Build.VERSION.SDK_INT >= 29) it.isNavigationBarContrastEnforced = false
        }
        view.setTag(androidx.compose.ui.R.id.compose_view_saveable_id_tag, name)
        view.setViewTreeLifecycleOwner(owner.findViewTreeLifecycleOwner())
        view.setViewTreeViewModelStoreOwner(owner.findViewTreeViewModelStoreOwner())
        view.setViewTreeSavedStateRegistryOwner(owner.findViewTreeSavedStateRegistryOwner())
        view.setParentCompositionContext(parent)
        view.setContent(content)
        setContentView(view)
        onBackPressedDispatcher.addCallback(this) { onBack() }
    }
}
