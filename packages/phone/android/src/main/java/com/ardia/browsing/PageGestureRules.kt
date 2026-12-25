package com.ardia.browsing

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

enum class SwipeDirection { Back, Forward }

enum class SwipeSettle { InHistory, PastHistory }

object PageSwipe {
    const val DOMINANCE = 1.6f
    const val HYSTERESIS_DP = 12f
    const val EDGE_DP = 24f
    const val SHADE = 0.12f
    const val PARALLAX = 0.33f
    const val COMMIT_DP = 75f
    const val FLICK_COMMIT_DP = 50f

    fun direction(
        edgesOnly: Boolean,
        dx: Float,
        dy: Float,
        startX: Float,
        width: Float,
        edge: Float,
        canGoBack: Boolean,
        canGoForward: Boolean,
        canScrollLeft: Boolean,
        canScrollRight: Boolean,
        closesPastBack: Boolean = false,
        reopensPastForward: Boolean = false,
        systemLeft: Float = 0f,
        systemRight: Float = 0f,
    ): SwipeDirection? {
        if (abs(dx) <= abs(dy) * DOMINANCE) return null
        if (startsInSystemStrip(startX, width, systemLeft, systemRight)) return null
        val wanted = if (dx > 0) SwipeDirection.Back else SwipeDirection.Forward
        if (edgesOnly) {
            val fromEdge = if (wanted == SwipeDirection.Back) startX <= systemLeft + edge else startX >= width - systemRight - edge
            if (!fromEdge) return null
        }
        return when (wanted) {
            SwipeDirection.Back -> SwipeDirection.Back.takeIf { (canGoBack || closesPastBack) && !canScrollLeft }
            SwipeDirection.Forward -> SwipeDirection.Forward.takeIf { (canGoForward || reopensPastForward) && !canScrollRight }
        }
    }

    fun startsInSystemStrip(startX: Float, width: Float, systemLeft: Float, systemRight: Float): Boolean =
        systemLeft + systemRight >= width || startX < systemLeft || startX > width - systemRight

    fun isPastHistory(direction: SwipeDirection, canGoBack: Boolean, canGoForward: Boolean): Boolean =
        if (direction == SwipeDirection.Back) !canGoBack else !canGoForward

    fun signed(translation: Float, direction: SwipeDirection): Float = if (direction == SwipeDirection.Back) translation else -translation

    fun progress(translation: Float, direction: SwipeDirection, width: Float): Float =
        (signed(translation, direction) / max(width, 1f)).coerceIn(0f, 1f)

    fun isPastCommit(signed: Float, wasPast: Boolean, commit: Float, hysteresis: Float): Boolean =
        if (wasPast) signed > commit - hysteresis else signed > commit

    fun commits(signed: Float, signedVelocity: Float, commit: Float, flick: Float): Boolean =
        signed > commit && signedVelocity > -50f || signed > flick && signedVelocity > 600f

    fun takesTouch(busy: Boolean, settling: SwipeSettle?): Boolean = !busy || settling == SwipeSettle.InHistory
}

/** What lifting the finger does after a swipe from the edge. */
enum class EdgeSwipeEnd { Cancel, Back, Tabs }

/**
 * A swipe from the edge goes back, until the finger holds still: from then on, lifting it opens the tabs, and bringing it
 * back to the edge calls that off. Distances are in dp and times in milliseconds.
 */
class EdgeHold {
    private var travel = 0f
    private var armedTravel = 0f
    private var restTravel = 0f
    private var restY = 0f
    private var restedAt = 0L

    /** Whether the finger has held still for long enough. It stays so until the next swipe. */
    var isArmed = false
        private set

    /** Whether lifting the finger now opens the tabs. */
    var opensTabs = false
        private set

    fun begin(y: Float, at: Long) {
        travel = 0f
        restTravel = 0f
        restY = y
        restedAt = at
        isArmed = false
        opensTabs = false
    }

    /** [travel] is how far the finger is from where it went down, away from the edge. */
    fun move(travel: Float, y: Float, at: Long) {
        passTime(at)
        this.travel = travel
        if (isArmed) {
            val share = share()
            opensTabs = share > if (opensTabs) CALLED_OFF else WANTED_AGAIN
        } else if (travel < LEAST_TRAVEL || hypot(travel - restTravel, y - restY) > STILL) {
            restTravel = travel
            restY = y
            restedAt = at
        }
    }

    /** Lets time pass without the finger moving, which is all that holding is. */
    fun passTime(at: Long) {
        if (isArmed || travel < LEAST_TRAVEL || at - restedAt < HOLD_MILLIS) return
        isArmed = true
        opensTabs = true
        armedTravel = travel
    }

    /** How far the page is on its way to being a card, from 0 to 1. It leans a little before the hold is over, as a hint. */
    fun pull(at: Long): Float {
        if (isArmed) return share()
        if (travel < LEAST_TRAVEL) return 0f
        val waited = ((at - restedAt - HINT_AFTER_MILLIS).toFloat() / (HOLD_MILLIS - HINT_AFTER_MILLIS)).coerceIn(0f, 1f)
        return HINT * waited
    }

    /** [lifted] is false when something else took the swipe over. [goesBack] is what the swipe alone would do. */
    fun end(lifted: Boolean, goesBack: Boolean): EdgeSwipeEnd = when {
        isArmed -> if (lifted && opensTabs) EdgeSwipeEnd.Tabs else EdgeSwipeEnd.Cancel
        goesBack -> EdgeSwipeEnd.Back
        else -> EdgeSwipeEnd.Cancel
    }

    private fun share(): Float = ((travel - CLOSED_AT) / (armedTravel - CLOSED_AT)).coerceIn(0f, 1f)

    companion object {
        /** How long the finger rests before the swipe opens the tabs. */
        const val HOLD_MILLIS = 400L
        const val HINT_AFTER_MILLIS = 90L

        /** What the finger may tremble and still be holding. */
        const val STILL = 9f
        const val LEAST_TRAVEL = 28f
        const val HINT = 0.36f

        /** This close to where it went down, the page is whole again. */
        private const val CLOSED_AT = 8f
        private const val CALLED_OFF = 0.4f
        private const val WANTED_AGAIN = 0.6f
    }
}

object PullToRefreshRules {
    const val TRIGGER_DP = 64f
    const val LIMIT_DP = 130f
    const val DOMINANCE = 1.2f
    const val HOLD_DP = 56f
    const val TIMEOUT_MILLIS = 8_000L
    const val START_GRACE_MILLIS = 2_000L

    fun begins(dx: Float, dy: Float, canScrollUp: Boolean): Boolean = dy > 0f && dy > abs(dx) * DOMINANCE && !canScrollUp

    fun distance(pulled: Float): Float {
        if (pulled <= 0f) return 0f
        return LIMIT_DP * (1f - 1f / (pulled / LIMIT_DP + 1f))
    }

    fun triggers(distance: Float): Boolean = distance >= TRIGGER_DP

    fun ends(pulledCommits: Long, commits: Long, pulledCompletions: Long, completions: Long): Boolean =
        commits != pulledCommits || completions != pulledCompletions
}
