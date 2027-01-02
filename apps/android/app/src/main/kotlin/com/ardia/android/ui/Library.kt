package com.ardia.android.ui

import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ardia.android.account.SyncKind
import com.ardia.android.account.syncsHistory
import com.ardia.android.browse.Browser
import com.ardia.android.browse.LibrarySection
import com.ardia.android.browse.fraction
import com.ardia.android.browse.rememberDownloadOpener
import com.ardia.android.theme.MaterialType
import com.ardia.design.ArdiaSymbols
import com.ardia.mobile.ArchiveCursor
import com.ardia.mobile.Bookmark
import com.ardia.mobile.BookmarkKind
import com.ardia.mobile.DownloadCursor
import com.ardia.mobile.DownloadRecord
import com.ardia.mobile.SettingKey
import com.ardia.mobile.DownloadState
import com.ardia.mobile.HistoryScope
import com.ardia.mobile.Tab
import com.ardia.mobile.TabOrigin
import com.ardia.mobile.Visit
import com.ardia.mobile.ViewBookmark
import com.ardia.mobile.ViewProfile
import com.ardia.mobile.VisitCursor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone
import com.ardia.design.Corners

private val sectionNames = mapOf(
    LibrarySection.History to "History",
    LibrarySection.Bookmarks to "Bookmarks",
    LibrarySection.ReadingList to "Reading List",
    LibrarySection.Downloads to "Downloads",
    LibrarySection.Devices to "Devices",
)

fun dayTitle(dayStartMs: Long, now: Long = System.currentTimeMillis()): String {
    val today = localDayStart(now)
    val day = localDayStart(dayStartMs)
    val daysAgo = Math.round((today - day) / DateUtils.DAY_IN_MILLIS.toDouble())
    return when {
        daysAgo <= 0L -> "Today"
        daysAgo == 1L -> "Yesterday"
        daysAgo < 7L -> java.text.SimpleDateFormat("EEEE", java.util.Locale.getDefault()).format(Date(day))
        else -> DateFormat.getDateInstance(DateFormat.LONG).format(Date(day))
    }
}

private fun clock(ms: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))

@Composable
fun LibraryScreen(browser: Browser, section: LibrarySection) {
    val scheme = MaterialTheme.colorScheme
    var searching by remember(section) { mutableStateOf(false) }
    var query by remember(section) { mutableStateOf("") }
    var folders by remember { mutableStateOf(listOf<BookmarkFolderRef>()) }
    BackHandler(enabled = searching || (folders.isNotEmpty() && section == LibrarySection.Bookmarks)) {
        if (searching) {
            searching = false
            query = ""
        } else {
            folders = folders.dropLast(1)
        }
    }
    val pick: (LibrarySection) -> Unit = { next ->
        searching = false
        query = ""
        folders = emptyList()
        browser.openLibrary(next)
    }
    val sections = LibrarySection.entries.filter { it != LibrarySection.Devices || browser.account.available }
    LibraryLayout(section, sections, pick) { rail ->
        if (searching) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            Row(Modifier.fillMaxWidth().height(Bar.topAppBar).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                BarIconButton(ArdiaSymbols.arrowRight, "Close Search", { searching = false; query = "" }, flipped = true, tint = scheme.onSurface)
                Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text("Search ${sectionNames.getValue(section)}", style = MaterialType.bodyLarge, color = scheme.onSurfaceVariant)
                    BasicTextField(query, { query = it }, singleLine = true, textStyle = MaterialType.bodyLarge.copy(color = scheme.onSurface), cursorBrush = SolidColor(scheme.primary), modifier = Modifier.fillMaxWidth().focusRequester(focus))
                }
                if (query.isNotEmpty()) BarIconButton(ArdiaSymbols.xmark, "Clear Text", { query = "" })
            }
        } else {
            val title = if (section == LibrarySection.Bookmarks && folders.isNotEmpty()) folders.last().title.ifBlank { "Untitled Folder" } else sectionNames.getValue(section)
            Row(Modifier.fillMaxWidth().height(Bar.topAppBar).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                BarIconButton(ArdiaSymbols.arrowRight, if (folders.isNotEmpty()) "Back" else "Close Library", {
                    if (section == LibrarySection.Bookmarks && folders.isNotEmpty()) folders = folders.dropLast(1) else browser.closeLibrary()
                }, flipped = true, tint = scheme.onSurface)
                Text(title, modifier = Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialType.titleLarge, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (section != LibrarySection.Downloads && section != LibrarySection.Devices) BarIconButton(ArdiaSymbols.magnifyingglass, "Search", { searching = true })
                val deleteAll = deleteAllOf(browser, section)
                if (deleteAll != null) {
                    Box {
                        var menu by remember { mutableStateOf(false) }
                        BarIconButton(ArdiaSymbols.ellipsis, "More", { menu = true })
                        ExpressiveMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            menuItem(text = { Text("Delete All", color = scheme.error) }, leadingIcon = { Symbol(ArdiaSymbols.trash, tint = scheme.error) }, onClick = { menu = false; DeleteQuestions.ask(deleteAll) })
                        }
                    }
                }
            }
        }
        if (!rail) LibraryTabs(section, sections, pick)
        Box(Modifier.weight(1f)) {
            when (section) {
                LibrarySection.History -> HistoryList(browser, query)
                LibrarySection.Bookmarks -> BookmarkList(browser, query, folders.lastOrNull()) { folders = folders + it }
                LibrarySection.ReadingList -> ReadingListPane(browser, query)
                LibrarySection.Downloads -> DownloadList(browser)
                LibrarySection.Devices -> DeviceTabsList(browser)
            }
        }
    }
}

@Composable
private fun LibraryLayout(
    section: LibrarySection,
    sections: List<LibrarySection>,
    pick: (LibrarySection) -> Unit,
    content: @Composable ColumnScope.(Boolean) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize().background(scheme.surface).windowInsetsPadding(WindowInsets.statusBars)) {
        val rail = useLibraryRail(maxWidth, maxHeight)
        Row(Modifier.fillMaxSize()) {
            if (rail) LibraryRail(section, sections, pick)
            Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 840.dp).fillMaxSize()) { content(rail) }
            }
        }
    }
}

internal fun useLibraryRail(width: Dp, height: Dp) =
    width >= 840.dp && height >= 480.dp

@Composable
private fun LibraryRail(section: LibrarySection, sections: List<LibrarySection>, pick: (LibrarySection) -> Unit) {
    NavigationRail {
        sections.forEach { item ->
            val icon = when (item) {
                LibrarySection.History -> ArdiaSymbols.clockArrowCirclepath
                LibrarySection.Bookmarks -> ArdiaSymbols.star
                LibrarySection.ReadingList -> ArdiaSymbols.eyeglasses
                LibrarySection.Downloads -> ArdiaSymbols.arrowDownCircleFill
                LibrarySection.Devices -> ArdiaSymbols.laptopcomputer
            }
            NavigationRailItem(
                selected = section == item,
                onClick = { pick(item) },
                icon = { Symbol(icon) },
                label = { Text(sectionNames.getValue(item)) },
            )
        }
    }
}

@Composable
private fun LibraryTabs(section: LibrarySection, sections: List<LibrarySection>, onPick: (LibrarySection) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            sections.forEach { item ->
                val active = item == section
                val place = remember { BringIntoViewRequester() }
                LaunchedEffect(active) { if (active) place.bringIntoView() }
                val fill = if (active) scheme.primary.copy(alpha = 0.14f) else Color.Transparent
                val edge = if (active) scheme.primary.copy(alpha = 0.35f) else scheme.outlineVariant
                Box(
                    Modifier.bringIntoViewRequester(place).heightIn(min = 40.dp).clip(Corners.pill).background(fill).border(1.dp, edge, Corners.pill).selectable(active, role = Role.Tab) { onPick(item) }.padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(sectionNames.getValue(item), style = MaterialType.titleSmall, color = if (active) scheme.primary else scheme.onSurfaceVariant)
                }
            }
        }
        HorizontalDivider(color = scheme.outlineVariant)
    }
}

@Composable
fun SectionHeader(title: String) {
    Text(
        title,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
        style = MaterialType.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
fun EmptyState(vector: ImageVector, title: String, message: String? = null, action: (@Composable () -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
        Symbol(vector, size = 40.dp, tint = scheme.onSurfaceVariant)
        Text(title, style = MaterialType.titleMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (message != null) Text(message, style = MaterialType.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        action?.invoke()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ListItemRow(
    leading: @Composable () -> Unit,
    headline: String,
    supporting: String? = null,
    trailing: String? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .heightIn(min = if (supporting != null) 72.dp else 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { leading() }
        Column(Modifier.weight(1f)) {
            Text(headline, style = MaterialType.bodyLarge, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (supporting != null) Text(supporting, style = MaterialType.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) Text(trailing, style = MaterialType.labelSmall, color = scheme.onSurfaceVariant)
        trailingContent?.invoke()
    }
}

sealed interface HistoryEntry {
    val key: String
    val url: String
    val title: String
    val atMs: Long

    data class Local(val visit: Visit) : HistoryEntry {
        override val key: String get() = "visit-${visit.id}"
        override val url: String get() = visit.url
        override val title: String get() = visit.title
        override val atMs: Long get() = visit.visitedMs
    }

    data class Synced(val entry: SyncedHistoryEntry) : HistoryEntry {
        override val key: String get() = "synced-${entry.url}"
        override val url: String get() = entry.url
        override val title: String get() = entry.title
        override val atMs: Long get() = entry.visitedMs
    }
}

data class MergedHistoryDay(val dayStartMs: Long, val entries: List<HistoryEntry>)

fun mergeHistoryDays(local: List<Visit>, synced: List<SyncedHistoryEntry>, complete: Boolean): List<MergedHistoryDay> {
    val floor = when {
        complete -> Long.MIN_VALUE
        else -> local.minOfOrNull { it.visitedMs } ?: Long.MAX_VALUE
    }
    val byDay = LinkedHashMap<Long, MutableList<HistoryEntry>>()
    val localUrls = HashMap<Long, MutableSet<String>>()
    for (visit in local) {
        val day = localDayStart(visit.visitedMs)
        byDay.getOrPut(day) { ArrayList() }.add(HistoryEntry.Local(visit))
        localUrls.getOrPut(day) { HashSet() }.add(visit.url)
    }
    for (entry in synced) {
        if (entry.visitedMs < floor) continue
        val day = localDayStart(entry.visitedMs)
        if (localUrls[day]?.contains(entry.url) == true) continue
        byDay.getOrPut(day) { ArrayList() }.add(HistoryEntry.Synced(entry))
    }
    return byDay.entries
        .sortedByDescending { it.key }
        .map { (day, entries) -> MergedHistoryDay(day, entries.sortedByDescending { it.atMs }) }
}

@Composable
private fun rememberLibraryProfile(browser: Browser): ViewProfile? {
    val state = syncStateOf(rememberAndroidSync())
    val snapshot by browser.snapshot.collectAsState()
    return shownProfile(syncedView(state), snapshot.spaces)
}

private fun openSyncedLink(browser: Browser, profile: ViewProfile?, url: String, title: String, select: Boolean = true) {
    val opened = openSynced(browser, url, title, profile?.syncId, select = select)
    when {
        !opened -> browser.notice("This link can’t open here")
        select -> browser.closeLibrary()
        else -> browser.notice("Opened in a new tab")
    }
}

@Composable
private fun LoadFailedRow(message: String, onRetry: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Symbol(ArdiaSymbols.exclamationmarkTriangleFill, size = 18.dp, tint = scheme.onSurfaceVariant)
        Text(message, modifier = Modifier.weight(1f), style = MaterialType.bodyMedium, color = scheme.onSurfaceVariant)
        TextButton(onClick = onRetry) { Text("Try Again") }
    }
}

@Composable
private fun HistoryList(browser: Browser, query: String) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val revision by browser.store.historyRevision.collectAsState()
    val profile = rememberLibraryProfile(browser)
    var visits by remember(query, revision) { mutableStateOf(listOf<Visit>()) }
    var next by remember(query, revision) { mutableStateOf<VisitCursor?>(null) }
    var done by remember(query, revision) { mutableStateOf(false) }
    var loading by remember(query, revision) { mutableStateOf(false) }
    var failed by remember(query, revision) { mutableStateOf(false) }
    var menu by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val offset = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000
    suspend fun more() {
        if (loading || done || failed) return
        loading = true
        val page = runCatching { browser.store.history.days(next, query.trim(), 200u, offset) }
        loading = false
        page.onSuccess { result ->
            visits = visits + result.days.flatMap { it.visits }
            next = result.next
            done = result.next == null
        }.onFailure { failed = true }
    }
    val retry: () -> Unit = {
        failed = false
        scope.launch { more() }
    }
    val known by browser.account.historyLabels.collectAsState()
    val phone by produceState("") { value = browser.account.deviceId() }
    val names = remember(known, phone) { known - phone }
    val labels = remember(names) {
        val counts = names.values.groupingBy { it }.eachCount()
        names.mapValues { (id, name) -> if (counts[name] == 1) name else "$name · ${id.take(6)}" }
    }
    val synced = remember(profile, query) { syncedHistory(profile, query) }
    val days = remember(visits, synced, done) { mergeHistoryDays(visits, synced, done) }
    val list = rememberLazyListState()
    LaunchedEffect(query, revision) {
        if (query.isNotEmpty()) delay(150)
        more()
    }
    LaunchedEffect(query) {
        if (list.firstVisibleItemIndex > 0) list.scrollToItem(0)
    }
    LaunchedEffect(list, query, revision) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index to list.layoutInfo.totalItemsCount }
            .collect { (last, total) -> if (last != null && last >= total - 10) more() }
    }
    if (days.isEmpty()) {
        when {
            failed -> EmptyState(ArdiaSymbols.exclamationmarkTriangleFill, "Couldn’t Load History", action = { FilledTonalButton(onClick = retry) { Text("Try Again") } })
            done -> EmptyState(ArdiaSymbols.clockArrowCirclepath, if (query.isBlank()) "No History" else "No Results", if (query.isBlank()) "Pages you visit show up here." else "Nothing matches “${query.trim()}”.")
        }
        return
    }
    LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
        days.forEach { day ->
            item(key = "day-${day.dayStartMs}") { SectionHeader(dayTitle(day.dayStartMs)) }
            items(day.entries, key = { it.key }) { entry ->
                val isSynced = entry is HistoryEntry.Synced
                val source = when (entry) {
                    is HistoryEntry.Synced -> profile?.name
                    is HistoryEntry.Local -> when (val id = entry.visit.device) {
                        // Without other devices it says nothing new.
                        null, phone.ifEmpty { null } -> "This phone".takeIf { names.isNotEmpty() }
                        "" -> "Source not recorded"
                        else -> labels[id] ?: "Device ${id.take(6)}"
                    }
                }
                Box {
                    ListItemRow(
                        leading = { Favicon(null, entry.url, 24.dp) },
                        headline = entry.title.ifBlank { entry.url },
                        supporting = listOfNotNull(shownHost(entry.url), source).joinToString(" · "),
                        trailing = clock(entry.atMs),
                        onClick = {
                            if (isSynced) openSyncedLink(browser, profile, entry.url, entry.title) else {
                                browser.closeLibrary()
                                browser.openTab(entry.url, TabOrigin.TYPED, isPrivate = false)
                            }
                        },
                        onLongClick = { menu = entry.key },
                    )
                    ExpressiveMenu(expanded = menu == entry.key, onDismissRequest = { menu = null }) {
                        menuItem(text = { Text("Open in New Tab") }, leadingIcon = { Symbol(ArdiaSymbols.plus) }, onClick = {
                            menu = null
                            if (isSynced) openSyncedLink(browser, profile, entry.url, entry.title, select = false) else {
                                browser.openTab(entry.url, TabOrigin.TYPED, isPrivate = false, select = false)
                                browser.notice("Opened in a new tab")
                            }
                        })
                        menuItem(text = { Text("Copy Link") }, leadingIcon = { Symbol(ArdiaSymbols.docOnDoc) }, onClick = {
                            menu = null
                            copyLink(context, entry.url)
                        })
                        if (entry is HistoryEntry.Local) {
                            menuItem(text = { Text("Delete", color = scheme.error) }, leadingIcon = { Symbol(ArdiaSymbols.trash, tint = scheme.error) }, onClick = {
                                menu = null
                                DeleteQuestions.ask(DeleteQuestion("Delete This Visit?", entry.title.ifBlank { entry.url }) {
                                    scope.launch { runCatching { browser.account.forgetVisit(entry.url, entry.visit.visitedMs); browser.store.history.deleteVisits(listOf(entry.visit.id)) } }
                                })
                            })
                            menuItem(text = { Text("Delete All Visits to This Site", color = scheme.error) }, leadingIcon = { Symbol(ArdiaSymbols.trash, tint = scheme.error) }, onClick = {
                                menu = null
                                DeleteQuestions.ask(DeleteQuestion("Delete All Visits?", "Every visit to ${entry.url} is deleted from your history.", everything = true) {
                                    scope.launch { runCatching { browser.account.forgetPage(entry.url); browser.store.history.deleteUrls(listOf(entry.url), HistoryScope.Everywhere) } }
                                })
                            })
                        }
                    }
                }
            }
        }
        if (failed) item(key = "history-failed") { LoadFailedRow("Couldn’t load more history.", retry) }
    }
}

private sealed interface BookmarkRow {
    val key: String

    data class Header(override val key: String, val title: String) : BookmarkRow
    data class SyncedItem(val item: ViewBookmark) : BookmarkRow {
        override val key: String get() = "synced-${item.key}"
    }
    data class LocalItem(val item: Bookmark) : BookmarkRow {
        override val key: String get() = "local-${item.id}"
    }
}

private fun localOrder(items: List<Bookmark>): List<Bookmark> = items.sortedWith(compareBy({ it.kind != BookmarkKind.FOLDER }, { it.position }))

@Composable
private fun BookmarkList(browser: Browser, query: String, folder: BookmarkFolderRef?, onFolder: (BookmarkFolderRef) -> Unit) {
    val context = LocalContext.current
    val revision by browser.store.bookmarkRevision.collectAsState()
    val profile = rememberLibraryProfile(browser)
    val scheme = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf<String?>(null) }
    val syncedRoots = profile?.bookmarks.orEmpty()
    val localFolder = (folder as? BookmarkFolderRef.Local)?.bookmark
    val needsLocal = folder !is BookmarkFolderRef.Synced
    var attempt by remember { mutableStateOf(0) }
    var local by remember(query, localFolder?.id, revision) { mutableStateOf<List<Bookmark>?>(null) }
    var failed by remember(query, localFolder?.id, revision) { mutableStateOf(false) }
    LaunchedEffect(query, localFolder?.id, revision, attempt, needsLocal) {
        if (!needsLocal) return@LaunchedEffect
        if (query.isNotBlank()) delay(150)
        runCatching {
            if (query.isBlank()) browser.store.bookmarks.children(localFolder?.spaceId, localFolder?.id) else localBookmarkMatches(browser.store.bookmarks, query)
        }.onSuccess {
            local = it
            failed = false
        }.onFailure { failed = true }
    }
    val retry: () -> Unit = { failed = false; attempt++ }
    val rows = remember(query, folder, syncedRoots, local) {
        val syncedUrls = syncedBookmarkUrls(syncedRoots)
        fun withoutSynced(items: List<Bookmark>) = items.filter { it.kind == BookmarkKind.FOLDER || it.url?.let(syncedUrls::contains) != true }
        buildList<BookmarkRow> {
            when {
                query.isNotBlank() -> {
                    syncedBookmarkMatches(syncedRoots, query).forEach { add(BookmarkRow.SyncedItem(it)) }
                    withoutSynced(local.orEmpty()).forEach { add(BookmarkRow.LocalItem(it)) }
                }
                folder is BookmarkFolderRef.Synced -> findSyncedFolder(syncedRoots, folder.key)?.children.orEmpty().forEach { add(BookmarkRow.SyncedItem(it)) }
                folder is BookmarkFolderRef.Local -> localOrder(local.orEmpty()).forEach { add(BookmarkRow.LocalItem(it)) }
                else -> {
                    val groups = syncedBookmarkGroups(syncedRoots)
                    groups.forEach { group ->
                        group.title?.let { add(BookmarkRow.Header("header-${group.key}", it)) }
                        group.items.forEach { add(BookmarkRow.SyncedItem(it)) }
                    }
                    val phone = localOrder(withoutSynced(local.orEmpty()))
                    if (groups.isNotEmpty() && phone.isNotEmpty()) add(BookmarkRow.Header("header-local", "On This Phone"))
                    phone.forEach { add(BookmarkRow.LocalItem(it)) }
                }
            }
        }
    }
    val loadFailed = failed && needsLocal
    val waiting = needsLocal && local == null && !failed
    if (rows.isEmpty()) {
        when {
            waiting -> Unit
            loadFailed -> EmptyState(ArdiaSymbols.exclamationmarkTriangleFill, "Couldn’t Load Bookmarks", action = { FilledTonalButton(onClick = retry) { Text("Try Again") } })
            else -> EmptyState(ArdiaSymbols.star, if (query.isNotBlank()) "No Results" else if (folder != null) "Empty Folder" else "No Bookmarks", if (query.isBlank() && folder == null) "Pages you bookmark show up here." else null)
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
        items(rows, key = { it.key }) { row ->
            when (row) {
                is BookmarkRow.Header -> SectionHeader(row.title)
                is BookmarkRow.SyncedItem -> {
                    val item = row.item
                    val url = item.url
                    if (url == null) {
                        val title = item.title.ifBlank { "Untitled Folder" }
                        ListItemRow(
                            leading = { Symbol(ArdiaSymbols.folderFill, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                            headline = title,
                            onClick = { onFolder(BookmarkFolderRef.Synced(item.key, title)) },
                        )
                    } else {
                        ListItemRow(
                            leading = { Favicon(null, url, 24.dp) },
                            headline = remoteTitle(item.title, url),
                            supporting = shownHost(url),
                            onClick = { openSyncedLink(browser, profile, url, item.title) },
                            onLongClick = {
                                copyLink(context, url)
                                browser.notice("Link Copied")
                            },
                        )
                    }
                }
                is BookmarkRow.LocalItem -> {
                    val item = row.item
                    val url = item.url
                    if (item.kind == BookmarkKind.FOLDER) {
                        ListItemRow(
                            leading = { Symbol(ArdiaSymbols.folderFill, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                            headline = item.title.ifBlank { "Untitled Folder" },
                            onClick = { onFolder(BookmarkFolderRef.Local(item)) },
                        )
                    } else if (url != null) {
                        Box {
                            ListItemRow(
                                leading = { Favicon(null, url, 24.dp) },
                                headline = item.title.ifBlank { url },
                                supporting = shownHost(url),
                                onClick = {
                                    browser.closeLibrary()
                                    browser.openTab(url, TabOrigin.TYPED, isPrivate = false)
                                },
                                onLongClick = { menu = item.id },
                            )
                            ExpressiveMenu(expanded = menu == item.id, onDismissRequest = { menu = null }) {
                                menuItem(text = { Text("Open in New Tab") }, leadingIcon = { Symbol(ArdiaSymbols.plus) }, onClick = {
                                    menu = null
                                    browser.openTab(url, TabOrigin.TYPED, isPrivate = false, select = false)
                                    browser.notice("Opened in a new tab")
                                })
                                menuItem(text = { Text("Copy Link") }, leadingIcon = { Symbol(ArdiaSymbols.docOnDoc) }, onClick = {
                                    menu = null
                                    copyLink(context, url)
                                })
                                if (item.spaceId == null) {
                                    menuItem(text = { Text("Delete", color = scheme.error) }, leadingIcon = { Symbol(ArdiaSymbols.trash, tint = scheme.error) }, onClick = {
                                        menu = null
                                        DeleteQuestions.ask(DeleteQuestion("Delete This Bookmark?", item.title.ifBlank { url }) { browser.removeBookmark(item.id) })
                                    })
                                }
                            }
                        }
                    }
                }
            }
        }
        if (loadFailed) item(key = "bookmarks-failed") { LoadFailedRow("Couldn’t load bookmarks on this phone.", retry) }
    }
}

@Composable
private fun DeviceTabsList(browser: Browser) {
    val account by browser.account.state.collectAsState()
    val openAccount: () -> Unit = {
        browser.closeLibrary()
        SettingsNav.request(SettingsPane.Account)
        browser.openSettings()
    }
    if (account.devices.isEmpty()) {
        when {
            !account.signedIn -> EmptyState(ArdiaSymbols.laptopcomputer, "Your tabs, on every device", "Sign in to see the tabs that are open in Ventus on your other devices.") { FilledTonalButton(onClick = openAccount) { Text("Sign In") } }
            SyncKind.Tabs !in account.on -> EmptyState(ArdiaSymbols.laptopcomputer, "Open tabs aren’t saved", "Turn on Open Tabs in your Ventus account to share them between your devices.") { FilledTonalButton(onClick = openAccount) { Text("Open Settings") } }
            else -> EmptyState(ArdiaSymbols.laptopcomputer, "No other devices yet", "Tabs from your other devices show up here once you’re signed in there.")
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
        account.devices.forEach { device ->
            item(key = "device-${device.id}") {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                        Text(device.name.ifBlank { "Device ${device.id.take(6)}" }, style = MaterialType.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Updated ${DateUtils.getRelativeTimeSpanString(device.updatedAt)}", style = MaterialType.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = {
                        val opened = device.tabs.count {
                            browser.openTab(it.url, TabOrigin.TYPED, isPrivate = false, select = false, title = it.title) != null
                        }
                        browser.notice(openTabsMessage(opened, device.tabs.size))
                    }) { Text("Open All") }
                }
            }
            itemsIndexed(device.tabs, key = { index, _ -> "device-${device.id}-$index" }) { _, tab ->
                ListItemRow(
                    leading = { Favicon(tab.favicon, tab.url, 24.dp) },
                    headline = tab.title.ifBlank { tab.url },
                    supporting = shownHost(tab.url),
                    onClick = {
                        browser.closeLibrary()
                        browser.openTab(tab.url, TabOrigin.TYPED, isPrivate = false)
                    },
                )
            }
        }
    }
}

internal fun openTabsMessage(opened: Int, total: Int) = when {
    opened == 0 -> "Couldn’t open any tabs"
    opened < total -> "Opened $opened of $total tabs"
    opened == 1 -> "Opened 1 tab"
    else -> "Opened $opened tabs"
}

internal suspend fun clearDownloadRecords(
    page: suspend (DownloadCursor?, UInt) -> List<DownloadRecord>,
    remove: suspend (List<String>) -> Unit,
) {
    var cursor: DownloadCursor? = null
    do {
        val batch = page(cursor, 500u)
        val last = batch.lastOrNull() ?: break
        cursor = DownloadCursor(last.startedMs, last.id)
        remove(batch.map { it.id })
    } while (batch.size == 500)
}

/** What Delete All removes in [section], or null where there is nothing of the kind. */
@Composable
private fun deleteAllOf(browser: Browser, section: LibrarySection): DeleteQuestion? {
    val scope = rememberCoroutineScope()
    val account by browser.account.state.collectAsState()
    val everywhere = account.syncsHistory(browser.store.flag(SettingKey.CLEAR_DATA_ON_EXIT))
    return when (section) {
        LibrarySection.History -> DeleteQuestion("Delete All History?", if (everywhere) "Every page you visited is deleted from this phone and every device signed in to your Ventus account." else "Every page you visited is deleted from this phone.", action = "Delete All", everything = true) {
            scope.launch { if (!browser.clearBrowsingData(null, history = true, cookies = false, cache = false)) browser.notice("Your history couldn’t be deleted") }
        }
        LibrarySection.Downloads -> DeleteQuestion("Delete All Downloads?", "They’re removed from this list. Files stay in your Downloads folder.", action = "Delete All", everything = true) {
            scope.launch {
                val downloads = browser.store.downloads
                runCatching { clearDownloadRecords(downloads::page) { downloads.remove(it) } }
                    .onFailure { browser.notice("Couldn’t clear all downloads") }
            }
        }
        else -> null
    }
}

@Composable
private fun DownloadList(browser: Browser) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val revision by browser.store.downloadRevision.collectAsState()
    val running by browser.downloads.running.collectAsState()
    var records by remember(revision) { mutableStateOf<List<DownloadRecord>?>(null) }
    val scope = rememberCoroutineScope()
    val opener = rememberDownloadOpener({ browser.library.value == LibrarySection.Downloads }, browser::notice)
    val remove = { record: DownloadRecord ->
        DeleteQuestions.ask(DeleteQuestion("Remove This Download?", "${record.fileName} is removed from this list. The file stays in your Downloads folder.", action = "Remove") {
            scope.launch { runCatching { browser.store.downloads.remove(listOf(record.id)) } }
        })
    }
    LaunchedEffect(revision) {
        records = runCatching { browser.store.downloads.list(500u) }.getOrDefault(emptyList())
    }
    val finished = records.orEmpty().filter { it.state == DownloadState.FINISHED || it.state == DownloadState.FAILED }
    if (records != null && finished.isEmpty() && running.isEmpty()) {
        EmptyState(ArdiaSymbols.arrowDownCircleFill, "No Downloads", "Files you download show up here.")
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        if (running.isNotEmpty()) {
            item(key = "running") { SectionHeader("In Progress") }
            items(running, key = { "running-${it.id}" }) { progress ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(progress.notice.fileName, modifier = Modifier.weight(1f), style = MaterialType.bodyLarge, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        BarIconButton(ArdiaSymbols.xmark, "Cancel Download", { browser.downloads.cancel(progress.id) })
                    }
                    val fraction = listOf(progress).fraction()
                    if (fraction != null) LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth()) else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(DownloadWords.progress(progress), modifier = Modifier.padding(top = 6.dp), style = MaterialType.bodySmall.copy(fontFeatureSettings = "tnum"), color = scheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
        val failed = finished.filter { it.state == DownloadState.FAILED }
        val done = finished.filter { it.state == DownloadState.FINISHED }
        if (failed.isNotEmpty()) {
            item(key = "failed") { SectionHeader("Failed Downloads") }
            items(failed, key = { it.id }) { record ->
                ListItemRow(
                    leading = { Symbol(ArdiaSymbols.exclamationmarkTriangleFill, tint = scheme.error) },
                    headline = record.fileName,
                    supporting = shownHost(record.sourceUrl),
                    onClick = { },
                    onLongClick = { remove(record) },
                    trailingContent = {
                        FilledTonalButton(onClick = {
                            browser.openTab(record.sourceUrl, TabOrigin.TYPED, isPrivate = false, select = false)
                            scope.launch { runCatching { browser.store.downloads.remove(listOf(record.id)) } }
                        }) { Text("Retry") }
                    },
                )
            }
        }
        if (done.isNotEmpty()) {
            item(key = "done") { SectionHeader("Downloaded Files") }
            items(done, key = { it.id }) { record ->
                ListItemRow(
                    leading = { Symbol(ArdiaSymbols.docText, tint = scheme.onSurfaceVariant) },
                    headline = record.fileName,
                    supporting = listOfNotNull(shownHost(record.sourceUrl), record.receivedBytes.takeIf { it > 0 }?.let { android.text.format.Formatter.formatShortFileSize(context, it) }).joinToString(" · "),
                    trailing = record.finishedMs?.let { DateUtils.getRelativeTimeSpanString(it).toString() },
                    onClick = { opener.tap(record) },
                    onLongClick = { remove(record) },
                )
            }
        }
    }
}

internal class ArchivePages(private val fetch: suspend (ArchiveCursor?) -> List<Tab>) {
    val tabs = mutableStateListOf<Tab>()
    private var cursor: ArchiveCursor? = null
    private var done = false
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    suspend fun more(retry: Boolean = false) {
        if (done || loading || (failed && !retry)) return
        loading = true
        failed = false
        try {
            val page = fetch(cursor)
            tabs.addAll(page)
            cursor = page.lastOrNull()?.let { ArchiveCursor(it.archivedAtMs ?: 0L, it.id) }
            done = page.size < 100
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
}

@Composable
fun ArchiveScreen(browser: Browser) {
    val scheme = MaterialTheme.colorScheme
    val snapshot by browser.snapshot.collectAsState()
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    val pages = remember(snapshot.revision, query) {
        val term = query.trim()
        ArchivePages { cursor -> browser.store.tabs.archivePage(cursor, term, null, 100u) }
    }
    val tabs = pages.tabs
    val scope = rememberCoroutineScope()
    val retry: () -> Unit = { scope.launch { pages.more(retry = true) } }
    LaunchedEffect(pages) {
        if (query.isNotEmpty()) delay(150)
        pages.more()
    }
    BackHandler(enabled = searching) { searching = false; query = "" }
    Column(Modifier.fillMaxSize().background(scheme.surface).windowInsetsPadding(WindowInsets.statusBars)) {
        Row(Modifier.fillMaxWidth().height(Bar.topAppBar).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BarIconButton(ArdiaSymbols.arrowRight, "Close Archive", { if (searching) { searching = false; query = "" } else browser.closeArchive() }, flipped = true, tint = scheme.onSurface)
            if (searching) {
                Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text("Search Archive", style = MaterialType.bodyLarge, color = scheme.onSurfaceVariant)
                    BasicTextField(query, { query = it }, singleLine = true, textStyle = MaterialType.bodyLarge.copy(color = scheme.onSurface), cursorBrush = SolidColor(scheme.primary), modifier = Modifier.fillMaxWidth())
                }
            } else {
                Text("Archive", modifier = Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialType.titleLarge, color = scheme.onSurface)
                BarIconButton(ArdiaSymbols.magnifyingglass, "Search", { searching = true })
                Box {
                    var menu by remember { mutableStateOf(false) }
                    BarIconButton(ArdiaSymbols.ellipsis, "More", { menu = true })
                    ExpressiveMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        menuItem(text = { Text("Clear Archive", color = scheme.error) }, leadingIcon = { Symbol(ArdiaSymbols.trash, tint = scheme.error) }, onClick = {
                            menu = false
                            DeleteQuestions.ask(DeleteQuestion("Clear Archive?", "Every archived tab is deleted.", action = "Clear", everything = true, delete = browser::clearArchive))
                        })
                    }
                }
            }
        }
        if (tabs.isEmpty() && pages.failed) {
            EmptyState(ArdiaSymbols.exclamationmarkTriangleFill, "Couldn’t Load Archive", action = {
                FilledTonalButton(onClick = retry) { Text("Try Again") }
            })
            return@Column
        }
        if (tabs.isEmpty() && !pages.loading) {
            EmptyState(ArdiaSymbols.archivebox, if (query.isBlank()) "Archive Is Empty" else "No Results", if (query.isBlank()) "Tabs you haven’t used for a while move here." else null)
            return@Column
        }
        val list = rememberLazyListState()
        LaunchedEffect(list, pages) {
            snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index to list.layoutInfo.totalItemsCount }
                .collect { (last, total) -> if (last != null && last >= total - 10) pages.more() }
        }
        LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
            archiveRows(tabs, browser)
            if (pages.failed) item(key = "archive-failed") { LoadFailedRow("Couldn’t load more archived tabs.", retry) }
        }
    }
}

private fun LazyListScope.archiveRows(tabs: List<Tab>, browser: Browser) {
    var lastDay: Long? = null
    tabs.forEach { tab ->
        val at = tab.archivedAtMs ?: tab.lastActiveMs
        val day = localDayStart(at)
        if (day != lastDay) {
            lastDay = day
            item(key = "archive-day-$day") { SectionHeader(dayTitle(day)) }
        }
        item(key = "archive-${tab.id}") {
            ListItemRow(
                leading = { Favicon(tab.faviconUrl, tab.url, 24.dp) },
                headline = tab.title.ifBlank { tab.url },
                supporting = shownHost(tab.url),
                onClick = { browser.restoreArchived(tab.id) },
                onLongClick = { DeleteQuestions.ask(DeleteQuestion("Delete This Tab?", "${tab.title.ifBlank { tab.url }} is removed from your archive.") { browser.deleteArchived(listOf(tab.id)) }) },
            )
        }
    }
}
