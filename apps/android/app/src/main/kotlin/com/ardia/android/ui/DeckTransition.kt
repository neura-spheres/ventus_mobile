package com.ardia.android.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ardia.android.browse.Browser
import com.ardia.android.browse.parseTone
import com.ardia.android.theme.LocalBarLook
import com.ardia.browser.PageState
import com.ardia.design.ArdiaSpring
import com.ardia.mobile.Tab
import kotlin.math.max

data class DeckRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

data class DeckTransitionPose(
    val pageFrame: DeckRect,
    val cardFrame: DeckRect,
    val cardCornerDp: Float,
) {
    fun frame(progress: Float): DeckRect {
        val t = if (progress.isFinite()) progress else 0f
        return DeckRect(
            left = pageFrame.left + (cardFrame.left - pageFrame.left) * t,
            top = pageFrame.top + (cardFrame.top - pageFrame.top) * t,
            width = max(pageFrame.width + (cardFrame.width - pageFrame.width) * t, 0f),
            height = max(pageFrame.height + (cardFrame.height - pageFrame.height) * t, 0f),
        )
    }

    /** The corners are round early on, as the page only looks like a card from then on. */
    fun cornerDp(progress: Float): Float = cardCornerDp * (progress / CORNER_END).coerceIn(0f, 1f)

    /** The title and the bar of the deck. The bar of the page makes room for them first. */
    fun chromeAlpha(progress: Float): Float =
        ((progress - CHROME_START) / (1f - CHROME_START)).coerceIn(0f, 1f)

    fun pageBarAlpha(progress: Float): Float = 1f - (progress / PAGE_BAR_END).coerceIn(0f, 1f)

    fun backdropAlpha(progress: Float): Float =
        (progress / BACKDROP_END).coerceIn(0f, 1f)

    fun shadowElevationDp(progress: Float, cardElevationDp: Float): Float =
        cardElevationDp * (progress / CORNER_END).coerceIn(0f, 1f)

    companion object {
        private const val CORNER_END = 0.3f
        private const val CHROME_START = 0.55f
        private const val PAGE_BAR_END = 0.5f
        private const val BACKDROP_END = 0.45f

        /** Until here, only the cards on the left have come in, because an open page may still lie over the others. */
        private const val REST_START = 0.6f
        private const val LEFT_AWAY = 0.35f

        /** How much of the way up from below the screen is left for the card that is [place] cards from the first, while [risen] goes evenly from 0 to 1. */
        fun below(risen: Float, place: Int): Float {
            val start = RISE_START + RISE_STEP * place.coerceIn(0, RISE_STEPS)
            return 1f - RiseEasing.transform(((risen - start) / (1f - RISE_START - RISE_STEP * RISE_STEPS)).coerceIn(0f, 1f))
        }

        /** The page sinks a little on its way to its card and comes up again, in heights of the screen. */
        fun dip(progress: Float): Float = progress.coerceIn(0f, 1f).let { DIP * 4f * it * (1f - it) }

        /** The page has to shrink a little first, or nobody would see the cards come. */
        private const val RISE_START = 0.1f
        private const val RISE_STEP = 0.1f
        private const val RISE_STEPS = 3
        private val RiseEasing = CubicBezierEasing(0.2f, 0.55f, 0.2f, 1f)
        private const val DIP = 0.05f

        /** How far the cards before the one that moves still are to the left, in widths of a card. */
        fun leftAway(progress: Float): Float = LEFT_AWAY * (1f - progress)

        /** How far the cards after it still are to the right, in widths of the screen. */
        fun rightAway(progress: Float): Float = (1f - rest(progress)).let { it * it }

        fun rest(progress: Float): Float = ((progress - REST_START) / (1f - REST_START)).coerceIn(0f, 1f)
    }
}

enum class DeckTransitionPhase {
    /** A finger that rests holds the page as a card, over the deck. */
    HoldingPage,
    EnteringDeck,
    OpeningTab,
    SettlingTab,
}

data class ActiveDeckTransition(
    val serial: Long,
    val phase: DeckTransitionPhase,
    val tab: Tab,
    val pose: DeckTransitionPose,
    val cardElevationDp: Float,
    val initialProgress: Float,
)

@Stable
class DeckTransitionController {
    var active by mutableStateOf<ActiveDeckTransition?>(null)
        private set
    val progress = Animatable(0f)
    val overlayAlpha = Animatable(1f)
    private var serial by mutableLongStateOf(0L)
    private var syncedSerial by mutableLongStateOf(0L)

    val isActive: Boolean get() = active != null

    /** Where the card in the deck is now, while the deck knows. It may be scrolled during the transition. */
    var card by mutableStateOf<(() -> DeckRect?)?>(null)

    /** Whether the cards fly up from below the screen, rather than come in from the sides as for a page that a finger holds. */
    var flies by mutableStateOf(false)
        private set
    private var risen by mutableFloatStateOf(1f)

    /** In heights of the screen, how far below its place the card is that lies [place] cards from the first. */
    fun below(place: Int): Float = if (flies) DeckTransitionPose.below(risen, place) else 0f

    /** Called while the deck is first built, so that its cards aren't seen at rest before they fly. */
    fun prepareRise() {
        flies = true
        risen = 0f
    }

    suspend fun rise() = animate(risen, 1f, animationSpec = RiseSpec) { value, _ -> risen = value }

    /** Back down again, when a tab is opened while the cards still fly. */
    suspend fun sink() {
        if (flies) animate(risen, 0f, animationSpec = SinkSpec) { value, _ -> risen = value }
    }

    fun endRise() {
        flies = false
    }

    /** Where the finger holds the page, between open and a card, and how far aside. */
    private var heldProgress by mutableFloatStateOf(0f)
    private var heldAside by mutableStateOf(Offset.Zero)

    /** How fast a finger threw the page towards its card when it let go, in whole ways a second. */
    internal var thrown = 0f

    fun currentProgress(): Float {
        val current = active ?: return 0f
        if (current.phase == DeckTransitionPhase.HoldingPage) return heldProgress
        return if (syncedSerial == current.serial) progress.value else current.initialProgress
    }

    fun currentOverlayAlpha(): Float {
        val current = active ?: return 0f
        return if (syncedSerial == current.serial) overlayAlpha.value else 1f
    }

    /** The page or the card that moves, as it is right now. */
    fun frame(): DeckRect? {
        val current = active ?: return null
        val now = currentProgress()
        val pose = card?.invoke()?.let { current.pose.copy(cardFrame = it) } ?: current.pose
        val frame = pose.frame(now).let { if (flies) it.copy(top = it.top + DeckTransitionPose.dip(now) * pose.pageFrame.height) else it }
        if (heldAside == Offset.Zero) return frame
        // After the finger let go, the way it held the page aside is made up for on the rest of the way.
        val left = if (current.phase == DeckTransitionPhase.HoldingPage) 1f else ((1f - now) / (1f - heldProgress).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
        return frame.copy(left = frame.left + heldAside.x * left, top = frame.top + heldAside.y * left)
    }

    fun leftAway(): Float = if (active == null || flies) 0f else DeckTransitionPose.leftAway(currentProgress())

    fun rightAway(): Float = if (active == null || flies) 0f else DeckTransitionPose.rightAway(currentProgress())

    fun headerAlpha(): Float = if (active == null) 1f else DeckTransitionPose.rest(currentProgress())

    /** The bar of the page has no place on a card, so it leaves while a finger holds the page. */
    fun heldBarAlpha(): Float = active?.takeIf { it.phase == DeckTransitionPhase.HoldingPage }?.pose?.pageBarAlpha(heldProgress) ?: 1f

    suspend fun syncTo(transition: ActiveDeckTransition) {
        progress.snapTo(transition.initialProgress)
        overlayAlpha.snapTo(1f)
        syncedSerial = transition.serial
    }

    val isEnteringDeck: Boolean get() = active?.phase == DeckTransitionPhase.EnteringDeck

    val isOpeningTab: Boolean get() = active?.phase == DeckTransitionPhase.OpeningTab

    val isSettlingTab: Boolean get() = active?.phase == DeckTransitionPhase.SettlingTab

    val keepDeckVisible: Boolean
        get() = isOpeningTab || isHoldingPage

    val isHoldingPage: Boolean get() = active?.phase == DeckTransitionPhase.HoldingPage

    val hiddenTabId: String?
        get() = when (active?.phase) {
            DeckTransitionPhase.HoldingPage, DeckTransitionPhase.EnteringDeck, DeckTransitionPhase.OpeningTab -> active?.tab?.id
            DeckTransitionPhase.SettlingTab, null -> null
        }

    fun isHandling(tabId: String?): Boolean {
        val current = active ?: return false
        return tabId != null && current.tab.id == tabId &&
            current.phase != DeckTransitionPhase.EnteringDeck
    }

    fun holdPage(tab: Tab, pageFrame: DeckRect, cardFrame: DeckRect, cardCornerDp: Float, cardElevationDp: Float) {
        serial += 1L
        heldProgress = 0f
        heldAside = Offset.Zero
        thrown = 0f
        flies = false
        active = ActiveDeckTransition(serial, DeckTransitionPhase.HoldingPage, tab, DeckTransitionPose(pageFrame, cardFrame, cardCornerDp), cardElevationDp, 0f)
    }

    fun carry(progress: Float, aside: Offset) {
        heldProgress = progress
        heldAside = aside
    }

    fun prepareEnterDeck(
        tab: Tab,
        pageFrame: DeckRect,
        cardFrame: DeckRect,
        cardCornerDp: Float,
        cardElevationDp: Float,
    ) {
        val continuing = active?.let { it.tab.id == tab.id && it.phase == DeckTransitionPhase.OpeningTab } == true
        val held = active?.takeIf { it.phase == DeckTransitionPhase.HoldingPage && it.tab.id == tab.id }
        val start = when {
            held != null -> heldProgress
            continuing -> progress.value.coerceIn(0f, 1f)
            else -> 0f
        }
        if (held == null) thrown = 0f
        if (start == 0f) prepareRise()
        if (start != heldProgress) heldAside = Offset.Zero
        serial += 1L
        active = ActiveDeckTransition(
            serial = serial,
            phase = DeckTransitionPhase.EnteringDeck,
            tab = tab,
            // The deck was there while the page was held, and has said where its card is.
            pose = held?.pose ?: DeckTransitionPose(
                pageFrame = pageFrame,
                cardFrame = cardFrame,
                cardCornerDp = cardCornerDp,
            ),
            cardElevationDp = cardElevationDp,
            initialProgress = start,
        )
    }

    fun startOpenTab(
        tab: Tab,
        pageFrame: DeckRect,
        cardFrame: DeckRect,
        cardCornerDp: Float,
        cardElevationDp: Float,
    ) {
        val continuing = active?.let { it.tab.id == tab.id && it.phase == DeckTransitionPhase.EnteringDeck } == true
        val start = if (continuing) progress.value.coerceIn(0f, 1f) else 1f
        heldAside = Offset.Zero
        serial += 1L
        active = ActiveDeckTransition(
            serial = serial,
            phase = DeckTransitionPhase.OpeningTab,
            tab = tab,
            pose = DeckTransitionPose(
                pageFrame = pageFrame,
                cardFrame = cardFrame,
                cardCornerDp = cardCornerDp,
            ),
            cardElevationDp = cardElevationDp,
            initialProgress = start,
        )
    }

    fun retargetCard(tabId: String, cardFrame: DeckRect, cardCornerDp: Float) {
        val current = active ?: return
        if (current.phase != DeckTransitionPhase.EnteringDeck && current.phase != DeckTransitionPhase.HoldingPage || current.tab.id != tabId) return
        if (current.pose.cardFrame == cardFrame && current.pose.cardCornerDp == cardCornerDp) return
        active = current.copy(
            pose = current.pose.copy(cardFrame = cardFrame, cardCornerDp = cardCornerDp),
        )
    }

    fun markExpanded(expectedSerial: Long) {
        val current = active ?: return
        if (current.serial != expectedSerial || current.phase != DeckTransitionPhase.OpeningTab) return
        active = current.copy(phase = DeckTransitionPhase.SettlingTab)
    }

    fun finish(expectedSerial: Long) {
        if (active?.serial != expectedSerial) return
        active = null
        flies = false
    }

    fun cancel() {
        if (active != null) active = null
        flies = false
    }

    companion object {
        val EnterSpring = ArdiaSpring(response = 0.4f, dampingFraction = 0.9f).spec(visibilityThreshold = 0.0005f)
        val OpenSpring = ArdiaSpring(response = 0.34f, dampingFraction = 1f).spec(visibilityThreshold = 0.0005f)
        val RiseSpec = tween<Float>(durationMillis = 680, easing = LinearEasing)
        val SinkSpec = tween<Float>(durationMillis = 240, easing = LinearEasing)
        val SettleFade = tween<Float>(durationMillis = 50)
    }
}

@Composable
fun rememberDeckTransitionController(): DeckTransitionController = remember { DeckTransitionController() }

/**
 * Draws a whole open page as the card that [frame] says: smaller, moved, and without what lies above the page. It is laid
 * out once and then only drawn anew, so that it can move with every frame.
 */
internal fun Modifier.asCard(transition: DeckTransitionController): Modifier = graphicsLayer {
    val current = transition.active ?: return@graphicsLayer
    val frame = transition.frame() ?: return@graphicsLayer
    if (size.width <= 0f || frame.width <= 0f) return@graphicsLayer
    val progress = transition.currentProgress()
    val scale = frame.width / size.width
    val cut = (size.height - frame.height / scale).coerceAtLeast(0f)
    transformOrigin = TransformOrigin(0f, 0f)
    scaleX = scale
    scaleY = scale
    translationX = frame.left
    translationY = frame.top - cut * scale
    shadowElevation = current.pose.shadowElevationDp(progress, current.cardElevationDp).dp.toPx()
    ambientShadowColor = DeckShadow
    spotShadowColor = DeckShadow
    shape = CutCorners(cut, current.pose.cornerDp(progress).dp.toPx() / scale)
    clip = progress > 0f
}

private data class CutCorners(val top: Float, val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(0f, top, size.width, size.height, CornerRadius(radius)))
}

@Composable
internal fun DeckFlyingCard(
    browser: Browser,
    transition: ActiveDeckTransition,
    controller: DeckTransitionController,
    head: Float,
    pictureRevision: Long,
    dim: () -> Float = { 0f },
) {
    val scheme = MaterialTheme.colorScheme
    val tab = transition.tab
    var picture by remember(tab.id) { mutableStateOf<ImageBitmap?>(browser.pictures.cached(tab.id)) }
    LaunchedEffect(tab.id, tab.snapshotFile, pictureRevision) {
        picture = browser.pictures.load(tab.id, tab.snapshotFile) ?: picture
    }
    val title = tab.title.ifBlank { shownHost(tab.url).ifBlank { "Untitled Tab" } }
    val liveState = browser.pageOf(tab.id)?.state?.collectAsState()?.value
    val tone = (liveState?.tone() ?: parseTone(tab.themeColor))?.let { Color(it) }
    Column(
        Modifier
            .fillMaxSize()
            .asCard(controller)
            .drawWithContent {
                drawContent()
                val shade = dim() * controller.currentProgress().coerceIn(0f, 1f)
                if (shade > 0f) drawRect(Color.Black, alpha = shade)
            }
            .background(tone ?: scheme.surfaceContainerLow),
    ) {
        Spacer(Modifier.fillMaxWidth().height(with(LocalDensity.current) { head.toDp() }))
        Box(Modifier.fillMaxWidth().weight(1f)) {
            val shown = picture
            if (shown != null) {
                Image(bitmap = shown, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
            } else {
                TabFace(tab, title, tone)
            }
        }
    }
}

@Composable
fun DeckTransitionPageBar(browser: Browser, tab: Tab, modifier: Modifier) {
    val snapshot by browser.snapshot.collectAsState()
    val page by browser.shownPage.collectAsState()
    val matchingPage = page?.takeIf { it.id == tab.id }
    val state = matchingPage?.state?.collectAsState()?.value ?: PageState(url = tab.url, title = tab.title)
    val line = if (tab.isPrivate) snapshot.privates else snapshot.open.filter { !it.isPrivate }
    val model = barModel(browser, state, tab.url, tab.faviconUrl, tab.isPrivate, line.size)
    MaterialTheme(colorScheme = LocalBarLook.current.scheme ?: MaterialTheme.colorScheme) {
        GlassInk(((state.tone() ?: parseTone(tab.themeColor))?.let { Color(it) } ?: MaterialTheme.colorScheme.surface).takeIf { AddressBarPlace.top }) {
        PageBar(
            model = model,
            recentTabs = emptyList(),
            onTabs = browser::showDeck,
            onPickTab = browser::showTab,
            onNewTab = { browser.newTabLike(tab) },
            onCloseTab = { browser.closeTab(tab.id) },
            onAddress = browser::editAddress,
            onMenu = browser::openPageMenu,
            onStep = browser::step,
            onSwipeToTabs = browser::showDeck,
            modifier = if (AddressBarPlace.top) modifier.padding(top = Bar.topInset) else modifier,
        )
        }
    }
}
