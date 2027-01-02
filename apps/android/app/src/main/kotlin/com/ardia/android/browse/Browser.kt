package com.ardia.android.browse

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.util.Log
import com.ardia.android.account.VentusAccount
import com.ardia.android.core.CoreStore
import com.ardia.android.filtering.AndroidBlocking
import com.ardia.android.media.NowPlaying
import com.ardia.android.media.carryEngineMediaSettings
import com.ardia.android.media.mediaSettingsOf
import com.ardia.android.reading.AiInvite
import com.ardia.android.reading.Reading
import com.ardia.android.ui.SettingsNav
import com.ardia.android.ui.SettingsPane
import com.ardia.android.ui.StartPreferencesStore
import com.ardia.android.telemetry.Counted
import com.ardia.android.telemetry.CountedOutcomes
import com.ardia.android.telemetry.NativeTelemetry
import com.ardia.browser.DevelopmentWebViewEngine
import com.ardia.browser.FullscreenVideo
import com.ardia.browser.Page
import com.ardia.browser.PageEvent
import com.ardia.browser.PageMediaPublisher
import com.ardia.browser.PageMediaSettings
import com.ardia.browser.PageMediaSettingsStore
import com.ardia.browser.PageSetup
import com.ardia.browser.PopupRequest
import com.ardia.browser.PressTarget
import com.ardia.browser.VisitKind
import com.ardia.browser.WebsiteDataKind
import com.ardia.mobile.AutoArchiveInterval
import com.ardia.mobile.CoreException
import com.ardia.mobile.InputKind
import com.ardia.mobile.NavigationCommit
import com.ardia.mobile.OpenRequest
import com.ardia.mobile.SettingKey
import com.ardia.mobile.Tab
import com.ardia.mobile.TabAction
import com.ardia.mobile.TabOrigin
import com.ardia.mobile.TabPatch
import com.ardia.mobile.TabsSnapshot
import com.ardia.mobile.Transition
import com.ardia.mobile.UrlSource
import com.ardia.mobile.validateExternalUrl
import com.ardia.phone.NativePictureInPicture
import java.lang.ref.WeakReference
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

enum class Surface { Start, Browsing, Deck }

enum class SearchOrigin { Start, Page, Deck }

fun Surface.searchOrigin(): SearchOrigin = when (this) {
    Surface.Deck -> SearchOrigin.Deck
    Surface.Start -> SearchOrigin.Start
    Surface.Browsing -> SearchOrigin.Page
}

data class SearchSession(val origin: SearchOrigin, val text: String, val editsTabId: String?, val serial: Long)

enum class LibrarySection { History, Bookmarks, ReadingList, Downloads, Devices }

data class LinkMenu(val tabId: String, val target: PressTarget, val isPrivate: Boolean = false, val inPeek: Boolean = false)

class Browser(
    private val context: Context,
    val store: CoreStore,
    val engine: DevelopmentWebViewEngine,
    val downloads: DownloadCenter,
    val pictures: TabPictures,
    val blocking: AndroidBlocking,
    private val scope: CoroutineScope,
) {
    private val surfaceState = MutableStateFlow(Surface.Start)
    val surface: StateFlow<Surface> = surfaceState.asStateFlow()

    private val incognitoGate = IncognitoGate({ engine.separatesPrivatePages }, { notice(IncognitoGate.NEEDS_WEBVIEW) })
    val incognito: StateFlow<Boolean> = incognitoGate.shown

    private val searchState = MutableStateFlow<SearchSession?>(null)
    val search: StateFlow<SearchSession?> = searchState.asStateFlow()

    private val libraryState = MutableStateFlow<LibrarySection?>(null)
    val library: StateFlow<LibrarySection?> = libraryState.asStateFlow()

    private val archiveState = MutableStateFlow(false)
    val archiveOpen: StateFlow<Boolean> = archiveState.asStateFlow()

    private val settingsState = MutableStateFlow(false)
    val settingsOpen: StateFlow<Boolean> = settingsState.asStateFlow()

    private val pageMenuState = MutableStateFlow(false)
    val pageMenuOpen: StateFlow<Boolean> = pageMenuState.asStateFlow()

    private val findState = MutableStateFlow(false)
    val finding: StateFlow<Boolean> = findState.asStateFlow()

    private val linkMenuState = MutableStateFlow<LinkMenu?>(null)
    val linkMenu: StateFlow<LinkMenu?> = linkMenuState.asStateFlow()

    private val shownPageState = MutableStateFlow<Page?>(null)
    val shownPage: StateFlow<Page?> = shownPageState.asStateFlow()

    private val peekState = MutableStateFlow<Peek?>(null)
    val peek: StateFlow<Peek?> = peekState.asStateFlow()

    internal var startShowsOwnScreen = false

    val hasSomethingOpen: Boolean
        get() = searchState.value != null || settingsState.value || libraryState.value != null || archiveState.value ||
            pageMenuState.value || linkMenuState.value != null || findState.value || peekState.value != null || startShowsOwnScreen

    private val noticeFlow = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val notices = noticeFlow.asSharedFlow()

    private val externalFlow = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val externalLinks = externalFlow.asSharedFlow()

    val reading: Reading = Reading.live(context, engine, scope, { store.text(SettingKey.SEARCH_ENGINE) == "duckduckgo" }) { url, isPrivate -> openTab(url, TabOrigin.LINK, isPrivate) }

    init {
        blocking.attach(engine)
    }

    val nowPlaying: NowPlaying = NowPlaying(engine, scope, ::showTab)


    val account: VentusAccount = VentusAccount(context, store, scope)

    private val barCollapsedState = MutableStateFlow(false)
    val barCollapsed: StateFlow<Boolean> = barCollapsedState.asStateFlow()

    fun noteBarCollapsed(collapsed: Boolean) {
        barCollapsedState.value = collapsed
    }

    val sitePermissions: SitePermissions = SitePermissions.live(
        context,
        forget = { origin, revoked -> engine.forgetGrants(origin, revoked) },
        counted = { NativeTelemetry.count(Counted.SitePermissionsRevoked) },
    ).also { engine.rememberedPermissions = it }

    val snapshot: StateFlow<TabsSnapshot> get() = store.snapshot

    val selectedTab: StateFlow<Tab?> = store.snapshot
        .map { it.selected() }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, store.snapshot.value.selected())

    private val watches = HashMap<String, Job>()
    private val navigations = HashMap<String, Long>()
    private val committed = HashMap<String, String>()
    private val patched = HashMap<String, TabPatch>()
    private val warming = HashSet<String>()
    private var searchSerial = 0L
    private var openedFromApp: String? = null

    @Volatile
    private var summaryCountWindow: Long? = null

    @Volatile
    private var researchCountWindow: Long? = null

    init {
        reading.report = ::countReading
        reading.openAiSettings = ::openAiSettings
        // The search goes on in the mode its page was made in, so an Incognito one never ends up in a regular tab.
        reading.editSearch = { if (setIncognito(it.isPrivate)) openSearch(surfaceState.value.searchOrigin(), it.query) }
        reading.searchInstead = { if (setIncognito(it.isPrivate)) go(store.omnibox.resolve(it.query), TabOrigin.SEARCH) }
    }

    private fun countReading(name: String, fields: Map<String, Any?>) {
        val isPrivate = fields["isPrivate"] != false
        val outcome = fields["outcome"] as? String ?: ""
        val fellBack = fields["chatGPTFellBack"] == true
        val missing = CountedOutcomes.geminiNanoMissing(fields["geminiNanoMissing"] as? String)
        when (name) {
            "page.summaryOpened" -> {
                val opened = if (isPrivate) null else NativeTelemetry.window()
                summaryCountWindow = opened
                NativeTelemetry.countIn(Counted.PageSummariesFromMenu, opened)
            }
            "page.summarySettled" -> {
                if (isPrivate) return
                val counted = CountedOutcomes.pageSummarySettled(outcome, fellBack)
                if (counted.isEmpty()) return
                (counted + listOfNotNull(missing)).forEach { NativeTelemetry.countIn(it, summaryCountWindow) }
            }
            "browseForMe.opened" -> {
                val opened = if (isPrivate) null else NativeTelemetry.window()
                researchCountWindow = opened
                NativeTelemetry.countIn(Counted.BrowseForMeOpened, opened)
            }
            "browseForMe.settled" -> {
                if (isPrivate) return
                val counted = CountedOutcomes.browseForMeSettled(outcome, fellBack)
                if (counted.isEmpty()) return
                (counted + listOfNotNull(missing)).forEach { NativeTelemetry.countIn(it, researchCountWindow) }
            }
            "talkToMe.count" -> {
                val count = fields["count"] as? String ?: return
                val aboutAnswer = count != "voice_downloads" && count != "download_failed"
                if (aboutAnswer && reading.research.value?.isPrivate != false) return
                CountedOutcomes.talkToMe(count)?.let { NativeTelemetry.countIn(it, NativeTelemetry.window()) }
            }
        }
    }

    private var hostActivity: WeakReference<Activity>? = null

    fun attachActivity(activity: Activity) {
        hostActivity = WeakReference(activity)
        engine.attach(activity)
    }

    fun detachActivity(activity: Activity) {
        if (hostActivity?.get() === activity) hostActivity = null
        engine.detach(activity)
        NativePictureInPicture.detached(activity)
    }

    fun setMediaSettings(next: PageMediaSettings) {
        engine.setMediaSettings(next)
        NativePictureInPicture.settingsChanged()
    }

    fun pictureInPictureSupported(context: Context): Boolean = NativePictureInPicture.supported(context)

    fun requestPictureInPicture(pageId: String): Boolean = NativePictureInPicture.command(pageId, "pictureInPicture") == true

    fun leavePictureInPicture(pageId: String): Boolean = NativePictureInPicture.command(pageId, "leavePictureInPicture") == true

    private fun handlePictureInPictureEvent(payload: Map<String, Any?>) {
        if (payload["name"] == PageMediaPublisher.EVENT) {
            nowPlaying.take(payload)
            return
        }
        if (payload["name"] != PageMediaPublisher.WEB_VIDEO_EVENT) return
        val outcome = payload["outcome"] as? String ?: return
        val isPrivate = payload["isPrivate"] != false
        CountedOutcomes.pictureInPictureOutcome(outcome)?.let { NativeTelemetry.countPublic(it, isPrivate) }
    }

    private fun handleVideoAssistantUsage(pageId: String, action: String) {
        val isPrivate = tab(pageId)?.isPrivate != false
        CountedOutcomes.videoAssistant(action)?.let { NativeTelemetry.countPublic(it, isPrivate) }
    }

    /** The page of the installed website that was used last. It stays loaded like the one of the browser itself. */
    var webAppPageId: String? = null

    /** The browser's own window is in front again, after the one of an installed website was. */
    fun cameBack() = engine.show(peekState.value?.id ?: shownPageState.value?.id.takeIf { surfaceState.value == Surface.Browsing })

    /** [opensAnew] is false when Android brings back what it had closed behind another app. */
    fun start(opensAnew: Boolean = true) {
        blocking.startPreparing()
        NativePictureInPicture.bind({ engine }, { hostActivity?.get() }, ::handlePictureInPictureEvent, ::handleVideoAssistantUsage)
        engine.shownPage.visible = { setOfNotNull(shownPageState.value?.id, peekState.value?.id, webAppPageId) }
        engine.onPrivateBrowsingEnded = {
            blocking.endPrivateBrowsing()
            clearPrivateSession()
            scope.launch { store.apply(TabAction.CloseAllPrivate) }
        }
        engine.onPageMedia = { payload -> nowPlaying.take(NativePictureInPicture.media(payload)) }
        carryEngineMediaSettings(store, PageMediaSettingsStore(context).current)
        scope.launch { store.settingValues.map(::mediaSettingsOf).distinctUntilChanged().collect(::setMediaSettings) }
        scope.launch {
            combine(store.snapshot, surfaceState) { snapshot, surface -> snapshot to surface }.collect { (snapshot, surface) ->
                val peek = peekState.value ?: return@collect
                val ids = buildSet { snapshot.open.forEach { add(it.id) }; snapshot.privates.forEach { add(it.id) } }
                if (!LinkPeek.keepsOpen(peek.sourceTabId, snapshot.selectedId, ids, surface == Surface.Browsing)) endPeek(lingers = false)
            }
        }
        val selected = store.snapshot.value.selected()
        if (selected != null && !(opensAnew && startPreferences.launch)) {
            showTab(selected.id)
        } else {
            surfaceState.value = Surface.Start
        }
    }

    fun runAutoArchive() {
        val interval = archiveInterval()
        if (interval == AutoArchiveInterval.NEVER) return
        store.apply(TabAction.RunAutoArchive(interval, tabsInUse()))?.endedPageIds?.forEach(::forgetPage)
    }

    fun tabsInUse(): List<String> = (nowPlaying.shelf.value.filterValues { it.playing }.keys + engine.inUse.ids).toList()

    fun archiveInterval(): AutoArchiveInterval = when (store.text(SettingKey.AUTO_ARCHIVE_INTERVAL)) {
        "oneHour" -> AutoArchiveInterval.ONE_HOUR
        "fourHours" -> AutoArchiveInterval.FOUR_HOURS
        "twelveHours" -> AutoArchiveInterval.TWELVE_HOURS
        "day" -> AutoArchiveInterval.DAY
        "threeDays" -> AutoArchiveInterval.THREE_DAYS
        "week" -> AutoArchiveInterval.WEEK
        else -> AutoArchiveInterval.NEVER
    }

    fun visibleTabs(privately: Boolean = incognito.value): List<Tab> {
        val snapshot = store.snapshot.value
        return snapshot.visibleTabs(privately) { store.deckOrderFor(snapshot) }
    }

    fun tab(id: String?): Tab? = id?.let { wanted -> store.snapshot.value.let { s -> s.open.firstOrNull { it.id == wanted } ?: s.privates.firstOrNull { it.id == wanted } } }

    fun pageOf(id: String): Page? = engine.existing(id)

    private suspend fun livePage(tab: Tab): Page? {
        engine.existing(tab.id)?.let { page ->
            watch(page)
            return page
        }
        val setup = restoredSetup(tab, store.tabs::loadState, ::tab) ?: return null
        engine.existing(tab.id)?.let { page ->
            watch(page)
            return page
        }
        val page = engine.open(tab.id, setup)
        watch(page)
        return page
    }

    fun showTab(id: String) {
        frozenSwipeState.value = null
        showTabKeepingLine(id)
    }

    private fun showTabKeepingLine(id: String) {
        val tab = tab(id) ?: return
        if (!incognitoGate.show(tab.isPrivate)) {
            closeIncognito()
            showStart()
            return
        }
        peekState.value?.let { if (!LinkPeek.keepsOpenOnShow(it.sourceTabId, id)) endPeek(lingers = false) }
        if (store.snapshot.value.selectedId != id) store.apply(TabAction.Select(id))
        closeTransient()
        surfaceState.value = Surface.Browsing
        val live = engine.existing(id)
        if (live != null) {
            watch(live)
            present(live)
            return
        }
        shownPageState.value = null
        scope.launch {
            val page = livePage(tab) ?: return@launch
            if (store.snapshot.value.selectedId == id && surfaceState.value == Surface.Browsing) present(page)
        }
    }

    private fun present(page: Page) {
        shownPageState.value = page
        engine.show(page.id)
    }

    /** Takes the picture of the page that its card shows, ahead of [showDeck]. [bare] when nothing but the bar lies over the page. */
    fun picturePage(bare: Boolean = false) {
        shownPageState.value?.let { capture(it, if (bare) pageClearUntil() else null) }
    }

    fun showDeck(pictured: Boolean = false) {
        endPeek(lingers = false)
        val page = shownPageState.value
        if (page == null || pictured) return enterDeck(page)
        val clearUntil = pageClearUntil()
        val before = pictures.revision.value
        capture(page, clearUntil)
        if (clearUntil == null) return enterDeck(page)
        // The picture is there within a frame or two. Without it, the page would turn into an old one or an empty card.
        scope.launch {
            withTimeoutOrNull(PICTURE_WAIT_MS) { pictures.revision.first { it != before } }
            if (surfaceState.value == Surface.Browsing && shownPageState.value === page) enterDeck(page)
        }
    }

    private fun enterDeck(page: Page?) {
        closeTransient()
        searchState.value = null
        frozenSwipeState.value = null
        expandGroupOf(store.snapshot.value.selectedId)
        surfaceState.value = Surface.Deck
        engine.show(null)
        if (page != null) scope.launch {
            // Packing up the page takes a moment on the main thread, which the way to the deck needs first.
            delay(DECK_ENTRANCE_MS)
            if (engine.existing(page.id) === page) saveState(page)
        }
    }

    private val spacesRequested = MutableStateFlow(false)
    val syncedSpacesRequested = spacesRequested.asStateFlow()

    fun showSyncedSpaces() {
        cancelSearch()
        setIncognito(false)
        showStart()
        spacesRequested.value = true
    }

    fun consumeSpacesRequest() {
        spacesRequested.value = false
    }

    private val startPreferences get() = StartPreferencesStore.of(context).current.value

    /** What the home screen covers when it opened by itself, so that going back leads there. */
    private var behindHome: Surface? = null

    /** The home screen instead of a search over the page, for whoever chose that in Settings. */
    private fun goHome() {
        val behind = surfaceState.value
        if (behind == Surface.Start) return
        val page = shownPageState.value
        if (page != null) capture(page, pageClearUntil())
        searchState.value = null
        showStart()
        behindHome = behind
        if (page != null) scope.launch { saveState(page) }
    }

    /** Someone tapped the icon of Ventus. What is open over the page stays, and so does a video that fills the screen. */
    fun openedByIcon() {
        if (startPreferences.launch && !hasSomethingOpen && reading.research.value == null && shownPageState.value?.fullscreen?.value == null) goHome()
    }

    fun showStart() {
        behindHome = null
        endPeek(lingers = false)
        closeTransient()
        surfaceState.value = Surface.Start
        shownPageState.value = null
        engine.show(null)
    }

    fun setIncognito(on: Boolean): Boolean = incognitoGate.show(on)

    fun toggleDeckIncognito() {
        setIncognito(!incognito.value)
    }

    private fun closeTransient() {
        pageMenuState.value = false
        if (findState.value) endFind()
        linkMenuState.value = null
    }

    fun openSearch(origin: SearchOrigin, text: String = "", editsTabId: String? = null) {
        searchSerial += 1
        pageMenuState.value = false
        closePeek()
        searchState.value = SearchSession(origin, text, editsTabId, searchSerial)
    }

    /** On the home screen itself, a new tab always starts with typing. */
    fun newTab() = if (startPreferences.newTabs && surfaceState.value != Surface.Start) goHome() else startTyping()

    fun startTyping() = openSearch(surfaceState.value.searchOrigin())

    fun newTabLike(tab: Tab) = if (tab.isPrivate) newIncognitoTab() else newRegularTab()

    fun newIncognitoTab() {
        if (setIncognito(true)) newTab()
    }

    fun newRegularTab() {
        setIncognito(false)
        newTab()
    }

    fun editAddress() {
        val tab = selectedTab.value ?: return
        openSearch(SearchOrigin.Page, tab.url, tab.id)
    }

    fun browseForMe(query: String) {
        val privately = incognito.value
        searchState.value = null
        reading.browseForMe(query, privately)
    }

    fun cancelSearch() {
        searchState.value = null
    }

    fun submit(text: String): Boolean {
        val typed = text.trim()
        if (typed.isEmpty()) return false
        val kind = store.omnibox.classify(typed)
        val url = store.omnibox.resolve(typed)
        val origin = if (kind is InputKind.Url) TabOrigin.TYPED else TabOrigin.SEARCH
        go(url, origin)
        return true
    }

    fun go(url: String, origin: TabOrigin = TabOrigin.TYPED) {
        if (origin == TabOrigin.SEARCH) NativeTelemetry.countPublic(Counted.Searches, incognito.value)
        reading.closeResearch()
        val session = searchState.value
        val edits = session?.editsTabId?.let(::tab)
        searchState.value = null
        if (edits != null && edits.isPrivate == incognito.value) {
            val page = engine.existing(edits.id)
            if (page != null) {
                page.load(url)
                showTab(edits.id)
                return
            }
        }
        openTab(url, origin, incognito.value)
    }

    fun switchToTab(id: String) {
        reading.closeResearch()
        searchState.value = null
        showTab(id)
    }

    fun openTab(
        url: String,
        origin: TabOrigin,
        isPrivate: Boolean,
        select: Boolean = true,
        after: String? = store.snapshot.value.selectedId,
        spaceId: String? = null,
        title: String? = null,
        savedState: ByteArray? = null,
    ): String? {
        if (!incognitoGate.admits(isPrivate)) return null
        val insertAfter = if (!isPrivate && tab(after)?.isPrivate == true) null else after
        val request = OpenRequest(
            url = url,
            title = title,
            origin = origin,
            isPrivate = isPrivate,
            after = insertAfter,
            selecting = select,
            spaceId = spaceId.takeUnless { isPrivate },
            received = null,
            pinnedKey = null,
        )
        val change = store.apply(TabAction.Open(request)) ?: return null
        val opened = change.opened ?: return null
        NativeTelemetry.countPublic(Counted.TabsOpened, opened.isPrivate)
        val kind = if (origin == TabOrigin.LINK) VisitKind.Link else VisitKind.Typed
        val setup = if (savedState == null) {
            PageSetup.fresh(url, kind, isPrivate = opened.isPrivate)
        } else {
            PageSetup(url = url, title = title.orEmpty(), isPrivate = opened.isPrivate, savedState = savedState, firstVisit = kind)
        }
        val page = engine.open(opened.id, setup, primed = !select)
        watch(page)
        if (savedState != null) recordCarriedVisit(opened.id, page, url, title.orEmpty(), transitionOf(kind))
        if (select) showTab(opened.id)
        return opened.id
    }

    fun openFromApp(url: String) {
        openedFromApp = openTab(url, TabOrigin.SHARE, isPrivate = false)
    }

    fun layoutChanged() {
        frozenSwipeState.value = null
    }

    fun closeTab(id: String, next: String? = null) {
        if (peekState.value?.sourceTabId == id) endPeek(lingers = false)
        val wasSelected = store.snapshot.value.selectedId == id
        val tab = tab(id)
        if (wasSelected && next != null) store.apply(TabAction.Select(next))
        store.apply(TabAction.Close(id))
        forgetPage(id)
        pictures.forget(id)
        if (!wasSelected) return
        val next = store.snapshot.value.selected()?.takeIf { it.isPrivate == tab?.isPrivate }
        if (surfaceState.value == Surface.Browsing) {
            if (next != null) showTab(next.id) else showDeck()
        }
    }

    fun closeAll() {
        if (incognito.value) return closeIncognito()
        // The store closes private tabs too, and knows which space's regular tabs ended.
        val privateTabs = store.snapshot.value.privates
        val change = store.apply(TabAction.CloseAll) ?: return
        val hasPrivatePage = privateTabs.any { engine.existing(it.id) != null }
        change.endedPageIds.forEach { forgetPage(it); pictures.forget(it) }
        // Closing the last live private page already triggers onPrivateBrowsingEnded.
        if (privateTabs.isNotEmpty() && !hasPrivatePage) clearPrivateSession()
    }

    private fun clearPrivateSession() {
        clearPrivateSessionState(downloads.prompts, NightShadeController.of(store))
        com.ardia.android.ui.FaviconCache.privateBrowsingEnded()
        downloads.privateEnds.value += 1
        DownloadService.forgetPrivate(context)
        reading.privateBrowsingEnded()
    }

    fun closeIncognito() {
        val ids = store.snapshot.value.privates.map { it.id }
        store.apply(TabAction.CloseAllPrivate)
        ids.forEach { forgetPage(it); pictures.forget(it) }
        clearPrivateSession()
        setIncognito(false)
        if (surfaceState.value == Surface.Browsing) showDeck()
    }

    fun reopenLastClosed() {
        val change = store.apply(TabAction.ReopenLastClosed) ?: return
        val id = change.reopenedIds.lastOrNull() ?: change.selectedId ?: return
        showTab(id)
    }

    fun restoreArchived(id: String) {
        scope.launch { ArchiveRestore(store, archiveState, ::showTab).restore(id) }
    }

    fun deleteArchived(ids: List<String>) {
        store.apply(TabAction.DeleteArchived(ids))
    }

    fun clearArchive() {
        store.apply(TabAction.ClearArchive)
    }

    fun archive(ids: List<String>) {
        store.apply(TabAction.Archive(ids, true))
        ids.forEach(::forgetPage)
    }

    fun moveTab(id: String, before: String?) {
        store.apply(TabAction.Move(id, before))
    }

    private val frozenSwipeState = MutableStateFlow<List<String>?>(null)
    val frozenSwipe = frozenSwipeState.asStateFlow()

    fun swipeLine(privately: Boolean): List<Tab> =
        SwipeLine.frozen(visibleTabs(privately), frozenSwipeState.value) { it.id }

    fun warmTab(id: String) {
        if (engine.existing(id)?.state?.value?.isLive == true || !warming.add(id)) return
        val tab = tab(id) ?: run {
            warming.remove(id)
            return
        }
        if (tab.isPrivate && !engine.separatesPrivatePages) {
            warming.remove(id)
            return
        }
        scope.launch {
            try {
                val setup = restoredSetup(tab, store.tabs::loadState, ::tab) ?: return@launch
                val page = engine.open(tab.id, setup, primed = true)
                watch(page)
            } finally {
                warming.remove(id)
            }
        }
    }

    fun step(delta: Int) {
        val current = selectedTab.value ?: return
        val line = swipeLine(current.isPrivate)
        val index = line.indexOfFirst { it.id == current.id }
        if (index < 0) return
        val next = line.getOrNull(index + delta) ?: return
        val previous = shownPageState.value
        previous?.let(::capture)
        frozenSwipeState.value = line.map { it.id }
        showTabKeepingLine(next.id)
        if (previous != null) scope.launch { saveState(previous) }
    }

    fun neighbour(delta: Int): Tab? {
        val current = selectedTab.value ?: return null
        val line = swipeLine(current.isPrivate)
        val index = line.indexOfFirst { it.id == current.id }
        return if (index < 0) null else line.getOrNull(index + delta)
    }

    fun back(openDeckTab: (Tab) -> Unit = { showTab(it.id) }): Boolean {
        if (NativePictureInPicture.isFullscreenShowing) {
            val active = shownPageState.value?.fullscreen?.value ?: peekState.value?.page?.fullscreen?.value
            if (active != null) active.exit() else NativePictureInPicture.hideFullscreen("back")
            return true
        }
        if (reading.back()) return true
        if (findState.value) {
            endFind()
            return true
        }
        if (linkMenuState.value != null) {
            linkMenuState.value = null
            return true
        }
        if (peekState.value != null) {
            closePeek()
            return true
        }
        if (pageMenuState.value) {
            pageMenuState.value = false
            return true
        }
        if (settingsState.value) {
            settingsState.value = false
            return true
        }
        if (libraryState.value != null) {
            libraryState.value = null
            return true
        }
        if (archiveState.value) {
            archiveState.value = false
            return true
        }
        if (searchState.value != null) {
            searchState.value = null
            return true
        }
        return when (surfaceState.value) {
            Surface.Deck -> {
                val selected = selectedTab.value
                if (selected != null && selected.isPrivate == incognito.value) openDeckTab(selected) else showStart()
                true
            }
            Surface.Browsing -> {
                val page = shownPageState.value
                val tab = selectedTab.value
                when {
                    page?.state?.value?.canGoBack == true -> page.goBack()
                    tab != null && tab.id == openedFromApp -> {
                        openedFromApp = null
                        closeTab(tab.id)
                        return false
                    }
                    tab != null && reading.returnFrom(tab.id) -> closeTab(tab.id)
                    else -> showDeck()
                }
                true
            }
            Surface.Start -> {
                val behind = behindHome
                val selected = selectedTab.value
                if (behind == Surface.Browsing && selected != null) showTab(selected.id) else if (behind != null && visibleTabs().isNotEmpty()) showDeck() else return false
                true
            }
        }
    }

    fun openPageMenu() {
        pageMenuState.value = true
    }

    fun closePageMenu() {
        pageMenuState.value = false
    }

    fun startFind() {
        NativeTelemetry.countPublic(Counted.FindOpenedBar, selectedTab.value?.isPrivate != false)
        pageMenuState.value = false
        findState.value = true
    }

    fun endFind() {
        shownPageState.value?.endFind()
        findState.value = false
    }

    fun dismissLinkMenu() {
        linkMenuState.value = null
    }

    fun openLibrary(section: LibrarySection) {
        if (libraryState.value == null) NativeTelemetry.countPublic(Counted.LibraryOpened, incognito.value)
        pageMenuState.value = false
        libraryState.value = section
    }

    fun closeLibrary() {
        libraryState.value = null
    }

    fun openArchive() {
        archiveState.value = true
    }

    fun closeArchive() {
        archiveState.value = false
    }

    fun openSettings() {
        reading.closeResearch()
        pageMenuState.value = false
        settingsState.value = true
    }

    fun openAiSettings() {
        SettingsNav.request(SettingsPane.Ai)
        openSettings()
    }

    fun closeSettings() {
        AiInvite.forget()
        settingsState.value = false
    }

    /** Closes Settings, and goes on with what waited while AI was set up there. */
    fun leaveSettings() {
        settingsState.value = false
        AiInvite.goOn()
    }

    fun notice(text: String) {
        noticeFlow.tryEmit(text)
    }

    /** [done] hears whether it worked. */
    fun setBookmarked(url: String, title: String, favicon: String?, on: Boolean, done: (Boolean) -> Unit) {
        scope.launch {
            done(runCatching { if (on) account.addBookmark(url, title.ifBlank { url }, favicon) else account.removeBookmarkOf(url) }.isSuccess)
        }
    }

    fun installWebApp(app: WebApp) {
        scope.launch { if (!WebApps.install(context, app)) notice("Couldn’t install ${app.name}") }
    }

    fun removeBookmark(id: String) {
        scope.launch {
            val removed = runCatching { account.removeBookmark(id) }.isSuccess
            notice(if (removed) "Bookmark removed" else "Couldn’t remove the bookmark")
        }
    }

    suspend fun clearBrowsingData(fromMs: Long?, history: Boolean, cookies: Boolean, cache: Boolean, onlyHere: Boolean = false): Boolean {
        if (history) WebAppOffers.forget(context)
        if (history && !onlyHere) account.forgetRange(fromMs ?: 0, System.currentTimeMillis() + 1)
        val historyGone = !history || runCatching {
            if (fromMs == null) store.history.clear() else store.history.deleteRange(fromMs, System.currentTimeMillis())
        }.isSuccess
        val kinds = buildSet {
            if (cookies) add(WebsiteDataKind.CookiesAndSiteData)
            if (cache) add(WebsiteDataKind.Cache)
        }
        val siteDataGone = kinds.isEmpty() || runCatching { engine.clearWebsiteData(kinds) }.isSuccess
        val iconsGone = !cache || com.ardia.android.ui.FaviconCache.clear()
        return historyGone && siteDataGone && iconsGone
    }

    private val exitClear = ExitClear(
        enabled = { store.flag(SettingKey.CLEAR_DATA_ON_EXIT) },
        pending = { store.flag(SettingKey.CLEAR_DATA_ON_EXIT_PENDING) },
        mark = { store.setFlag(SettingKey.CLEAR_DATA_ON_EXIT_PENDING, it) },
        clear = ::forgetEverything,
    )

    fun becameActive() = exitClear.becameActive()

    fun setClearsDataOnExit(on: Boolean) {
        store.setFlag(SettingKey.CLEAR_DATA_ON_EXIT, on)
        exitClear.changed(store.flag(SettingKey.CLEAR_DATA_ON_EXIT))
    }

    suspend fun clearLeftFromLastSession() {
        DownloadService.forgetPrivate(context)
        exitClear.launched()
    }

    suspend fun clearOnLeaving() {
        if (store.flag(SettingKey.CLEAR_DATA_ON_EXIT)) NativeTelemetry.count(Counted.DataClearedOnLeaving)
        exitClear.left()
    }

    private suspend fun forgetEverything(): Boolean {
        endPeek(lingers = false)
        reading.closeResearch()
        reading.closeReader()
        reading.closeSummary()
        val ids = (store.snapshot.value.open + store.snapshot.value.privates).map { it.id }
        val tabsGone = store.apply(TabAction.ForgetAll) != null
        ids.forEach { forgetPage(it); pictures.forget(it) }
        surfaceState.value = Surface.Start
        searchState.value = null
        libraryState.value = null
        settingsState.value = false
        archiveState.value = false
        val picturesGone = pictures.clear()
        val dataGone = clearBrowsingData(null, history = true, cookies = true, cache = true, onlyHere = true)
        return tabsGone && picturesGone && dataGone
    }

    fun persistShown() {
        shownPageState.value?.let(::saveState)
    }

    private fun saveState(page: Page) {
        if (page.isPrivate) return
        val bytes = page.saveState() ?: return
        val id = page.id
        scope.launch { runCatching { store.tabs.saveState(id, bytes) } }
    }

    /** How far down the window nothing lies over the page, or null when something may. Told by the screen that shows the page. */
    internal var pageClearUntil: () -> Int? = { null }

    private fun capture(page: Page, clearUntil: Int? = null) {
        val id = page.id
        scope.launch {
            val started = pictures.imageGeneration
            val width = TabPictures.captureWidth(page.view.value)
            val shot = runCatching { page.snapshot(width, true, clearUntil) }.getOrNull() ?: return@launch
            val file = pictures.save(id, shot.bitmap, started) ?: return@launch
            if (tab(id)?.snapshotFile != file) patch(id, TabPatch(url = null, title = null, faviconUrl = null, themeColor = null, snapshotFile = file, pinnedKey = null))
        }
    }

    internal fun forgetPage(id: String) {
        reading.pageClosed(id)
        nowPlaying.forget(id)
        engine.existing(id)?.let { NativePictureInPicture.endFullscreen(it.fullscreen.value, "its page closed") }
        NativePictureInPicture.forget(id)
        watches.remove(id)?.cancel()
        navigations.remove(id)
        committed.remove(id)
        patched.remove(id)
        if (shownPageState.value?.id == id) shownPageState.value = null
        engine.close(id)
    }

    private fun watch(page: Page) {
        if (watches[page.id]?.isActive == true) return
        val id = page.id
        watches[id] = scope.launch {
            launch {
                page.events.collect { event -> handle(id, page, event) }
            }
            launch { followFullscreen(id, page) }
            launch {
                var previousIcon: String? = null
                var icon: String? = null
                page.state
                    .map { Triple(it.title, it.faviconUrl, it.themeColor) }
                    .distinctUntilChanged()
                    .collect { (title, favicon, theme) ->
                        if (favicon != previousIcon) {
                            previousIcon = favicon
                            icon = storableFaviconUrl(favicon)
                            if (favicon != null && icon == null) NativeTelemetry.countPublic(Counted.FaviconsSkipped, tab(id)?.isPrivate != false)
                        }
                        describe(id, page, title, icon, theme)
                    }
            }
        }
    }

    internal suspend fun followFullscreen(id: String, page: Page) {
        var shown: FullscreenVideo? = null
        page.fullscreen.drop(1).collect { video ->
            if (video != null) {
                NativePictureInPicture.showFullscreen(hostActivity?.get(), video, id)
                shown = video
            } else {
                NativePictureInPicture.endFullscreen(shown, "the page left fullscreen")
            }
        }
    }

    private fun describe(id: String, page: Page, title: String, icon: String?, theme: Int?) {
        val url = committed[id]
        val navigation = navigations[id]
        if (url != null && navigation != null && title.isNotBlank() && page.state.value.url == url) {
            commit(id, page, navigation, url, title, Transition.OTHER)
        }
        val color = theme?.let { String.format("#%06X", it and 0xFFFFFF) }
        val last = patched[id]
        if (icon == last?.faviconUrl && color == last?.themeColor) return
        val patch = TabPatch(url = null, title = null, faviconUrl = icon, themeColor = color, snapshotFile = null, pinnedKey = null)
        if ((icon == null && color == null) || patch(id, patch)) patched[id] = patch
    }

    private fun patch(id: String, patch: TabPatch): Boolean {
        if (tab(id) == null) return false
        return store.apply(TabAction.Update(id, patch)) != null
    }

    private fun handle(id: String, page: Page, event: PageEvent) {
        when (event) {
            is PageEvent.Visited -> {
                if (event.kind == VisitKind.SameDocument && committed[id] == event.url) return
                val navigation = (navigations[id] ?: 0L) + 1
                navigations[id] = navigation
                committed[id] = event.url
                commit(id, page, navigation, event.url, event.title, transitionOf(event.kind))
            }
            is PageEvent.OpenWindow -> openPopup(page, event.popup)
            is PageEvent.Download -> downloads.ask(event.download)
            is PageEvent.LongPress -> linkMenuState.value = LinkMenu(id, event.target, page.isPrivate)
            PageEvent.CloseRequested -> closeTab(id)
            is PageEvent.PopupBlocked -> {
                closeTab(id, next = tab(event.openerId)?.id)
                if (!page.isPrivate) deleteArchived(listOf(id))
            }
            is PageEvent.ExternalAppMissing -> notice("No app can open this link")
            is PageEvent.ProcessEnded -> Log.w(TAG, "page $id process ended: ${event.outcome}")
        }
    }

    private fun commit(id: String, page: Page, navigation: Long, url: String, title: String, transition: Transition) {
        if (tab(id) == null) return
        val state = page.state.value
        val commit = NavigationCommit(
            tabId = id,
            navigationId = navigation.toULong(),
            url = url,
            title = title,
            faviconUrl = state.faviconUrl,
            transition = transition,
            canGoBack = state.canGoBack,
            canGoForward = state.canGoForward,
            committedMs = System.currentTimeMillis(),
        )
        scope.launch(commitDispatcher) {
            try {
                store.tabs.commitNavigation(commit)
            } catch (error: CoreException) {
                Log.w(TAG, "commitNavigation failed: $error")
            }
        }
    }

    private val commitDispatcher = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(1)

    private fun openPopup(opener: Page, popup: PopupRequest) {
        val url = popup.url ?: "about:blank"
        val after = LinkPeek.popupParent(opener.id, peekState.value?.takeIf { it.id == opener.id }?.sourceTabId)
        val request = OpenRequest(url, null, TabOrigin.LINK, opener.isPrivate, after, true, null, null, null)
        val change = store.apply(TabAction.Open(request)) ?: return
        val opened = change.opened ?: return
        val page = runCatching { engine.openPopup(opened.id, popup) }.getOrNull() ?: run {
            store.apply(TabAction.Close(opened.id))
            return
        }
        watch(page)
        shownPageState.value?.let(::capture)
        showTab(opened.id)
    }

    fun openLink(url: String, privately: Boolean, background: Boolean) {
        linkMenuState.value = null
        val id = openTab(url, TabOrigin.LINK, privately, select = !background)
        if (background && id != null) notice(if (privately) "Opened in a new Incognito tab" else "Opened in a new tab")
    }

    fun peekLink(menu: LinkMenu, url: String) {
        linkMenuState.value = null
        val source = tab(menu.tabId) ?: return
        if (!LinkPeek.opens(source.id, store.snapshot.value.selectedId, surfaceState.value == Surface.Browsing)) return
        val checked = runCatching { validateExternalUrl(url, UrlSource.PAGE).url }.getOrNull()
        if (checked == null) {
            notice("Couldn’t peek this link")
            return
        }
        endPeek(lingers = false)
        val id = LinkPeek.ID_PREFIX + UUID.randomUUID()
        val page = runCatching { engine.open(id, PageSetup.fresh(checked, VisitKind.Link, isPrivate = source.isPrivate)) }.getOrNull()
        if (page == null) {
            notice("Couldn’t peek this link")
            return
        }
        watchPeek(page)
        peekState.value = Peek(id, source.id, source.isPrivate, checked, page)
        engine.show(id)
    }

    fun closePeek() {
        endPeek(lingers = true)
    }

    fun openPeekAsTab() {
        val peek = peekState.value ?: return
        val state = peek.page.state.value
        val promotion = LinkPeek.promotion(peek.url, peek.sourceTabId, peek.isPrivate, state.url, state.title)
        val saved = peek.page.saveState()
        peekState.value = null
        val id = runCatching {
            openTab(promotion.url, TabOrigin.LINK, promotion.isPrivate, select = true, after = promotion.after, title = promotion.title, savedState = saved)
        }.getOrNull()
        forgetPage(peek.id)
        if (id == null) {
            notice("Couldn’t open this page in a tab")
            reshowAfterPeek(peek)
        }
    }

    private fun endPeek(lingers: Boolean) {
        val peek = peekState.value ?: return
        peekState.value = null
        watches.remove(peek.id)?.cancel()
        if (lingers) {
            scope.launch {
                delay(LinkPeek.LINGER_MILLIS)
                forgetPage(peek.id)
            }
            reshowAfterPeek(peek)
        } else {
            forgetPage(peek.id)
        }
    }

    private fun reshowAfterPeek(peek: Peek) {
        if (surfaceState.value != Surface.Browsing || store.snapshot.value.selectedId != peek.sourceTabId) return
        val page = shownPageState.value?.takeIf { it.id == peek.sourceTabId } ?: return
        if (engine.existing(page.id) == null) return
        engine.open(page.id, PageSetup(url = page.state.value.url, isPrivate = page.isPrivate))
        engine.show(page.id)
    }

    private fun watchPeek(page: Page) {
        val id = page.id
        watches.remove(id)?.cancel()
        watches[id] = scope.launch {
            launch { page.events.collect { event -> handlePeek(page, event) } }
            launch { followFullscreen(id, page) }
        }
    }

    private fun handlePeek(page: Page, event: PageEvent) {
        when (event) {
            is PageEvent.Visited, is PageEvent.PopupBlocked -> Unit
            is PageEvent.OpenWindow -> openPopup(page, event.popup)
            is PageEvent.Download -> downloads.ask(event.download)
            is PageEvent.LongPress -> linkMenuState.value = LinkMenu(page.id, event.target, page.isPrivate, inPeek = true)
            PageEvent.CloseRequested -> if (peekState.value?.id == page.id) closePeek()
            is PageEvent.ExternalAppMissing -> notice("No app can open this link")
            is PageEvent.ProcessEnded -> Log.w(TAG, "peek ${page.id} process ended: ${event.outcome}")
        }
    }

    private fun recordCarriedVisit(id: String, page: Page, url: String, title: String, transition: Transition) {
        val navigation = (navigations[id] ?: 0L) + 1
        navigations[id] = navigation
        committed[id] = url
        commit(id, page, navigation, url, title, transition)
    }

    fun openExternally(url: String) {
        externalFlow.tryEmit(url)
    }

    private fun transitionOf(kind: VisitKind): Transition = when (kind) {
        VisitKind.Typed -> Transition.TYPED
        VisitKind.Link, VisitKind.SameDocument -> Transition.LINK
        VisitKind.BackForward -> Transition.BACK_FORWARD
        VisitKind.Restored -> Transition.RESTORED
        VisitKind.Redirect -> Transition.OTHER
    }

    companion object {
        private const val TAG = "ArdiaBrowser"
    }
}

/** By then the page has become a card and the others lie beside it. */
private const val DECK_ENTRANCE_MS = 700L
private const val PICTURE_WAIT_MS = 100L
private const val LONGEST_STORED_URL_BYTES = 32 * 1024

internal fun storableFaviconUrl(url: String?): String? {
    if (url == null || url.length !in 8..LONGEST_STORED_URL_BYTES) return null
    val prefix = url.take(8)
    if (prefix.any { it.code > 127 }) return null
    if (!prefix.startsWith("http://", ignoreCase = true) && !prefix.equals("https://", ignoreCase = true)) return null
    if (url.any { it.isISOControl() || isBidiControl(it) }) return null
    return url.takeIf { it.encodeToByteArray().size <= LONGEST_STORED_URL_BYTES }
}

private fun isBidiControl(c: Char): Boolean =
    c == '\u061C' || c == '\u200E' || c == '\u200F' || c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069'

internal fun clearPrivateSessionState(prompts: PendingDownloads, shade: NightShadeController) {
    prompts.dropWhere { it.isPrivate }
    shade.privateBrowsingEnded()
}

internal suspend fun restoredSetup(tab: Tab, load: suspend (String) -> ByteArray?, current: (String) -> Tab?): PageSetup? {
    val saved = try {
        if (tab.isPrivate) null else load(tab.id)
    } catch (_: CoreException) {
        null
    }
    // Both showing and warming can suspend while a close or archive releases the page.
    val latest = current(tab.id) ?: return null
    if (latest.isPrivate != tab.isPrivate) return null
    return PageSetup(url = latest.url, title = latest.title, isPrivate = latest.isPrivate,
        savedState = saved.takeIf { latest.url == tab.url }, firstVisit = VisitKind.Restored)
}

internal fun TabsSnapshot.visibleTabs(privately: Boolean, deckOrder: () -> List<Tab>): List<Tab> =
    runCatching { deckOrder() }.getOrElse { if (privately) privates else open }.filter { it.isPrivate == privately }

fun TabsSnapshot.selected(): Tab? = selectedId?.let { id -> open.firstOrNull { it.id == id } ?: privates.firstOrNull { it.id == id } }

fun Int.toHexColor(): String = String.format("#%06X", this and 0xFFFFFF)

fun parseTone(hex: String?): Int? = hex?.let { runCatching { Color.parseColor(it) }.getOrNull() }
