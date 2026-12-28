package com.ardia.android.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Window
import androidx.activity.compose.LocalActivity
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.core.content.edit
import androidx.core.graphics.createBitmap
import com.ardia.android.theme.LocalAppDark
import com.ardia.android.theme.errorInk
import com.ardia.design.LocalReduceMotion
import com.ardia.phone.GlassEffects
import com.ardia.phone.GlassFlow
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.suspendCancellableCoroutine

/** What glass looks through: everything drawn under it, kept as a picture that several pieces of glass can share. */
@Stable
class GlassSource internal constructor(internal val picture: GraphicsLayer) {
    internal var placed: LayoutCoordinates? = null
    internal var drawings by mutableLongStateOf(0L)
}

/** The source for the glass in this part of the interface. Without one, glass is drawn as a solid surface. */
val LocalGlass = compositionLocalOf<GlassSource?> { null }

/** How glass looks, as chosen under Appearance. Opacity is kept with the other settings, blur on this phone. */
object GlassLook {
    const val FILE = "look"
    private const val BLUR = "glass_blur"
    const val DEFAULT_BLUR = 0.5f

    val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    var on by mutableStateOf(supported)
        private set

    /** 0 lets everything through and 1 is solid. */
    var opacity by mutableFloatStateOf(0.5f)

    /** 0 is sharp, 0.5 the usual blur and 1 twice that. */
    var blur by mutableFloatStateOf(DEFAULT_BLUR)

    fun load(context: Context) {
        blur = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getFloat(BLUR, DEFAULT_BLUR)
    }

    fun keepBlur(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit { putFloat(BLUR, blur) }

    fun follow(glass: Boolean, opacity: Float) {
        on = supported && glass
        this.opacity = opacity.coerceIn(0f, 1f)
    }

    /** A blur of nothing isn't allowed, so the sharpest is one that can't be seen. */
    internal fun blurred(px: Float): Float = max(px * blur * 2f, 0.05f)
}

@Composable
fun rememberGlassSource(): GlassSource {
    val picture = rememberGraphicsLayer()
    // Drawn once and then reused. Drawing a web page a second time at another size makes it redraw itself and flash white.
    return remember(picture) { GlassSource(picture.apply { compositingStrategy = CompositingStrategy.Offscreen }) }
}

/** Keeps what this draws for the glass above it. [live] is false while nothing looks through it. */
fun Modifier.glassSource(source: GlassSource, live: Boolean = true): Modifier =
    if (!live || !GlassLook.on) {
        this
    } else {
        // A layer of its own, or the glass above would draw this again each time it draws itself, and the two would never stop.
        onPlaced { source.placed = it }.graphicsLayer {}.drawWithContent {
            source.picture.record { this@drawWithContent.drawContent() }
            drawLayer(source.picture)
            Snapshot.withoutReadObservation { source.drawings += 1 }
        }
    }

/**
 * Liquid glass: the page behind it, blurred, a little richer in color and bent along the edge, under a thin tint and a
 * lit rim. It is drawn at a third of full size, which the blur hides. Falls back to [solid].
 *
 * [clear] is the lighter glass for photos: less blur and tint, and a brighter rim, so the picture runs on through it.
 */
@Composable
fun Modifier.glass(shape: RoundedCornerShape, solid: Color, clear: Boolean = false, liquid: LiquidPill? = null): Modifier {
    val source = LocalGlass.current
    val outline = remember { Path() }
    if (source == null || !GlassLook.on) {
        if (liquid == null) return shadow(2.dp, shape).background(solid)
        // A shadow of its own follows any shape, also on phones without glass.
        return drawBehind {
            liquid.outline(this, shape, outline)
            softShadow(outline, dark = false, reach = 3.dp)
            drawPath(outline, solid)
        }.clip(shape)
    }
    val pane = rememberGlassPane()
    val dark = solid.luminance() < 0.5f
    return onGloballyPositioned { pane.place(source, it) }
        .drawBehind {
            val radius = shape.topStart.toPx(size, this)
            val drop = liquid.outline(this, shape, outline)
            // On a photo the rim already sets the glass apart, and a shadow would only smudge the picture.
            if (!clear) clipPath(outline, ClipOp.Difference) { softShadow(outline, dark) }
            clipPath(outline) {
                pane.draw(this, source, radius, if (clear) CLEAR_BLUR else GLASS_BLUR, if (clear) CLEAR_SCALE else GLASS_SCALE, bends = true, drop)
                drawPath(outline, solid.copy(alpha = GlassLook.opacity * if (clear) CLEAR_TINT else 1f))
                if (clear) drawRect(clearSheen)
            }
            pane.rim(this, radius, dark, drop, outline)
            if (clear) drawRoundRect(clearRim, cornerRadius = CornerRadius(radius), style = Stroke(1.dp.toPx()))
        }
        .clip(shape)
}

/** Writes the shape of the glass as it is now to [path]. Null while it is at rest. */
internal fun LiquidPill?.outline(scope: DrawScope, shape: RoundedCornerShape, path: Path): Drop? {
    val radius = shape.topStart.toPx(scope.size, scope)
    val drop = this?.drop(scope.size)
    if (drop != null) {
        drop.outline(path, radius)
    } else {
        path.rewind()
        path.addRoundRect(RoundRect(scope.size.toRect(), CornerRadius(radius)))
    }
    return drop
}

/** Panels hold small text and can't turn light or dark like the bar does, so the page behind is dimmed or lifted first. */
private fun DrawScope.panelTint(solid: Color) {
    val dark = solid.luminance() < 0.5f
    drawRect((if (dark) Color.Black else Color.White).copy(alpha = (if (dark) 0.6f else 0.4f) * min(1f, GlassLook.opacity * 2f)))
    drawRect(solid.copy(alpha = GlassLook.opacity))
}

/** The denser, flatter glass behind panels that hold text. The caller clips it. */
@Composable
fun Modifier.frost(solid: Color): Modifier {
    val source = LocalGlass.current
    if (source == null || !GlassLook.on) return background(solid)
    val pane = rememberGlassPane()
    return onGloballyPositioned { pane.place(source, it) }.drawBehind {
        pane.draw(this, source, 0f, FROST_BLUR, FROST_SCALE, bends = false)
        panelTint(solid)
    }
}

/** The fill that lifts one part of a piece of glass, such as the address in the bar. */
@Composable
fun glassLift(solid: Color): Color = when {
    LocalGlass.current == null || !GlassLook.on -> solid
    solid.luminance() < 0.5f -> Color.White.copy(alpha = 0.12f)
    else -> Color.White.copy(alpha = 0.5f)
}

private const val TURN_MS = 400L

/**
 * [frost] for menus and sheets. They live in windows of their own, where the page can't be drawn a second time, so they
 * look through a still of it instead.
 */
@Composable
fun Modifier.stillFrost(solid: Color): Modifier {
    val window = LocalActivity.current?.window
    if (!GlassLook.on || window == null) return background(solid)
    val layer = rememberGraphicsLayer()
    var still by remember { mutableStateOf<ImageBitmap?>(null) }
    var at by remember { mutableStateOf(Offset.Zero) }
    val turned = LocalConfiguration.current.orientation
    LaunchedEffect(window, turned) {
        if (still != null) {
            // The phone was turned, and the page needs a moment to lie the other way.
            still = null
            delay(TURN_MS)
        }
        still = window.still()?.asImageBitmap()
    }
    return onGloballyPositioned { at = it.positionOnScreen() }.drawBehind {
        drawRect(solid)
        val behind = still
        if (behind != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            layer.renderEffect = frostEffect(GlassLook.blurred(FROST_BLUR.toPx() * FROST_SCALE)).asComposeRenderEffect()
            layer.record(size = IntSize(behind.width, behind.height)) { drawImage(behind) }
            clipRect { translate(-at.x, -at.y) { scale(1f / FROST_SCALE, Offset.Zero) { drawLayer(layer) } } }
            panelTint(solid)
        }
    }
}

private suspend fun Window.still(): Bitmap? = copyOf(null, (decorView.width * FROST_SCALE).toInt(), (decorView.height * FROST_SCALE).toInt())

private suspend fun Window.copyOf(part: android.graphics.Rect?, width: Int, height: Int): Bitmap? {
    if (!decorView.isAttachedToWindow || width < 1 || height < 1) return null
    val picture = createBitmap(width, height)
    return suspendCancellableCoroutine { done ->
        try {
            PixelCopy.request(this, part, picture, { result -> done.resume(picture.takeIf { result == PixelCopy.SUCCESS }) }, Handler(Looper.getMainLooper()))
        } catch (_: IllegalArgumentException) {
            done.resume(null)
        }
    }
}

/** A flat control with the lit rim of glass, for plain backgrounds where there is nothing to see through it. */
@Composable
fun Modifier.glassPlate(shape: RoundedCornerShape, fill: Color): Modifier {
    if (!GlassLook.on) return clip(shape).background(fill)
    val pane = rememberGlassPane()
    val dark = LocalAppDark.current
    return clip(shape).background(fill).drawWithContent {
        drawContent()
        pane.rim(this, shape.topStart.toPx(size, this), dark)
    }
}

/** Glass swells slightly under a finger. [scale] is its size while held. */
@Composable
fun Modifier.pressLift(scale: () -> Float): Modifier {
    if (LocalReduceMotion.current || LocalFlatBar.current) return this
    var held by remember { mutableStateOf(false) }
    val lift = animateFloatAsState(if (held) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "press")
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            held = true
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                } while (event.changes.any { it.pressed })
            } finally {
                held = false
            }
        }
    }.graphicsLayer {
        scaleX = lerp(1f, scale(), lift.value)
        scaleY = scaleX
    }
}

/**
 * Lets a bar of glass swap to light or dark colors to suit the page behind it. It looks at the page on either side of the
 * bar, a few times a second at most and only while the page changes. A bar on a plain color passes that as [over].
 * It looks away while [moving], for what lies beside the bar then is not the page.
 */
@Composable
fun GlassInk(over: Color? = null, moving: () -> Boolean = { false }, content: @Composable () -> Unit) {
    val source = LocalGlass.current
    val window = LocalActivity.current?.window
    val scheme = MaterialTheme.colorScheme
    val usual = scheme.surface.luminance() < 0.5f
    var dark by remember(usual) { mutableStateOf(usual) }
    var place by remember { mutableStateOf<Rect?>(null) }
    var looked by remember(usual) { mutableStateOf(false) }
    val away by rememberUpdatedState(moving)
    if (source != null && window != null && GlassLook.on) {
        LaunchedEffect(source, window, usual) {
            snapshotFlow { place.takeUnless { away() } to source.drawings }.conflate().collect { (at, _) ->
                // Twice, because the frame that woke this may not be on screen yet, and it can be the last one.
                repeat(2) {
                    val sides = at?.let { window.sides(it) }
                    if (sides != null && !away()) {
                        dark = if (dark) sides < LIGHT_PAGE else sides < DARK_PAGE
                        // The first look settles what the bar starts as, which isn't a change to show.
                        withFrameNanos {}
                        looked = true
                    }
                    delay(INK_PAUSE_MS)
                }
            }
        }
    }
    val turn = if (over != null) over.luminance() < 0.4f != usual else source != null && GlassLook.on && dark != usual
    val flipped = animateFloatAsState(if (turn) 1f else 0f, if (looked || over != null) tween(150) else snap(), label = "ink")
    val t = flipped.value
    val shown = if (t == 0f) scheme else remember(scheme, t) { scheme.turned(t, dark = !usual) }
    Box(Modifier.onGloballyPositioned { place = it.boundsInWindow() }) { MaterialTheme(colorScheme = shown, content = content) }
}

private fun ColorScheme.turned(t: Float, dark: Boolean): ColorScheme {
    val fill = lerp(surfaceContainer, inverseSurface, t)
    val ink = lerp(onSurface, inverseOnSurface, t)
    return copy(
        surface = fill,
        surfaceContainerLowest = fill,
        surfaceContainerLow = fill,
        surfaceContainer = fill,
        surfaceContainerHigh = fill,
        onSurface = ink,
        onSurfaceVariant = lerp(onSurfaceVariant, inverseOnSurface.copy(alpha = 0.85f), t),
        primary = lerp(primary, inversePrimary, t),
        error = lerp(error, errorInk(dark), t),
    )
}

/** How bright the window is just left and right of [bar], from 0 to 1. */
private suspend fun Window.sides(bar: Rect): Float? {
    val strip = android.graphics.Rect(0, (bar.top + bar.height * 0.25f).toInt(), decorView.width, (bar.bottom - bar.height * 0.25f).toInt())
    if (!strip.intersect(0, 0, decorView.width, decorView.height) || strip.isEmpty) return null
    val picture = copyOf(strip, 64, 2) ?: return null
    return (0..1).flatMap { y -> listOf(0, 63).map { x -> Color(picture.getPixel(x, y)).luminance() } }.average().toFloat()
}

/** The hairline that gives a flat surface the same edge as the glass. */
@Composable
fun Modifier.glassEdge(shape: RoundedCornerShape): Modifier =
    border(0.5.dp, if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f), shape)

@Composable
private fun rememberGlassPane(): GlassPane {
    val layer = rememberGraphicsLayer()
    return remember(layer) { GlassPane(layer) }
}

private class GlassPane(private val layer: GraphicsLayer) {
    private var at by mutableStateOf<Offset?>(null)
    private val effects = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) GlassEffects() else null

    fun place(source: GlassSource, here: LayoutCoordinates) {
        at = source.placed?.takeIf { it.isAttached }?.localPositionOf(here, Offset.Zero)
    }

    fun draw(scope: DrawScope, source: GlassSource, radius: Float, blur: Dp, scale: Float, bends: Boolean, drop: Drop? = null) = with(scope) {
        source.drawings
        val at = at ?: return@with
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || size.minDimension < 1f) return@with
        val box = drop?.box ?: size.toRect()
        val flow = drop?.flow ?: GlassFlow.still
        val width = box.width.toInt()
        val height = box.height.toInt()
        val reach = if (bends && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) effects?.reach(width, height, density) ?: 0f else 0f
        // Panels reach the edge of the screen, where there is nothing further out to blur in.
        val margin = if (bends) ceil(max(GlassLook.blurred(blur.toPx()) * 2f, reach + 1f) + abs(flow.crest)).toInt() else 0
        val frosted = frosted(GlassLook.blurred(blur.toPx() * scale), bends)
        val lens = if (bends && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) effects?.lens(width, height, margin, radius, density, scale, SATURATION, flow) else null
        layer.renderEffect = (if (lens == null) frosted else RenderEffect.createChainEffect(lens, frosted)).asComposeRenderEffect()
        layer.record(size = IntSize(ceil((width + margin * 2) * scale).toInt(), ceil((height + margin * 2) * scale).toInt())) {
            scale(scale, Offset.Zero) { translate(margin - at.x - box.left, margin - at.y - box.top) { drawLayer(source.picture) } }
        }
        translate(box.left - margin, box.top - margin) { scale(1f / scale, Offset.Zero) { drawLayer(layer) } }
    }

    fun rim(scope: DrawScope, radius: Float, dark: Boolean, drop: Drop? = null, outline: Path? = null) = with(scope) {
        val line = if (dark) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.45f)
        if (drop != null && outline != null) {
            drawPath(outline, line, style = Stroke(1.dp.toPx()))
        } else {
            drawRoundRect(line, cornerRadius = CornerRadius(radius), style = Stroke(1.dp.toPx()))
        }
        val box = drop?.box ?: size.toRect()
        val flow = drop?.flow ?: GlassFlow.still
        val swell = abs(flow.crest)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            effects?.rim(box.width.toInt(), box.height.toInt(), radius, density, dark, flow)?.let {
                translate(box.left, box.top) { drawRect(ShaderBrush(it), Offset(0f, -swell), Size(box.width, box.height + swell * 2f)) }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun frosted(blurPx: Float, bends: Boolean): RenderEffect {
        val blurred = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
        // The lens boosts the color itself where there is one.
        return if (bends && effects != null) blurred else frostEffect(blurPx)
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private fun frostEffect(blurPx: Float): RenderEffect = RenderEffect.createColorFilterEffect(
    ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(SATURATION) }),
    RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP),
)

private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)

private fun DrawScope.softShadow(outline: Path, dark: Boolean, reach: Dp = 16.dp) {
    shadowPaint.color = Color.Black.toArgb()
    shadowPaint.setShadowLayer(reach.toPx(), 0f, reach.toPx() / 4f, Color.Black.copy(alpha = if (dark) 0.35f else 0.16f).toArgb())
    drawContext.canvas.nativeCanvas.drawPath(outline.asAndroidPath(), shadowPaint)
}

private val GLASS_BLUR = 8.dp
private val FROST_BLUR = 24.dp
private val CLEAR_BLUR = 3.5.dp
private const val CLEAR_SCALE = 0.5f
private const val CLEAR_TINT = 0.6f

/** Light falling on clear glass from above, and caught again along its lower edge. */
private val clearSheen = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.16f), 0.45f to Color.White.copy(alpha = 0.04f), 1f to Color.White.copy(alpha = 0.09f))
private val clearRim = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.55f), 0.5f to Color.White.copy(alpha = 0.10f), 1f to Color.White.copy(alpha = 0.32f))
private const val GLASS_SCALE = 0.33f
private const val FROST_SCALE = 0.25f
private const val SATURATION = 1.5f
private const val INK_PAUSE_MS = 100L

// Apart from each other, so a page in between doesn't make the bar flicker.
private const val DARK_PAGE = 0.12f
private const val LIGHT_PAGE = 0.35f
