package com.ardia.android.ui

import android.os.SystemClock
import androidx.activity.BackEventCompat
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import com.ardia.browsing.EdgeHold
import com.ardia.browsing.EdgeSwipeEnd
import com.ardia.phone.EdgeHoldHost
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What a held page needs from the screen it is on. */
internal class HoldStage(
    val scope: CoroutineScope,
    val density: Float,
    val width: Float,
    val height: Float,
    /** With reduced motion the page only fades a little instead of becoming a card. */
    val calm: Boolean,
    val transition: DeckTransitionController,
    /** Gets the page ready to be moved, which is once per swipe. [bare] when nothing but the bar lies over it. */
    val lift: (bare: Boolean) -> Unit,
    val feel: (opensTabs: Boolean) -> Unit,
    val open: () -> Unit,
)

/**
 * Turns the page into a card under a finger that swiped in from the edge and rests. The swipe comes from the page itself
 * or, at the very edge, from Android's own back gesture. [EdgeHold] decides what it means and this shows it.
 */
@Stable
class TabsHold : EdgeHoldHost {
    /** Null while there is no page that could be held. */
    internal var stage: HoldStage? = null
        set(value) {
            if (value?.width != field?.width || value?.calm != field?.calm) drop()
            field = value
        }

    /** How much of a page that doesn't move has faded. */
    var faded by mutableFloatStateOf(0f)
        private set

    private val rules = EdgeHold()
    private val pull = SmoothFollower(PULL_RESPONSE)
    private val across = SmoothFollower(FINGER_RESPONSE)
    private val along = SmoothFollower(FINGER_RESPONSE)
    private var held: HoldStage? = null
    private var motion: Job? = null
    private var taken: (() -> Float)? = null
    private var fromLeft = true
    private var lifted = false
    private var felt = false
    private var downX = 0f
    private var downY = 0f
    private var x = 0f
    private var y = 0f

    override fun begin(x: Float, y: Float, taken: () -> Float) {
        val now = stage ?: return
        // The address bar may be holding the page already.
        if (now.transition.isHoldingPage && !lifted) return
        held = now
        this.taken = taken
        fromLeft = x < now.width / 2f
        downX = x
        downY = y
        this.x = x
        this.y = y
        felt = false
        rules.begin(y / now.density, SystemClock.uptimeMillis())
        if (motion?.isActive != true) motion = now.scope.launch { follow(now) }
    }

    override fun move(x: Float, y: Float) {
        val now = held ?: return
        this.x = x
        this.y = y
        rules.move((if (fromLeft) x - downX else downX - x) / now.density, y / now.density, SystemClock.uptimeMillis())
    }

    override fun end(lifted: Boolean, goesBack: Boolean): EdgeSwipeEnd {
        val now = held ?: return if (goesBack) EdgeSwipeEnd.Back else EdgeSwipeEnd.Cancel
        held = null
        taken = null
        val end = rules.end(lifted, goesBack)
        if (end == EdgeSwipeEnd.Tabs) {
            // The deck takes the page over from exactly here.
            motion?.cancel()
            now.open()
            rest()
        }
        return end
    }

    fun backStarted(event: BackEventCompat) {
        if (event.touchX.isFinite() && event.swipeEdge != BackEventCompat.EDGE_NONE) begin(event.touchX, event.touchY) { 0f }
    }

    fun backProgressed(event: BackEventCompat) {
        if (event.touchX.isFinite()) move(event.touchX, event.touchY)
    }

    /** Puts the page back at once, when the screen changes under the finger. */
    private fun drop() {
        held = null
        taken = null
        motion?.cancel()
        if (lifted) stage?.transition?.takeIf { it.isHoldingPage }?.cancel()
        rest()
    }

    private fun rest() {
        lifted = false
        faded = 0f
        pull.reset()
        across.reset()
        along.reset()
    }

    private suspend fun follow(stage: HoldStage) {
        var before = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val seconds = ((now - before) / 1e9f).coerceIn(0f, LONGEST_FRAME)
            before = now
            val at = SystemClock.uptimeMillis()
            val down = held != null
            if (down) {
                rules.passTime(at)
                if (rules.opensTabs != felt) {
                    felt = rules.opensTabs
                    stage.feel(felt)
                    taken?.let { across.nudge(it()) }
                    taken = null
                }
            }
            val wanted = if (down) rules.pull(at) else 0f
            if (wanted > 0f && !lifted) {
                lifted = true
                stage.lift(false)
            }
            pull.follow(wanted, seconds)
            across.follow(if (down) aside(x - downX, ACROSS, stage) * wanted else 0f, seconds)
            along.follow(if (down) aside(y - downY, ALONG, stage) * wanted else 0f, seconds)
            if (stage.calm) faded = pull.value else if (lifted) stage.transition.carry(pull.value * HELD_AT, Offset(across.value, along.value))
            if (!down && pull.rests(0f, within = 0.001f) && across.rests(0f, within = 0.5f) && along.rests(0f, within = 0.5f)) break
        }
        if (lifted && stage.transition.isHoldingPage) stage.transition.cancel()
        rest()
    }

    /** The page gives way to the finger, less the further it goes. */
    private fun aside(distance: Float, share: Float, stage: HoldStage): Float {
        val room = stage.width * ROOM
        val wanted = distance * share
        return wanted / (1f + abs(wanted) / room)
    }

    companion object {
        /** How far on its way to its place in the deck the page is held. */
        const val HELD_AT = 0.55f
        private const val PULL_RESPONSE = 0.32f
        private const val FINGER_RESPONSE = 0.14f
        private const val ACROSS = 0.4f
        private const val ALONG = 0.3f
        private const val ROOM = 0.35f
        private const val LONGEST_FRAME = 0.032f
    }
}
