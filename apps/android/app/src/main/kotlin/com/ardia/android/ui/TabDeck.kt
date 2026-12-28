package com.ardia.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.IntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.ardia.android.browse.Browser
import com.ardia.android.browse.SearchOrigin
import com.ardia.android.browse.StackOrder
import com.ardia.android.browse.TabGroupLayout
import com.ardia.android.browse.TabGroupWords
import com.ardia.android.browse.parseTone
import com.ardia.android.theme.LocalAppDark
import com.ardia.android.theme.LocalShownTheme
import com.ardia.android.theme.MaterialType
import com.ardia.design.ArdiaSpring
import com.ardia.design.ArdiaSymbols
import com.ardia.design.Corners
import com.ardia.design.LocalProfileLook
import com.ardia.design.LocalReduceMotion
import com.ardia.design.Radius
import com.ardia.mobile.SettingKey
import com.ardia.mobile.SettingValue
import com.ardia.mobile.Tab
import com.ardia.mobile.TabGroup
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Cards in a row that overlap, the last one on top. A card is placed by how many cards it is away from the one in front,
 * [relative]: those before it tuck away behind each other on the left, and the next one waits past the right edge.
 */
data class DeckGeometry(
    val width: Float,
    val cardWidth: Float,
    val cardHeight: Float,
    val focusLeading: Float,
    val shift: Float,
    val spacing: Float,
    val leftReach: Float,
    val cardTop: Float,
) {
    /** The first card stands in the middle. From the second on, the one in front moves over to show those behind it. */
    private fun front(scroll: Float) = focusLeading + shift * scroll.coerceIn(0f, 1f)

    fun leading(relative: Float, scroll: Float): Float =
        front(scroll) + if (relative < 0f) -leftReach * (1f - exp(relative * spacing / leftReach)) else spacing * relative

    /** How much of a card's width the next one leaves free. */
    fun shown(relative: Float, isLast: Boolean): Float =
        if (isLast) cardWidth else (leading(relative + 1f, 1f) - leading(relative, 1f)).coerceIn(0f, cardWidth)

    fun frame(relative: Float, scroll: Float, lift: Float = 0f): DeckRect {
        val scale = scale(relative)
        return DeckRect(leading(relative, scroll), cardTop + cardHeight * (1f - scale) / 2f + lift, cardWidth * scale, cardHeight * scale)
    }

    /** Where the card of the tab that back returns to is, or null when it can't be seen. */
    fun backFrame(index: Int, count: Int, scroll: Float, lift: State<Float>?): DeckRect? {
        if (index !in 0 until count) return null
        val relative = index - scroll
        if (relative < -HEADER_GONE || leading(relative, scroll) >= width) return null
        return frame(relative, scroll, lift?.value ?: 0f)
    }

    fun mountedIndices(scroll: Float, count: Int): IntRange {
        val first = (floor(scroll).toInt() + 1 - DeckPhysics.MOUNT_REACH).coerceIn(0, count)
        var end = first
        while (end < count && DeckPhysics.mounted(end - scroll, leading(end - scroll, scroll), width)) end++
        return first until end
    }

    companion object {
        /** Between a card and its header, and the height of that header. */
        val HEADER = 32.dp
        val HEADER_GAP = 10.dp
        val CORNER = Radius.sheet
        const val ELEVATION = 16f
        private const val CARD_WIDTH = 0.7f
        private const val STEP = 0.775f
        private const val SHIFT = 0.109f
        private const val PEEK_AT = 0.05f
        private const val HEADER_GONE = 1.7f
        private const val HEADER_FULL = 1.15f
        private const val THROW = 500f
        private const val THROW_AGAINST = 200f
        private const val THROW_SHARE = 0.22f

        /** Cards further back are a little smaller and darker, and the one that comes in is a little nearer. */
        fun scale(relative: Float): Float = if (relative < 0f) 1f - 0.06f * (1f - exp(0.5f * relative)) else 1f + 0.02f * (1f - exp(-1.5f * relative))

        fun dim(relative: Float): Float = if (relative < 0f) 0.34f * (1f - exp(0.8f * relative)) else 0f

        /** Only the card in front tells its name. */
        fun titleShown(relative: Float): Float = ((0.32f - abs(relative)) / 0.24f).coerceIn(0f, 1f)

        fun iconShown(relative: Float): Float = ((relative + HEADER_GONE) / (HEADER_GONE - HEADER_FULL)).coerceIn(0f, 1f)

        /** [lifted] is in heights of the card and [velocity] in dp per second, both negative on the way up. */
        fun throwsAway(lifted: Float, velocity: Float): Boolean = lifted < 0f && velocity < THROW_AGAINST && (velocity < -THROW || lifted < -THROW_SHARE)

        private fun reach(peek: Float, spacing: Float): Float {
            val clamped = max(peek, 8f)
            var value = clamped
            repeat(6) { value = clamped / (1f - exp(-spacing / value)) }
            return value
        }

        /** [head] is what lies above the page while it is open, which the pictures of the pages leave out. */
        fun of(width: Float, height: Float, bandTop: Float, bandBottom: Float, head: Float, density: Float): DeckGeometry {
            val aspect = (height - head).coerceAtLeast(1f) / width.coerceAtLeast(1f)
            val inset = min(8f * density, (bandBottom - bandTop).coerceAtLeast(0f) * 0.04f)
            val band = max(bandBottom - bandTop - 2f * inset, 120f)
            val cardWidth = min(width * CARD_WIDTH, band / aspect)
            val cardHeight = cardWidth * aspect
            val focusLeading = (width - cardWidth) / 2f
            val shift = cardWidth * SHIFT
            val spacing = cardWidth * STEP
            return DeckGeometry(
                width = width,
                cardWidth = cardWidth,
                cardHeight = cardHeight,
                focusLeading = focusLeading,
                shift = shift,
                spacing = spacing,
                leftReach = reach(min(focusLeading + shift - width * PEEK_AT, spacing * 0.6f), spacing),
                cardTop = bandTop + inset + band / 2f - cardHeight / 2f,
            )
        }

        /** The deck on a whole screen, between its title and its bar. */
        fun onScreen(density: Density, width: Float, height: Float, status: Float, navigation: Float): DeckGeometry = with(density) {
            of(
                width = width,
                height = height,
                bandTop = status + (Bar.touchTarget + 8.dp + HEADER + HEADER_GAP).toPx(),
                bandBottom = height - navigation - (Bar.inset + Bar.height + 16.dp).toPx(),
                head = pageHead(status),
                density = density.density,
            )
        }

        /** Everything above an open page: the status bar, and the address bar when that is at the top. */
        fun Density.pageHead(status: Float): Float = status + if (AddressBarPlace.top) AddressBarPlace.strip.toPx() else 0f
    }
}

data class TabGridGeometry(val columns: Int, val columnWidth: Float, val faceHeight: Float, val corner: Float) {
    val rowHeight: Float get() = HEADER + CELL_SPACING + faceHeight
    val closeInset: Float get() = max(corner, CLOSE_PLATE / 2f + CLOSE_INSET_LEAST) - HEADER / 2f

    fun rowStart(index: Int): Int = (index - index % columns).coerceAtLeast(0)

    companion object {
        const val SIDE = 24f
        const val SPACING = 24f
        const val HEADER = 48f
        const val HEADER_SPACING = 6f
        const val TOP_FADE = 14f
        const val BELOW_HEADER = 8f
        const val CLOSE_PLATE = 24f
        const val CLOSE_GLYPH = 13.2f
        const val SELECTED_EDGE = 2.5f
        const val NEW_TAB_GLYPH = 28f
        private const val COLUMN_MIN = 150f
        private const val COLUMN_MAX = 260f
        private const val CLOSE_HIT_HEIGHT = 30f
        private const val CLOSE_INSET_LEAST = 6f
        private const val DISPLAY_CORNER = 39f
        private const val REACH = (HEADER - CLOSE_HIT_HEIGHT) / 2f
        val CELL_SPACING = max(0f, 8f - REACH)
        val ROW_SPACING = max(0f, 18f - REACH)
        val TOP_PADDING = max(0f, TOP_FADE - REACH)
        private const val FLICK = 500f
        private const val AGAINST = 250f
        private const val CLOSE_SHARE = 0.5f
        private const val FADE_TO = 0.35f

        fun of(width: Float, height: Float): TabGridGeometry {
            val available = width - SIDE * 2f
            val columns = max(1, ((available + SPACING) / (COLUMN_MIN + SPACING)).toInt())
            val columnWidth = min(COLUMN_MAX, max(0f, (available - SPACING * (columns - 1)) / columns))
            val faceHeight = columnWidth * height / max(width, 1f)
            val corner = min(max(DISPLAY_CORNER - SIDE, 0f), max(min(columnWidth, faceHeight) / 2f, 0f))
            return TabGridGeometry(columns, columnWidth, faceHeight, corner)
        }

        fun swipeCloses(dx: Float, vx: Float, width: Float): Boolean {
            if (dx == 0f) return false
            val along = if (dx > 0f) vx else -vx
            if (along >= FLICK) return true
            if (along <= -AGAINST) return false
            return abs(dx) >= width * CLOSE_SHARE
        }

        fun swipeFade(dx: Float, width: Float): Float = 1f - min(abs(dx) / max(width, 1f), 1f) * (1f - FADE_TO)
    }
}

internal class DeckVisits {
    private var wasLeaving = true
    private var count = 0

    fun current(leaving: Boolean): Int {
        if (wasLeaving && !leaving) count += 1
        wasLeaving = leaving
        return count
    }
}

@Composable
fun TabDeck(
    browser: Browser,
    exiting: Boolean,
    overlayVisible: Boolean,
    transition: DeckTransitionController,
    onOpenTab: (Tab, DeckRect, Float, Float) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val incognito by browser.incognito.collectAsState()
    val snapshot by browser.snapshot.collectAsState()
    val values by browser.store.settingValues.collectAsState()
    val grid = (values[SettingKey.DECK_GRID] as? SettingValue.Bool)?.v1 == true
    val pictureRevision by browser.pictures.revision.collectAsState()
    var query by remember(incognito) { mutableStateOf("") }
    var lastDeck by remember { mutableStateOf<Pair<List<Tab>, String?>?>(null) }
    val visits = remember { DeckVisits() }
    val visit = visits.current(leaving = exiting)
    val stackOrders = remember { mapOf(false to StackOrder(), true to StackOrder()) }
    val allGroups by browser.store.groups.collectAsState()
    val (all, selectedId) = if (exiting && lastDeck != null) {
        requireNotNull(lastDeck)
    } else {
        val current = remember(snapshot, incognito, grid, visit, allGroups) {
            val live = browser.visibleTabs(incognito)
            (if (grid) live else stackOrders.getValue(incognito).arrange(visit, live, allGroups)) to snapshot.selectedId
        }
        androidx.compose.runtime.SideEffect { lastDeck = current }
        current
    }
    var naming by remember { mutableStateOf<GroupNaming?>(null) }
    val backEnabled = !exiting && !overlayVisible && naming == null
    val ordered = remember(all, grid) { if (grid) all.sortedBy { it.position } else all }
    val groups = remember(ordered, allGroups) { TabGroupLayout.scoped(allGroups, ordered.map { it.id }) }
    val slots = remember(ordered, groups, query, grid) { TabGroupLayout.deck(ordered, groups, query, atLastMember = !grid) }
    val tabs = remember(slots) { slots.map { it.tab } }
    val groupNames = remember(slots) { slots.mapNotNull { slot -> slot.group?.let { slot.tab.id to it.name } }.toMap() }
    val onNewGroup: (Tab) -> Unit = remember { { naming = GroupNaming.creating(it) } }
    val activeTransition = transition.active
    val hiddenTabId = transition.hiddenTabId
    // While a transition runs, these are read as it is drawn. Read here, the whole deck would be built anew for each frame.
    val chrome = remember(transition) { { transition.active?.pose?.chromeAlpha(transition.currentProgress()) ?: 1f } }
    val tiles = remember(transition) {
        {
            val progress = transition.currentProgress()
            when (transition.active?.phase) {
                DeckTransitionPhase.HoldingPage, DeckTransitionPhase.EnteringDeck -> if (transition.flies) 1f else requireNotNull(transition.active).pose.backdropAlpha(progress)
                DeckTransitionPhase.OpeningTab -> 0.4f + 0.6f * progress.coerceIn(0f, 1f)
                DeckTransitionPhase.SettlingTab -> 0f
                null -> 1f
            }
        }
    }
    // Built all at once, a deck would hold up the first frames of its own entrance. So it is built from the middle, a step each frame.
    val built = remember(visit) { mutableIntStateOf(if (transition.flies) 0 else BUILT) }
    LaunchedEffect(visit) {
        while (built.intValue < BUILT) {
            withFrameNanos {}
            built.intValue++
        }
    }
    val density = LocalDensity.current
    val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val statusPx = WindowInsets.statusBars.getTop(density).toFloat()
    val navigationPx = WindowInsets.navigationBars.getBottom(density).toFloat()
    val head = with(DeckGeometry) { density.pageHead(statusPx) }
    val flying = activeTransition?.takeIf { it.phase == DeckTransitionPhase.EnteringDeck || it.phase == DeckTransitionPhase.OpeningTab }
    val glass = rememberGlassSource()
    Box(Modifier.fillMaxSize().background(scheme.surface)) {
        // It never changes while cards move over it, so it is drawn once and kept, not blended anew for each frame.
        if (!incognito) ClassicDeckBackdrop(LocalProfileLook.current, LocalAppDark.current, LocalShownTheme.current, Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen })
        BoxWithConstraints(Modifier.fillMaxSize().glassSource(glass).then(if (grid) Modifier.graphicsLayer { alpha = tiles() } else Modifier)) {
            val width = with(density) { maxWidth.toPx() }
            val height = with(density) { maxHeight.toPx() }
            val geometry = remember(width, height, statusPx, navigationPx, head, density) {
                DeckGeometry.onScreen(density, width, height, statusPx, navigationPx)
            }
            if (tabs.isEmpty()) {
                DeckEmpty(
                    searching = query.isNotBlank(),
                    hasGroups = groups.isNotEmpty(),
                    incognito = incognito,
                    onArchive = browser::openArchive,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
                )
            } else if (grid) {
                TabGrid(
                    browser = browser,
                    tabs = tabs,
                    g = remember(maxWidth, maxHeight, head) { TabGridGeometry.of(maxWidth.value, maxHeight.value - head / density.density) },
                    selectedId = selectedId,
                    hiddenTabId = hiddenTabId,
                    exiting = exiting,
                    backEnabled = backEnabled,
                    transition = transition,
                    onOpenTab = onOpenTab,
                    pictureRevision = pictureRevision,
                    incognito = incognito,
                    top = status + Bar.touchTarget + (TabGridGeometry.BELOW_HEADER - TabGridGeometry.TOP_FADE).dp,
                    groups = groups,
                    groupNames = groupNames,
                    onNewGroup = onNewGroup,
                )
            } else {
                key(incognito) {
                    DeckCards(browser, visit, built, height, tabs, all, geometry, selectedId, transition, flying, head, exiting, backEnabled, onOpenTab, pictureRevision, groups, groupNames, onNewGroup)
                }
            }
        }
        Box(Modifier.graphicsLayer { alpha = chrome() }) {
            Once(built, atLeast = 3) {
                DeckTopBar(browser, incognito, groups, ordered.map { it.id }) { group -> naming = GroupNaming.Rename(group.id, group.name) }
            }
        }
        if (flying != null && grid) DeckFlyingCard(browser, flying, transition, head, pictureRevision)
        val imeAboveNavigation = WindowInsets.ime.exclude(WindowInsets.navigationBars)
        val top = AddressBarPlace.top
        val pageBar: @Composable () -> Unit = {
            if (flying != null) {
                DeckTransitionPageBar(
                    browser = browser,
                    tab = flying.tab,
                    modifier = (if (exiting) Modifier.zIndex(1f) else Modifier.clearAndSetSemantics {})
                        .graphicsLayer { alpha = flying.pose.pageBarAlpha(transition.currentProgress()) },
                )
            }
        }
        if (top) CompositionLocalProvider(LocalGlass provides null) { BarPlace(top = true) { pageBar() } }
        CompositionLocalProvider(LocalGlass provides glass) {
        BarPlace(Modifier.graphicsLayer { translationY = -imeAboveNavigation.getBottom(this).toFloat() }) {
            if (!top) pageBar()
            val closeIncognito = { DeleteQuestions.ask(DeleteQuestion("Close All Incognito Tabs?", "They can’t be reopened.", "Close All", everything = true, delete = browser::closeIncognito)) }
            Once(built, atLeast = 2) { DeckBar(
                incognito = incognito,
                query = query,
                onQuery = { query = it },
                privateCount = snapshot.privates.size,
                canReopen = snapshot.canReopen,
                onIncognito = browser::toggleDeckIncognito,
                onCloseIncognito = closeIncognito,
                onNewTab = browser::newTab,
                onNewRegularTab = browser::newRegularTab,
                onNewIncognitoTab = browser::newIncognitoTab,
                onReopen = browser::reopenLastClosed,
                onCloseAll = if (incognito) closeIncognito else {
                    { DeleteQuestions.ask(DeleteQuestion("Close All Tabs?", "Every open tab is closed.", "Close All", everything = true, delete = browser::closeAll)) }
                },
                onHome = browser::showStart,
                modifier = (if (exiting) Modifier.clearAndSetSemantics {} else Modifier).graphicsLayer {
                    alpha = chrome()
                    translationY = (1f - alpha) * Bar.height.toPx() / 2f
                },
            ) }
        }
        }
    }
    naming?.let { GroupNameDialog(browser, it) { naming = null } }
}

private const val BUILT = DeckPhysics.MOUNT_REACH + 1

/** Reads [built] by itself, so that a step builds only what is new. */
@Composable
private fun Once(built: IntState, atLeast: Int, content: @Composable () -> Unit) {
    val ready by remember(built, atLeast) { derivedStateOf { built.intValue >= atLeast } }
    if (ready) content()
}

@Composable
private fun DeckCards(
    browser: Browser,
    visit: Int,
    built: IntState,
    height: Float,
    tabs: List<Tab>,
    everyTab: List<Tab>,
    g: DeckGeometry,
    selectedId: String?,
    transition: DeckTransitionController,
    flying: ActiveDeckTransition?,
    head: Float,
    exiting: Boolean,
    backEnabled: Boolean,
    onOpenTab: (Tab, DeckRect, Float, Float) -> Unit,
    pictureRevision: Long,
    groups: List<TabGroup>,
    groupNames: Map<String, String>,
    onNewGroup: (Tab) -> Unit,
) {
    val canClose by rememberUpdatedState(!exiting)
    val haptics = LocalHapticFeedback.current
    val reduceMotion = LocalReduceMotion.current
    val count = tabs.size
    val last = (count - 1).coerceAtLeast(0).toFloat()
    val scroll = remember { Animatable(tabs.indexOfFirst { it.id == selectedId }.takeIf { it >= 0 }?.toFloat() ?: last) }
    val lifts = remember { mutableMapOf<String, State<Float>>() }
    val latestTabs by rememberUpdatedState(tabs)
    val latestEveryTab by rememberUpdatedState(everyTab)
    LaunchedEffect(visit) {
        val current = latestTabs.indexOfFirst { it.id == selectedId }
        if (current >= 0) scroll.snapTo(current.toFloat())
    }
    BackHandler(enabled = backEnabled) {
        browser.back { tab ->
            val index = tabs.indexOfFirst { it.id == tab.id }
            val frame = g.backFrame(index, count, scroll.value, lifts[tab.id])
            if (frame == null) browser.showTab(tab.id) else onOpenTab(tab, frame, DeckGeometry.CORNER.value, DeckGeometry.ELEVATION)
        }
    }
    val dragged = remember { mutableStateOf(false) }
    LaunchedEffect(count) {
        // A finger that is on the deck goes on, and the deck rests on a card once it lets go.
        if (!dragged.value && scroll.targetValue > last) scroll.animateTo(last, DeckPhysics.settleSpec(reduceMotion))
    }
    val mounted by remember(count, g) {
        derivedStateOf { g.mountedIndices(scroll.value, count) }
    }
    val movingId = transition.active?.tab?.id
    val movingIndex = tabs.indexOfFirst { it.id == movingId }
    DisposableEffect(transition, movingId, movingIndex, g) {
        val card = { if (movingIndex < 0) null else g.frame(movingIndex - scroll.value, scroll.value, lifts[movingId]?.value ?: 0f) }
        transition.card = card
        onDispose { if (transition.card === card) transition.card = null }
    }
    val latestGeometry by rememberUpdatedState(g)
    val latestCount by rememberUpdatedState(count)
    val opened = remember(visit) { scroll.targetValue.roundToInt() }
    val middle = if (movingIndex >= 0) movingIndex else opened
    Box(Modifier.fillMaxSize().deckScroll(scroll, { latestGeometry }, { latestCount }, dragged, reduceMotion)) {
        mounted.forEach { index ->
            val away = abs(index - middle)
            // The page that flies hides its own card until the end.
            if (built.intValue < if (index == movingIndex) BUILT else min(away, BUILT)) return@forEach
            val tab = tabs[index]
            key(tab.id) {
                val liftOffset = remember { Animatable(0f) }
                // A card glides to its new place when another one goes.
                val slot = remember(visit) { Animatable(index.toFloat()) }
                LaunchedEffect(slot, index) { slot.animateTo(index.toFloat(), DeckPhysics.settleSpec(reduceMotion)) }
                LaunchedEffect(exiting) {
                    if (exiting) liftOffset.snapTo(0f)
                }
                DisposableEffect(tab.id) {
                    lifts[tab.id] = liftOffset.asState()
                    onDispose { lifts.remove(tab.id) }
                }
                DeckCard(
                    browser = browser,
                    tab = tab,
                    g = g,
                    relative = { slot.value - scroll.value },
                    scroll = { scroll.value },
                    isLast = index == count - 1,
                    aside = {
                        when {
                            movingIndex < 0 || index == movingIndex -> 0f
                            index < movingIndex -> -transition.leftAway() * g.cardWidth
                            else -> transition.rightAway() * g.width
                        }
                    },
                    below = { if (index == movingIndex) 0f else transition.below(if (movingIndex < 0) away else away - 1) * height },
                    settled = { transition.headerAlpha() },
                    z = index.toFloat(),
                    pictureRevision = pictureRevision,
                    liftOffset = liftOffset,
                    exiting = exiting,
                    hidden = tab.id == transition.hiddenTabId,
                    groupName = groupNames[tab.id],
                    groups = groups,
                    onNewGroup = onNewGroup,
                    onOpen = { rect ->
                        if (!exiting) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onOpenTab(tab, rect, DeckGeometry.CORNER.value, DeckGeometry.ELEVATION)
                        }
                    },
                    onClose = {
                        if (canClose) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            val next = latestTabs.lastOrNull { it.id != tab.id } ?: latestEveryTab.lastOrNull { it.id != tab.id }
                            browser.closeTab(tab.id, next = next?.id)
                        }
                    },
                )
            }
        }
        // It moves among the others, so that those before it stay behind and those after it stay in front.
        if (flying != null) {
            Box(Modifier.fillMaxSize().zIndex(if (movingIndex < 0) count.toFloat() else movingIndex + 0.5f)) {
                DeckFlyingCard(browser, flying, transition, head, pictureRevision, dim = { if (movingIndex < 0) 0f else DeckGeometry.dim(movingIndex - scroll.value) })
            }
        }
    }
}

/** Cards may go and the screen may turn in the middle of a drag, so it asks for [geometry] and [count] when it needs them. */
private fun Modifier.deckScroll(
    scroll: Animatable<Float, *>,
    geometry: () -> DeckGeometry,
    count: () -> Int,
    dragged: MutableState<Boolean>,
    reduceMotion: Boolean,
): Modifier = pointerInput(reduceMotion) {
    coroutineScope {
        fun settle(velocity: Float, after: Job? = null) = launch {
            after?.join()
            val from = scroll.value
            val spacing = geometry().spacing
            val target = DeckPhysics.settleTarget(from, velocity, spacing, count()).toFloat()
            val spring = DeckPhysics.settleSpring(-velocity / spacing, target - from)
            scroll.animateTo(target, DeckPhysics.settleSpec(reduceMotion, spring), if (reduceMotion) 0f else DeckPhysics.settleVelocity(velocity, spacing, target - from, spring))
        }
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // Touching a deck on the move stops it, and is no tap on the card that happens to pass by.
            val caught = scroll.isRunning && abs(scroll.targetValue - scroll.value) > CAUGHT
            if (caught) {
                down.consume()
                launch { scroll.stop() }
            }
            // The cards get this same touch now, and take it, which must not end the drag.
            awaitPointerEvent(PointerEventPass.Final)
            var dx = 0f
            val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                change.consume()
                dx = over
            }
            if (drag == null) {
                if (caught) settle(0f)
                return@awaitEachGesture
            }
            dragged.value = true
            val from = scroll.value
            val spacing = geometry().spacing
            val cards = count()
            val tracker = VelocityTracker()
            val targets = Channel<Float>(Channel.CONFLATED)
            val follower = launch { for (target in targets) scroll.snapTo(target) }
            tracker.addPosition(down.uptimeMillis, Offset.Zero)
            tracker.addPosition(drag.uptimeMillis, Offset(dx, 0f))
            targets.trySend(DeckPhysics.scrollDuringDrag(from, dx, spacing, cards))
            val finished = horizontalDrag(drag.id) { change ->
                val step = change.positionChange().x
                change.consume()
                dx += step
                tracker.addPosition(change.uptimeMillis, Offset(dx, 0f))
                targets.trySend(DeckPhysics.scrollDuringDrag(from, dx, spacing, cards))
            }
            targets.close()
            dragged.value = false
            settle(if (finished) tracker.calculateVelocity().x else 0f, after = follower)
        }
    }
}

/** A deck this close to its rest, in cards, no longer looks like it moves. */
private const val CAUGHT = 0.04f

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TabGrid(
    browser: Browser,
    tabs: List<Tab>,
    g: TabGridGeometry,
    selectedId: String?,
    hiddenTabId: String?,
    exiting: Boolean,
    backEnabled: Boolean,
    transition: DeckTransitionController,
    onOpenTab: (Tab, DeckRect, Float, Float) -> Unit,
    pictureRevision: Long,
    incognito: Boolean,
    top: Dp,
    groups: List<TabGroup>,
    groupNames: Map<String, String>,
    onNewGroup: (Tab) -> Unit,
) {
    val canClose by rememberUpdatedState(!exiting)
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val focus = tabs.indexOfFirst { it.id == selectedId }.takeIf { it >= 0 } ?: tabs.lastIndex
    val state = rememberLazyGridState(initialFirstVisibleItemIndex = g.rowStart(focus))
    val selectedFrameRef = remember(selectedId, g) { arrayOfNulls<DeckRect>(1) }
    BackHandler(enabled = backEnabled) {
        browser.back { tab ->
            val frame = selectedFrameRef[0]
            val visible = state.layoutInfo.visibleItemsInfo.any { it.key == tab.id }
            if (tab.id == selectedId && visible && frame != null) {
                onOpenTab(tab, frame, g.corner, 6f)
            } else {
                browser.showTab(tab.id)
            }
        }
    }
    LaunchedEffect(state) {
        val viewport = snapshotFlow { state.layoutInfo.viewportSize.height }.first { it > 0 }
        val placed = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == focus } ?: return@LaunchedEffect
        state.scrollBy(placed.offset.y - (viewport - with(density) { g.rowHeight.dp.toPx() }) / 2f)
    }
    val surfaceColor = MaterialTheme.colorScheme.surface
    Box(Modifier.fillMaxSize().padding(top = top)) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(g.columns),
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = TabGridGeometry.SIDE.dp,
                top = TabGridGeometry.TOP_PADDING.dp,
                end = TabGridGeometry.SIDE.dp,
                bottom = WindowInsets.imeAnimationTarget.union(WindowInsets.navigationBars)
                    .asPaddingValues().calculateBottomPadding() + Bar.inset + Bar.height + 16.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(TabGridGeometry.SPACING.dp),
            verticalArrangement = Arrangement.spacedBy(TabGridGeometry.ROW_SPACING.dp),
        ) {
            itemsIndexed(tabs, key = { _, tab -> tab.id }, contentType = { _, _ -> "tab" }) { index, tab ->
                GridTile(
                    browser = browser,
                    tab = tab,
                    g = g,
                    selected = tab.id == selectedId,
                    onSelectedFrame = { selectedFrameRef[0] = it },
                    hidden = tab.id == hiddenTabId,
                    exiting = exiting,
                    transition = transition,
                    place = { (index - state.firstVisibleItemIndex) / g.columns },
                    onOpenTab = onOpenTab,
                    pictureRevision = pictureRevision,
                    groupName = groupNames[tab.id],
                    groups = groups,
                    onNewGroup = onNewGroup,
                    modifier = Modifier.animateItem(),
            ) {
                if (canClose) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    browser.closeTab(tab.id)
                }
            }
        }
            item(key = GRID_NEW_TAB) {
                GridNewTab(g, incognito, Modifier.animateItem()) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    if (incognito) browser.newIncognitoTab() else browser.newTab()
                }
            }
        }
        if (incognito) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(TabGridGeometry.TOP_FADE.dp)
                    .align(Alignment.TopCenter)
                    .background(remember(surfaceColor) { Brush.verticalGradient(listOf(surfaceColor, Color.Transparent)) }),
            )
        }
    }
}

private const val GRID_NEW_TAB = "grid-new-tab"

internal val DeckShadow = Color.Black.copy(alpha = 0.35f)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridTile(
    browser: Browser,
    tab: Tab,
    g: TabGridGeometry,
    selected: Boolean,
    onSelectedFrame: (DeckRect?) -> Unit,
    hidden: Boolean,
    exiting: Boolean,
    transition: DeckTransitionController,
    place: () -> Int,
    onOpenTab: (Tab, DeckRect, Float, Float) -> Unit,
    pictureRevision: Long,
    groupName: String?,
    groups: List<TabGroup>,
    onNewGroup: (Tab) -> Unit,
    modifier: Modifier,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var menu by remember(tab.id) { mutableStateOf(false) }
    val swipe = remember(tab.id) { Animatable(0f) }
    val reduceMotion = LocalReduceMotion.current
    LaunchedEffect(exiting, swipe) {
        if (exiting) swipe.snapTo(0f)
    }
    val screenHeight = LocalWindowInfo.current.containerSize.height
    val tileBoundsRef = remember(tab.id) { arrayOfNulls<DeckRect>(1) }
    var picture by remember(tab.id) { mutableStateOf<ImageBitmap?>(browser.pictures.cached(tab.id)) }
    LaunchedEffect(tab.snapshotFile, pictureRevision) {
        picture = browser.pictures.load(tab.id, tab.snapshotFile) ?: picture
    }
    val title = tab.title.ifBlank { shownHost(tab.url).ifBlank { "Untitled Tab" } }
    val tone = parseTone(tab.themeColor)?.let { Color(it) }
    val corner = Corners.of(g.corner.dp)
    Column(
        modifier
            .width(g.columnWidth.dp)
            .graphicsLayer {
                translationX = swipe.value
                // The page flies to where its own tile says it is, so that one stays put.
                if (!hidden) translationY = transition.below(place()) * screenHeight
                alpha = if (hidden) 0f else TabGridGeometry.swipeFade(swipe.value / density, g.columnWidth)
            }
            .pointerInput(tab.id, g, reduceMotion, exiting) {
                if (exiting) return@pointerInput
                val tracker = VelocityTracker()
                var travelled = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        tracker.resetTracking()
                        travelled = swipe.value
                    },
                    onDragEnd = {
                        val velocity = tracker.calculateVelocity().x
                        scope.launch {
                            if (TabGridGeometry.swipeCloses(swipe.value / density, velocity / density, g.columnWidth)) {
                                val away = (if (swipe.value > 0f) 1f else -1f) * (g.columnWidth.dp.toPx() * 2f + abs(swipe.value))
                                swipe.animateTo(away, tween(180, easing = EmphasizedAccelerate))
                                onClose()
                            } else {
                                swipe.animateTo(0f, BrowserMotion.returnSpec(reduceMotion))
                            }
                        }
                    },
                    onDragCancel = { scope.launch { swipe.animateTo(0f, BrowserMotion.returnSpec(reduceMotion)) } },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        travelled += amount
                        tracker.addPosition(change.uptimeMillis, Offset(travelled, 0f))
                        scope.launch { swipe.snapTo(travelled) }
                    },
                )
            },
        verticalArrangement = Arrangement.spacedBy(TabGridGeometry.CELL_SPACING.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().height(TabGridGeometry.HEADER.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TabGridGeometry.HEADER_SPACING.dp),
        ) {
            if (tab.isPrivate) {
                Box(Modifier.size(16.dp).clip(CircleShape).background(scheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                    Symbol(ArdiaSymbols.eyes, size = 12.dp, tint = scheme.onSurface)
                }
            } else {
                Favicon(tab.faviconUrl, tab.url, 16.dp, isPrivate = tab.isPrivate)
            }
            Text(title, modifier = Modifier.weight(1f), style = MaterialType.labelLarge, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            Box(
                Modifier
                    .size(g.columnWidth.dp, g.faceHeight.dp)
                    .onGloballyPositioned { coords ->
                        val pos = coords.positionInRoot()
                        val rect = DeckRect(pos.x, pos.y, coords.size.width.toFloat(), coords.size.height.toFloat())
                        tileBoundsRef[0] = rect
                        if (selected) onSelectedFrame(rect.takeUnless { coords.boundsInRoot().isEmpty })
                        transition.retargetCard(tab.id, rect, g.corner)
                    }
                    .graphicsLayer {
                        shadowElevation = 6.dp.toPx()
                        shape = corner
                        clip = true
                    }
                    .background(tone ?: scheme.surfaceContainerLow)
                    .semantics {
                        contentDescription = "$title, ${shownHost(tab.url)}"
                        this.selected = selected
                    }
                    .combinedClickable(
                        onClickLabel = "Open",
                        onLongClickLabel = TabGroupWords.groupMenu,
                        onLongClick = {
                            if (!exiting) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                menu = true
                            }
                        },
                    ) {
                        if (!exiting) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            val rect = tileBoundsRef[0]
                            if (rect != null) onOpenTab(tab, rect, g.corner, 6f) else browser.showTab(tab.id)
                        }
                    },
            ) {
                val shown = picture
                if (shown != null) {
                    Image(bitmap = shown, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
                } else {
                    TabFace(tab, title, tone)
                }
                groupName?.let { GroupBadge(it, Modifier.align(Alignment.BottomStart)) }
                TabGroupMenu(menu, { menu = false }, browser, tab, groups, onNewGroup)
                Box(
                    Modifier
                        .fillMaxSize()
                        .border(if (selected) TabGridGeometry.SELECTED_EDGE.dp else 1.dp, if (selected) scheme.primary else scheme.outlineVariant.copy(alpha = 0.5f), corner),
                )
            }
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-g.closeInset).dp, y = g.closeInset.dp)
                    .size(TabGridGeometry.HEADER.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClose)
                    .semantics { contentDescription = "Close Tab" },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(TabGridGeometry.CLOSE_PLATE.dp).clip(CircleShape).background(scheme.surfaceContainerHighest.copy(alpha = 0.92f)), contentAlignment = Alignment.Center) {
                    Symbol(ArdiaSymbols.xmark, size = TabGridGeometry.CLOSE_GLYPH.dp, tint = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun GridNewTab(g: TabGridGeometry, incognito: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val corner = Corners.of(g.corner.dp)
    Column(modifier.width(g.columnWidth.dp), verticalArrangement = Arrangement.spacedBy(TabGridGeometry.CELL_SPACING.dp)) {
        Spacer(Modifier.height(TabGridGeometry.HEADER.dp))
        Box(
            Modifier
                .size(g.columnWidth.dp, g.faceHeight.dp)
                .clip(corner)
                .background(scheme.surfaceContainerHigh)
                .border(1.dp, scheme.outlineVariant.copy(alpha = 0.5f), corner)
                .searchAnchor(SearchOrigin.Deck)
                .clickable(onClick = onClick)
                .semantics { contentDescription = if (incognito) "New Incognito Tab" else "New Tab" },
            contentAlignment = Alignment.Center,
        ) {
            Symbol(ArdiaSymbols.plus, size = TabGridGeometry.NEW_TAB_GLYPH.dp, tint = scheme.onSurface)
        }
    }
}

@Composable
private fun DeckCard(
    browser: Browser,
    tab: Tab,
    g: DeckGeometry,
    relative: () -> Float,
    scroll: () -> Float,
    isLast: Boolean,
    aside: () -> Float,
    below: () -> Float,
    settled: () -> Float,
    z: Float,
    pictureRevision: Long,
    liftOffset: Animatable<Float, *>,
    exiting: Boolean,
    hidden: Boolean,
    groupName: String?,
    groups: List<TabGroup>,
    onNewGroup: (Tab) -> Unit,
    onOpen: (DeckRect) -> Unit,
    onClose: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var menu by remember(tab.id) { mutableStateOf(false) }
    val reduceMotion = LocalReduceMotion.current
    var picture by remember(tab.id) { mutableStateOf<ImageBitmap?>(browser.pictures.cached(tab.id)) }
    LaunchedEffect(tab.snapshotFile, pictureRevision) {
        picture = browser.pictures.load(tab.id, tab.snapshotFile) ?: picture
    }
    val latestClose by rememberUpdatedState(onClose)
    val openCard = { onOpen(g.frame(relative(), scroll(), liftOffset.value)) }
    val latestOpen by rememberUpdatedState(openCard)
    fun throwAway(velocity: Float) = scope.launch {
        val gone = -g.cardHeight * CARD_GONE
        if (!reduceMotion) liftOffset.animateTo(gone, ThrowSpring.spec(visibilityThreshold = 1f), min(velocity, -g.cardHeight))
        latestClose()
        // Still here: the tab wasn't closed after all.
        liftOffset.animateTo(0f, BrowserMotion.returnSpec(reduceMotion))
    }
    val title = tab.title.ifBlank { shownHost(tab.url).ifBlank { "Untitled Tab" } }
    val tone = parseTone(tab.themeColor)?.let { Color(it) }
    val above = with(density) { (DeckGeometry.HEADER + DeckGeometry.HEADER_GAP).toPx() }
    Column(
        Modifier
            .zIndex(z)
            .graphicsLayer {
                val at = relative()
                val scale = DeckGeometry.scale(at)
                transformOrigin = TransformOrigin(0f, (above + g.cardHeight / 2f) / (above + g.cardHeight))
                scaleX = scale
                scaleY = scale
                translationX = g.leading(at, scroll()) + aside()
                translationY = g.cardTop - above + liftOffset.value + below()
                alpha = ((liftOffset.value / g.cardHeight + CARD_GONE) / CARD_FADE).coerceIn(0f, 1f)
            },
        verticalArrangement = Arrangement.spacedBy(DeckGeometry.HEADER_GAP),
    ) {
        DeckHeader(tab, title, with(density) { g.cardWidth.toDp() }, relative, { g.shown(relative(), isLast) }, settled) { throwAway(0f) }
        Box(
            Modifier
                .size(with(density) { g.cardWidth.toDp() }, with(density) { g.cardHeight.toDp() })
                .graphicsLayer {
                    alpha = if (hidden) 0f else 1f
                    shadowElevation = DeckGeometry.ELEVATION.dp.toPx()
                    ambientShadowColor = DeckShadow
                    spotShadowColor = DeckShadow
                    shape = Corners.of(DeckGeometry.CORNER)
                    clip = true
                }
                .drawWithContent {
                    drawContent()
                    val dim = DeckGeometry.dim(relative())
                    if (dim > 0f) drawRect(Color.Black, alpha = dim)
                }
                .background(tone ?: scheme.surfaceContainerLow)
                .semantics {
                    contentDescription = "$title, ${shownHost(tab.url)}"
                    onClick(label = "Open") { openCard(); true }
                    onLongClick(label = TabGroupWords.groupMenu) {
                        if (!exiting) menu = true
                        true
                    }
                }
                .pointerInput(tab.id, exiting) {
                    detectTapGestures(
                        onTap = { latestOpen() },
                        onLongPress = {
                            if (!exiting) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                menu = true
                            }
                        },
                    )
                }
                .pointerInput(tab.id, g, reduceMotion, exiting) {
                    if (exiting) return@pointerInput
                    val tracker = VelocityTracker()
                    var travelled = 0f
                    detectVerticalDragGestures(
                        onDragStart = {
                            tracker.resetTracking()
                            travelled = liftOffset.value
                        },
                        onDragEnd = {
                            val velocity = tracker.calculateVelocity().y
                            if (DeckGeometry.throwsAway(liftOffset.value / g.cardHeight, velocity / density.density)) throwAway(velocity)
                            else scope.launch { liftOffset.animateTo(0f, BrowserMotion.returnSpec(reduceMotion), velocity.takeUnless { reduceMotion } ?: 0f) }
                        },
                        onDragCancel = { scope.launch { liftOffset.animateTo(0f, BrowserMotion.returnSpec(reduceMotion)) } },
                        onVerticalDrag = { change, amount ->
                            change.consume()
                            travelled += amount
                            tracker.addPosition(change.uptimeMillis, Offset(0f, travelled))
                            // It gives a little when pulled down, where there is nothing to do.
                            val shown = if (travelled > 0f) travelled * 0.2f else travelled
                            scope.launch { liftOffset.snapTo(shown) }
                        },
                    )
                },
        ) {
            val shown = picture
            if (shown != null) {
                Image(bitmap = shown, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
            } else {
                TabFace(tab, title, tone)
            }
            groupName?.let { GroupBadge(it, Modifier.align(Alignment.BottomStart)) }
            TabGroupMenu(menu, { menu = false }, browser, tab, groups, onNewGroup)
        }
    }
}

/** In heights of the card: where one that was thrown away is gone, and the way over which it fades before that. */
private const val CARD_GONE = 0.95f
private const val CARD_FADE = 0.4f
private val ThrowSpring = ArdiaSpring(response = 0.3f, dampingFraction = 1f)

@Composable
private fun DeckHeader(tab: Tab, title: String, width: Dp, relative: () -> Float, shown: () -> Float, settled: () -> Float, onClose: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val inFront by remember(relative) { derivedStateOf { DeckGeometry.titleShown(relative()) > 0.5f } }
    Row(
        Modifier.width(width).height(DeckGeometry.HEADER).padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.graphicsLayer { alpha = DeckGeometry.iconShown(relative()) * settled() }) {
            if (tab.isPrivate) {
                Box(Modifier.size(HEADER_ICON).clip(CircleShape).background(scheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                    Symbol(ArdiaSymbols.eyes, size = 16.dp, tint = scheme.onSurface)
                }
            } else {
                Favicon(tab.faviconUrl, tab.url, HEADER_ICON, isPrivate = false)
            }
        }
        // The next card lies over the end of this one, so the name and the button end before it.
        val covered = { density: Density -> with(density) { (width.toPx() - shown()).let { if (it > 0f) it + 4.dp.toPx() else 0f } } }
        val named = Modifier
            .weight(1f)
            .graphicsLayer {
                alpha = DeckGeometry.titleShown(relative()) * settled()
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithContent {
                drawContent()
                val end = size.width - covered(this)
                if (end < size.width) drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = end - 24.dp.toPx(), endX = end), blendMode = BlendMode.DstIn)
            }
        Text(title, modifier = named, style = MaterialType.titleSmall, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(
            Modifier
                .graphicsLayer {
                    alpha = DeckGeometry.titleShown(relative()) * settled()
                    translationX = -covered(this)
                }
                .requiredSize(Bar.touchTarget)
                .clip(CircleShape)
                .then(if (inFront) Modifier.clickable(onClickLabel = "Close Tab", onClick = onClose).semantics { contentDescription = "Close Tab" } else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Symbol(ArdiaSymbols.xmark, size = 18.dp, tint = scheme.onSurfaceVariant)
        }
    }
}

private val HEADER_ICON = 26.dp

@Composable
fun TabFace(tab: Tab, title: String, tone: Color?) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(tone ?: scheme.surfaceContainerHigh, scheme.surfaceContainerLow))),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(16.dp)) {
            Favicon(tab.faviconUrl, tab.url, 40.dp, isPrivate = tab.isPrivate)
            Text(title, style = MaterialType.titleSmall, color = scheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            Text(shownHost(tab.url), style = MaterialType.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1)
        }
    }
}
