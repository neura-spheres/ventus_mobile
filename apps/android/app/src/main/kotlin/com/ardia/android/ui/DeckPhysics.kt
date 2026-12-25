package com.ardia.android.ui

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.tween
import com.ardia.design.ArdiaSpring
import com.ardia.design.SwiftEasing
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

object DeckPhysics {
    /** How many seconds of its speed a thrown deck still travels. */
    const val PROJECTION = 0.3f
    const val MAX_CARDS = 8f

    /** Further to the left than this, a card is wholly behind the others. */
    const val MOUNT_REACH = 4
    const val EDGE_EXPONENT = 0.7f
    const val EDGE_SHARE = 0.35f
    const val REDUCED_SETTLE_MILLIS = 150

    /** In cards per second. A flick this fast always reaches the next card. */
    const val FLICK = 0.6f
    private const val QUICKEST = 0.36f
    private const val SLOWEST = 0.8f

    /** Moves cards that make room for one another. */
    val arrange = ArdiaSpring(response = 0.42f, dampingFraction = 0.92f)

    fun rubberBand(scroll: Float, count: Int): Float {
        val upper = max(count - 1, 0).toFloat()
        return when {
            scroll < 0f -> -(-scroll).pow(EDGE_EXPONENT) * EDGE_SHARE
            scroll > upper -> upper + (scroll - upper).pow(EDGE_EXPONENT) * EDGE_SHARE
            else -> scroll
        }
    }

    fun scrollDuringDrag(start: Float, dx: Float, spacing: Float, count: Int): Float =
        rubberBand(start - dx / max(spacing, 1f), count)

    fun settleTarget(scroll: Float, velocity: Float, spacing: Float, count: Int): Int {
        if (count <= 0) return 0
        val speed = -velocity / max(spacing, 1f)
        val thrown = (scroll + (speed * PROJECTION).coerceIn(-MAX_CARDS, MAX_CARDS)).roundToInt()
        val target = when {
            speed > FLICK -> max(thrown, floor(scroll).toInt() + 1)
            speed < -FLICK -> min(thrown, ceil(scroll).toInt() - 1)
            else -> thrown
        }
        return min(max(target, 0), count - 1)
    }

    /** Long enough that the deck only slows down from [speed], in cards per second, on the [remaining] way. */
    fun settleSpring(speed: Float, remaining: Float): ArdiaSpring {
        val response = if (speed * remaining <= 0f) QUICKEST else (PI.toFloat() * remaining / speed).coerceIn(QUICKEST, SLOWEST)
        return ArdiaSpring(response, dampingFraction = 1f)
    }

    fun settleVelocity(velocity: Float, spacing: Float, remaining: Float, spring: ArdiaSpring): Float =
        BrowserMotion.landingVelocity(-velocity / max(spacing, 1f), remaining, spring.stiffness)

    /** Cards just past the right edge are ready before they come in. */
    fun mounted(relative: Float, leading: Float, width: Float): Boolean = relative > -MOUNT_REACH && leading < width * 1.5f

    fun settleSpec(reduceMotion: Boolean, spring: ArdiaSpring = arrange): AnimationSpec<Float> =
        if (reduceMotion) tween(REDUCED_SETTLE_MILLIS, easing = SwiftEasing.easeOut) else spring.spec(visibilityThreshold = 0.0005f)
}

/** Follows a target that jumps about without ever jumping itself. It slows down into the target and never passes it from rest. */
internal class SmoothFollower(response: Float) {
    private val pace = 2f * PI.toFloat() / response
    var value = 0f
        private set
    private var velocity = 0f

    fun follow(target: Float, seconds: Float) {
        val away = value - target
        val push = velocity + pace * away
        val left = exp(-pace * seconds)
        value = target + (away + push * seconds) * left
        velocity = (velocity - pace * push * seconds) * left
    }

    fun nudge(by: Float) {
        value += by
    }

    fun rests(at: Float, within: Float): Boolean = abs(value - at) < within && abs(velocity) < within * 10f

    fun reset() {
        value = 0f
        velocity = 0f
    }
}
