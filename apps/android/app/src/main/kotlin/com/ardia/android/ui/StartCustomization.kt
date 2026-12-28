package com.ardia.android.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ardia.android.browse.Browser
import com.ardia.android.core.CoreStore
import com.ardia.android.browse.LibrarySection
import com.ardia.android.theme.MaterialType
import com.ardia.design.ArdiaSymbols
import com.ardia.design.Corners
import com.ardia.design.ProfileLook
import com.ardia.design.Spacing
import com.ardia.mobile.BookmarkKind
import com.ardia.mobile.TabOrigin
import com.ardia.mobile.ViewBookmark
import com.ardia.mobile.ViewProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class HomeBehavior(val wire: String, val label: String) {
    StartPage("start", "Home Screen"),
    NewTab("newTab", "New Tab"),
    ;

    companion object {
        fun of(wire: String?): HomeBehavior = entries.firstOrNull { it.wire == wire } ?: StartPage
    }
}

data class StartPreferences(
    val readingList: Boolean = true,
    val bookmarks: Boolean = true,
    val history: Boolean = true,
    val home: HomeBehavior = HomeBehavior.StartPage,
    val backdrop: String? = null,
    val wallpaper: String = Wallpapers.DEFAULT,
    val clock: Boolean = true,
    val clockStyle: ClockStyle = ClockStyle.Bold,
    val date: Boolean = true,
    val greeting: Boolean = true,
    val search: Boolean = false,
    /** Whether a new tab starts here instead of with the search over what is open. */
    val newTabs: Boolean = false,
    /** Whether Ventus opens here instead of with the last tab. */
    val launch: Boolean = false,
) {
    val backdropPreset: ProfileLook.Preset? get() = backdrop?.let { key -> ProfileLook.Preset.entries.firstOrNull { it.key == key } }

    companion object {
        const val READING_LIST = "readingList"
        const val BOOKMARKS = "bookmarks"
        const val HISTORY = "history"
        const val HOME = "home"
        const val BACKDROP = "backdrop"
        const val WALLPAPER = "wallpaper"
        const val CLOCK = "clock"
        const val CLOCK_STYLE = "clockStyle"
        const val DATE = "date"
        const val GREETING = "greeting"
        const val SEARCH = "search"
        const val NEW_TABS = "newTabs"
        const val LAUNCH = "launch"

        fun read(preferences: SharedPreferences): StartPreferences = StartPreferences(
            readingList = preferences.getBoolean(READING_LIST, true),
            bookmarks = preferences.getBoolean(BOOKMARKS, true),
            history = preferences.getBoolean(HISTORY, true),
            home = HomeBehavior.of(preferences.getString(HOME, null)),
            backdrop = preferences.getString(BACKDROP, null)?.takeIf { key -> ProfileLook.Preset.entries.any { it.key == key } },
            // Someone who picked a color before there were wallpapers keeps it.
            wallpaper = preferences.getString(WALLPAPER, null)?.takeIf(Wallpapers::known) ?: if (preferences.getString(BACKDROP, null) != null) Wallpapers.NONE else Wallpapers.DEFAULT,
            clock = preferences.getBoolean(CLOCK, true),
            clockStyle = ClockStyle.of(preferences.getString(CLOCK_STYLE, null)),
            date = preferences.getBoolean(DATE, true),
            greeting = preferences.getBoolean(GREETING, true),
            search = preferences.getBoolean(SEARCH, false),
            newTabs = preferences.getBoolean(NEW_TABS, false),
            launch = preferences.getBoolean(LAUNCH, false),
        )
    }
}

class StartPreferencesStore(private val preferences: SharedPreferences) {
    private val state = MutableStateFlow(StartPreferences.read(preferences))
    val current: StateFlow<StartPreferences> = state.asStateFlow()

    fun update(change: (StartPreferences) -> StartPreferences) {
        val next = change(state.value)
        if (next == state.value) return
        state.value = next
        preferences.edit()
            .putBoolean(StartPreferences.READING_LIST, next.readingList)
            .putBoolean(StartPreferences.BOOKMARKS, next.bookmarks)
            .putBoolean(StartPreferences.HISTORY, next.history)
            .putString(StartPreferences.HOME, next.home.wire)
            .putString(StartPreferences.BACKDROP, next.backdrop)
            .putString(StartPreferences.WALLPAPER, next.wallpaper)
            .putBoolean(StartPreferences.CLOCK, next.clock)
            .putString(StartPreferences.CLOCK_STYLE, next.clockStyle.wire)
            .putBoolean(StartPreferences.DATE, next.date)
            .putBoolean(StartPreferences.GREETING, next.greeting)
            .putBoolean(StartPreferences.SEARCH, next.search)
            .putBoolean(StartPreferences.NEW_TABS, next.newTabs)
            .putBoolean(StartPreferences.LAUNCH, next.launch)
            .apply()
    }

    companion object {
        const val PREFERENCES = "ardia-start-preferences"

        @Volatile
        private var shared: StartPreferencesStore? = null

        fun of(context: Context): StartPreferencesStore = shared ?: synchronized(this) {
            shared ?: StartPreferencesStore((context.applicationContext ?: context).getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)).also { shared = it }
        }
    }
}

data class StartLink(val url: String, val title: String, val synced: Boolean = false)

object StartShelfItems {
    const val MOST_SHOWN = 8
    const val READING_LOADED = 8u
    const val HISTORY_LOADED = 32u

    fun links(candidates: List<StartLink>, most: Int = MOST_SHOWN): List<StartLink> =
        candidates.filter { it.url.isNotBlank() }.distinctBy { it.url }.take(most)

    fun syncedBookmarks(roots: List<ViewBookmark>): List<StartLink> =
        syncedBookmarkGroups(roots).flatMap { it.items }.mapNotNull { item ->
            item.url?.takeIf { isWebUrl(it) }?.let { StartLink(it, item.title, synced = true) }
        }
}

private object StartShelfLayout {
    val tileWidth = 148.dp
    val favicon = 20.dp
    val favoriteHeight = 56.dp
    val favoriteIcon = 26.dp
    const val FAVORITE_COLUMNS = 4
}

@Composable
fun rememberStartPreferences(): StartPreferencesStore {
    val context = LocalContext.current
    return remember(context) { StartPreferencesStore.of(context) }
}

@Composable
fun StartHomeEffect(browser: Browser, preferences: StartPreferences, active: Boolean) {
    LaunchedEffect(Unit) {
        if (active && preferences.home == HomeBehavior.NewTab) browser.startTyping()
    }
}

@Composable
fun StartShelf(browser: Browser, preferences: StartPreferences, profile: ViewProfile?, plate: Color, ink: Color, modifier: Modifier = Modifier) {
    val syncedRoots = profile?.bookmarks.orEmpty()
    val syncedBookmarks = remember(profile?.syncId, syncedRoots) { StartShelfItems.syncedBookmarks(syncedRoots) }
    val reading = rememberShelfLinks(browser, preferences.readingList, LibrarySection.ReadingList)
    val bookmarks = rememberShelfLinks(browser, preferences.bookmarks, LibrarySection.Bookmarks, syncedBookmarks)
    val history = rememberShelfLinks(browser, preferences.history, LibrarySection.History)
    val sections = listOf(
        Triple("Reading List", LibrarySection.ReadingList, reading),
        Triple("Recent History", LibrarySection.History, history),
        Triple("Bookmarks", LibrarySection.Bookmarks, bookmarks),
    ).filter { it.third.isNotEmpty() }
    val scope = rememberCoroutineScope()
    if (sections.isEmpty()) return
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.page)) {
        sections.forEach { (title, section, links) ->
            ShelfSection(title, links, section == LibrarySection.Bookmarks, plate, ink, onSeeAll = { browser.openLibrary(section) }) { link ->
                if (!link.synced) {
                    browser.openTab(link.url, TabOrigin.LINK, isPrivate = false)
                } else if (!openSynced(browser, link.url, link.title, profile?.syncId)) {
                    browser.notice("This link can’t open here")
                }
                if (section == LibrarySection.ReadingList) scope.launch { ReadingListActions.setRead(browser.store, link.url, true) }
            }
        }
    }
}

@Composable
internal fun rememberShelfLinks(browser: Browser, enabled: Boolean, section: LibrarySection, synced: List<StartLink> = emptyList()): List<StartLink> {
    val revision by when (section) {
        LibrarySection.ReadingList -> browser.store.readingRevision
        LibrarySection.Bookmarks -> browser.store.bookmarkRevision
        else -> browser.store.historyRevision
    }.collectAsState()
    var links by remember(section) { mutableStateOf(emptyList<StartLink>()) }
    LaunchedEffect(enabled, revision, synced) {
        if (!enabled) {
            links = emptyList()
            return@LaunchedEffect
        }
        val loaded = runCatching {
            when (section) {
                LibrarySection.ReadingList -> ReadingListActions.load(browser.store, unreadOnly = true, limit = StartShelfItems.READING_LOADED)
                    .orEmpty().map { StartLink(it.url, it.title) }
                LibrarySection.Bookmarks -> bookmarkLinks(browser.store)
                else -> browser.store.history.page(null, "", StartShelfItems.HISTORY_LOADED, null).map { StartLink(it.url, it.title) }
            }
        }.getOrDefault(emptyList())
        links = StartShelfItems.links(synced + loaded)
    }
    return if (enabled) links else emptyList()
}

/** Every bookmark: first the ones outside folders, then folder by folder. */
private suspend fun bookmarkLinks(store: CoreStore, folder: String? = null): List<StartLink> {
    val (folders, bookmarks) = store.bookmarks.children(null, folder).partition { it.kind == BookmarkKind.FOLDER }
    return bookmarks.mapNotNull { item -> item.url?.let { StartLink(it, item.title) } } + folders.flatMap { bookmarkLinks(store, it.id) }
}

@Composable
private fun ShelfSection(title: String, links: List<StartLink>, favorites: Boolean, plate: Color, ink: Color, onSeeAll: () -> Unit, onOpen: (StartLink) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.large), verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f), style = MaterialType.titleSmall, color = ink)
            Text(
                "See All",
                modifier = Modifier.clip(Corners.pill).clickable(role = Role.Button, onClick = onSeeAll).padding(horizontal = Spacing.tight, vertical = Spacing.hairline),
                style = MaterialType.labelLarge,
                color = ink.copy(alpha = SECONDARY_INK),
            )
        }
        if (favorites) {
            FavoriteGrid(links, plate, ink, Modifier.padding(horizontal = Spacing.large), onOpen)
            return@Column
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.large),
            horizontalArrangement = Arrangement.spacedBy(Spacing.tight),
        ) {
            links.forEach { link -> ShelfTile(link, plate, ink) { onOpen(link) } }
        }
    }
}

@Composable
internal fun FavoriteGrid(links: List<StartLink>, plate: Color, ink: Color, modifier: Modifier = Modifier, onOpen: (StartLink) -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
        links.chunked(StartShelfLayout.FAVORITE_COLUMNS).forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.tight)) {
                line.forEach { link -> FavoriteTile(link, plate, ink, Modifier.weight(1f)) { onOpen(link) } }
                repeat(StartShelfLayout.FAVORITE_COLUMNS - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun FavoriteTile(link: StartLink, plate: Color, ink: Color, modifier: Modifier, onOpen: () -> Unit) {
    Column(
        modifier.clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onOpen),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.hairline),
    ) {
        Box(Modifier.fillMaxWidth().height(StartShelfLayout.favoriteHeight).startPane(Corners.field, plate), contentAlignment = Alignment.Center) {
            Favicon(null, link.url, StartShelfLayout.favoriteIcon)
        }
        Text(link.title.substringBefore(" - ").substringBefore(" | ").substringBefore(" · ").ifBlank { shownHost(link.url) }, modifier = Modifier.padding(horizontal = Spacing.hairline), style = MaterialType.labelSmall, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ShelfTile(link: StartLink, plate: Color, ink: Color, onOpen: () -> Unit) {
    Column(
        Modifier
            .width(StartShelfLayout.tileWidth)
            .startPane(Corners.tile, plate)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(Spacing.small),
        verticalArrangement = Arrangement.spacedBy(Spacing.tight),
    ) {
        Favicon(null, link.url, StartShelfLayout.favicon)
        Text(link.title.ifBlank { shownHost(link.url) }, style = MaterialType.bodyMedium, color = ink, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
        Text(shownHost(link.url), style = MaterialType.labelSmall, color = ink.copy(alpha = SECONDARY_INK), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun StartCustomizeButton(plate: Color, ink: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .startPane(Corners.pill, plate)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Customize Home Screen" }
            .padding(horizontal = Spacing.small, vertical = Spacing.tight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.hairline),
    ) {
        Symbol(ArdiaSymbols.paintpaletteFill, size = Bar.pillIcon, tint = ink)
        Text("Customize", style = MaterialType.labelLarge, color = ink)
    }
}

private const val SECONDARY_INK = 0.66f
