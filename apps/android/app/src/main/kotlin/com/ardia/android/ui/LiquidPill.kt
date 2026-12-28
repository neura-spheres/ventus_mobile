package com.ardia.android.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.ardia.design.LocalReduceMotion
import com.ardia.phone.GlassFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A piece of glass that a finger has pulled out of shape: where it lies now, and how its edges run. */
internal data class Drop(val box: Rect, val flow: GlassFlow) {
    /** The outline, with corners of [radius] while the glass is at rest. */
    fun outline(path: Path, radius: Float) {
        val round = min(radius, min(box.width, box.height) / 2f)
        path.rewind()
        fun add(x: Float, y: Float) {
            val top = flow.top(x, box.width)
            val bottom = box.height + flow.bottom(x, box.width)
            val at = Offset(box.left + x, box.top + top + y * (bottom - top) / box.height)
            if (path.isEmpty) path.moveTo(at.x, at.y) else path.lineTo(at.x, at.y)
        }
        fun arc(x: Float, y: Float, from: Double) {
            for (step in 0..ARC) (from + PI / 2 * step / ARC).let { add(x + round * cos(it).toFloat(), y + round * sin(it).toFloat()) }
        }
        val length = box.width - round * 2f
        arc(round, round, PI)
        for (step in 1 until EDGE) add(round + length * step / EDGE, 0f)
        arc(box.width - round, round, PI * 1.5)
        arc(box.width - round, box.height - round, 0.0)
        for (step in 1 until EDGE) add(box.width - round - length * step / EDGE, box.height)
        arc(round, box.height - round, PI / 2)
        path.close()
    }

    companion object {
        private const val ARC = 12
        private const val EDGE = 32

        /** How much of the way the end that stays behind comes along, and how much thinner it gets. */
        private const val LAG = 0.3f
        private const val THIN = 0.24f

        /** What rises in the middle is missing at both ends. */
        private const val GIVE = 0.3f
        private const val SPREAD = 1.25f

        /** The glass of [size] pulled aside by [across] and up by [away], by a finger [at] pixels from its left. */
        fun of(size: Size, across: Float, away: Float, at: Float): Drop {
            val give = abs(away) * GIVE
            val left = (if (across < 0f) across else across * LAG) + give
            val right = size.width + (if (across > 0f) across else across * LAG) - give
            val thin = abs(across) * THIN
            return Drop(
                Rect(left, 0f, max(right, left + size.height), size.height),
                GlassFlow(at - left, size.height * SPREAD, away, if (across > 0f) thin else 0f, if (across < 0f) thin else 0f),
            )
        }
    }
}

/** Lets the address behave like a drop: it reaches after the finger, less the further it goes, and wobbles back. */
@Stable
class LiquidPill internal constructor(private val scope: CoroutineScope, density: Density, private val calm: Boolean) {
    private val reachAcross = density.density * REACH_ACROSS
    private val reachAway = density.density * REACH_AWAY
    private val gap = Bar.gap.value * density.density
    private var across by mutableFloatStateOf(0f)
    private var away by mutableFloatStateOf(0f)
    private var at by mutableFloatStateOf(0f)
    private var wobble: Job? = null

    /** The finger is [x] and [y] from where it came down, which was [at] pixels from the left of the address. */
    fun pull(x: Float, y: Float, at: Float) {
        if (calm) return
        wobble?.cancel()
        across = PagerPhysics.rubberBand(x.toDouble(), reachAcross.toDouble()).toFloat()
        away = PagerPhysics.rubberBand(-y.toDouble(), reachAway.toDouble()).toFloat()
        this.at = at
    }

    fun release() {
        if (across == 0f && away == 0f) return
        wobble?.cancel()
        wobble = scope.launch {
            launch { animate(across, 0f, animationSpec = Wobble) { value, _ -> across = value } }
            launch { animate(away, 0f, animationSpec = Wobble) { value, _ -> away = value } }
        }
    }

    /** Null while the glass is at rest. */
    internal fun drop(size: Size): Drop? = if (across == 0f && away == 0f) null else Drop.of(size, across, away, at)

    /** How far what lies on the glass is carried along. */
    val carriedAcross: Float get() = across * CARRIED
    val carriedAway: Float get() = -away * CARRIED

    /** How far the round button on the [right] or the left is pushed aside by the glass, once it has closed the gap. */
    fun push(right: Boolean): Float = if (right) max(across - gap * TOUCH, 0f) else min(across + gap * TOUCH, 0f)

    private companion object {
        const val REACH_ACROSS = 20f
        const val REACH_AWAY = 26f
        const val CARRIED = 0.45f
        const val TOUCH = 0.5f
        val Wobble = spring(dampingRatio = 0.4f, stiffness = 380f, visibilityThreshold = 0.2f)
    }
}

@Composable
fun rememberLiquidPill(): LiquidPill {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val calm = LocalReduceMotion.current
    return remember(scope, density, calm) { LiquidPill(scope, density, calm) }
}
