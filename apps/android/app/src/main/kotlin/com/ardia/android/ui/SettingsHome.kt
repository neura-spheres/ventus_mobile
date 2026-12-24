package com.ardia.android.ui

import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.border
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.ardia.android.BuildConfig
import com.ardia.android.account.AccountCard
import com.ardia.android.browse.Browser
import com.ardia.android.sync.AndroidSync
import com.ardia.android.sync.SyncHealth
import com.ardia.android.sync.SyncState
import com.ardia.android.theme.AiMark
import com.ardia.android.theme.LocalMaterialDesign
import com.ardia.android.theme.MaterialType
import com.ardia.android.update.AppUpdates
import com.ardia.design.ArdiaSymbols
import com.ardia.design.Corners
import com.ardia.design.TextRole

private class RootEntry(
    val pane: SettingsPane,
    val vector: ImageVector,
    val keywords: String = "",
    val group: String = "",
)

private fun homeRows(browser: Browser, sync: AndroidSync?, canAskDefault: Boolean) = listOfNotNull(
    if (browser.account.available) RootEntry(SettingsPane.Account, ArdiaSymbols.checkmarkIcloudFill, "sign in out profile photo sync tabs bookmarks history password database devices") else null,
    RootEntry(SettingsPane.General, ArdiaSymbols.gearshapeFill, "open app links privacy clear data on exit set up again" + if (canAskDefault) " default browser" else "", "General"),
    RootEntry(SettingsPane.Ai, AiMark, "assistant search answer ChatGPT OpenAI Claude Anthropic Gemini OpenRouter Ollama provider key model", "General"),
    RootEntry(SettingsPane.Appearance, ArdiaSymbols.paintpaletteFill, "color light dark mode interface style classic liquid glass clarity wallpaper dynamic colors bar tint", "General"),
    RootEntry(SettingsPane.HomeScreen, ArdiaSymbols.iphone, "start page wallpaper nature photo background clock date greeting search box bookmarks reading list recent history", "General"),
    RootEntry(SettingsPane.Search, ArdiaSymbols.magnifyingglass, "engine suggestions auto open launch keyboard", "General"),
    RootEntry(SettingsPane.Tabs, ArdiaSymbols.squareFillOnSquareFill, "tab view grid stack archive inactive archived export open", "General"),
    RootEntry(SettingsPane.Passwords, ArdiaSymbols.keyFill, "autofill save logins biometrics fingerprint screen lock", "Privacy and security"),
    RootEntry(SettingsPane.SiteSettings, ArdiaSymbols.globe, "content blocking adblock ads trackers cookie banners trusted sites permissions camera microphone location swipe navigate collapse bottom bar", "Privacy and security"),
    RootEntry(SettingsPane.AirTraffic, ArdiaSymbols.airplane, "links routing rules spaces incognito external apps", "Tools"),
    RootEntry(SettingsPane.PictureInPicture, ArdiaSymbols.pipEnter, "PiP video keep playing in the background mini player skip length", "Tools"),
    sync?.let {
        val drive = if (it.offersGoogleDrive) " Google Drive" else ""
        RootEntry(SettingsPane.Sync, ArdiaSymbols.macbookAndIphone, "connect pair devices folder recovery phrase QR code$drive", "Tools")
    },
    RootEntry(SettingsPane.About, ArdiaSymbols.info, "version build release notes source code licenses" + if (AppUpdates.offered) " update beta" else "", "Ventus"),
    if (BuildConfig.DEBUG) RootEntry(SettingsPane.Debug, ArdiaSymbols.chevronLeftForwardslashChevronRight, group = "Ventus") else null,
)

private val wordBreak = Regex("\\s+")

@Composable
private fun settingsRows(browser: Browser, sync: AndroidSync?, query: String): List<RootEntry> {
    val context = LocalContext.current
    var canAskDefault by remember(context) { mutableStateOf(offeredBrowserRole(context) != null) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { canAskDefault = offeredBrowserRole(context) != null }
    val rows = remember(sync, canAskDefault) { homeRows(browser, sync, canAskDefault) }
    val appIcon = offeredAppIcon()
    if (query.isBlank()) return rows
    val engines = remember(browser) { browser.store.omnibox.engines().filterNot { it.custom }.joinToString(" ") { it.name } }
    val blocking by browser.blocking.overview.collectAsState()
    val material = LocalMaterialDesign.current
    val talk by browser.reading.talk.collectAsState()
    val voice = if (talk != null) " Talk to Me voice download speed" else ""
    val nested = buildList {
        add(RootEntry(SettingsPane.ClearData, ArdiaSymbols.trash, "privacy delete history cookies cache archived tabs"))
        add(RootEntry(SettingsPane.Licenses, ArdiaSymbols.docText, "open source acknowledgements third party notices"))
        if (!material) add(RootEntry(SettingsPane.Theme, ArdiaSymbols.paintpaletteFill, "edit custom colors"))
        if (appIcon != null) add(RootEntry(SettingsPane.AppIcon, ArdiaSymbols.squareStack))
        add(RootEntry(SettingsPane.SearchEngine, ArdiaSymbols.magnifyingglass, engines))
        add(RootEntry(SettingsPane.CustomSiteSearches, ArdiaSymbols.globe, "shortcuts keywords"))
        if (blocking.isEnabled) {
            add(RootEntry(SettingsPane.FilterLists, ArdiaSymbols.line3HorizontalDecrease, "content blocking adblock"))
            add(RootEntry(SettingsPane.MyFilters, ArdiaSymbols.docText, "custom rules"))
        }
        add(RootEntry(SettingsPane.BrowseForMe, AiMark, "ai assistant Gemini Nano ChatGPT$voice"))
        add(RootEntry(SettingsPane.PinchToSummarize, AiMark, "ai summary Gemini Nano ChatGPT"))
        if (BuildConfig.DEBUG) add(RootEntry(SettingsPane.DesignSystem, ArdiaSymbols.paintpaletteFill, "debug gallery"))
    }
    val terms = query.trim().split(wordBreak)
    val (titles, others) = (rows + nested).partition { entry -> terms.all { entry.pane.title.contains(it, ignoreCase = true) } }
    return titles + others.filter { entry ->
        terms.all { entry.pane.title.contains(it, ignoreCase = true) || entry.keywords.contains(it, ignoreCase = true) }
    }
}

@Composable
internal fun SettingsHome(browser: Browser, sync: AndroidSync?, selectedCategory: SettingsPane?, open: (SettingsPane) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val scroll = key(query) { rememberScrollState() }
    val back: () -> Unit = {
        focus.clearFocus()
        if (query.isNotEmpty()) query = "" else browser.closeSettings()
    }
    BackHandler(enabled = selectedCategory == null && query.isNotEmpty(), onBack = back)
    val rows = settingsRows(browser, sync, query)
    val updateDot = rememberUpdateDot()
    SettingsFrame(
        title = SettingsPane.Root.title,
        back = null,
        close = back,
        bottomBar = { SettingsSearch(query) { query = it } },
        scrollState = scroll,
    ) {
        if (rows.isEmpty()) {
            EmptyState(ArdiaSymbols.magnifyingglass, "No Results", "Try another search.")
        } else {
            val choose: (SettingsPane) -> Unit = {
                focus.clearFocus()
                open(it)
            }
            val searching = query.isNotBlank()
            if (!searching && browser.account.available) AccountCard(browser, selectedCategory == SettingsPane.Account) { choose(SettingsPane.Account) }
            rows.filter { searching || it.pane != SettingsPane.Account }.groupBy { if (searching) "" else it.group }.forEach { (group, entries) ->
                SettingsGroup(header = group.ifEmpty { null }) {
                    entries.forEach { entry ->
                        item { SettingsHomeRow(entry, entry.pane == selectedCategory, updateDot, sync) { choose(entry.pane) } }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsHomeRow(entry: RootEntry, selected: Boolean, updateDot: Boolean, sync: AndroidSync?, open: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = SettingsLayout.rowMinHeight)
            .background(if (selected) scheme.primary.copy(alpha = 0.10f) else Color.Transparent)
            .selectable(selected, role = Role.Button, onClick = open)
            .padding(horizontal = SettingsLayout.rowInset, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SettingsIconBadge(entry.vector)
        FlowRow(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(entry.pane.title, style = MaterialType.rowTitle, color = if (selected) scheme.primary else scheme.onSurface)
            if (entry.pane == SettingsPane.Sync) syncStateOf(sync)?.let { SyncStatus(it) }
        }
        if (updateDot && entry.pane == SettingsPane.About) NoticeDot()
        Symbol(ArdiaSymbols.chevronRight, size = 14.dp, tint = scheme.onSurfaceVariant.copy(alpha = 0.7f))
    }
}

@Composable
private fun SyncStatus(state: SyncState) {
    val warning = when (state.health) {
        SyncHealth.FolderProblem, SyncHealth.NeedsReset, SyncHealth.ChainMissing -> true
        else -> state.legacySyncProblem != null
    }
    val status = when {
        warning -> "Needs Attention"
        state.isEnabled -> "On"
        else -> "Off"
    }
    val scheme = MaterialTheme.colorScheme
    Text(status, style = TextRole.Supporting.style, color = if (warning) scheme.error else scheme.onSurfaceVariant)
}

@Composable
private fun SettingsSearch(query: String, onQuery: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val scheme = MaterialTheme.colorScheme
    val label = "Search settings"
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .settingsMargins()
            .padding(vertical = 8.dp)
            .heightIn(min = 48.dp)
            .clip(Corners.pill)
            .background(scheme.settingsCard)
            .border(1.dp, if (focused) scheme.primary else scheme.outlineVariant, Corners.pill)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Symbol(ArdiaSymbols.magnifyingglass, size = 16.dp, tint = scheme.onSurfaceVariant)
        androidx.compose.foundation.layout.Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(label, style = MaterialType.bodyMedium, color = scheme.onSurfaceVariant)
            }
            androidx.compose.foundation.text.BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = MaterialType.bodyMedium.copy(color = scheme.onSurface),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(scheme.primary),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
            )
        }
        if (query.isNotEmpty()) {
            BarIconButton(ArdiaSymbols.xmarkCircleFill, "Clear Search", { onQuery("") }, size = 16.dp, width = 28.dp)
        }
    }
}
