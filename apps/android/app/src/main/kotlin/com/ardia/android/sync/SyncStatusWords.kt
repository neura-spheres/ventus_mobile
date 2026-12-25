package com.ardia.android.sync

import android.text.format.DateUtils

fun syncStatusWords(state: SyncState, now: Long = System.currentTimeMillis()): String = when (val health = state.health) {
    SyncHealth.Off -> "Off"
    SyncHealth.Connecting -> "Connecting…"
    is SyncHealth.Ok -> when {
        state.cycling -> "Syncing…"
        health.syncedAtMs == null -> "On"
        now - health.syncedAtMs < DateUtils.MINUTE_IN_MILLIS -> "Synced just now"
        else -> "Synced ${DateUtils.getRelativeTimeSpanString(health.syncedAtMs, now, DateUtils.MINUTE_IN_MILLIS)}"
    }
    SyncHealth.Offline -> if (state.usesDrive) "Can’t reach Google Drive right now" else "Can’t reach the sync folder right now"
    SyncHealth.FolderProblem -> if (state.usesDrive) "Reconnect Google Drive" else "Choose the sync folder again"
    SyncHealth.NeedsReset -> "Needs to be set up again"
    SyncHealth.ChainMissing -> "Your Mac stopped syncing to this folder"
}

private val SyncState.usesDrive: Boolean get() = pairing?.usesDrive == true
