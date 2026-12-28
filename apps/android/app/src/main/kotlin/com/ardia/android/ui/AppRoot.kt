package com.ardia.android.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import com.ardia.android.ArdiaRustApp
import com.ardia.android.Launch
import com.ardia.android.browse.Browser
import com.ardia.android.browse.LibrarySection
import com.ardia.android.browse.Surface
import com.ardia.android.browse.parseTone
import com.ardia.android.browse.selected
import com.ardia.android.reading.ReadingOverlays
import com.ardia.android.reading.ResultsHost
import com.ardia.android.telemetry.NativeTelemetry
import com.ardia.android.theme.ArdiaRustTheme
import com.ardia.android.theme.LocalAppDark
import com.ardia.android.theme.MaterialType
import com.ardia.android.theme.SyncedLook
import com.ardia.android.theme.ThemeChoice
import com.ardia.android.theme.appearanceOf
import com.ardia.android.theme.materialYouOn
import com.ardia.browser.PageRequest
import com.ardia.design.ArdiaLogoMark
import com.ardia.design.LocalReduceMotion
import com.ardia.mobile.SettingKey
import com.ardia.mobile.SettingValue
import com.ardia.mobile.Tab
import com.ardia.phone.HapticChoices
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Composable
fun AppRoot(app: ArdiaRustApp, tabsHold: TabsHold, chooseFiles: (PageRequest) -> Unit) {
    val launch by app.launch.collectAsState()
    when (val state = launch) {
        Launch.Opening -> ArdiaRustTheme(ThemeChoice(null, null, "system")) { Opening() }
        is Launch.Failed -> ArdiaRustTheme(ThemeChoice(null, null, "system")) { OpenFailed(state.reason, app::open) }
        is Launch.Ready -> BrowserRoot(state.browser, tabsHold, chooseFiles)
    }
}

@Composable
private fun Opening() {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
        ArdiaLogoMark(Modifier.size(96.dp))
    }
}

@Composable
private fun OpenFailed(reason: String, retry: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(scheme.surface).padding(32.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Ventus couldn’t open its data", style = MaterialType.titleLarge, color = scheme.onSurface, textAlign = TextAlign.Center)
        Text(reason, style = MaterialType.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Button(onClick = retry) { Text("Try Again") }
    }
}

@Composable
internal fun themeChoice(browser: Browser): ThemeChoice {
    val values by browser.store.settingValues.collectAsState()
    return remember(values) { appearanceOf(values) }
}

@Composable
private fun syncedLook(browser: Browser): SyncedLook? {
    val view = syncedView(syncStateOf(rememberAndroidSync())) ?: return null
    val snapshot by browser.snapshot.collectAsState()
    val space = shownProfile(view, snapshot.spaces)
    val appearance = view.look?.appearance
    return remember(space, appearance) { SyncedLook(space, appearance) }
}

@Composable
private fun BrowserRoot(browser: Browser, tabsHold: TabsHold, chooseFiles: (PageRequest) -> Unit) {
    val choice = themeChoice(browser)
    val synced = syncedLook(browser)
    val surface by browser.surface.collectAsState()
    val incognito by browser.incognito.collectAsState()
    val snapshot by browser.snapshot.collectAsState()
    val selected = snapshot.selected()
    var previousSurface by remember(browser) { mutableStateOf(surface) }
    val deckTransition = rememberDeckTransitionController()
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val statusBarPx = WindowInsets.statusBars.getTop(density).toFloat()
    val navBarPx = WindowInsets.navigationBars.getBottom(density).toFloat()
    val shownPage by browser.shownPage.collectAsState()
    val page = shownPage?.takeIf { surface != Surface.Browsing || it.id == snapshot.selectedId }
    val search by browser.search.collectAsState()
    var shownSearch by remember { mutableStateOf(search) }
    search?.let { shownSearch = it }
    val searchProgress = remember(shownSearch?.serial) { Animatable(0f) }
    val library by browser.library.collectAsState()
    val archive by browser.archiveOpen.collectAsState()
    val settingsOpen by browser.settingsOpen.collectAsState()
    val pageMenu by browser.pageMenuOpen.collectAsState()
    val linkMenu by browser.linkMenu.collectAsState()
    val peek by browser.peek.collectAsState()
    val peekRequest = peek?.page?.request?.collectAsState()?.value
    val reader by browser.reading.reader.collectAsState()
    val research by browser.reading.research.collectAsState()
    val summary by browser.reading.summary.collectAsState()
    val barCollapsed by browser.barCollapsed.collectAsState()
    val values by browser.store.settingValues.collectAsState()
    val glassOn = materialYouOn(values)
    val glassOpacity = 1f - ((values[SettingKey.GLASS_CLARITY] as? SettingValue.Number)?.v1?.toFloat() ?: 0.5f)
    LaunchedEffect(glassOn, glassOpacity) { GlassLook.follow(glassOn, glassOpacity) }
    val onboarded = (values[SettingKey.FINISHED_ONBOARDING] as? SettingValue.Bool)?.v1 ?: false
    val request = page?.request?.collectAsState()?.value
    val rootPageChrome by remember(page, AddressBarPlace.top) {
        page?.state?.map { Triple(it.tone(), it.hasBottomBar, it.trayBackground()) }?.distinctUntilChanged()
            ?: flowOf(Triple<Int?, Boolean, Int?>(null, false, null))
    }.collectAsState(initial = Triple<Int?, Boolean, Int?>(null, false, null))
    val pageTone = rootPageChrome.first ?: parseTone(selected?.themeColor)
    val fullscreen = page?.fullscreen?.collectAsState()?.value
    val privateContext = when (surface) {
        Surface.Browsing -> selected?.isPrivate == true
        else -> incognito
    }
    val snackbar = remember { SnackbarHostState() }
    val dismissedCertificates = rememberDismissedCertificates()
    var voicePrivate by rememberSaveable { mutableStateOf(false) }
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim().orEmpty()
        if (spoken.isNotEmpty()) {
            if (browser.setIncognito(voicePrivate)) browser.submit(spoken)
        }
    }
    val startVoiceSearch: () -> Unit = {
        voicePrivate = browser.incognito.value
        try {
            voiceLauncher.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                },
            )
        } catch (_: ActivityNotFoundException) {
            browser.notice("Voice search is unavailable")
        }
    }
    LaunchedEffect(browser) {
        withFrameNanos {}
        NativeTelemetry.reportFirstFrame()
    }
    LaunchedEffect(browser) { browser.notices.collect { snackbar.showSnackbar(it) } }
    val downloadPill = remember { DownloadPill() }
    ArdiaRustTheme(choice, synced, incognito = privateContext, pageTone = pageTone.takeIf { surface == Surface.Browsing }) {
        val scheme = MaterialTheme.colorScheme
        val dark = LocalAppDark.current
        val covered = settingsOpen || library != null || archive || !onboarded || Tour.isOpen
        val browsing = surface == Surface.Browsing
        val readingCovers = research != null || (browsing && page != null && (reader?.pageId == page?.id || summary?.pageId == page?.id))
        val pageCovers = browsing && (pageMenu || fullscreen != null || request != null || peek != null)
        val overlayVisible = covered || search != null || linkMenu != null || readingCovers || pageCovers
        val miniPlayer = rememberMiniPlayer(browser, overlayVisible)
        val webApp = rememberWebApp(page.takeIf { browsing })
        val finding by browser.finding.collectAsState()
        val install = rememberInstallOffer(webApp, quiet = !overlayVisible && !finding && !downloadPill.isOpen && snackbar.currentSnackbarData == null)
        val reduceMotion = LocalReduceMotion.current
        val pageUnderStatus by remember(deckTransition, surface, reduceMotion) {
            derivedStateOf {
                val activeDeck = deckTransition.active
                val deckProgress = deckTransition.currentProgress()
                when (activeDeck?.phase) {
                    DeckTransitionPhase.HoldingPage -> deckProgress < TabsHold.HELD_AT / 2f
                    DeckTransitionPhase.EnteringDeck -> deckProgress < 0.5f
                    DeckTransitionPhase.OpeningTab -> deckProgress <= 0.5f
                    DeckTransitionPhase.SettlingTab -> true
                    // The page is still there in the frame in which the deck is asked for.
                    null -> surface == Surface.Browsing || (surface == Surface.Deck && previousSurface == Surface.Browsing && !reduceMotion)
                }
            }
        }
        val startPreferences by rememberStartPreferences().current.collectAsState()
        val under = when {
            covered -> null
            research != null -> scheme.surface
            surface == Surface.Start && !privateContext && startPreferences.wallpaper != Wallpapers.NONE -> Color.Black
            pageUnderStatus -> pageTone?.let { Color(it) } ?: scheme.surface
            else -> scheme.surface
        }
        val lightIcons = under?.let { it.luminance() < 0.5f } ?: dark
        val docked = browsing && rootPageChrome.second
        val trayColor = (rootPageChrome.third ?: pageTone)?.let { Color(it) }
        val showTray = docked && !covered && !pageCovers && !readingCovers && search == null && linkMenu == null
        val readerVisible = browsing && reader != null && reader?.pageId == page?.id
        if (!readerVisible || research != null) {
            RootSystemBarInk(under, scheme.surface, lightIcons, trayColor, showTray, reduceMotion)
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(scheme.surface)
                .onSizeChanged { rootSize = it }
                .then(if (covered) Modifier.clearAndSetSemantics {} else Modifier),
        ) {
            val pageFrame = DeckRect(0f, 0f, rootSize.width.toFloat(), rootSize.height.toFloat())
            // Where the card of the open tab is about to be. The deck itself says it more exactly once it is there.
            val deckPlace = {
                val width = rootSize.width.toFloat()
                val height = rootSize.height.toFloat()
                if ((values[SettingKey.DECK_GRID] as? SettingValue.Bool)?.v1 == true) with(density) {
                    val head = with(DeckGeometry) { pageHead(statusBarPx) }
                    val g = TabGridGeometry.of(width.toDp().value, (height - head).toDp().value)
                    val tileWidth = g.columnWidth.dp.toPx()
                    val tileHeight = g.faceHeight.dp.toPx()
                    DeckPlace(DeckRect((width - tileWidth) / 2f, (height - tileHeight) / 2f, tileWidth, tileHeight), g.corner, 6f)
                } else {
                    val g = DeckGeometry.onScreen(density, width, height, statusBarPx, navBarPx)
                    DeckPlace(g.frame(0f, 1f), DeckGeometry.CORNER.value, DeckGeometry.ELEVATION)
                }
            }
            if (previousSurface == Surface.Browsing && surface == Surface.Deck && !deckTransition.isEnteringDeck && !reduceMotion && rootSize.width > 0 && rootSize.height > 0) {
                val leavingTab = selected
                if (leavingTab != null && browser.visibleTabs(incognito).any { it.id == leavingTab.id }) {
                    val place = deckPlace()
                    deckTransition.prepareEnterDeck(leavingTab, pageFrame, place.frame, place.cornerDp, place.elevationDp)
                }
            } else if (surface == Surface.Deck && previousSurface != Surface.Deck && !deckTransition.isActive) {
                // There is no page to turn into a card, so all of them fly in.
                if (reduceMotion) deckTransition.cancel() else deckTransition.prepareRise()
            } else if (surface == Surface.Start) {
                deckTransition.cancel()
            } else if (surface == Surface.Browsing && deckTransition.active != null && !deckTransition.isHandling(selected?.id)) {
                deckTransition.cancel()
            }
            SideEffect { previousSurface = surface }
            val activeTransition = deckTransition.active
            LaunchedEffect(surface) {
                if (surface != Surface.Deck || activeTransition != null || !deckTransition.flies) return@LaunchedEffect
                repeat(2) { withFrameNanos {} }
                deckTransition.rise()
                deckTransition.endRise()
            }
            LaunchedEffect(activeTransition?.serial) {
                val current = activeTransition ?: return@LaunchedEffect
                deckTransition.syncTo(current)
                when (current.phase) {
                    DeckTransitionPhase.EnteringDeck -> {
                        // The deck is laid out first, under the page, so that a large one doesn't swallow the start of the motion.
                        if (current.initialProgress == 0f) repeat(2) { withFrameNanos {} }
                        coroutineScope {
                            if (deckTransition.flies) launch { deckTransition.rise() }
                            deckTransition.progress.animateTo(1f, DeckTransitionController.EnterSpring, deckTransition.thrown)
                        }
                        deckTransition.finish(current.serial)
                    }
                    DeckTransitionPhase.OpeningTab -> {
                        coroutineScope {
                            launch { deckTransition.sink() }
                            deckTransition.progress.animateTo(0f, DeckTransitionController.OpenSpring)
                        }
                        deckTransition.markExpanded(current.serial)
                        awaitWebViewDrawn(browser.shownPage, current.tab.id)
                        deckTransition.overlayAlpha.animateTo(0f, DeckTransitionController.SettleFade)
                        deckTransition.finish(current.serial)
                    }
                    DeckTransitionPhase.HoldingPage, DeckTransitionPhase.SettlingTab -> Unit
                }
            }
            val openTabFromDeck: (Tab, DeckRect, Float, Float) -> Unit = { tab, cardFrame, cardCornerDp, cardElevationDp ->
                if (!reduceMotion && rootSize.width > 0 && rootSize.height > 0) {
                    deckTransition.startOpenTab(tab, pageFrame, cardFrame, cardCornerDp, cardElevationDp)
                }
                browser.showTab(tab.id)
            }
            val view = LocalView.current
            val scope = rememberCoroutineScope()
            // A page can be held where nothing lies over it and the keyboard is closed. A swipe back closes those instead.
            val barPull = remember { BarPull() }
            val typing = WindowInsets.ime.getBottom(density) > 0
            val holdable = browsing && page != null && selected?.id == page.id && !overlayVisible && !finding && !typing && rootSize.width > 0
            SideEffect {
                val stage = if (!holdable) null else HoldStage(
                    scope = scope,
                    density = density.density,
                    width = rootSize.width.toFloat(),
                    height = rootSize.height.toFloat(),
                    calm = reduceMotion,
                    transition = deckTransition,
                    lift = { bare ->
                        browser.picturePage(bare)
                        val place = deckPlace()
                        if (!reduceMotion && selected != null) deckTransition.holdPage(selected, pageFrame, place.frame, place.cornerDp, place.elevationDp)
                    },
                    feel = { opens ->
                        HapticChoices.constantFor(if (opens) "thresholdArm" else "thresholdDisarm", Build.VERSION.SDK_INT)?.let(view::performHapticFeedback)
                    },
                    open = { browser.showDeck(pictured = true) },
                )
                tabsHold.stage = stage
                barPull.stage = stage
            }
            // The deck stays under the home page until that has faded in.
            val home = remember { MutableTransitionState(surface == Surface.Start) }
            home.targetState = surface == Surface.Start
            var homeOverDeck by remember { mutableStateOf(false) }
            if (previousSurface != surface) homeOverDeck = surface == Surface.Start && previousSurface == Surface.Deck
            val deckUnderHome = homeOverDeck && !home.isIdle
            val holding = deckTransition.isHoldingPage
            val glass = rememberGlassSource()
            Box(Modifier.fillMaxSize().glassSource(glass, live = shownSearch != null || miniPlayer.shows || install.shows || downloadPill.shows).then(if (browsing && peek != null) Modifier.clearAndSetSemantics {} else Modifier)) {
                if (surface == Surface.Browsing) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .zIndex(if (holding) 1f else 0f)
                            .then(if (holding) Modifier.asCard(deckTransition) else Modifier)
                            .graphicsLayer { alpha = 1f - FADED * tabsHold.faded },
                    ) {
                        CompositionLocalProvider(LocalDownloadPill provides downloadPill) {
                            // Nothing but the bar lies over the page, which can then be taken from the screen.
                            val bare = holdable && !miniPlayer.shows && !install.shows && !downloadPill.shows && snackbar.currentSnackbarData == null
                            BrowsingSurface(browser, page, miniPlayer, deckTransition, tabsHold.takeIf { holdable }, barPull, trayColor, bare)
                        }
                    }
                }
                if (surface == Surface.Deck || deckTransition.keepDeckVisible || deckUnderHome) {
                    TabDeck(
                        browser = browser,
                        exiting = surface != Surface.Deck,
                        overlayVisible = overlayVisible,
                        transition = deckTransition,
                        onOpenTab = openTabFromDeck,
                    )
                }
                AnimatedVisibility(
                    visibleState = home,
                    enter = fadeIn(tween(220, easing = EmphasizedDecelerate)),
                    exit = fadeOut(tween(100, easing = EmphasizedAccelerate)),
                ) {
                    StartScreen(browser, searchProgress.asState())
                }
                ResultsHost(browser.reading)
            }
            CompositionLocalProvider(LocalGlass provides glass) { MiniPlayerHost(browser, miniPlayer, surface) }
            PeekLayer(browser, browsing)
            CompositionLocalProvider(LocalGlass provides glass) {
                shownSearch?.let { SearchSheet(browser, it, searchProgress, leaving = search == null, onGone = { shownSearch = null }, onVoiceSearch = startVoiceSearch) }
            }
            val tab = selected
            if (pageMenu && tab != null && surface == Surface.Browsing) PageMenuSheet(browser, tab, page, webApp)
            linkMenu?.let { LinkMenuSheet(browser, it) }
            if (request != null && surface == Surface.Browsing) PageRequestDialog(request, chooseFiles)
            if (request == null && surface == Surface.Browsing && !covered) page?.let { UntrustedCertificatePrompt(it, dismissedCertificates) }
            if (peekRequest != null && surface == Surface.Browsing) PageRequestDialog(peekRequest, chooseFiles)
            if (peekRequest == null && surface == Surface.Browsing && !covered) peek?.page?.let { UntrustedCertificatePrompt(it, dismissedCertificates) }
            DownloadConfirmHost(browser)
            ReadingOverlays(browser.reading, page, browsing = surface == Surface.Browsing)
            val aboveBar = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = AddressBarPlace.bottomRoom(surface) + Bar.inset * 2 + miniPlayerRoom(miniPlayer, surface, miniPlayer.shows && barCollapsed))
            CompositionLocalProvider(LocalGlass provides glass) { InstallPrompt(browser, install, aboveBar.padding(horizontal = Bar.edge)) }
            Column(aboveBar, horizontalAlignment = Alignment.CenterHorizontally) {
                CompositionLocalProvider(LocalGlass provides glass) {
                    DownloadPillHost(browser, downloadPill, quiet = fullscreen != null, hasMenu = surface == Surface.Browsing, Modifier.padding(horizontal = Bar.edge)) { browser.openLibrary(LibrarySection.Downloads) }
                }
                SnackbarHost(snackbar) { Snackbar(it) }
            }
        }
    }
    ArdiaRustTheme(choice, synced) {
        Box(Modifier.fillMaxSize()) {
            BrowserOverlay(visible = archive, onBack = browser::closeArchive) { ArchiveScreen(browser) }
            BrowserOverlay(visible = library != null, onBack = browser::closeLibrary) {
                val lastSection = remember { mutableStateOf(library) }
                library?.let { section -> SideEffect { lastSection.value = section } }
                (library ?: lastSection.value)?.let { LibraryScreen(browser, it) }
            }
            BrowserOverlay(visible = settingsOpen, onBack = browser::leaveSettings) { Box(if (Tour.isOpen) Modifier.clearAndSetSemantics {} else Modifier) { SettingsScreen(browser) } }
            TourHost(browser)
            NativeOnboarding(browser, visible = !onboarded)
            DeleteQuestionHost()
            AiInviteSheet(browser::openAiSettings)
        }
    }
}

private class DeckPlace(val frame: DeckRect, val cornerDp: Float, val elevationDp: Float)

/** How much a held page fades where nothing may move. */
private const val FADED = 0.4f

@Composable
private fun RootSystemBarInk(
    under: Color?,
    fallbackSurface: Color,
    lightIcons: Boolean,
    trayColor: Color?,
    showTray: Boolean,
    reduceMotion: Boolean,
) {
    var lastTrayColor by remember { mutableStateOf(trayColor) }
    if (showTray) lastTrayColor = trayColor
    val trayAlpha by animateFloatAsState(
        targetValue = if (showTray) 1f else 0f,
        animationSpec = when {
            reduceMotion -> tween(0)
            showTray -> tween(240, easing = Emphasized)
            else -> tween(420, easing = FastOutSlowInEasing)
        },
        label = "trayInk",
    )
    val activeTrayColor = if (showTray) trayColor else lastTrayColor
    val navigationBackground = when {
        activeTrayColor == null || trayAlpha == 0f -> under
        showTray -> activeTrayColor
        else -> lerp(under ?: fallbackSurface, activeTrayColor, trayAlpha)
    }
    SystemBarInk(lightIcons, navigationBackground?.let { it.luminance() < 0.5f } ?: lightIcons)
}

@Composable
internal fun SystemBarInk(lightIcons: Boolean, lightNavigationIcons: Boolean) {
    val view = LocalView.current
    // Android picks its own icon color when the phone unfolds, turns or switches between light and dark, so set it again.
    var applied by remember(view, LocalConfiguration.current) { mutableStateOf<Pair<Boolean, Boolean>?>(null) }
    SideEffect {
        if (applied == (lightIcons to lightNavigationIcons)) return@SideEffect
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = !lightIcons
        controller.isAppearanceLightNavigationBars = !lightNavigationIcons
        applied = lightIcons to lightNavigationIcons
    }
}
