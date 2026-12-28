package com.ardia.android.ui

import androidx.compose.animation.core.animate
import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Offset
import com.ardia.design.ArdiaSpring
import kotlin.math.pow
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Shrinks the page towards its place in Tabs under a finger that pulls the address bar over it. */
@Stable
class BarPull {
    /** Null while there is no page that could be held. */
    internal var stage: HoldStage? = null
        set(value) {
            if (value == null || value.height != field?.height || value.calm != field?.calm) drop()
            field = value
        }

    private var held: HoldStage? = null
    private var way: Job? = null
    private var grabbed = 0f
    private var away = 0f
    private var across = 0f
    private var opens = false

    /** Whether the page comes along. Otherwise Tabs only opens once the finger lets go. */
    fun begin(): Boolean {
        val now = stage?.takeUnless { it.calm } ?: return false
        val returning = way?.isActive == true && now.transition.isHoldingPage
        if (now.transition.isActive && !returning) return false
        way?.cancel()
        if (!returning) {
            away = 0f
            now.lift(true)
        }
        grabbed = away
        opens = false
        held = now
        return true
    }

    /** The finger is [away] from the edge that the bar lies on and [across] from where it came down. */
    fun move(away: Float, across: Float) {
        val now = held ?: return
        this.away = (grabbed + away).coerceAtLeast(0f)
        this.across = across
        show(now)
        val opens = this.away > OPENS_DP * now.density
        if (opens != this.opens) {
            this.opens = opens
            now.feel(opens)
        }
    }

    /** The finger let go at [speed], in pixels a second away from the edge. */
    fun end(speed: Float) = letGo(speed, mayOpen = true)

    fun cancel() = letGo(0f, mayOpen = false)

    private fun letGo(speed: Float, mayOpen: Boolean) {
        val now = held ?: return
        held = null
        if (mayOpen && now.transition.isHoldingPage && opens(away / now.density, speed / now.density)) {
            now.transition.thrown = ((progress(away + 1f, now.height) - progress(away, now.height)) * speed).coerceIn(0f, FASTEST)
            away = 0f
            now.open()
            return
        }
        way = now.scope.launch {
            val from = across
            val start = away
            animate(away, 0f, speed.coerceAtMost(0f), Back) { value, _ ->
                away = value.coerceAtLeast(0f)
                across = if (start > 0f) from * away / start else 0f
                show(now)
            }
            if (now.transition.isHoldingPage) now.transition.cancel()
        }
    }

    private fun show(stage: HoldStage) {
        val progress = progress(away, stage.height)
        val rise = if (AddressBarPlace.top) FOLLOWS else -FOLLOWS
        stage.transition.carry(progress, Offset(across * ACROSS, away * rise) * progress)
    }

    private fun drop() {
        val holds = held != null || way?.isActive == true
        held = null
        way?.cancel()
        away = 0f
        if (holds) stage?.transition?.takeIf { it.isHoldingPage }?.cancel()
    }

    companion object {
        /** How near a finger alone brings the page to its card. The rest of the way is left for when it lets go. */
        private const val NEAREST = 0.92f
        private const val REACH = 0.45f
        private const val EASE = 1.7f
        private const val ACROSS = 0.6f
        private const val FOLLOWS = 0.12f
        private const val OPENS_DP = 56f
        /** How far a finger pulls where the page stays in its place. */
        const val CALM_OPENS_DP = 36f
        private const val FLICK_DP = 450f
        private const val FASTEST = 8f
        private val Back = ArdiaSpring(response = 0.34f, dampingFraction = 1f).spec(visibilityThreshold = 0.5f)

        /** How far the page is on its way to its card once the finger is [away] on a screen of [height]. */
        fun progress(away: Float, height: Float): Float =
            if (height <= 0f) 0f else NEAREST * (1f - (1f - (away / (height * REACH)).coerceIn(0f, 1f)).pow(EASE))

        /** A flick decides by itself, a slow finger by how far it came. */
        fun opens(awayDp: Float, speedDp: Float): Boolean = when {
            speedDp > FLICK_DP -> true
            speedDp < -FLICK_DP -> false
            else -> awayDp > OPENS_DP
        }
    }
}
