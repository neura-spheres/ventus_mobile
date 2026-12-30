package com.ardia.android.ui

import android.content.ClipDescription
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.ardia.android.browse.Browser
import com.ardia.android.browse.LibrarySection
import com.ardia.android.browse.SearchSession
import com.ardia.android.browse.searchOrigin
import com.ardia.android.reading.BrowseForMeRow
import com.ardia.android.theme.MaterialType
import com.ardia.browser.SystemTrust
import com.ardia.design.ArdiaIconButton
import com.ardia.design.ArdiaSymbols
import com.ardia.design.Corners
import com.ardia.design.LocalReduceMotion
import com.ardia.design.Radius
import com.ardia.design.SemanticColors
import com.ardia.design.Spacing
import com.ardia.design.TextRole
import com.ardia.mobile.CancelToken
import com.ardia.mobile.InputKind
import com.ardia.mobile.RemoteSuggestions
import com.ardia.mobile.SearchScopeInfo
import com.ardia.mobile.SearchScopeKind
import com.ardia.mobile.SettingKey
import com.ardia.mobile.SuggestOptions
import com.ardia.mobile.SuggestResult
import com.ardia.mobile.Suggestion
import com.ardia.mobile.TabOrigin
import com.ardia.mobile.ViewPinnedTile
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Request

// The shared index includes regular tabs, history and bookmarks, even for local-only queries.
internal fun SuggestResult.forBrowsingMode(incognito: Boolean): SuggestResult =
    if (incognito) SuggestResult(items.filterNot { it is Suggestion.Page }, "") else this

internal data class SearchRows<T>(val query: String, val local: List<T>, val merged: List<T>? = null, val held: List<T> = emptyList()) {
    fun shown(text: String, incognito: Boolean): List<T> = when {
        text.isBlank() -> emptyList()
        incognito -> local
        else -> merged ?: (local + held)
    }

    fun followedBy(query: String, items: List<T>, key: (T) -> String): SearchRows<T> {
        val fresh = items.mapTo(HashSet(), key)
        val previous = local.mapTo(HashSet(), key)
        val web = merged ?: held
        val room = (merged ?: (local + held)).size - items.size
        val kept = if (web.isEmpty()) emptyList() else web.filter { key(it) !in previous } + local
        return SearchRows(query, items, held = kept.filter { key(it) !in fresh }.take(room.coerceAtLeast(0)))
    }
}

private val suggestClient by lazy { SystemTrust.client().callTimeout(3, TimeUnit.SECONDS).build() }

private suspend fun remoteSuggestions(browser: Browser, query: String): RemoteSuggestions {
    val empty = RemoteSuggestions(queries = emptyList(), sites = emptyList())
    if (query.isBlank() || !browser.store.flag(SettingKey.SEARCH_SUGGESTIONS)) return empty
    return withContext(Dispatchers.IO) {
        val url = browser.store.omnibox.remoteRequest(query) ?: return@withContext empty
        runCatching {
            suggestClient.newCall(Request.Builder().url(url).build()).execute().use { response ->
                browser.store.omnibox.remoteAnswered(url, response.code.toUShort())
                if (!response.isSuccessful) return@use empty
                browser.store.omnibox.parseRemote(response.body?.bytes() ?: ByteArray(0))
            }
        }.getOrDefault(empty)
    }
}

private const val REMOTE_SUGGESTION_PAUSE_MS = 160L

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchSheet(browser: Browser, session: SearchSession, progress: Animatable<Float, *>, leaving: Boolean, onGone: () -> Unit, onVoiceSearch: () -> Unit = {}) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val incognito by browser.incognito.collectAsState()
    val snapshot by browser.snapshot.collectAsState()
    val selected by browser.selectedTab.collectAsState()
    val syncState = syncStateOf(rememberAndroidSync())
    val pinnedProfile = remember(syncState, snapshot.spaces) { shownProfile(syncedView(syncState), snapshot.spaces) }
    val pinnedTiles = remember(pinnedProfile) { pinnedProfile?.pinned?.tiles.orEmpty() }
    val favorites = rememberShelfLinks(browser, enabled = !incognito, LibrarySection.Bookmarks)
    var clipboardText by remember(session.serial) { mutableStateOf<String?>(null) }
    var clipboardIsUrl by remember(session.serial) { mutableStateOf(false) }
    LaunchedEffect(session.serial) {
        val text = withContext(Dispatchers.IO) { readClipboardQuery(context) }
        val isUrl = if (text != null) {
            withContext(Dispatchers.Default) {
                runCatching { browser.store.omnibox.classify(text) is InputKind.Url }.getOrDefault(false)
            }
        } else false
        clipboardText = text
        clipboardIsUrl = isUrl
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val reduceMotion = LocalReduceMotion.current
    val anchors = LocalSearchAnchors.current
    val top = AddressBarPlace.top
    val address = remember(session.serial) { AddressText(session.text) }
    val typed = address.typed
    var results by remember(session.serial) { mutableStateOf<SearchRows<Suggestion>?>(null) }
    val rows = results?.shown(typed, incognito).orEmpty()
    var searchScope by remember(session.serial) { mutableStateOf<SearchScopeInfo?>(null) }
    var offered by remember(session.serial) { mutableStateOf<SearchScopeInfo?>(null) }
    val stage = remember { mutableStateOf(Rect.Zero) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(session.serial, leaving) {
        if (leaving) {
            keyboard?.hide()
            progress.animateTo(0f, SearchMorph.spec(open = false, reduceMotion))
            onGone()
        } else {
            focus.requestFocus()
            keyboard?.show()
            // The first frame lays the panel out and can be a long one. Moving only after it keeps the start of the motion visible.
            repeat(2) { withFrameNanos { } }
            progress.animateTo(1f, SearchMorph.spec(open = true, reduceMotion))
        }
    }
    val dismiss: () -> Unit = browser::cancelSearch
    BackHandler(enabled = !leaving, onBack = dismiss)
    fun showLocal(query: String, local: SuggestResult): Boolean {
        val (items, completion) = local.forBrowsingMode(incognito)
        if (!address.complete(query, completion)) return false
        results = results?.followedBy(query, items) { it.rowKey() } ?: SearchRows(query, items)
        offered = runCatching { browser.store.omnibox.offeredSearchScope(query, address.completion) }.getOrNull()
            ?.takeUnless { incognito && it.kind == SearchScopeKind.HISTORY }
        return true
    }
    fun warm(query: String) {
        if (query.isBlank()) {
            results = null
            offered = null
            return
        }
        val local = runCatching { browser.store.omnibox.suggestWarm(query, options(browser, selected?.id, selected?.url, address.preventInline, noRemote)) }.getOrNull() ?: return
        showLocal(query, local)
    }
    fun enterScope(next: SearchScopeInfo, from: TextFieldValue = address.field) {
        searchScope = next
        offered = null
        results = null
        address.startScope(from)
    }
    fun leaveScope() {
        searchScope = null
        address.endScope()
        warm(address.typed)
    }
    LaunchedEffect(session.serial, typed, incognito, address.preventInline, searchScope) {
        val query = typed
        if (searchScope != null) return@LaunchedEffect
        if (query.isBlank()) {
            results = null
            offered = null
            return@LaunchedEffect
        }
        val token = CancelToken()
        try {
            if (results?.query != query) {
                val local = withContext(Dispatchers.Default) {
                    runCatching {
                        browser.store.omnibox.suggestWarm(query, options(browser, selected?.id, selected?.url, address.preventInline, noRemote))
                    }.getOrNull()
                } ?: browser.store.suggest(query, options(browser, selected?.id, selected?.url, address.preventInline, noRemote), token)
                if (!showLocal(query, local)) return@LaunchedEffect
            }
            if (!incognito) {
                delay(REMOTE_SUGGESTION_PAUSE_MS)
                val remote = remoteSuggestions(browser, query)
                if (remote.queries.isNotEmpty() || remote.sites.isNotEmpty()) {
                    val merged = browser.store.suggest(query, options(browser, selected?.id, selected?.url, address.preventInline, remote), token)
                    results?.takeIf { it.query == query }?.let { results = it.copy(merged = merged.items) }
                } else {
                    results?.takeIf { it.query == query }?.let { results = it.copy(held = emptyList()) }
                }
            }
        } catch (cancelled: CancellationException) {
            token.cancel()
            throw cancelled
        } catch (error: Exception) {
            token.cancel()
            results = results?.takeIf { it.query == query }?.copy(held = emptyList())
        }
    }
    val submit = { text: String ->
        val active = searchScope
        val url = if (active != null && text.isNotBlank()) browser.store.omnibox.scopedSearchUrl(active, text.trim()) else null
        if (url != null) browser.go(url, TabOrigin.SEARCH) else browser.submit(text)
    }
    // The panel is laid out once for the keyboard's final height and then only moved, so its text isn't measured on every frame.
    val keyboardNow = WindowInsets.ime.union(WindowInsets.navigationBars)
    val keyboardTarget = WindowInsets.imeAnimationTarget.union(WindowInsets.navigationBars)
    val keyboardAtRest = remember(session.serial) { KeyboardRoom() }
    keyboardAtRest.live = keyboardTarget.takeUnless { leaving }
    fun Density.keyboardOffset(): Int = keyboardAtRest.getBottom(this) - keyboardNow.getBottom(this)
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { stage.value = it.rootRect() }
            .drawBehind { drawRect(scheme.scrim, alpha = SearchMorph.scrimAlpha(progress.value)) }
            .then(if (leaving) Modifier.ignoreTouches() else Modifier)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = dismiss),
    ) {
        Surface(
            modifier = Modifier
                .align(if (top) Alignment.TopCenter else Alignment.BottomCenter)
                .offset { IntOffset(0, if (top) 0 else keyboardOffset()) }
                .windowInsetsPadding(if (top) keyboardAtRest else WindowInsets.statusBars)
                .graphicsLayer {
                    val t = progress.value
                    alpha = if (reduceMotion) t else SearchMorph.panelAlpha(t)
                    val left = stage.value.left + (stage.value.width - size.width) / 2f
                    val above = if (top) stage.value.top else stage.value.bottom - size.height + keyboardOffset()
                    val panel = Rect(Offset.Zero, size)
                    // The control it returns to can differ from the one it came from: a new tab opens on a page, for example.
                    val anchor = anchors.rect(if (leaving) browser.surface.value.searchOrigin() else session.origin)?.translate(-left, -above)?.takeIf { it.overlaps(panel) }
                    val lead = SearchMorph.leadFrame(anchor, panel, top)
                    val shown = if (reduceMotion) 1f else t
                    clip = true
                    shape = PanelShape(SearchMorph.frame(lead, panel, shown), lerp(minOf(lead.height / 2f, Radius.panel.toPx()), Radius.panel.toPx(), shown), shown, top)
                }
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { },
            color = Color.Transparent,
            contentColor = scheme.onSurface,
        ) {
            Box {
            // On a layer of its own, so moving with the keyboard redraws the glass and not the text.
            Spacer(Modifier.matchParentSize().graphicsLayer { }.frost(scheme.surfaceContainerLow))
            Column(Modifier.windowInsetsPadding(if (top) WindowInsets.statusBars else keyboardAtRest)) {
                val handle: @Composable ColumnScope.() -> Unit = {
                    Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp, bottom = 8.dp).size(32.dp, 4.dp).clip(CircleShape).background(scheme.onSurfaceVariant.copy(alpha = 0.4f)))
                }
                val field: @Composable () -> Unit = {
                Row(
                    modifier = Modifier
                        .padding(start = 12.dp, end = 12.dp, top = if (top) 12.dp else 8.dp, bottom = if (top) 4.dp else 12.dp)
                        .fillMaxWidth()
                        .height(Bar.touchTarget)
                        .graphicsLayer {
                            if (reduceMotion) return@graphicsLayer
                            alpha = SearchMorph.fieldAlpha(progress.value)
                            translationX = (1f - progress.value) * 40.dp.toPx()
                        }
                        .glassPlate(CircleShape, glassLift(scheme.surfaceContainerHigh))
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.size(44.dp, Bar.touchTarget).semantics {
                            if (incognito) contentDescription = "Incognito, On"
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Symbol(
                            if (incognito) ArdiaSymbols.eyes else ArdiaSymbols.magnifyingglass,
                            size = Bar.icon,
                            tint = if (incognito) scheme.primary else scheme.onSurfaceVariant,
                        )
                    }
                    searchScope?.let { SearchScopePill(it, onExit = ::leaveScope) }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (address.typed.isEmpty()) Text(SearchScopeRules.placeholder(searchScope), style = MaterialType.address, color = scheme.onSurfaceVariant, maxLines = 1)
                        AddressField(
                            address,
                            onEdit = { next ->
                                if (next.text != address.field.text && searchScope == null) {
                                    val keyword = SearchScopeRules.keywordBeforeSpace(address.typed, address.typedIn(next))
                                    val keywordScope = keyword?.let { runCatching { browser.store.omnibox.keywordSearchScope(it) }.getOrNull() }
                                        ?.takeUnless { incognito && it.kind == SearchScopeKind.HISTORY }
                                    if (keywordScope != null) {
                                        enterScope(keywordScope, next)
                                        return@AddressField
                                    }
                                }
                                address.edit(next)
                                if (!address.scoped) searchScope = null
                            },
                            onGo = { submit(address.entered) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focus)
                                .onPreviewKeyEvent { event ->
                                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when {
                                        event.key == Key.Tab && searchScope == null && offered != null -> { offered?.let { enterScope(it) }; true }
                                        else -> false
                                    }
                                },
                        )
                    }
                    if (address.typed.isNotEmpty() || searchScope != null) {
                        BarIconButton(ArdiaSymbols.xmarkCircleFill, "Clear Text", {
                            searchScope = null
                            offered = null
                            results = null
                            address.replace("")
                        }, width = 44.dp)
                    } else {
                        BarIconButton(ArdiaSymbols.mic, "Voice Search", onVoiceSearch, width = 44.dp)
                    }
                }
                }
                if (top) field()
                Column(
                    Modifier.fillMaxWidth().weight(1f, fill = false).graphicsLayer {
                        if (reduceMotion) return@graphicsLayer
                        alpha = SearchMorph.contentAlpha(progress.value)
                        translationY = (1f - progress.value) * (if (top) -24 else 24).dp.toPx()
                    },
                ) {
                if (!top) handle()
                if (incognito && typed.isBlank() && searchScope == null) {
                    Row(Modifier.padding(horizontal = 28.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Symbol(ArdiaSymbols.eyes, size = 48.dp, tint = scheme.onSurfaceVariant)
                        Text("You’re browsing Incognito", style = MaterialType.titleMedium, color = scheme.onSurfaceVariant)
                    }
                }
                val clip = clipboardText
                if (typed.isBlank() && searchScope == null && clip != null) {
                    PasteSuggestionRow(
                        text = clip,
                        isUrl = clipboardIsUrl,
                        onActivate = { submit(clip) },
                        modifier = Modifier.padding(start = Spacing.page, end = Spacing.page, bottom = Spacing.tight),
                    )
                }
                if (!incognito && typed.isBlank() && searchScope == null && pinnedProfile != null && pinnedTiles.isNotEmpty()) {
                    SearchPinsRow(
                        tiles = pinnedTiles,
                        onOpen = { tile ->
                            val tab = tile.tab
                            if (!openSynced(browser, tab.url, tab.title, pinnedProfile.syncId, tab.key)) {
                                browser.notice("This link can’t open here")
                            }
                        },
                        modifier = Modifier.padding(bottom = Spacing.tight),
                    )
                }
                if (!incognito && typed.isBlank() && searchScope == null && pinnedTiles.isEmpty() && favorites.isNotEmpty()) {
                    // The tiles lie on this panel, not on the page: glass of their own would show the page as if the panel weren't there.
                    val plate = glassLift(scheme.surfaceContainerHigh)
                    CompositionLocalProvider(LocalGlass provides null) {
                        FavoriteGrid(favorites, plate, scheme.onSurface, Modifier.padding(start = Spacing.page, end = Spacing.page, top = Spacing.tight, bottom = Spacing.tight)) { browser.go(it.url, TabOrigin.TYPED) }
                    }
                }
                if (typed.isNotBlank() && searchScope == null) {
                    BrowseForMeRow(
                        query = typed,
                        onBrowse = { browser.browseForMe(typed) },
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
                    )
                }
                SuggestionList(
                    query = results?.query,
                    rows = rows,
                    key = { it.rowKey() },
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 340.dp).padding(horizontal = Spacing.page),
                ) { index, row ->
                    SuggestionRow(
                        row = row,
                        shape = segmentShape(index, rows.size),
                        onActivate = {
                            when (row) {
                                is Suggestion.Page -> row.tabId?.let(browser::switchToTab) ?: browser.go(row.url, TabOrigin.TYPED)
                                is Suggestion.Search -> browser.go(row.url, TabOrigin.SEARCH)
                                is Suggestion.Calc -> browser.go(row.url, TabOrigin.SEARCH)
                            }
                        },
                        onRefine = { text ->
                            address.replace(text)
                            warm(text)
                        },
                    )
                }
                offered?.takeIf { searchScope == null }?.let { offer ->
                    OfferedScopeChip(offer, onEnter = { enterScope(offer) }, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
                }
                if (top) handle()
                }
                if (!top) field()
            }
            }
        }
    }
}

@Composable
internal fun <T> SuggestionList(query: String?, rows: List<T>, key: (T) -> String, modifier: Modifier = Modifier, row: @Composable (Int, T) -> Unit) {
    val list = rememberLazyListState()
    DisposableEffect(query) {
        list.requestScrollToItem(0)
        onDispose { }
    }
    DisposableEffect(rows.firstOrNull()?.let(key)) {
        if (!list.canScrollBackward) list.requestScrollToItem(0)
        onDispose { }
    }
    LazyColumn(modifier, list, verticalArrangement = Arrangement.spacedBy(Spacing.micro)) {
        itemsIndexed(rows, key = { _, item -> key(item) }) { index, item -> row(index, item) }
    }
}

/** The room kept for the keyboard. While the panel leaves it stays as it was, so the panel slides away in one piece. */
private class KeyboardRoom : WindowInsets {
    var live by mutableStateOf<WindowInsets?>(null)
    private var kept = 0

    override fun getBottom(density: Density): Int = live?.getBottom(density)?.also { kept = it } ?: kept
    override fun getTop(density: Density) = 0
    override fun getLeft(density: Density, layoutDirection: LayoutDirection) = 0
    override fun getRight(density: Density, layoutDirection: LayoutDirection) = 0
}

private fun Modifier.ignoreTouches() = pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
}

private val noRemote = RemoteSuggestions(emptyList(), emptyList())

private fun options(browser: Browser, tabId: String?, url: String?, preventInline: Boolean, remote: RemoteSuggestions) = SuggestOptions(
    limit = 8u,
    nowMs = System.currentTimeMillis(),
    currentTabId = tabId,
    currentUrl = url,
    preventInline = preventInline,
    remote = remote,
)

fun Suggestion.rowKey(): String = when (this) {
    is Suggestion.Page -> key
    is Suggestion.Search -> key
    is Suggestion.Calc -> key
}

fun segmentShape(index: Int, count: Int): Shape {
    val top = if (index == 0) Radius.card else Radius.control
    val bottom = if (index == count - 1) Radius.card else Radius.control
    return Corners.segment(top, bottom)
}

@Composable
fun SuggestionRow(row: Suggestion, shape: Shape, onActivate: () -> Unit, onRefine: (String) -> Unit) {
    val colors = SemanticColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (GlassLook.on) colors.panel.copy(alpha = 0.55f) else colors.panel)
            .clickable(onClick = onActivate)
            .heightIn(min = Bar.touchTarget + Spacing.tight)
            .padding(start = Spacing.small, end = Spacing.hairline, top = Spacing.hairline, bottom = Spacing.hairline),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.small),
    ) {
        Box(Modifier.size(Spacing.section).clip(Corners.tile).background(colors.rest), contentAlignment = Alignment.Center) {
            when (row) {
                is Suggestion.Page -> Favicon(row.favicon, row.url, Spacing.large)
                is Suggestion.Calc -> Symbol(ArdiaSymbols.equalCircleFill, size = Bar.fieldIcon, tint = colors.accent)
                is Suggestion.Search -> Symbol(ArdiaSymbols.magnifyingglass, size = Bar.fieldIcon, tint = colors.icon)
            }
        }
        when (row) {
            is Suggestion.Page -> {
                val host = shownHost(row.url)
                val title = row.title.ifBlank { host }
                val detail = when {
                    row.tabId != null -> "Switch to Tab · $host"
                    host == title -> null
                    else -> host
                }
                SuggestionText(title, detail, Modifier.weight(1f))
                if (row.tabId == null) RefineSuggestion(host) { onRefine(row.url) }
            }
            is Suggestion.Search -> {
                Text(row.query, modifier = Modifier.weight(1f), style = TextRole.Body.style, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                RefineSuggestion(row.query) { onRefine(row.query) }
            }
            is Suggestion.Calc -> SuggestionText(row.value, row.expression, Modifier.weight(1f))
        }
    }
}

@Composable
private fun SuggestionText(title: String, detail: String?, modifier: Modifier) {
    val colors = SemanticColors.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.micro)) {
        Text(title, style = TextRole.Label.style, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (detail != null) {
            Text(detail, style = TextRole.Caption.style, color = colors.supporting, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RefineSuggestion(label: String, onRefine: () -> Unit) {
    CompositionLocalProvider(LocalContentColor provides SemanticColors.current.icon) {
        ArdiaIconButton(
            icon = LineIcons.resolve(ArdiaSymbols.arrowUpForward) ?: ArdiaSymbols.arrowUpForward,
            contentDescription = "Use $label",
            onClick = onRefine,
            modifier = Modifier.scale(-1f, 1f),
        )
    }
}

private const val MAX_PASTE_LENGTH = 2048

private fun readClipboardQuery(context: android.content.Context): String? {
    val manager = context.getSystemService(ClipboardManager::class.java) ?: return null
    val clip = runCatching { manager.primaryClip }.getOrNull() ?: return null
    if (clip.itemCount <= 0) return null
    // A copied password is never shown here.
    if (clip.description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true) return null
    val text = runCatching { clip.getItemAt(0).coerceToText(context)?.toString() }.getOrNull()?.trim() ?: return null
    if (text.isEmpty() || text.length > MAX_PASTE_LENGTH) return null
    return text.replace('\n', ' ').replace('\r', ' ')
}

@Composable
private fun PasteSuggestionRow(text: String, isUrl: Boolean, onActivate: () -> Unit, modifier: Modifier = Modifier) {
    val colors = SemanticColors.current
    val title = if (isUrl) "Paste and Go" else "Paste and Search"
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(Corners.card)
            .background(if (GlassLook.on) colors.panel.copy(alpha = 0.55f) else colors.panel)
            .clickable(onClick = onActivate)
            .heightIn(min = Bar.touchTarget + Spacing.tight)
            .padding(horizontal = Spacing.small, vertical = Spacing.hairline),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.small),
    ) {
        Box(Modifier.size(Spacing.section).clip(Corners.tile).background(colors.rest), contentAlignment = Alignment.Center) {
            Symbol(ArdiaSymbols.docOnDoc, size = Bar.fieldIcon, tint = colors.accent)
        }
        SuggestionText(title, text, Modifier.weight(1f))
    }
}

@Composable
private fun SearchPinsRow(tiles: List<ViewPinnedTile>, onOpen: (ViewPinnedTile) -> Unit, modifier: Modifier = Modifier) {
    val colors = SemanticColors.current
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = Spacing.page),
        horizontalArrangement = Arrangement.spacedBy(Spacing.tight),
    ) {
        items(tiles, key = { it.tab.key }) { tile ->
            val tab = tile.tab
            val label = remoteTitle(tab.title, tab.url)
            Row(
                modifier = Modifier
                    .clip(Corners.pill)
                    .background(if (GlassLook.on) colors.panel.copy(alpha = 0.55f) else colors.panel)
                    .clickable { onOpen(tile) }
                    .heightIn(min = Spacing.section + Spacing.hairline)
                    .padding(horizontal = Spacing.small, vertical = Spacing.hairline),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.tight),
            ) {
                Favicon(tab.icon, tab.url, Spacing.page)
                Text(label, style = TextRole.Label.style, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 128.dp))
            }
        }
    }
}
