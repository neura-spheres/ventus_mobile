package com.ardia.android.reading

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The first time something asks for AI that isn't here yet, setting it up is offered before the page opens. */
internal object AiInvite {
    /** What was asked for. It isn't lost: it happens after "Not Now", or on the way back from Settings. */
    var asked by mutableStateOf<(() -> Unit)?>(null)
        private set
    private var waiting: (() -> Unit)? = null
    val waits: Boolean get() = waiting != null

    fun offer(then: () -> Unit) {
        asked = then
    }

    fun later() = asked.also { asked = null }?.invoke()

    fun setUp(openSettings: () -> Unit) {
        waiting = asked
        asked = null
        openSettings()
    }

    fun goOn() = waiting.also { waiting = null }?.invoke()

    fun forget() {
        waiting = null
        asked = null
    }
}
