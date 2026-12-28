package com.ardia.android.ai

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ardia.android.browse.Browser
import com.ardia.android.reading.BuiltInAi
import com.ardia.android.reading.ChatGPTGroup
import com.ardia.android.reading.GeminiNano
import com.ardia.android.reading.LocalModel
import com.ardia.android.reading.ModelReadiness
import com.ardia.android.reading.browseForMeRowValue
import com.ardia.android.theme.AiMark
import com.ardia.android.theme.MaterialType
import com.ardia.android.ui.DeleteQuestion
import com.ardia.android.ui.DeleteQuestions
import com.ardia.android.ui.SettingsAvatarTile
import com.ardia.android.ui.SettingsButtonRow
import com.ardia.android.ui.SettingsCheckRow
import com.ardia.android.ui.SettingsGroup
import com.ardia.android.ui.SettingsHero
import com.ardia.android.ui.SettingsLayout
import com.ardia.android.ui.SettingsNavRow
import com.ardia.android.ui.SettingsPane
import com.ardia.android.ui.SettingsPickerRow
import com.ardia.android.ui.SettingsToggleRow
import com.ardia.android.ui.summariesRowValue
import com.ardia.design.Corners
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** The provider whose page is open. */
internal object AiNav {
    var shown by mutableStateOf(AiProvider.ChatGPT)
}

@Composable
internal fun AiPane(browser: Browser, open: (SettingsPane) -> Unit) {
    val ai = browser.reading.ai ?: return
    val state by ai.state.collectAsState()
    SettingsHero("AI", "Search the web and get one clear answer, or have long pages summed up. Works on this phone, or with the provider you choose.") { SettingsAvatarTile(AiMark, SettingsLayout.heroTile) }
    SettingsGroup(footer = if (state.on) null else "Browse for Me and summaries quote the pages instead.") { item { SettingsToggleRow("Use AI", state.on) {
        ai.turn(it)
        BuiltInAi.turned(it)
    } } }
    if (state.on) {
        BuiltInGroup(inUse = state.active == null)
        SettingsGroup(header = "Provider", footer = "What you search for, and the text of the pages read for it, goes straight from this phone to the provider in use. Your keys stay on this phone, encrypted.") {
            AiProvider.entries.forEach { provider ->
                val value = if (provider == state.active) "In Use" else if (state.isReady(provider)) "Ready" else null
                item {
                    SettingsNavRow(provider.title, detail = provider.detail, value = value) {
                        AiNav.shown = provider
                        open(SettingsPane.AiProvider)
                    }
                }
            }
        }
    }
    SettingsGroup(header = "Used For") {
        item { SettingsNavRow(SettingsPane.BrowseForMe.title, value = browseForMeRowValue(browser.reading)) { open(SettingsPane.BrowseForMe) } }
        item { SettingsNavRow(SettingsPane.PageSummaries.title, value = summariesRowValue(browser)) { open(SettingsPane.PageSummaries) } }
    }
}

/** Works without an account or a key, so it is there before any provider is. */
@Composable
private fun BuiltInGroup(inUse: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val status by BuiltInAi.status.collectAsState()
    var nano by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { nano = GeminiNano.readiness() == ModelReadiness.Ready }
    val used = if (nano && !status.overNano) LocalModel.Qwen else status.used
    // Gemini Nano runs on the phone's AI chip, so nothing has to be downloaded next to it.
    val recommended = status.recommended.takeIf { !nano }
    val footer = when {
        !nano && LocalModel.entries.all { status.of(it) == BuiltInAi.State.NotOffered } -> "This phone doesn’t have enough memory for these. Choose a provider below."
        else -> "Free, and they run on this phone, so what you ask isn’t sent to an AI company. Tap one that is downloaded to use it." +
            (if (inUse) " A provider below gives the best answers." else " While a provider below is in use, it answers first.") +
            if (status.of(LocalModel.Gemma) is BuiltInAi.State.Downloading) " Keep Ventus open while Gemma 4 downloads." else ""
    }
    SettingsGroup(header = "On This Phone", footer = footer) {
        LocalModel.entries.forEach { model ->
            val isNano = nano && model == LocalModel.Qwen
            val now = if (isNano) BuiltInAi.State.Ready else status.of(model)
            val title = if (isNano) GeminiNano.name else model.title
            if (now == BuiltInAi.State.Ready) {
                item { SettingsCheckRow(title, model == used, detail = model.detail) { BuiltInAi.choose(model) } }
            } else {
                val value = if (now is BuiltInAi.State.Downloading) "${(now.fraction * 100).roundToInt()}%" else if (now == BuiltInAi.State.NotOffered) "Needs More Memory" else if (now == BuiltInAi.State.Removing) "Removing…" else if (model == recommended) "Recommended" else null
                item { SettingsNavRow(title, detail = model.detail, value = value, valueActs = model == recommended && now == BuiltInAi.State.Absent) }
            }
            when (now) {
                BuiltInAi.State.Absent -> item { SettingsButtonRow(if (BuiltInAi.onMobileData) "Download $title on Mobile Data (${model.size})" else "Download $title (${model.size})") { BuiltInAi.startDownload(model) } }
                is BuiltInAi.State.Downloading -> item { SettingsButtonRow("Cancel Download") { BuiltInAi.remove(model) } }
                is BuiltInAi.State.Failed -> {
                    item { Text(now.message, Modifier.fillMaxWidth().padding(SettingsLayout.rowInset).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialType.bodyMedium, color = scheme.error) }
                    item { SettingsButtonRow("Try Again") { BuiltInAi.startDownload(model) } }
                    item { SettingsButtonRow("Cancel Download") { BuiltInAi.remove(model) } }
                }
                BuiltInAi.State.Ready -> if (!isNano) item {
                    SettingsButtonRow("Remove $title", destructive = true) {
                        DeleteQuestions.ask(DeleteQuestion("Remove $title?", "This frees up space on your phone. You can download it again any time.", "Remove", everything = true) { BuiltInAi.remove(model) })
                    }
                }
                BuiltInAi.State.NotOffered, BuiltInAi.State.Removing -> Unit
            }
        }
    }
}

@Composable
internal fun AiProviderPane(browser: Browser, done: () -> Unit) {
    val ai = browser.reading.ai ?: return
    val provider = AiNav.shown
    val state by ai.state.collectAsState()
    val ready = state.isReady(provider)
    SettingsHero(provider.title, provider.detail) { SettingsAvatarTile(AiMark, SettingsLayout.heroTile) }
    if (ready && provider != state.active) SettingsGroup { item { SettingsButtonRow("Use ${provider.title}") { ai.choose(provider) } } }
    if (provider == AiProvider.ChatGPT) {
        val account by ai.account.state.collectAsState()
        LaunchedEffect(ai) { ai.account.refreshModels() }
        ChatGPTGroup(browser.reading, ai.account, account)
        return
    }
    if (ready) {
        ModelGroup(ai, provider, state)
        SettingsGroup(footer = "How long the model thinks before it answers. Not every model can change this.") {
            item { SettingsPickerRow("Thinking", listOf("" to "Automatic", "low" to "Low", "medium" to "Medium", "high" to "High"), state.effort) { ai.chooseEffort(it) } }
        }
    }
    ConnectionGroup(ai, provider, state, ready, done)
}

@Composable
private fun ModelGroup(ai: Ai, provider: AiProvider, state: AiState) {
    val scheme = MaterialTheme.colorScheme
    var models by remember(provider) { mutableStateOf<List<AiModel>?>(null) }
    var problem by remember(provider) { mutableStateOf<String?>(null) }
    var search by remember(provider) { mutableStateOf("") }
    var showsAll by remember(provider) { mutableStateOf(false) }
    val chosen = state.model(provider)
    LaunchedEffect(provider, state.addresses[provider], provider in state.keys) {
        problem = null
        try {
            models = ai.models(provider)
        } catch (failure: AiFailure) {
            problem = failure.message
            models = provider.suggested
        }
    }
    val all = models ?: provider.suggested
    val wanted = search.trim()
    val found = if (wanted.isEmpty()) all else all.filter { it.name.contains(wanted, ignoreCase = true) || it.id.contains(wanted, ignoreCase = true) }
    val shown = (listOfNotNull(chosen.takeIf { wanted.isEmpty() }) + found).distinctBy { it.id }
    val few = if (showsAll || wanted.isNotEmpty()) MOST_ROWS else FEW_ROWS
    SettingsGroup(header = "Model", footer = problem ?: "Choose from the list, or type a model’s name.") {
        if (all.size > FEW_ROWS || models?.isEmpty() == true) {
            item {
                OutlinedTextField(
                    search, { search = it.take(200) }, Modifier.fillMaxWidth().padding(horizontal = SettingsLayout.rowInset, vertical = 8.dp), label = { Text("Find a model") }, singleLine = true, shape = Corners.tile,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                )
            }
        }
        shown.take(few).forEach { model ->
            item { SettingsCheckRow(model.name, model.id == chosen?.id, detail = model.id.takeIf { it != model.name }) { ai.chooseModel(provider, model) } }
        }
        if (shown.size > few && few == FEW_ROWS) item { SettingsButtonRow("Show All ${shown.size} Models") { showsAll = true } }
        if (wanted.isNotEmpty() && ' ' !in wanted && all.none { it.id == wanted }) item { SettingsButtonRow("Use “$wanted”") { ai.chooseModel(provider, AiModel(wanted, wanted)); search = "" } }
        if (models == null && shown.isEmpty() && wanted.isEmpty()) item { Text("Looking for models…", Modifier.padding(SettingsLayout.rowInset), style = MaterialType.bodyLarge, color = scheme.onSurfaceVariant) }
    }
}

private const val FEW_ROWS = 6
private const val MOST_ROWS = 60

@Composable
private fun ConnectionGroup(ai: Ai, provider: AiProvider, state: AiState, ready: Boolean, done: () -> Unit) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    // Kept out of saved state, so a key is never written down with the screen.
    var key by remember(provider) { mutableStateOf("") }
    var address by remember(provider) { mutableStateOf(state.addresses[provider].orEmpty()) }
    var custom by remember(provider) { mutableStateOf(address.isNotEmpty() || provider == AiProvider.Ollama) }
    var busy by remember(provider) { mutableStateOf(false) }
    var problem by remember(provider) { mutableStateOf<String?>(null) }
    val hasKey = provider in state.keys
    fun connect() {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            try {
                ai.connect(provider, key, if (custom) address else "")
                key = ""
                if (!ready) done()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                problem = (failure as? AiFailure)?.message ?: "Something went wrong. Try again."
            } finally {
                busy = false
            }
        }
    }
    SettingsGroup(header = if (ready) "Connection" else null, footer = if (provider == AiProvider.Ollama) "Ollama runs on your computer. Let it accept other devices in its settings, then use the computer’s address on the same Wi-Fi." else null) {
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = SettingsLayout.rowInset, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (provider.takesKey) {
                    OutlinedTextField(
                        key, { key = it }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true, shape = Corners.tile,
                        label = { Text(if (hasKey) "New key" else if (custom) "Key, if it needs one" else "Key") },
                        supportingText = if (hasKey) ({ Text("A key is saved. Type here to replace it.") }) else null,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { connect() }),
                    )
                }
                if (custom) {
                    OutlinedTextField(
                        address, { address = it }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true, shape = Corners.tile,
                        label = { Text(if (provider == AiProvider.Ollama) "Computer’s address" else "Service address") },
                        placeholder = { Text(if (provider == AiProvider.Ollama) "192.168.1.20" else provider.base) },
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { connect() }),
                    )
                }
                problem?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialType.bodyMedium, color = scheme.error) }
                Button(onClick = ::connect, Modifier.fillMaxWidth(), enabled = !busy) { Text(if (busy) "Checking…" else if (ready) "Save" else "Connect") }
            }
        }
        if (provider.takesAddress && !custom) item { SettingsButtonRow("Use a Compatible Service") { custom = true } }
        provider.keyPage?.let { page ->
            item { SettingsNavRow("Get a Key", opensOutside = true) { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } }
        }
        if (ready) item {
            SettingsButtonRow("Disconnect ${provider.title}", destructive = true) {
                DeleteQuestions.ask(
                    DeleteQuestion("Disconnect ${provider.title}?", "What you saved for it is removed from this phone. To use it again, you connect it again.", "Disconnect", everything = true) {
                        scope.launch { ai.remove(provider); address = ""; custom = provider == AiProvider.Ollama }
                    },
                )
            }
        }
    }
}
