package com.ardia.android.ui

import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ardia.design.ArdiaTween
import com.ardia.design.Corners
import com.ardia.design.LocalReduceMotion
import com.ardia.design.Radius
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** How a page lies over the one it came from: beside it, in place, or held as a card by the finger that swipes it back. */
@Stable
internal class PageCard(away: Float, private val forward: Float, private val calm: Boolean) {
    /** 0 is in place and 1 is out of sight, to the side. */
    val away = Animatable(away)

    /** How far the swipe back has made the page a card, from 0 to 1. */
    val pull = Animatable(0f)

    private var side by mutableFloatStateOf(forward)
    private var lift by mutableFloatStateOf(0f)
    private var touchedAt = 0f

    /** Whether the page below stands still, as it does under a card. */
    var held by mutableStateOf(false)
        private set

    suspend fun arrive() {
        if (away.value == 1f) {
            reset()
            // The page is laid out first, out of sight, so that a large one doesn't swallow the start of its own motion.
            repeat(2) { withFrameNanos {} }
        }
        coroutineScope {
            launch { pull.animateTo(0f, LET_GO.spec()) }
            away.animateTo(0f, if (calm) BrowserMotion.fade.spec() else ARRIVE.spec())
        }
        held = false
    }

    suspend fun leave() = away.animateTo(1f, if (calm) BrowserMotion.fade.spec() else LEAVE.spec())

    suspend fun hold(event: BackEventCompat) {
        if (calm || event.progress <= 0f) {
            touchedAt = event.touchY
            return
        }
        if (!held) {
            held = true
            side = if (event.swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
        }
        lift = event.touchY - touchedAt
        pull.snapTo(FOLLOW.transform(event.progress.coerceIn(0f, 1f)))
    }

    suspend fun release() {
        pull.animateTo(0f, LET_GO.spec())
        held = false
    }

    suspend fun reset(away: Float = 1f) {
        pull.snapTo(0f)
        this.away.snapTo(away)
        held = false
        side = forward
        lift = 0f
    }

    /** The page itself. */
    fun over(): Modifier = Modifier.graphicsLayer {
        val gone = away.value
        val card = pull.value
        if (calm) {
            alpha = 1f - gone
            return@graphicsLayer
        }
        val margin = EDGE.toPx()
        val room = size.width * (1f - CARD_SCALE) / 2f - margin
        val scale = 1f - (1f - CARD_SCALE) * card
        scaleX = scale
        scaleY = scale
        translationX = side * (room * card + size.width * gone)
        translationY = (lift / size.height).coerceIn(-1f, 1f) * (size.height * (1f - CARD_SCALE) / 2f - margin) * card
        if (held) alpha = 1f - ((gone - 0.45f) / 0.5f).coerceIn(0f, 1f)
        val round = maxOf(card, min(1f, gone * 5f))
        if (round > 0f) {
            shape = Corners.of(Radius.sheet * round)
            clip = true
        }
    }

    /** The page below it, which gives way a little when another slides over it. */
    fun under(): Modifier = Modifier
        .graphicsLayer { if (!calm && !held) translationX = -side * size.width * GIVE_WAY * (1f - away.value) }
        .drawWithContent {
            drawContent()
            drawRect(Color.Black, alpha = dim())
        }

    fun dim(): Float = if (calm) 0f else DIM * (1f - away.value)

    private companion object {
        const val CARD_SCALE = 0.9f
        const val GIVE_WAY = 0.25f
        const val DIM = 0.32f
        val EDGE = 8.dp

        /** Avyra's curve for a page that comes in from the side. */
        val GLIDE = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
        val ARRIVE = ArdiaTween(440, GLIDE)
        val LEAVE = ArdiaTween(360, GLIDE)
        val LET_GO = ArdiaTween(260, GLIDE)

        /** Android's own curve for a swipe back: quick to answer the finger, then slower. */
        val FOLLOW = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)
    }
}

@Composable
private fun rememberPageCard(away: Float): PageCard {
    val calm = LocalReduceMotion.current
    val forward = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    return remember(calm, forward) { PageCard(away, forward, calm) }
}

/** Lets a swipe back hold [card], then either [back] goes on from where the finger left it or the page returns. */
@Composable
private fun HoldForBack(card: PageCard, enabled: Boolean, back: () -> Unit, onHold: () -> Unit = {}, onReturn: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    PredictiveBackHandler(enabled) { events ->
        try {
            events.collect {
                onHold()
                card.hold(it)
            }
        } catch (cancelled: CancellationException) {
            scope.launch {
                card.release()
                onReturn()
            }
            throw cancelled
        }
        back()
    }
}

/** Keeps taps and screen readers away from a page that is on its way out. */
private fun Modifier.outOfReach(away: Boolean) = if (!away) this else clearAndSetSemantics {}.pointerInput(Unit) {
    awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
}

/** A page over the whole browser, such as Settings. [onBack] closes it. */
@Composable
internal fun BrowserOverlay(visible: Boolean, onBack: () -> Unit, content: @Composable () -> Unit) {
    val card = rememberPageCard(if (visible) 0f else 1f)
    var shown by remember { mutableStateOf(visible) }
    LaunchedEffect(visible, card) {
        if (visible) {
            shown = true
            card.arrive()
        } else if (shown) {
            card.leave()
            shown = false
            card.reset()
        }
    }
    if (!visible && !shown) return
    Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = card.dim()) }) {
        HoldForBack(card, enabled = visible, back = onBack)
        Box(card.over().fillMaxSize().background(MaterialTheme.colorScheme.surface).outOfReach(!visible)) { content() }
    }
}

/**
 * Pages that open over one another, the last of [stack] on top. Each is in it once, and keeps its place while others are
 * open over it. A stack that is changed for another one, rather than opened further or gone back in, changes at once.
 */
@Composable
internal fun <T : Any> PageStack(
    stack: List<T>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    kept: SaveableStateHolder = rememberSaveableStateHolder(),
    page: @Composable (T) -> Unit,
) {
    val card = rememberPageCard(0f)
    var before by remember { mutableStateOf(stack) }
    var over by remember { mutableStateOf(stack.last()) }
    var under by remember { mutableStateOf<T?>(null) }
    var moving by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(stack, card) {
        val next = stack.last()
        val wentBack = next in before
        before = stack
        if (leaving) {
            // Something else opened while a page was still on its way out.
            kept.removeState(over)
            under?.let { over = it }
            leaving = false
            card.reset(0f)
        }
        when {
            over == next -> {
                under = null
                card.arrive()
            }
            over in stack -> {
                under = over
                over = next
                moving = true
                card.reset()
                card.arrive()
            }
            wentBack -> {
                under = next
                leaving = true
                moving = true
                card.leave()
                kept.removeState(over)
                over = next
                leaving = false
                card.reset(0f)
            }
            else -> {
                under = null
                kept.removeState(over)
                over = next
                card.reset(0f)
            }
        }
        moving = false
        under = null
    }
    val surface = MaterialTheme.colorScheme.surface
    Box(modifier.background(surface)) {
        HoldForBack(
            card,
            enabled = stack.size > 1,
            back = onBack,
            onHold = { if (under == null) under = stack[stack.size - 2] },
            onReturn = { if (!leaving && over == stack.last()) under = null },
        )
        for (item in listOfNotNull(under, over)) key(item) {
            Box((if (item == over) card.over() else card.under()).fillMaxSize().background(surface).outOfReach(item != stack.last())) {
                kept.SaveableStateProvider(item) { page(item) }
            }
        }
        // Until the motion is over, the page that is covered or on its way out could still answer back.
        if (moving) BackHandler(onBack = onBack)
    }
}
