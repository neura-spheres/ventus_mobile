package com.ardia.phone

import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.graphics.ColorUtils
import com.ardia.browser.R
import com.ardia.browsing.PullToRefreshRules
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max

/** What the ring shows for a pull, apart from any drawing. */
internal object PullRing {
    const val FULL = 360f
    private const val LONGEST = 300f
    private const val SHORTEST = 40f
    private const val TURNS = 3

    /** How much of the ring is drawn at [distance]: nothing for a small slip, nearly all of it where letting go reloads. */
    fun sweep(distance: Float): Float = LONGEST * eased(((distance / PullToRefreshRules.TRIGGER_DP) - 0.15f) / 0.85f)

    fun alpha(distance: Float): Float = ((distance / PullToRefreshRules.HOLD_DP - 0.2f) / 0.5f).coerceIn(0f, 1f)

    /** The rounding of the page's top corners, in dp. */
    fun corner(distance: Float): Float = CORNER_DP * eased(distance / PullToRefreshRules.HOLD_DP)

    /** The loading ring [phase] of the way through a cycle: its length breathes while it turns, and a cycle ends as it began. */
    fun loading(phase: Float): Pair<Float, Float> {
        val breath = (1f - cos(phase * 2 * PI).toFloat()) / 2f
        return FULL * TURNS * phase to LONGEST - (LONGEST - SHORTEST) * breath
    }

    private fun eased(share: Float): Float = share.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

    const val CORNER_DP = 22f
}

/**
 * What shows above the page while it is pulled down: the page's own color, with a ring that fills up. The page only moves, so
 * nothing in it is drawn or laid out again. Its rounded corners are painted over it for the same reason, as cutting them out
 * of a website is costly.
 */
internal class PullCurtain(context: Context) : View(context) {
    private val density = context.resources.displayMetrics.density
    private val back = Paint(Paint.ANTI_ALIAS_FLAG)
    private val corners = Paint(Paint.ANTI_ALIAS_FLAG)
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = STROKE_DP * density
        strokeCap = Paint.Cap.ROUND
    }
    private val bounds = RectF()
    private val corner = Path()
    private var pulling = true
    private var spin: ValueAnimator? = null
    private var phase = 0f
    private var turnedBefore = 0f
    private val fade = Matrix()
    private var ready = 0f
    private var readying: ValueAnimator? = null

    /** How far the page is down, in dp. */
    var distance = 0f
        set(value) {
            field = value
            visibility = if (value <= 0f) INVISIBLE else VISIBLE
            invalidate()
        }

    /** Whether letting go now reloads. */
    var armed = false
        set(value) {
            if (field == value) return
            field = value
            readying?.cancel()
            readying = animator(ready, if (value) 1f else 0f, READY.durationMillis, READY.interpolator) { ready = it }
        }

    init {
        visibility = INVISIBLE
        contentDescription = context.getString(R.string.phone_reloading)
    }

    val heightPx: Int get() = ((PullToRefreshRules.LIMIT_DP + PullRing.CORNER_DP) * density).toInt()

    fun begin(tone: Int) {
        reset()
        val solid = ColorUtils.setAlphaComponent(tone, 255)
        val ink = if (ColorUtils.calculateLuminance(solid) > 0.4) Color.BLACK else Color.WHITE
        val deep = ColorUtils.blendARGB(solid, ink, DEPTH)
        back.shader = LinearGradient(0f, 0f, 0f, 1f, solid, deep, Shader.TileMode.CLAMP)
        corners.color = deep
        disc.color = ink
        ring.color = ink
    }

    /** Turns the filled ring into a loading one, from where it stands. */
    fun load() {
        pulling = false
        turnedBefore = distance * TURN_PER_DP
        spin = animator(0f, 1f, CYCLE_MILLIS, LinearInterpolator()) { phase = it }.apply { repeatCount = ValueAnimator.INFINITE }
    }

    /** The page is new: the ring stops where it is and leaves with the curtain. */
    fun close() {
        spin?.cancel()
        spin = null
    }

    fun reset() {
        spin?.cancel()
        spin = null
        pulling = true
        armed = false
        readying?.cancel()
        ready = 0f
        phase = 0f
        distance = 0f
    }

    private fun animator(from: Float, to: Float, millis: Long, curve: TimeInterpolator, step: (Float) -> Unit): ValueAnimator =
        ValueAnimator.ofFloat(from, to).apply {
            duration = millis
            interpolator = curve
            addUpdateListener {
                step(it.animatedValue as Float)
                invalidate()
            }
            start()
        }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (isShown) spin?.resume() else spin?.pause()
    }

    override fun onDetachedFromWindow() {
        spin?.cancel()
        readying?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val gap = distance * density
        // From the color of the page at the top to the darkest where the page begins, however far that is.
        fade.setScale(1f, max(gap, 1f))
        back.shader?.setLocalMatrix(fade)
        canvas.drawRect(0f, 0f, width.toFloat(), gap, back)
        drawCorners(canvas, gap)
        val alpha = PullRing.alpha(distance)
        if (alpha <= 0f) return
        canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), gap)
        // Past its end the spring swells the ring a little, which is what makes reaching the point feel like a click.
        val size = (0.7f + 0.3f * alpha) * (1f + 0.12f * ready)
        canvas.translate(width / 2f, gap / 2f)
        canvas.scale(size, size)
        disc.alpha = (DISC_ALPHA * alpha * ready.coerceIn(0f, 1f)).toInt()
        canvas.drawCircle(0f, 0f, DISC_DP * density, disc)
        val radius = RING_DP * density
        bounds.set(-radius, -radius, radius, radius)
        ring.alpha = (RING_ALPHA * alpha).toInt()
        val (turned, sweep) = if (pulling) distance * TURN_PER_DP to PullRing.sweep(distance) else PullRing.loading(phase).let { (turn, sweep) -> turnedBefore + turn to sweep }
        canvas.drawArc(bounds, turned - 90f, sweep, false, ring)
        canvas.restore()
    }

    private fun drawCorners(canvas: Canvas, top: Float) {
        val round = PullRing.corner(distance) * density
        if (round < 1f) return
        val right = width.toFloat()
        corner.rewind()
        corner.moveTo(0f, top - 1f)
        corner.lineTo(0f, top + round)
        corner.arcTo(0f, top, 2 * round, top + 2 * round, 180f, 90f, false)
        corner.lineTo(right - round, top)
        corner.arcTo(right - 2 * round, top, right, top + 2 * round, 270f, 90f, false)
        corner.lineTo(right, top - 1f)
        corner.close()
        canvas.drawPath(corner, corners)
    }

    private companion object {
        const val STROKE_DP = 2.5f
        const val RING_DP = 9f
        const val DISC_DP = 18f
        const val DEPTH = 0.07f
        const val DISC_ALPHA = 26f
        const val RING_ALPHA = 200f
        const val TURN_PER_DP = 1.6f
        const val CYCLE_MILLIS = 2_400L
        val READY = MotionCurve.Spring(0.32, 0.55)
    }
}
