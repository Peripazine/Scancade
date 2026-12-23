package com.scancade.scanner.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Things that happen once: show a message, open the share menu. They wait until the screen is
 * visible, so nothing is lost (or done behind the user's back) while the app is in the background
 * or the phone is being turned.
 */
class Events<T> {
    private val channel = Channel<T>(Channel.UNLIMITED)
    internal val flow = channel.receiveAsFlow()

    fun send(event: T) {
        channel.trySend(event)
    }
}

@Composable
fun <T> HandleEvents(events: Events<T>, handle: (T) -> Unit) {
    val current by rememberUpdatedState(handle)
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(events, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) { events.flow.collect { current(it) } }
    }
}
