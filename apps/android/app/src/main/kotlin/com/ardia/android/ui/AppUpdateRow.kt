package com.ardia.android.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.ardia.android.browse.Browser
import com.ardia.android.theme.MaterialType
import com.ardia.android.update.AndroidRelease
import com.ardia.android.update.AppUpdates
import com.ardia.android.update.ReleaseCheck
import com.ardia.android.update.UpdateHandoff
import com.ardia.design.ArdiaLogoMark
import com.ardia.design.ArdiaSymbols
import com.ardia.mobile.TabOrigin
import kotlinx.coroutines.delay

private const val PROGRESS_POLL_MS = 1_000L

@Composable
internal fun rememberUpdateDot(): Boolean {
    val state by AppUpdates.state.collectAsState()
    return AppUpdates.dotShown(state)
}

@Composable
internal fun AppUpdateGroup(browser: Browser) {
    val state by AppUpdates.state.collectAsState()
    val row = ReleaseCheck.updateRow(state.status, state.offer, state.handoff, state.progress)
    DisposableEffect(Unit) {
        AppUpdates.refreshShownDownload()
        val hidden = AppUpdates.showingUpdateRow()
        onDispose { hidden() }
    }
    LaunchedEffect(state.offer, state.status) {
        if (state.offer != null) AppUpdates.markUpdateSeen()
    }
    LaunchedEffect(state.handoff) {
        if (state.handoff != UpdateHandoff.Downloading) return@LaunchedEffect
        while (true) {
            AppUpdates.pollDownloadProgress()
            delay(PROGRESS_POLL_MS)
        }
    }
    SettingsGroup(footer = "Beta updates arrive earlier and may have rough edges. Automatic downloads wait for Wi-Fi.") {
        item {
            Column {
                SettingsNavRow(
                    row.title,
                    detail = row.detail,
                    value = row.actionLabel,
                    leading = { SettingsIconBadge(ArdiaSymbols.arrowDownCircleFill) },
                    onClick = AppUpdates::tapUpdateRow,
                )
                if (state.handoff == UpdateHandoff.Downloading) {
                    val shown by animateFloatAsState((state.progress ?: 0.0).toFloat(), label = "update")
                    LinearProgressIndicator(progress = { shown }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp))
                }
            }
        }
        state.offer?.let { offer ->
            item { SettingsNavRow("What’s new in ${offer.version}", leading = { SettingsIconBadge(ArdiaSymbols.docText) }, opensOutside = true) { openNotes(browser, offer.version) } }
        }
        item { SettingsToggleRow("Get beta updates", state.beta, onChange = AppUpdates::setBeta) }
        item { SettingsToggleRow("Download updates automatically", state.automatic, onChange = AppUpdates::setAutomatic) }
        item { ReopenRow(rememberReopens()) }
    }
}

/** Android only lets an app that may appear over others open itself again. */
@Composable
private fun rememberReopens(): Boolean {
    val context = LocalContext.current
    var reopens by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    LifecycleResumeEffect(Unit) {
        reopens = Settings.canDrawOverlays(context)
        onPauseOrDispose { }
    }
    return reopens
}

@Composable
private fun ReopenRow(reopens: Boolean) {
    val context = LocalContext.current
    SettingsToggleRow("Reopen after updating", reopens, detail = if (reopens) null else "Android asks you to allow Ventus to appear over other apps") {
        runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri())) }
    }
}

private fun openNotes(browser: Browser, version: String) {
    val release = AndroidRelease.parse(version) ?: return
    browser.closeSettings()
    browser.openTab(ReleaseCheck.releasePageUrl(release), TabOrigin.LINK, isPrivate = false)
}

/** Asks once per version, when it has been downloaded. "Later" leaves it waiting in About. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UpdatePrompt(browser: Browser, quiet: Boolean) {
    val state by AppUpdates.state.collectAsState()
    var asking by remember { mutableStateOf<String?>(null) }
    val ready = state.prompt
    LaunchedEffect(ready, quiet) {
        if (ready == null || !quiet) return@LaunchedEffect
        delay(PROMPT_SETTLE_MS)
        asking = ready
        AppUpdates.promptShown(ready)
    }
    val version = asking ?: return
    val scheme = MaterialTheme.colorScheme
    val reopens = rememberReopens()
    val reopenedAlready = remember { reopens }
    GlassSheet(onDismissRequest = { asking = null }) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 8.dp, bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ArdiaLogoMark(Modifier.size(64.dp))
            Text("Ventus $version is ready", modifier = Modifier.semantics { heading() }, style = MaterialType.titleLarge, color = scheme.onSurface)
            Text(
                if (reopens) "Restart to update. Your tabs stay open." else "Ventus closes to update. Your tabs are there when you open it again.",
                style = MaterialType.bodyMedium,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            TextButton(onClick = { asking = null; openNotes(browser, version) }) { Text("What’s new") }
            if (!reopenedAlready) SettingsGroup { item { ReopenRow(reopens) } }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = { asking = null }, modifier = Modifier.weight(1f).height(48.dp)) { Text("Later") }
                Button(onClick = { asking = null; AppUpdates.tapUpdateRow() }, modifier = Modifier.weight(1f).height(48.dp)) { Text(if (reopens) "Restart now" else "Update now") }
            }
        }
    }
}

private const val PROMPT_SETTLE_MS = 1_200L
