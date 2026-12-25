package com.ardia.android.ui

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import com.ardia.browser.Page
import com.ardia.browser.PageScroll
import com.ardia.design.LocalReduceMotion
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * How far the bar is folded while a page scrolls, from 0 for the whole bar to 1 for the capsule. It moves with the finger, and
 * [settle] takes it to one of its ends afterwards. Only scrolling that a finger started counts: a page also moves when it is
 * laid out anew, when it goes back to where it was read, and when it scrolls by itself.
 */
class ScrollFold {
    var progress = 0f
        private set

    /** Which end the bar is closer to. It turns where the buttons are out of sight, so they never take a tap unseen. */
    var folded by mutableStateOf(false)
        private set

    private var scroller: String? = null
    private var offset = 0.0
    private var anchor = 0.0
    private var goingDown = false
    private var held = false
    private var coastsUntil = Long.MIN_VALUE
    private var end: Double? = null

    fun scrolled(scroll: PageScroll, density: Float, nowMs: Long) {
        val next = scroll.offset / density
        val driven = scroll.touched || held || nowMs < coastsUntil
        held = scroll.touched
        if (driven) coastsUntil = nowMs + COAST_MS
        val counts = driven && scroll.scroller == scroller
        if (!counts) anchor = next
        scroller = scroll.scroller
        offset = next
        if (scroll.atEnd) end = next
        if (next <= 1.0 || scroll.atEnd) {
            anchor = next
            return foldTo(0f)
        }
        if (!counts) return
        // The anchor trails by a little on the way down, so a thumb that isn't quite still moves nothing.
        val pulled = when {
            next < anchor -> next
            next > anchor + SLACK_DP -> next - SLACK_DP
            else -> anchor
        }
        val step = pulled - anchor
        anchor = pulled
        if (step == 0.0) return
        goingDown = step > 0
        // The bar came back for the end of the page. The rest of the way there, and a page that grows for it, leave it be.
        if (end?.let { abs(next - it) > END_ROOM_DP } == true) end = null
        if (goingDown && end != null) return
        foldTo(progress + (step / TRAVEL_DP).toFloat())
    }

    /** The finger is up and the page stands still. A short way in the direction of the last scroll is enough to get there. */
    fun settle() {
        if (progress == 0f || progress == 1f) return
        val folds = if (goingDown) progress >= ENOUGH else progress > 1f - ENOUGH
        foldTo(if (folds) 1f else 0f)
    }

    /** Shows the whole bar until the page is scrolled by a new touch. */
    fun open() {
        held = false
        coastsUntil = Long.MIN_VALUE
        end = null
        foldTo(0f)
    }

    private fun foldTo(value: Float) {
        progress = value.coerceIn(0f, 1f)
        folded = progress > BUTTONS_GONE
    }

    companion object {
        /** How far the page scrolls while the bar folds all the way. */
        const val TRAVEL_DP = 48.0
        const val SLACK_DP = 4.0
        const val SETTLE_MS = 80L

        /** The round buttons have faded out by here. */
        const val BUTTONS_GONE = 0.55f
        private const val ENOUGH = 0.3f
        private const val COAST_MS = 150L
        private const val END_ROOM_DP = 48.0
    }
}

/** What is on screen of a [ScrollFold]: right behind the finger, and with a spring to either end. */
class BarFold internal constructor(private val scrolled: ScrollFold, private val scope: CoroutineScope) {
    private val shown = Animatable(0f)
    private var target = 0f
    internal var flat = false
    internal var calm = false
    val value: State<Float> = shown.asState()

    fun open() {
        scrolled.open()
        show()
    }

    internal fun show() {
        val next = if (calm) (if (scrolled.folded) 1f else 0f) else scrolled.progress
        if (next == target) return
        target = next
        val motion = when {
            calm -> BrowserMotion.fade
            next > 0f && next < 1f -> BrowserMotion.follow
            flat -> BrowserMotion.snap
            else -> BrowserMotion.land
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) { shown.animateTo(next, motion.spec()) }
    }
}

/** Folds the bar as [page] scrolls while it [mayFold]. A new page, by its [generation], starts with the whole bar. */
@Composable
fun rememberFold(scrolled: ScrollFold, page: Page?, mayFold: Boolean, generation: Long): BarFold {
    val scope = rememberCoroutineScope()
    val fold = remember(scrolled) { BarFold(scrolled, scope) }
    fold.flat = AddressBarPlace.top
    fold.calm = LocalReduceMotion.current
    val density by rememberUpdatedState(LocalDensity.current.density)
    LaunchedEffect(fold, mayFold, generation) { fold.open() }
    LaunchedEffect(fold, mayFold, page) {
        if (!mayFold || page == null) return@LaunchedEffect
        // Heard at once and not on the next turn of the main thread, which would leave the bar a frame behind the page.
        withContext(Dispatchers.Main.immediate) {
            page.scroll.collectLatest { scroll ->
                scrolled.scrolled(scroll, density, SystemClock.uptimeMillis())
                fold.show()
                if (scroll.touched) return@collectLatest
                delay(ScrollFold.SETTLE_MS)
                scrolled.settle()
                fold.show()
            }
        }
    }
    return fold
}
