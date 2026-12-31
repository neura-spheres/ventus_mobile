package com.ardia.android.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.ardia.android.browse.Browser
import com.ardia.android.browse.SearchOrigin
import com.ardia.android.theme.IncognitoBackdrop
import com.ardia.android.theme.LocalAppDark
import com.ardia.android.theme.LocalMaterialDesign
import com.ardia.android.theme.LocalShownTheme
import com.ardia.design.ArdiaSymbols
import com.ardia.design.LocalProfileLook
import com.ardia.design.LookRgb
import com.ardia.design.LocalReduceMotion
import com.ardia.design.ProfileLook
import com.ardia.design.Spacing
import com.ardia.mobile.SettingKey
import com.ardia.mobile.SettingValue
import com.ardia.mobile.StoredTheme
import com.ardia.mobile.TabSpaces
import com.ardia.mobile.ViewProfile
import com.ardia.mobile.spaceTheme
import kotlinx.coroutines.launch

private data class StartLeading(val glyph: ImageVector, val label: String, val onPress: () -> Unit)

@Composable
fun StartScreen(browser: Browser, searchProgress: State<Float>) {
    val incognito by browser.incognito.collectAsState()
    val snapshot by browser.snapshot.collectAsState()
    val search by browser.search.collectAsState()
    val values by browser.store.settingValues.collectAsState()
    val syncState = syncStateOf(rememberAndroidSync())
    val view = syncedView(syncState)
    val spaces = view?.profiles.orEmpty()
    val shownSpace = shownProfile(view, snapshot.spaces)
    val colorChoice = (values[SettingKey.COLOR] as? SettingValue.Text)?.v1
    val appLook = LocalProfileLook.current
    val dark = LocalAppDark.current
    val scheme = MaterialTheme.colorScheme
    val material = LocalMaterialDesign.current
    val shownTheme = LocalShownTheme.current
    val startStore = rememberStartPreferences()
    val startPreferences by startStore.current.collectAsState()
    val backdropLook = remember(startPreferences.backdropPreset) { startPreferences.backdropPreset?.let(ProfileLook::of) }
    val spaceThemes = remember(spaces, dark) { spaces.associate { space -> space.syncId to space.theme?.let { spaceTheme(it, dark) } } }
    val themeOf = { space: ViewProfile? ->
        when {
            material || incognito || backdropLook != null -> null
            colorChoice != null || space == null -> shownTheme
            else -> spaceThemes[space.syncId]
        }
    }
    val useBackdrop = !incognito && backdropLook != null
    val now = rememberNow()
    val photo = if (incognito) null else Wallpapers.photo(startPreferences.wallpaper, now.toLocalDate())
    val washed = material && !incognito && !useBackdrop
    val gradientOf = { look: ProfileLook, theme: StoredTheme? ->
        when {
            useBackdrop -> startGradient(look, dark, false)
            theme != null -> theme.backdrop.mapNotNull { LookRgb.parse(it)?.color }.let { if (it.size == 1) it + it else it }.ifEmpty { startGradient(look, dark, incognito) }
            else -> startGradient(look, dark, incognito)
        }
    }
    val reduceMotion = LocalReduceMotion.current
    val searching = search != null
    var spacesOpen by rememberSaveable { mutableStateOf(false) }
    val spacesRequested by browser.syncedSpacesRequested.collectAsState()
    val showsOwnScreen = spacesRequested || spacesOpen
    StartHomeEffect(browser, startPreferences, active = !incognito && !searching && !showsOwnScreen)
    DisposableEffect(browser, showsOwnScreen) {
        browser.startShowsOwnScreen = showsOwnScreen
        onDispose { browser.startShowsOwnScreen = false }
    }
    LaunchedEffect(spacesRequested) {
        if (spacesRequested) {
            spacesOpen = true
            browser.consumeSpacesRequest()
        }
    }
    val lookOf = { space: ViewProfile? -> backdropLook ?: space?.let { spaceLook(colorChoice, it) } ?: appLook }
    val leading = when {
        incognito || snapshot.open.any { !it.isPrivate } -> StartLeading(ArdiaSymbols.squareStack, "Tabs", browser::showDeck)
        syncState?.isEnabled == true -> StartLeading(ArdiaSymbols.laptopcomputer, "Spaces") { spacesOpen = true }
        else -> StartLeading(ArdiaSymbols.archivebox, "Archive", browser::openArchive)
    }
    val glass = rememberGlassSource()
    BoxWithConstraints(Modifier.fillMaxSize().testTag("startPage")) {
        val navigationInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val barCenter = StartLayout.barCenterFromBottom(navigationInset)
        val barTop = maxHeight - barCenter - StartLayout.control / 2
        val paged = !incognito && spaces.size > 1
        val pager = rememberPagerState(initialPage = spaces.indexOfFirst { it.syncId == shownSpace?.syncId }.coerceAtLeast(0)) { spaces.size }
        val currentSpace = if (paged) spaces.getOrNull(pager.currentPage) else shownSpace
        val stops = gradientOf(lookOf(currentSpace), themeOf(currentSpace))
        val themed = @Composable { StartBackdrop(stops, themeOf(currentSpace), if (washed) lookOf(currentSpace) else null, Modifier.fillMaxSize()) }
        if (photo != null) {
            val tomorrow = Wallpapers.photo(startPreferences.wallpaper, now.toLocalDate().plusDays(1)).takeIf { it != photo }
            WallpaperBackdrop(photo, tomorrow, Modifier.glassSource(glass), fallback = themed)
        }
        if (incognito) {
            Box(Modifier.fillMaxSize().background(IncognitoBackdrop))
        } else if (paged) {
            SpacePager(browser, spaces, shownSpace, pager, searching) { space ->
                if (photo == null) StartBackdrop(gradientOf(lookOf(space), themeOf(space)), themeOf(space), if (washed) lookOf(space) else null, Modifier.fillMaxSize()) else Box(Modifier.fillMaxSize())
            }
        } else if (photo == null) {
            themed()
        }
        val plate = when {
            photo != null -> photoPlate(GlassLook.on)
            washed -> startCard(dark)
            else -> startPlate(stops, dark, incognito)
        }
        val ink = when {
            photo != null -> Color.White
            washed -> scheme.onSurface
            else -> startInk(dark, incognito)
        }
        val obscured = searching || spacesOpen
        val shelfMax = maxHeight * SHELF_SHARE
        // A phone on its side has no room for the shelves under the clock, so they go next to it.
        val lying = maxHeight < StartLayout.lyingHeight && maxWidth > maxHeight
        CompositionLocalProvider(LocalGlass provides glass.takeIf { photo != null }) {
        Column(
            Modifier
                .fillMaxWidth()
                .height(barTop)
                .hiddenWhile(obscured)
                .graphicsLayer {
                    alpha = 1f - searchProgress.value
                    val scale = if (reduceMotion) 1f else StartLayout.CONTENT_SCALE + (1f - StartLayout.CONTENT_SCALE) * alpha
                    scaleX = scale
                    scaleY = scale
                },
        ) {
            if (incognito) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    StartMark(ink = ink, reduceMotion = reduceMotion, enabled = !obscured, onOpen = browser::newTab)
                }
            } else {
                val head = @Composable { place: Modifier ->
                    StartHead(startPreferences, now, plate, ink, onPhoto = photo != null, enabled = !obscured, onSearch = browser::newTab, modifier = place)
                }
                val shelf = @Composable { place: Modifier -> StartShelf(browser, startPreferences, shownSpace, plate, ink, place) }
                val belowStatus = Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(top = StartLayout.customizeRoom)
                if (lying) {
                    Row(Modifier.fillMaxWidth().weight(1f).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)), verticalAlignment = Alignment.CenterVertically) {
                        head(Modifier.weight(1f).fillMaxHeight().then(belowStatus))
                        shelf(Modifier.weight(1f).then(belowStatus).padding(vertical = Spacing.small))
                    }
                } else {
                    head(Modifier.fillMaxWidth().weight(1f).then(belowStatus))
                    shelf(Modifier.fillMaxWidth().heightIn(max = shelfMax).padding(bottom = Spacing.page))
                }
            }
        }
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = Spacing.page, vertical = 8.dp)
                .hiddenWhile(obscured).graphicsLayer { alpha = 1f - searchProgress.value },
            horizontalArrangement = if (incognito) Arrangement.End else Arrangement.SpaceBetween,
        ) {
            if (!incognito) {
                StartCircle(ArdiaSymbols.paintpaletteFill, "Customize Home Screen", plate, ink, enabled = !obscured) {
                    SettingsNav.request(SettingsPane.HomeScreen)
                    browser.openSettings()
                }
            }
            StartCircle(
                if (incognito) ArdiaSymbols.house else ArdiaSymbols.eyes,
                if (incognito) "Return to Regular Browsing" else "Switch to Incognito",
                plate, ink, enabled = !obscured,
            ) {
                browser.setIncognito(!incognito)
            }
        }
        if (paged) {
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = barCenter + StartLayout.control / 2 + 12.dp)
                    .hiddenWhile(obscured)
                    .graphicsLayer { alpha = 1f - searchProgress.value },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                spaces.forEachIndexed { index, _ ->
                    val active = index == pager.currentPage
                    Box(
                        Modifier
                            .size(if (active) 7.dp else 6.dp)
                            .clip(CircleShape)
                            .background(ink.copy(alpha = if (active) 0.9f else 0.32f)),
                    )
                }
            }
        }
        StartButtons(
            browser = browser,
            leading = leading,
            plate = plate,
            ink = ink,
            incognito = incognito,
            canReopen = !incognito && snapshot.canReopen,
            searching = obscured,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = barCenter - StartLayout.control / 2)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(horizontal = StartLayout.side)
                .widthIn(max = StartLayout.maxBarWidth)
                .fillMaxWidth()
                .hiddenWhile(obscured)
                .graphicsLayer { alpha = 1f - searchProgress.value },
        )
        }
        BrowserOverlay(visible = spacesOpen, onBack = { spacesOpen = false }) {
            SyncedSpacesScreen(browser) { spacesOpen = false }
        }
    }
}

@Composable
private fun SpacePager(
    browser: Browser,
    spaces: List<ViewProfile>,
    shownSpace: ViewProfile?,
    pager: PagerState,
    searching: Boolean,
    backdrop: @Composable (ViewProfile) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val shownIndex = spaces.indexOfFirst { it.syncId == shownSpace?.syncId }.coerceAtLeast(0)
    val currentSpaces by rememberUpdatedState(spaces)
    val currentShown by rememberUpdatedState(shownSpace?.syncId)
    LaunchedEffect(shownIndex, spaces.size) {
        if (!pager.isScrollInProgress && pager.currentPage != shownIndex) pager.scrollToPage(shownIndex)
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { page ->
            val space = currentSpaces.getOrNull(page) ?: return@collect
            if (space.syncId == currentShown) return@collect
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            chooseSpace(browser, currentSpaces, space.syncId)
        }
    }
    val index = pager.currentPage.coerceIn(0, spaces.lastIndex)
    fun step(by: Int): Boolean {
        val to = index + by
        if (to !in spaces.indices) return false
        scope.launch { pager.animateScrollToPage(to) }
        return true
    }
    HorizontalPager(
        state = pager,
        modifier = Modifier
            .fillMaxSize()
            .semantics {
                contentDescription = "Space ${index + 1} of ${spaces.size}"
                stateDescription = spaces.getOrNull(index)?.name.orEmpty()
                customActions = listOf(
                    CustomAccessibilityAction("Next Space") { step(1) },
                    CustomAccessibilityAction("Previous Space") { step(-1) },
                )
            },
        key = { spaces[it].syncId },
        userScrollEnabled = !searching,
        beyondViewportPageCount = 1,
    ) { page ->
        backdrop(spaces[page])
    }
}

@Composable
internal fun StartBackdrop(stops: List<Color>, theme: StoredTheme?, wash: ProfileLook?, modifier: Modifier) {
    if (wash != null) {
        ClassicDeckBackdrop(wash, LocalAppDark.current, null, modifier)
        return
    }
    if (theme != null) {
        ThemeDrawingBackdrop(theme, modifier)
        return
    }
    Box(
        modifier.drawWithCache {
            val brush = startGradientBrush(stops, size)
            onDrawBehind { drawRect(brush) }
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StartButtons(
    browser: Browser,
    leading: StartLeading,
    plate: Color,
    ink: Color,
    incognito: Boolean,
    canReopen: Boolean,
    searching: Boolean,
    modifier: Modifier,
) {
    val haptics = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier.height(StartLayout.control),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        StartCircle(leading.glyph, leading.label, plate, ink, enabled = !searching) {
            haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
            leading.onPress()
        }
        Box {
            val presses = remember { MutableInteractionSource() }
            val pressed by presses.collectIsPressedAsState()
            Box(
                Modifier
                    .pressLift { 1.04f }
                    .size(StartLayout.plusWidth, StartLayout.control)
                    .searchAnchor(SearchOrigin.Start)
                    .startPane(CircleShape, plate)
                    .combinedClickable(
                        interactionSource = presses,
                        indication = null,
                        enabled = !searching,
                        role = Role.Button,
                        onLongClickLabel = "More Options",
                        onLongClick = { menu = true },
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
                            browser.newTab()
                        },
                    )
                    .semantics { contentDescription = if (incognito) "New Incognito Tab" else "New Tab" },
                contentAlignment = Alignment.Center,
            ) {
                Symbol(ArdiaSymbols.plus, size = StartLayout.plusGlyph, tint = ink, modifier = Modifier.startPress(pressed))
            }
            ExpressiveMenu(expanded = menu && !searching, onDismissRequest = { menu = false }, containerColor = plusMenuFill()) {
                if (incognito) {
                    menuItem(text = { Text("New Tab") }, leadingIcon = { Symbol(ArdiaSymbols.plus) }, onClick = { menu = false; browser.newRegularTab() })
                    menuItem(text = { Text("New Incognito Tab") }, leadingIcon = { Symbol(ArdiaSymbols.eyes) }, onClick = { menu = false; browser.newTab() })
                } else {
                    menuItem(text = { Text("New Incognito Tab") }, leadingIcon = { Symbol(ArdiaSymbols.eyes) }, onClick = { menu = false; browser.newIncognitoTab() })
                }
                if (canReopen) {
                    menuItem(text = { Text("Reopen Closed Tab") }, leadingIcon = { Symbol(ArdiaSymbols.arrowUturnBackward) }, onClick = { menu = false; browser.reopenLastClosed() })
                }
            }
        }
        StartCircle(ArdiaSymbols.gearshape, "Settings", plate, ink, enabled = !searching) {
            haptics.performHapticFeedback(HapticFeedbackType.VirtualKey)
            browser.openSettings()
        }
    }
}

@Composable
private fun StartCircle(glyph: ImageVector, label: String, plate: Color, ink: Color, enabled: Boolean, onPress: () -> Unit) {
    val presses = remember { MutableInteractionSource() }
    val pressed by presses.collectIsPressedAsState()
    Box(
        Modifier
            .pressLift { 1.06f }
            .size(StartLayout.control)
            .startPane(CircleShape, plate)
            .clickable(interactionSource = presses, indication = null, enabled = enabled, role = Role.Button, onClick = onPress)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Symbol(glyph, size = StartLayout.circleGlyph, tint = ink, modifier = Modifier.startPress(pressed))
    }
}

private const val SHELF_SHARE = 0.55f

private fun Modifier.hiddenWhile(hidden: Boolean): Modifier = if (hidden) clearAndSetSemantics { } else this

private fun spaceLook(colorChoice: String?, space: ViewProfile): ProfileLook =
    ProfileLook.forApp(colorChoice, syncEnabled = true, profileColor = space.color, profileThemeColors = space.theme?.colors.orEmpty(), profileDarkThemeColors = space.theme?.darkColors)

private fun chooseSpace(browser: Browser, spaces: List<ViewProfile>, id: String) {
    val fallback = spaces.firstOrNull { it.isDefault } ?: spaces.firstOrNull() ?: return
    runCatching { browser.store.tabs.setSpaces(TabSpaces(current = id, defaultId = fallback.syncId, known = spaces.map { it.syncId })) }
    browser.store.refreshTabs()
}
