package com.ardia.android.ui

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import com.ardia.android.browse.Browser
import com.ardia.android.browse.DownloadOpenActivity
import com.ardia.android.browse.DownloadService
import com.ardia.android.browse.EndedDownload
import com.ardia.android.browse.RunningDownload
import com.ardia.android.browse.fraction
import com.ardia.android.theme.MaterialType
import com.ardia.browser.DownloadOutcome
import com.ardia.design.ArdiaSymbols
import com.ardia.design.LocalReduceMotion
import com.ardia.phone.DownloadNotices
import com.ardia.phone.HapticChoices
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class DownloadFace { Running, Done, Failed }

/**
 * The downloads as they show over a page. A pill says that one began, then shrinks into the menu button, whose ring goes
 * on showing how far they are. The pill comes back to say how a download ended.
 */
@Stable
class DownloadPill {
    internal var running by mutableStateOf<List<RunningDownload>>(emptyList())
    internal var ended by mutableStateOf<EndedDownload?>(null)
    var isOpen by mutableStateOf(false)
        internal set

    /** Also while it comes and goes. */
    var shows by mutableStateOf(false)
        internal set

    /** The middle of the menu button, in the window. */
    internal var menuAt by mutableStateOf<Offset?>(null)
    internal val tuck = Animatable(0f)

    /** Before it opens. A pill that is still on its way to the menu comes back from where it is. */
    internal suspend fun ready() {
        if (!isOpen) tuck.snapTo(0f)
    }

    internal val inMenu by derivedStateOf { running.isNotEmpty() && (!isOpen || tuck.value > RING_FROM) }

    internal val face: DownloadFace?
        get() = when (ended?.outcome) {
            is DownloadOutcome.Finished -> DownloadFace.Done
            is DownloadOutcome.Failed -> DownloadFace.Failed
            null -> if (running.isEmpty()) null else DownloadFace.Running
        }

    private companion object {
        const val RING_FROM = 0.8f
    }
}

val LocalDownloadPill = staticCompositionLocalOf<DownloadPill?> { null }

private const val BEGAN_MS = 3_500L
private const val DONE_MS = 5_000L
private const val FAILED_MS = 8_000L
private const val TUCK_MS = 560
private const val LOOK_MS = 90L
private val PILL_HEIGHT = 56.dp
private val PILL_WIDTH = 380.dp
private val RING = 36.dp
private val MENU_RING = 32.dp

/** Shows [pill]. [quiet] while something is on screen that it shouldn't lie on, such as a video. [hasMenu] where the menu button is there to shrink into. */
@Composable
internal fun DownloadPillHost(browser: Browser, pill: DownloadPill, quiet: Boolean, hasMenu: Boolean, modifier: Modifier, onList: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val accessibility = LocalAccessibilityManager.current
    val still = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val running by browser.downloads.running.collectAsState()
    SideEffect { pill.running = running }
    val newest = running.maxOfOrNull { it.id } ?: 0L
    var seen by remember { mutableLongStateOf(newest) }
    LaunchedEffect(newest) {
        if (newest <= seen) return@LaunchedEffect
        seen = newest
        pill.ready()
        // A small file can be there before this has noticed that it began.
        if ((pill.ended?.notice?.id ?: 0L) < newest) pill.ended = null
        pill.isOpen = true
    }
    LaunchedEffect(browser) {
        browser.downloads.ended.collect { ended ->
            pill.ready()
            pill.ended = ended
            pill.isOpen = true
            HapticChoices.constantFor(if (ended.outcome is DownloadOutcome.Finished) "success" else "error", Build.VERSION.SDK_INT)?.let(view::performHapticFeedback)
        }
    }
    LaunchedEffect(browser) {
        browser.downloads.privateEnds.collect {
            if (pill.ended?.notice?.isPrivate == true) {
                pill.isOpen = false
                pill.ended = null
            }
        }
    }
    val tucks by rememberUpdatedState(hasMenu)
    val close: suspend () -> Unit = {
        if (tucks && pill.ended == null && pill.menuAt != null && !still) pill.tuck.animateTo(1f, tween(TUCK_MS, easing = LinearEasing))
        pill.isOpen = false
        pill.ended = null
    }
    LaunchedEffect(pill.isOpen, pill.ended, newest) {
        if (!pill.isOpen) return@LaunchedEffect
        if (pill.tuck.value > 0f) pill.tuck.animateTo(0f, tween(220, easing = EmphasizedDecelerate))
        val shown = when (pill.face) {
            DownloadFace.Done -> DONE_MS
            DownloadFace.Failed -> FAILED_MS
            else -> BEGAN_MS
        }
        delay(accessibility?.calculateRecommendedTimeoutMillis(shown, containsIcons = true, containsText = true, containsControls = true) ?: shown)
        close()
    }
    // What was cancelled has nothing more to say.
    LaunchedEffect(pill.face == null) { if (pill.face == null) pill.isOpen = false }

    // The words stay while the pill leaves.
    var words by remember { mutableStateOf<PillWords?>(null) }
    pill.face?.let { face -> PillWords.of(face, running, pill.ended).let { SideEffect { words = it } } }
    // The glass has a look at the page before the pill comes, so that it comes in the right colors.
    var looked by remember { mutableStateOf(false) }
    LaunchedEffect(pill.isOpen) {
        if (pill.isOpen) delay(LOOK_MS)
        looked = pill.isOpen
    }
    val shows = remember { MutableTransitionState(false) }
    shows.targetState = pill.isOpen && looked && !quiet && pill.face != null
    val gone = !pill.isOpen && shows.isIdle && !shows.currentState
    SideEffect { pill.shows = !gone }
    if (gone) return
    GlassInk {
        Box(modifier.fillMaxWidth().heightIn(min = PILL_HEIGHT), contentAlignment = Alignment.Center) {
            AnimatedVisibility(
                visibleState = shows,
                enter = if (still) EnterTransition.None else scaleIn(spring(0.72f, 380f), initialScale = 0.86f) + slideInVertically(spring(0.78f, 340f)) { it },
                exit = if (still) ExitTransition.None else slideOutVertically(tween(180, easing = EmphasizedAccelerate)) { it / 2 },
                label = "downloads",
            ) {
                val seen = transition.animateFloat({ tween(160) }, label = "seen") { if (it == EnterExitState.Visible) 1f else 0f }
                val shown = (pill.face?.let { PillWords.of(it, running, pill.ended) } ?: words) ?: return@AnimatedVisibility
                Pill(
                    shown,
                    fraction = running.fraction(),
                    pill = pill,
                    onList = { pill.isOpen = false; pill.ended = null; onList() },
                    onAct = {
                        pill.ended?.let { DownloadService.dismiss(context, it) }
                        when (shown.face) {
                            DownloadFace.Running -> running.forEach { browser.downloads.cancel(it.id) }
                            DownloadFace.Done -> (pill.ended?.outcome as? DownloadOutcome.Finished)?.uri?.let { DownloadOpenActivity.open(context, it) }?.let(browser::notice)
                            DownloadFace.Failed -> pill.ended?.again?.let(browser.downloads::start)
                        }
                        if (shown.face != DownloadFace.Failed) pill.isOpen = false
                        pill.ended = null
                    },
                    onSwipedAway = { scope.launch { close() } },
                    seen = { seen.value },
                )
            }
        }
    }
}

/** What the pill says. [action] is on its button, which cancels with a cross while [face] is running. */
internal data class PillWords(val face: DownloadFace, val title: String, val detail: String, val action: String?) {
    companion object {
        fun of(face: DownloadFace, running: List<RunningDownload>, ended: EndedDownload?): PillWords {
            val name = ended?.notice?.fileName.orEmpty()
            return when (val outcome = ended?.outcome) {
                is DownloadOutcome.Finished -> PillWords(face, name, listOfNotNull("Downloaded", DownloadWords.size(ended.bytes)).joinToString(" · "), "Open".takeIf { outcome.uri != null })
                is DownloadOutcome.Failed -> PillWords(face, DownloadNotices.failedTitle(name), DownloadNotices.FAILURE_WHY[outcome.reason].orEmpty(), "Try Again".takeIf { ended.again != null })
                null -> PillWords(face, DownloadWords.title(running), DownloadWords.progress(running), "Cancel".takeIf { running.size == 1 })
            }
        }
    }
}

@Composable
private fun Pill(words: PillWords, fraction: Float?, pill: DownloadPill, onList: () -> Unit, onAct: () -> Unit, onSwipedAway: () -> Unit, seen: () -> Float) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val pulled = remember { Animatable(0f) }
    var middle by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(Modifier.onGloballyPositioned { middle = it.positionInRoot() + it.size.toSize().center }, contentAlignment = Alignment.Center) {
        val full = minOf(maxWidth, PILL_WIDTH)
        // First the pill closes around its ring, and before that is over it's on its way to the menu button.
        val closed = { smooth(pill.tuck.value / 0.55f) }
        val flown = { smooth((pill.tuck.value - 0.35f) / 0.65f) }
        Box(
            Modifier
                .graphicsLayer {
                    val t = flown()
                    val way = (pill.menuAt ?: middle) - middle
                    // Sideways first, then up, which makes the way there a curve.
                    translationX = way.x * (1f - (1f - t) * (1f - t))
                    translationY = way.y * t + pulled.value
                    val size = lerp(1f, MENU_RING / PILL_HEIGHT, t)
                    scaleX = size
                    scaleY = size
                    alpha = seen() * (1f - smooth((t - 0.8f) / 0.2f)) * (1f - (pulled.value / (PILL_HEIGHT.toPx() * 2f)).coerceIn(0f, 0.6f))
                    // Fading it as a whole would cut its shadow off.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .layout { measurable, _ ->
                    val height = PILL_HEIGHT.roundToPx()
                    val placeable = measurable.measure(Constraints.fixed(lerp(full.toPx(), height.toFloat(), closed()).roundToInt(), height))
                    layout(placeable.width, height) { placeable.place(0, 0) }
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onVerticalDrag = { change, by -> change.consume(); scope.launch { pulled.snapTo((pulled.value + by).coerceAtLeast(0f)) } },
                        onDragCancel = { scope.launch { pulled.animateTo(0f, spring(0.8f, 500f)) } },
                        onDragEnd = {
                            if (pulled.value > 28.dp.toPx()) onSwipedAway()
                            scope.launch { pulled.animateTo(0f, spring(0.8f, 500f)) }
                        },
                    )
                }
                .glass(CircleShape, scheme.surfaceContainer)
                .clip(CircleShape)
                .clickable(onClickLabel = "Show Downloads", onClick = onList),
        ) {
            Row(Modifier.fillMaxHeight().wrapContentWidth(Alignment.Start, unbounded = true).width(full), verticalAlignment = Alignment.CenterVertically) {
                DownloadRing(words.face, fraction, Modifier.padding(horizontal = (PILL_HEIGHT - RING) / 2).size(RING))
                AnimatedContent(
                    words,
                    modifier = Modifier.weight(1f).graphicsLayer { alpha = 1f - smooth(pill.tuck.value / 0.3f) },
                    contentKey = { it.face },
                    transitionSpec = {
                        (fadeIn(tween(240, 90)) + slideInVertically(tween(320, 60, EmphasizedDecelerate)) { it / 3 }) togetherWith (fadeOut(tween(120)) + slideOutVertically(tween(160, easing = EmphasizedAccelerate)) { -it / 3 })
                    },
                    contentAlignment = Alignment.CenterStart,
                    label = "words",
                ) { shown ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(
                            Modifier.weight(1f).padding(end = 8.dp).semantics(mergeDescendants = true) { if (shown.face != DownloadFace.Running) liveRegion = LiveRegionMode.Polite },
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            Text(shown.title, style = MaterialType.titleSmall, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                            // Digits of one width, so that the numbers count up without shaking.
                            Text(shown.detail, style = MaterialType.labelSmall.copy(fontFeatureSettings = "tnum"), color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        val action = shown.action ?: return@Row
                        Box(
                            Modifier.fillMaxHeight().clip(CircleShape).clickable(role = Role.Button, onClick = onAct).padding(horizontal = 10.dp).semantics(mergeDescendants = true) { contentDescription = "$action ${shown.title}" },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (shown.face == DownloadFace.Running) {
                                Box(Modifier.size(32.dp).background(scheme.onSurface.copy(alpha = 0.1f), CircleShape), contentAlignment = Alignment.Center) {
                                    Symbol(ArdiaSymbols.xmark, size = 18.dp, tint = scheme.onSurface)
                                }
                            } else {
                                Box(Modifier.height(34.dp).background(scheme.primary, CircleShape).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                                    Text(action, style = MaterialType.labelLarge, color = scheme.onPrimary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** An arrow that keeps falling inside a ring that fills, and becomes a tick once the file is there. */
@Composable
internal fun DownloadRing(face: DownloadFace, fraction: Float?, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val still = LocalReduceMotion.current
    val filled by animateFloatAsState(if (face == DownloadFace.Running) fraction ?: 0f else 1f, tween(420, easing = LinearEasing), label = "filled")
    val over by animateFloatAsState(if (face == DownloadFace.Running) 0f else 1f, if (still) tween(0) else spring(0.62f, 260f), label = "over")
    val beat = rememberBeat(face == DownloadFace.Running && !still)
    val failed = face == DownloadFace.Failed
    val color = if (failed) scheme.error else scheme.primary
    // The glass can turn the colors around, so the ink goes by the circle that it lies on.
    val ink = if (color.luminance() < 0.4f) Color.White else Color.Black
    val track = scheme.onSurface.copy(alpha = 0.14f)
    val glyph = scheme.onSurface
    val mark = remember { Path() }
    val drawn = remember { Path() }
    val measure = remember { PathMeasure() }
    Box(
        modifier.drawBehind {
            ring(track, color, filled, fraction == null && face == DownloadFace.Running, beat?.value ?: 0f, 2.5.dp.toPx())
            if (over < 1f) fallingArrow(glyph.copy(alpha = glyph.alpha * (1f - over).coerceIn(0f, 1f)), beat?.value)
            if (over > 0f) {
                scale(over) { drawCircle(color) }
                val unit = size.minDimension / 36f
                val stroke = Stroke(3f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round)
                mark.rewind()
                if (failed) {
                    mark.moveTo(18f * unit, 10.5f * unit)
                    mark.lineTo(18f * unit, 19.5f * unit)
                } else {
                    mark.moveTo(11.2f * unit, 18.6f * unit)
                    mark.lineTo(16f * unit, 23.4f * unit)
                    mark.lineTo(25f * unit, 13.4f * unit)
                }
                measure.setPath(mark, false)
                drawn.rewind()
                measure.getSegment(0f, measure.length * ((over - 0.35f) / 0.65f).coerceIn(0f, 1f), drawn, true)
                drawPath(drawn, ink, style = stroke)
                if (failed) drawCircle(ink, 1.7f * unit * over.coerceIn(0f, 1f), Offset(18f * unit, 25f * unit))
            }
        },
    )
}

/** Shows downloads around a button that leads to them, and lets the pill find it. */
@Composable
internal fun Modifier.downloadRing(): Modifier {
    val pill = LocalDownloadPill.current ?: return this
    val scheme = MaterialTheme.colorScheme
    val still = LocalReduceMotion.current
    val shows = pill.inMenu
    val shown by animateFloatAsState(if (shows) 1f else 0f, if (still) tween(160) else spring(if (shows) 0.5f else 0.9f, Spring.StiffnessMediumLow), label = "ring")
    val fraction = pill.running.fraction()
    val filled by animateFloatAsState(fraction ?: 0f, tween(420, easing = LinearEasing), label = "filled")
    val beat = rememberBeat(shows && fraction == null && !still)
    val track = scheme.onSurface.copy(alpha = 0.14f)
    return onGloballyPositioned { pill.menuAt = it.positionInRoot() + it.size.toSize().center }.drawBehind {
        if (shown <= 0f) return@drawBehind
        val side = MENU_RING.toPx()
        scale(lerp(0.6f, 1f, shown)) {
            ring(track.copy(alpha = track.alpha * shown.coerceIn(0f, 1f)), scheme.primary.copy(alpha = shown.coerceIn(0f, 1f)), filled, fraction == null, beat?.value ?: 0f, 2.dp.toPx(), side)
        }
    }
}

@Composable
private fun rememberBeat(runs: Boolean): State<Float>? =
    if (!runs) null else rememberInfiniteTransition(label = "beat").animateFloat(0f, 1f, infiniteRepeatable(tween(BEAT_MS, easing = LinearEasing)), label = "beat")

private const val BEAT_MS = 1_400

private fun DrawScope.ring(track: Color, color: Color, filled: Float, unknown: Boolean, beat: Float, width: Float, side: Float = size.minDimension) {
    val stroke = Stroke(width, cap = StrokeCap.Round)
    val round = Size(side - width, side - width)
    val at = Offset((size.width - round.width) / 2f, (size.height - round.height) / 2f)
    drawCircle(track, round.width / 2f, style = Stroke(width))
    if (unknown) drawArc(color, beat * 360f - 90f, 80f, false, at, round, style = stroke)
    else if (filled > 0f) drawArc(color, -90f, 360f * filled.coerceIn(0f, 1f), false, at, round, style = stroke)
}

/** Comes in from above, rests in the middle and leaves below. Without a [beat] it only rests. */
private fun DrawScope.fallingArrow(color: Color, beat: Float?) {
    val unit = size.minDimension / 36f
    val at = beat ?: 0.5f
    val coming = 1f - EmphasizedDecelerate.transform((at / 0.4f).coerceIn(0f, 1f))
    val going = EmphasizedAccelerate.transform(((at - 0.72f) / 0.28f).coerceIn(0f, 1f))
    val y = (going - coming) * 9f
    val ink = color.copy(alpha = color.alpha * (1f - maxOf(coming, going)).coerceIn(0f, 1f))
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(ink, Offset(x1 * unit, (y1 + y) * unit), Offset(x2 * unit, (y2 + y) * unit), 2.4f * unit, StrokeCap.Round)
    line(18f, 11.5f, 18f, 24f)
    line(12.8f, 19.2f, 18f, 24.3f)
    line(23.2f, 19.2f, 18f, 24.3f)
}

private fun smooth(t: Float): Float = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
