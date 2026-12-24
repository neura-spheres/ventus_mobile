package com.ardia.android.ui

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What the keyboard covers of a page, in steps: its full height once it is up, and nothing as soon as it starts to leave.
 * A site hears about every change of its size. Following the keyboard frame by frame lays out the whole site each time, and
 * some sites drop the focus, which closes the keyboard, when their page grows while they are being typed in.
 */
internal fun keyboardStep(kept: Int, now: Int, target: Int): Int = if (target == 0 || now >= target) target else kept

/** The [keyboardStep] for a page. While [elsewhere] the keyboard belongs to something that covers the page. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun rememberKeyboardRoom(elsewhere: Boolean = false): State<Int> {
    val density = LocalDensity.current
    val now = WindowInsets.ime
    val target = WindowInsets.imeAnimationTarget
    val room = remember { mutableIntStateOf(0) }
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(elsewhere, density, now, target) {
        if (elsewhere) {
            leaving = true
            room.intValue = 0
            return@LaunchedEffect
        }
        if (leaving) {
            withTimeoutOrNull(LEAVES_WITHIN_MS) { snapshotFlow { target.getBottom(density) }.first { it == 0 } }
            leaving = false
        }
        snapshotFlow { keyboardStep(room.intValue, now.getBottom(density), target.getBottom(density)) }.collect { room.intValue = it }
    }
    return room
}

private const val LEAVES_WITHIN_MS = 600L
