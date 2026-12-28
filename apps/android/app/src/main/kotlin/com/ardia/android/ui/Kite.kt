package com.ardia.android.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.ardia.android.theme.KiteColors
import com.ardia.android.theme.LocalAppDark
import com.ardia.android.theme.Scene
import com.ardia.android.theme.SceneNight
import com.ardia.design.LocalReduceMotion
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val HILLS = 5

/** [drift] moves the far hills less than the near ones, in shares of the width. */
@Composable
internal fun Scenery(scene: Scene, sky: Color, modifier: Modifier = Modifier, top: Float = 0.56f, drift: () -> Float = { 0f }) {
    val dark = LocalAppDark.current
    Spacer(
        modifier.clipToBounds().drawWithCache {
            fun tone(color: Color) = if (dark) lerp(color, SceneNight, 0.54f) else color
            val low = tone(scene.low)
            val air = Brush.verticalGradient(0f to sky, (top * 0.5f) to sky, (top + 0.06f) to low, startY = 0f, endY = size.height)
            val hills = List(HILLS) { index ->
                val depth = index / (HILLS - 1f)
                val base = size.height * (top + (0.93f - top) * depth * depth.coerceAtLeast(0.55f))
                val high = size.height * (0.030f + 0.014f * sin(scene.seed * 3f + index))
                val path = Path().apply {
                    moveTo(-size.width * 0.2f, size.height)
                    for (step in 0..STEPS) {
                        val x = -0.2f + 1.4f * step / STEPS
                        val wave = sin(x * (3.1f + index * 0.9f) + scene.seed + index * 1.7f) + 0.45f * sin(x * (7.3f - index * 0.6f) + scene.seed * 2f + index)
                        lineTo(x * size.width, base + wave * high)
                    }
                    lineTo(size.width * 1.2f, size.height)
                    close()
                }
                val color = tone(lerp(scene.far, scene.near, depth))
                // Mist gathers at the foot of each hill.
                path to Brush.verticalGradient(0f to color, 1f to lerp(color, low, 0.55f * (1f - depth)), startY = base - high, endY = base + size.height * 0.2f)
            }
            val sun = Offset(size.width * (0.22f + 0.1f * sin(scene.seed)), size.height * (top - 0.03f))
            val sunRadius = size.minDimension * 0.085f
            val sunColor = if (dark) lerp(low, Color.White, 0.55f) else lerp(scene.low, Color.White, 0.72f)
            onDrawBehind {
                drawRect(air)
                drawCircle(sunColor, sunRadius, sun)
                hills.forEachIndexed { index, (path, brush) -> translate(left = drift() * size.width * 0.03f * (HILLS - index)) { drawPath(path, brush) } }
            }
        },
    )
}

private const val STEPS = 72

/** Plays the move over and over until someone tries it. The page follows [reach], as it would follow a real finger. */
@Stable
internal class Demo {
    /** Where each finger goes down and where it is let go. Each lesson keeps its own, for one is still on its way out as the next comes in. */
    val routes = mutableStateMapOf<Lesson, List<Pair<Offset, Offset>>>()
    var lesson by mutableStateOf<Lesson?>(null)
    var reach by mutableFloatStateOf(0f)
        private set
    var seen by mutableFloatStateOf(0f)
        private set
    private var way by mutableFloatStateOf(0f)

    val fingers: List<Offset> get() = routes[lesson].orEmpty().map { (from, to) -> from + (to - from) * way }

    suspend fun play(flicks: Boolean) = kotlinx.coroutines.coroutineScope {
        while (true) {
            delay(700)
            way = 0f
            animate(0f, 1f, animationSpec = tween(200)) { value, _ -> seen = value }
            delay(140)
            animate(0f, 1f, animationSpec = if (flicks) tween(420, easing = CubicBezierEasing(0.4f, 0f, 0.7f, 1f)) else tween(850, easing = FastOutSlowInEasing)) { value, _ ->
                way = value
                reach = value
            }
            if (!flicks) delay(180)
            launch { animate(1f, 0f, animationSpec = tween(200)) { value, _ -> seen = value } }
            animate(1f, 0f, animationSpec = tween(460, easing = EmphasizedDecelerate)) { value, _ -> reach = value }
            delay(700)
        }
    }

    suspend fun stop() {
        val from = reach
        seen = 0f
        if (from > 0f) animate(from, 0f, animationSpec = tween(140)) { value, _ -> reach = value }
    }

    /** Where nothing may move, the finger only stands where it has to go down. */
    fun stand() {
        way = 0f
        seen = 1f
    }
}

@Composable
internal fun DemoFingers(demo: Demo, modifier: Modifier = Modifier) {
    Spacer(
        modifier.drawBehind {
            val shown = demo.seen
            if (shown <= 0f) return@drawBehind
            demo.fingers.forEach { at ->
                val radius = 23.dp.toPx() * (1.4f - 0.4f * shown)
                val shade = radius * 1.5f
                drawCircle(Brush.radialGradient(0.5f to Color.Black.copy(alpha = 0.22f * shown), 1f to Color.Transparent, center = at + Offset(0f, 3.dp.toPx()), radius = shade), shade, at + Offset(0f, 3.dp.toPx()))
                drawCircle(KiteColors.finger.copy(alpha = 0.38f * shown), radius, at)
                drawCircle(Color.White.copy(alpha = shown), radius, at, style = Stroke(3.dp.toPx()))
            }
        },
    )
}

/**
 * A kite on a string. [hand] holds the string, and while nobody does it is tied to the ground. [home] is where it flies, in
 * shares of the size. A new [loops] makes it turn a loop. It flies free when it isn't [tied], and leaves to the side when it isn't [flying].
 */
@Composable
internal fun Kite(home: Offset, flying: Boolean, loops: Int, modifier: Modifier = Modifier, tied: Boolean = true, ground: Offset = Offset(0.1f, 0.84f), hand: () -> Offset? = { null }) {
    val still = LocalReduceMotion.current
    val density = LocalDensity.current.density
    val flight = remember { Flight() }
    var size by remember { mutableStateOf(Size.Zero) }
    var frame by remember { mutableLongStateOf(0L) }
    val loop = remember { Animatable(1f) }
    val string by animateFloatAsState(if (tied) 1f else 0f, tween(400), label = "string")
    val currentHome by rememberUpdatedState(home)
    val currentFlying by rememberUpdatedState(flying)
    val currentHand by rememberUpdatedState(hand)
    LaunchedEffect(loops) {
        if (loops > 0 && !still) {
            loop.snapTo(0f)
            loop.animateTo(1f, tween(1_150, easing = CubicBezierEasing(0.35f, 0f, 0.3f, 1f)))
        }
    }
    LaunchedEffect(size, still, if (still) home to flying else null) {
        if (size == Size.Zero) return@LaunchedEffect
        if (still) flight.at = Offset.Zero
        flight.start(size, currentHome, ground, currentFlying && still, density)
        if (still) {
            repeat(90) { flight.step(1 / 60f, 0f, size, currentHome, ground, null, currentFlying, density) }
            frame++
            return@LaunchedEffect
        }
        var before = withFrameNanos { it }
        val began = before
        while (true) {
            if (!currentFlying && flight.isAway(size, density)) {
                snapshotFlow { currentFlying }.first { it }
                before = withFrameNanos { it }
            }
            val now = withFrameNanos { it }
            flight.step(((now - before) / 1e9f).coerceIn(0f, 0.032f), (now - began) / 1e9f, size, currentHome, ground, currentHand(), currentFlying, density)
            before = now
            frame = now
        }
    }
    Spacer(
        modifier.onSizeChanged { size = Size(it.width.toFloat(), it.height.toFloat()) }.drawBehind {
            if (frame != 0L) draw(flight, loop.value, string)
        },
    )
}

private const val KNOTS = 14

/** The kite is a weight on a spring, its tail a chain that hangs behind it in the wind. */
private class Flight {
    var at = Offset.Zero
    var end = Offset.Zero
    var lean = 0f
    val tail = Array(KNOTS) { Offset.Zero }
    private var speed = Offset.Zero
    private var endSpeed = Offset.Zero

    fun start(size: Size, home: Offset, ground: Offset, there: Boolean, density: Float) {
        if (at != Offset.Zero) return
        at = if (there) Offset(home.x * size.width, home.y * size.height) else Offset(size.width + 180f * density, home.y * size.height)
        end = Offset(ground.x * size.width, ground.y * size.height)
        tail.indices.forEach { tail[it] = at + Offset(-6f, 8f) * (it * density) }
    }

    fun isAway(size: Size, density: Float) = at.x > size.width + 160f * density

    fun step(seconds: Float, time: Float, size: Size, home: Offset, ground: Offset, hand: Offset?, flying: Boolean, density: Float) {
        if (seconds <= 0f) return
        val anchor = Offset(ground.x * size.width, ground.y * size.height)
        val held = hand ?: anchor
        val endPull = (held - end) * 210f - endSpeed * 29f
        endSpeed += endPull * seconds
        end += endSpeed * seconds
        val sway = Offset(sin(time * 0.9f) * 9f + sin(time * 2.3f) * 3f, cos(time * 1.3f) * 7f + sin(time * 3.1f) * 2f) * density
        val pulled = (end - anchor).let { Offset(it.x * 0.16f, it.y * 0.28f) }
        val wanted = if (flying) Offset(home.x * size.width, home.y * size.height) + sway + pulled else Offset(size.width + 220f * density, home.y * size.height * 0.7f)
        val pull = (wanted - at) * 15f - speed * 4.6f
        speed += pull * seconds
        at += speed * seconds
        val turned = (speed.x / density * 0.055f).coerceIn(-32f, 32f) + 14f + sin(time * 1.7f) * 3f
        lean += (turned - lean) * (1f - kotlin.math.exp(-7f * seconds))
        var before = at + turn(Offset(0f, 42f * density), lean)
        val link = 9f * density
        for (index in tail.indices) {
            // The wind takes the tail along, and it ripples from the kite to its end.
            val ripple = sin(time * 5.2f - index * 0.62f) * (0.8f + index * 0.22f)
            val blown = tail[index] + Offset(-80f + ripple * 20f, 150f + ripple * 26f) * (density * seconds)
            val away = blown - before
            val length = away.getDistance().coerceAtLeast(0.01f)
            tail[index] = before + away * (link / length)
            before = tail[index]
        }
    }
}

private fun turn(point: Offset, degrees: Float): Offset {
    val a = degrees * PI.toFloat() / 180f
    return Offset(point.x * cos(a) - point.y * sin(a), point.x * sin(a) + point.y * cos(a))
}

private fun DrawScope.draw(flight: Flight, loop: Float, tied: Float) {
    if (flight.isAway(size, density)) return
    fun looped(share: Float): Offset {
        val angle = share.coerceIn(0f, 1f) * 2f * PI.toFloat()
        return Offset(sin(angle), cos(angle) - 1f) * 58.dp.toPx()
    }
    val at = flight.at + looped(loop)
    val string = Path().apply {
        moveTo(at.x, at.y)
        val middle = (at + flight.end) / 2f
        val slack = (flight.end - at).getDistance() * 0.13f
        quadraticTo(middle.x + slack * 0.35f, middle.y + slack, flight.end.x, flight.end.y)
    }
    drawPath(string, Color.White.copy(alpha = 0.85f * tied), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
    drawPath(string, Color.Black.copy(alpha = 0.22f * tied), style = Stroke(0.8.dp.toPx(), cap = StrokeCap.Round))
    val tail = Path().apply {
        val from = at + turn(Offset(0f, 40.dp.toPx()), flight.lean + 360f * -loop)
        moveTo(from.x, from.y)
        var before = from
        flight.tail.forEachIndexed { index, knot ->
            // In a loop the end of the tail comes after the kite.
            val here = knot + if (loop < 1f) looped(loop - index * 0.018f) else Offset.Zero
            val middle = (before + here) / 2f
            quadraticTo(before.x, before.y, middle.x, middle.y)
            before = here
        }
    }
    drawPath(tail, Brush.linearGradient(listOf(KiteColors.blue, KiteColors.cyan), at, flight.tail.last() + Offset(1f, 1f)), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
    listOf(4, 8, 12).forEach { index ->
        if (loop >= 1f) bow(flight.tail[index], flight.tail[index] - flight.tail[index - 1], if (index == 8) KiteColors.cyan else KiteColors.violet)
    }
    translate(at.x, at.y) {
        rotate(flight.lean - 360f * loop, Offset.Zero) {
            val top = Offset(0f, -38.dp.toPx())
            val right = Offset(29.dp.toPx(), -8.dp.toPx())
            val bottom = Offset(0f, 44.dp.toPx())
            val left = Offset(-29.dp.toPx(), -8.dp.toPx())
            val cross = Offset(0f, -8.dp.toPx())
            facet(Brush.linearGradient(listOf(KiteColors.lilac, KiteColors.violet), top, left), top, cross, left)
            facet(Brush.linearGradient(listOf(KiteColors.iris, KiteColors.blue), top, right), top, right, cross)
            facet(Brush.linearGradient(listOf(KiteColors.violet, KiteColors.indigo), left, bottom), left, cross, bottom)
            facet(Brush.linearGradient(listOf(KiteColors.cyan, KiteColors.blue), right, bottom), cross, right, bottom)
            val spar = Path().apply {
                moveTo(left.x, left.y)
                quadraticTo(-9.dp.toPx(), -1.dp.toPx(), 0f, 15.dp.toPx())
                quadraticTo(9.dp.toPx(), -1.dp.toPx(), right.x, right.y)
                quadraticTo(13.dp.toPx(), 1.dp.toPx(), 0f, 25.dp.toPx())
                quadraticTo(-13.dp.toPx(), 1.dp.toPx(), left.x, left.y)
                close()
            }
            drawPath(spar, Color.White)
        }
    }
}

private fun DrawScope.facet(brush: Brush, a: Offset, b: Offset, c: Offset) = drawPath(
    Path().apply {
        moveTo(a.x, a.y)
        lineTo(b.x, b.y)
        lineTo(c.x, c.y)
        close()
    },
    brush,
)

private fun DrawScope.bow(at: Offset, along: Offset, color: Color) {
    translate(at.x, at.y) {
        rotate(atan2(along.y, along.x) * 180f / PI.toFloat(), Offset.Zero) {
            val wide = 3.4.dp.toPx()
            val high = 8.dp.toPx()
            facet(SolidColor(color), Offset.Zero, Offset(-wide, -high), Offset(wide, -high))
            facet(SolidColor(color), Offset.Zero, Offset(-wide, high), Offset(wide, high))
        }
    }
}
