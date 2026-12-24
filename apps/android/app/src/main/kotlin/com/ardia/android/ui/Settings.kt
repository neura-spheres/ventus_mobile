package com.ardia.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.LayoutDirection
import com.ardia.android.ArdiaRustApp
import com.ardia.android.account.AccountPane
import com.ardia.android.ai.AiNav
import com.ardia.android.ai.AiPane
import com.ardia.android.ai.AiProvider
import com.ardia.android.ai.AiProviderPane
import com.ardia.android.browse.Browser
import com.ardia.android.sync.AndroidSync
import com.ardia.android.sync.SyncSettingsPage
import com.ardia.android.telemetry.Counted
import com.ardia.android.telemetry.NativeTelemetry
import com.ardia.android.telemetry.TelemetryWords
import com.ardia.android.telemetry.WhatsSentPane
import com.ardia.android.update.AppUpdates
import com.ardia.design.ArdiaSymbols
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class SettingsPane(val title: String) {
    Root("Settings"),
    Account("Ventus Account"),
    Sync("Sync With Mac"),
    General("General"),
    Passwords(PasswordsWords.title),
    Tabs("Tabs"),
    Appearance("Appearance"),
    HomeScreen("Home Screen"),
    Theme("Theme"),
    Search("Search"),
    SearchEngine("Search Engine"),
    CustomSiteSearches(SiteSearchWords.title),
    AirTraffic("Air Traffic Control"),
    PictureInPicture("Picture in Picture"),
    SiteSettings("Site Settings"),
    FilterLists(FilterListWords.title),
    FilterList("Filter List"),
    MyFilters(FilterListWords.myFilters),
    Ai("AI"),
    AiProvider("Provider"),
    BrowseForMe("Browse for Me"),
    PinchToSummarize("Pinch to Summarize"),
    ClearData("Clear Browsing Data"),
    About("About Ventus"),
    Licenses("Open Source Licenses"),
    WhatsSent(TelemetryWords.whatsSent),
    AppIcon(AppIconWords.title),
    Debug(DesignGalleryWords.debug),
    DesignSystem(DesignGalleryWords.title),
}

internal object SettingsNav {
    private val target = MutableStateFlow<SettingsPane?>(null)
    val pending = target.asStateFlow()

    fun request(pane: SettingsPane) {
        target.value = pane
    }

    fun take(): SettingsPane? {
        val next = target.value ?: return null
        target.value = null
        return next
    }
}

internal fun MutableList<SettingsPane>.selectCategory(category: SettingsPane): Boolean {
    if (size == 2 && last() == category) return false
    subList(1, size).clear()
    add(category)
    return true
}

/** What Settings opens with: the page something else asked for, over the list, or the list alone. */
private fun firstPages(): List<SettingsPane> =
    listOfNotNull(SettingsPane.Root, if (AppUpdates.takeAboutRequest()) SettingsPane.About else SettingsNav.take())

/** Opens [pane], or goes back to it when it is open already. */
internal fun MutableList<SettingsPane>.open(pane: SettingsPane) {
    val at = indexOf(pane)
    if (at < 0) add(pane) else subList(at + 1, size).clear()
}

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun SettingsScreen(browser: Browser) {
    val stack = rememberSaveable { firstPages().toMutableStateList() }
    var shownFilterListId by rememberSaveable { mutableStateOf(FilterListsNav.shownId) }
    LaunchedEffect(shownFilterListId) {
        if (shownFilterListId != null) FilterListsNav.shownId = shownFilterListId
    }
    // The open provider page has to be the same one when Android brings Ventus back after closing it.
    rememberSaveable(saver = Saver<Unit, String>({ AiNav.shown.id }, { id -> AiProvider.of(id)?.let { AiNav.shown = it } })) {}
    val sync = (LocalContext.current.applicationContext as? ArdiaRustApp)?.sync?.collectAsState()?.value
    val pop: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) else browser.closeSettings() }
    val push: (SettingsPane) -> Unit = {
        stack.open(it)
        NativeTelemetry.countPublic(Counted.SettingsPanesOpened, browser.incognito.value)
    }
    val aboutPending by AppUpdates.aboutPending.collectAsState()
    val navPending by SettingsNav.pending.collectAsState()
    LaunchedEffect(aboutPending, navPending) {
        if (!aboutPending && navPending == null) return@LaunchedEffect
        val pages = firstPages()
        stack.clear()
        stack.addAll(pages)
    }
    val directive = calculatePaneScaffoldDirective(currentWindowAdaptiveInfoV2())
    val split = directive.maxHorizontalPartitions > 1
    val visibleStack = stack.toList()
    val selectedCategory = if (split) visibleStack.getOrNull(1) else null
    val shownPane: @Composable (SettingsPane) -> Unit = { pane ->
        val side = when {
            !split -> SettingsPaneSide.Single
            pane == SettingsPane.Root -> SettingsPaneSide.List
            else -> SettingsPaneSide.Detail
        }
        CompositionLocalProvider(LocalSettingsPaneSide provides side) {
            SettingsDestination(
                pane,
                browser,
                sync,
                pop,
                push,
                hideBack = pane == selectedCategory,
                selectedCategory,
                shownFilterListId,
                onOpenFilterList = {
                    shownFilterListId = it
                    FilterListsNav.shownId = it
                },
            ) { category ->
                if (stack.selectCategory(category)) {
                    NativeTelemetry.countPublic(Counted.SettingsPanesOpened, browser.incognito.value)
                }
            }
        }
    }
    // The list and the open page stay the same ones when a phone turns or unfolds, with everything typed in them.
    val kept = rememberSaveableStateHolder()
    val shown by rememberUpdatedState(shownPane)
    val list = remember(kept) { movableContentOf { kept.SaveableStateProvider("list") { shown(SettingsPane.Root) } } }
    Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        if (split) {
            // A half-open book has its hinge between the two.
            val hinge = directive.excludedBounds.firstOrNull()
            val window = LocalWindowInfo.current.containerSize.width.toFloat()
            val leftToRight = LocalLayoutDirection.current == LayoutDirection.Ltr
            val listWidth = if (hinge == null) window * LIST_SHARE else if (leftToRight) hinge.left else window - hinge.right
            with(LocalDensity.current) {
                Box(Modifier.width(listWidth.toDp())) { list() }
                if (hinge != null) Spacer(Modifier.width(hinge.width.toDp()))
            }
        }
        val pages = if (split) visibleStack.drop(1) else visibleStack
        if (pages.isEmpty()) {
            EmptyState(ArdiaSymbols.gear, "Select a setting")
        } else {
            PageStack(pages, onBack = pop, Modifier.weight(1f).fillMaxHeight(), kept) { pane ->
                // On its way out while the window became wide, the list is beside the page already.
                if (pane != SettingsPane.Root) shownPane(pane) else if (!split) list()
            }
        }
    }
    BackHandler(enabled = split && stack.size == 2, onBack = pop)
}

private const val LIST_SHARE = 0.43f

@Composable
private fun SettingsDestination(
    pane: SettingsPane,
    browser: Browser,
    sync: AndroidSync?,
    pop: () -> Unit,
    push: (SettingsPane) -> Unit,
    hideBack: Boolean,
    selectedCategory: SettingsPane?,
    shownFilterListId: String?,
    onOpenFilterList: (String) -> Unit,
    select: (SettingsPane) -> Unit,
) {
    if (pane == SettingsPane.Root) {
        SettingsHome(browser, sync, selectedCategory, select)
        return
    }
    if (pane == SettingsPane.DesignSystem) {
        DesignSystemGallery(back = pop)
        return
    }
    if (pane == SettingsPane.AirTraffic) {
        AirTrafficPane(browser, onClose = pop)
        return
    }
    SettingsFrame(
        title = pane.title,
        back = if (hideBack) null else pop,
        close = null,
    ) {
        when (pane) {
            SettingsPane.Account -> AccountPane(browser)
            SettingsPane.Sync -> sync?.let { Column(Modifier.fillMaxWidth()) { SyncSettingsPage(it) } }
            SettingsPane.General -> GeneralPane(browser, push)
            SettingsPane.Passwords -> PasswordsPane(syncOffered = sync != null, openSync = { push(SettingsPane.Sync) })
            SettingsPane.Tabs -> TabsPane(browser)
            SettingsPane.Appearance -> CompositionLocalProvider(LocalSettingsPush provides push) { AppearancePane(browser, sync, push) }
            SettingsPane.HomeScreen -> HomeScreenPane()
            SettingsPane.Theme -> ThemeSettingsPane(browser, sync)
            SettingsPane.Search -> SearchPane(browser, push)
            SettingsPane.SearchEngine -> SearchEnginePane(browser)
            SettingsPane.CustomSiteSearches -> CustomSiteSearchesPane(browser)
            SettingsPane.PictureInPicture -> PictureInPicturePane(browser)
            SettingsPane.SiteSettings -> SiteSettingsPane(browser, push)
            SettingsPane.FilterLists -> FilterListsPane(
                browser.blocking,
                openList = {
                    onOpenFilterList(it)
                    push(SettingsPane.FilterList)
                },
                openMyFilters = { push(SettingsPane.MyFilters) },
            )
            SettingsPane.FilterList -> FilterListPane(browser, shownFilterListId ?: FilterListsNav.shownId, done = pop)
            SettingsPane.MyFilters -> MyFiltersPane(browser)
            SettingsPane.Ai -> AiPane(browser, push)
            SettingsPane.AiProvider -> AiProviderPane(browser, done = pop)
            SettingsPane.BrowseForMe -> com.ardia.android.reading.BrowseForMeSettingsPane(browser.reading) { push(SettingsPane.Ai) }
            SettingsPane.PinchToSummarize -> PinchToSummarizePane(browser)
            SettingsPane.ClearData -> ClearDataPane(browser, done = pop)
            SettingsPane.About -> AboutPane(browser, open = push)
            SettingsPane.Licenses -> LicensesPane(browser)
            SettingsPane.WhatsSent -> WhatsSentPane()
            SettingsPane.AppIcon -> AppIconPane(browser)
            SettingsPane.Debug -> DebugPane(push)
            SettingsPane.Root, SettingsPane.DesignSystem, SettingsPane.AirTraffic -> Unit
        }
    }
}

@Composable
private fun DebugPane(open: (SettingsPane) -> Unit) {
    SettingsGroup(header = "Design") {
        item { SettingsNavRow(SettingsPane.DesignSystem.title, detail = "Foundations, components and patterns") { open(SettingsPane.DesignSystem) } }
    }
}
