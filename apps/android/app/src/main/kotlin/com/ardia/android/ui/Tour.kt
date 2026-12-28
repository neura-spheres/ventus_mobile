package com.ardia.android.ui

import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.ardia.android.browse.Browser
import com.ardia.android.theme.AiMark
import com.ardia.android.theme.LocalAppDark
import com.ardia.android.theme.MaterialType
import com.ardia.android.theme.Scene
import com.ardia.browsing.PageSwipe
import com.ardia.browsing.SwipeDirection
import com.ardia.design.ArdiaSpring
import com.ardia.design.ArdiaSymbols
import com.ardia.design.Corners
import com.ardia.design.LocalProfileLook
import com.ardia.design.LocalReduceMotion
import com.ardia.mobile.SettingKey
import com.ardia.mobile.SettingValue
import com.ardia.phone.HapticChoices
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The practice run through the gestures. Set up offers it, and Settings opens it again. */
object Tour {
    var isOpen by mutableStateOf(false)
}

internal enum class Lesson(val title: String, val body: String, val praise: String, val praiseBody: String) {
    Back("Swipe in from the right edge.", "It takes you back a page. The left edge works too.", "And you’re back.", "No button to reach for. It works on every page."),
    Tabs("Pull the address bar up.", "The page shrinks into your tabs. Let go to see them all.", "There are your tabs.", "Swiping in from the edge and holding brings you here too."),
    Close("Flick a tab up to close it.", "Go on, this one won’t mind.", "Gone with the wind.", "Closed one by mistake? Hold + to bring it back."),
    Bar("Slide across the address bar.", "Left or right takes you to the tab next door.", "Hello, next tab.", "Tap the address to search. Hold it for the page menu."),
}

/**
 * Android's own back gesture works from both edges, and the right one is closer to the thumb. Where there is no such
 * gesture, the right edge of a page goes forward, and only the left one goes back.
 */
private fun Lesson.ask(fromRight: Boolean): Pair<String, String> = when {
    this == Lesson.Back && !fromRight -> "Swipe in from the left edge." to "It takes you back a page."
    this == Lesson.Tabs && AddressBarPlace.top -> "Pull the address bar down." to body
    else -> title to body
}

/**
 * How wide the strip is where Android's own back gesture starts, 0 without one. Some phones have the gesture and still
 * report no strip, so [swipesBack] comes from the navigation bar: a bar without buttons to tap is only there to swipe.
 */
internal fun backStrip(reported: Float, swipesBack: Boolean, usual: Float): Float = if (reported > 0f) reported else if (swipesBack) usual else 0f

/** Where someone is in the tour. After the last lesson comes the goodbye. */
@Stable
internal class TourRun(val lessons: List<Lesson>, at: Int = 0, done: Boolean = false) {
    var at by mutableIntStateOf(at)
        private set
    var done by mutableStateOf(done)
        private set
    val lesson: Lesson? get() = lessons.getOrNull(at)

    fun finish() {
        done = true
    }

    fun next() {
        if (at < lessons.size) at++
        done = false
    }

    /** Back first undoes the move, so that it can be tried again, and then goes to the lesson before. False leaves the tour. */
    fun back(): Boolean {
        if (done) done = false else if (at > 0) at-- else return false
        return true
    }
}

/** What the lesson on screen does with touches that start outside of it. */
@Stable
private class TourHands {
    /** A swipe from the edge, which Android's own back gesture brings on most phones. */
    interface Edge {
        fun begin(x: Float, y: Float, fromRight: Boolean)
        fun move(x: Float, y: Float)

        /** [goesBack] is null when the swipe has to decide that for itself. */
        fun end(lifted: Boolean, goesBack: Boolean?)
    }

    interface Bar {
        fun drag(by: Offset)
        fun end(velocity: Offset, span: Float)
    }

    /** What the page does to the bar on it while it shrinks. */
    var page: GraphicsLayerScope.() -> Unit by mutableStateOf({})

    /** How far the page has shrunk into its card, 0 to 1. */
    var small: () -> Float by mutableStateOf({ 0f })

    var edge: Edge? = null
    var bar: Bar? = null
    var show: () -> Unit = {}
    var touched by mutableStateOf(false)

    /** The edge that the swipes are shown from. */
    var fromRight by mutableStateOf(false)

    /** Where the finger is that holds the string of the kite. */
    var finger by mutableStateOf<Offset?>(null)
    val demo = Demo()
    var hint by mutableStateOf<String?>(null)
}

private object TourLayout {
    val header = 56.dp
    val side = 28.dp
    val text = 480.dp
    val actions = 84.dp
    val cardGap = 14.dp
    val kite = 170.dp
    val cardCorner = 26.dp
}

private val landing = ArdiaSpring(response = 0.42f, dampingFraction = 0.86f)

@Composable
private fun landingSpec(): AnimationSpec<Float> = if (LocalReduceMotion.current) tween(200) else landing.spec()

@Composable
internal fun TourHost(browser: Browser) {
    // Comes back when Android closed Ventus in the middle of it.
    rememberSaveable(saver = Saver<Unit, Boolean>({ Tour.isOpen }, { if (it) Tour.isOpen = true })) {}
    AnimatedVisibility(Tour.isOpen, enter = fadeIn(tween(220)), exit = fadeOut(tween(180))) { TourScreen(browser) { Tour.isOpen = false } }
}

@Composable
private fun TourScreen(browser: Browser, close: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val view = LocalView.current
    val density = LocalDensity.current
    val reduced = LocalReduceMotion.current
    val values by browser.store.settingValues.collectAsState()
    val grid = (values[SettingKey.DECK_GRID] as? SettingValue.Bool)?.v1 == true
    val anywhere = (values[SettingKey.SWIPE_NAVIGATION] as? SettingValue.Text)?.v1 == "anywhere"
    val offered = Lesson.entries
    val run = rememberSaveable(saver = Saver({ listOf(it.at, if (it.done) 1 else 0) }, { TourRun(offered, it[0], it[1] == 1) })) { TourRun(offered) }
    val hands = remember { TourHands() }
    val fromSettings = remember { browser.settingsOpen.value }
    val feel: (String) -> Unit = { name -> HapticChoices.constantFor(name, Build.VERSION.SDK_INT)?.let(view::performHapticFeedback) }
    var loops by remember { mutableIntStateOf(0) }
    val finish: () -> Unit = {
        if (!run.done) {
            loops++
            hands.hint = null
            feel("success")
            run.finish()
        }
    }
    val back: () -> Unit = {
        hands.hint = null
        if (!run.back()) close()
    }
    val swipesBack = remember(view) { runCatching { Settings.Secure.getInt(view.context.contentResolver, "navigation_mode", 0) }.getOrDefault(0) == 2 }
    val systemEdge = with(density) {
        backStrip(
            reported = WindowInsets.systemGestures.getLeft(this, LocalLayoutDirection.current).toFloat(),
            swipesBack = swipesBack || (WindowInsets.navigationBars.getBottom(this) > 0 && WindowInsets.tappableElement.getBottom(this) == 0),
            usual = 24.dp.toPx(),
        )
    }
    BackSwipes(hands, run, back)
    LaunchedEffect(run.at, run.done, hands.touched, reduced) {
        hands.demo.stop()
        val lesson = run.lesson
        hands.demo.lesson = lesson
        if (lesson == null || run.done || hands.touched) return@LaunchedEffect
        if (reduced) hands.demo.stand() else hands.demo.play(flicks = lesson == Lesson.Close)
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(scheme.surface)) {
        val width = constraints.maxWidth.toFloat()
        SideEffect { hands.fromRight = systemEdge > 0f }
        val roomy = maxHeight > 560.dp
        val goodbyeKite = with(density) { WindowInsets.safeDrawing.getTop(this) + (TourLayout.header + TourLayout.kite / 3).toPx() } / constraints.maxHeight
        Box(Modifier.fillMaxSize().pointerInput(width, systemEdge, anywhere) { edgeSwipes(hands, width, systemEdge, anywhere, run) }) {
            AnimatedContent(
                run.at,
                transitionSpec = { fadeIn(tween(if (reduced) 150 else 320)) togetherWith fadeOut(tween(if (reduced) 150 else 200)) },
                // Closing a tab goes on in the very tabs that pulling opened.
                contentKey = { if (offered.getOrNull(it) == Lesson.Close) it - 1 else it },
                label = "lesson",
            ) { at ->
                val current = run.at == at
                // A finished lesson stays as it is while it leaves.
                val done = run.at > at || (current && run.done)
                when (val lesson = offered.getOrNull(at)) {
                    Lesson.Back -> BackLesson(hands, current, done, finish)
                    Lesson.Tabs, Lesson.Close -> TabsLesson(lesson, current, done, grid, roomy, hands, feel, finish)
                    Lesson.Bar -> BarLesson(hands, current, done, finish)
                    null -> Goodbye(roomy)
                }
            }
            val lesson = run.lesson
            Kite(
                home = if (lesson == null) Offset(0.5f, goodbyeKite) else if (roomy) Offset(0.74f, 0.42f) else Offset(0.82f, 0.45f),
                flying = lesson == Lesson.Back || lesson == Lesson.Bar || (lesson == null && roomy) || (lesson == Lesson.Tabs && !run.done),
                loops = loops,
                modifier = Modifier.fillMaxSize(),
                tied = lesson != null,
            ) { if ((lesson == Lesson.Bar || lesson == Lesson.Tabs) && AddressBarPlace.top) null else if (hands.touched) hands.finger else hands.demo.fingers.firstOrNull()?.takeIf { hands.demo.seen > 0.5f } }
        }
        val barShown = run.lesson.let { it == Lesson.Back || it == Lesson.Bar || (it == Lesson.Tabs && !run.done) }
        AnimatedVisibility(barShown, enter = fadeIn(tween(220)), exit = fadeOut(tween(150)), modifier = Modifier.fillMaxSize()) { PracticeBar(hands, run) }
        TourHeader(run, hands, close, Modifier.align(Alignment.TopCenter))
        val barRoom = if (AddressBarPlace.top || (!barShown && !roomy) || run.lesson == null) 0.dp else Bar.height + Bar.inset
        TourActions(run, hands, barRoom, if (fromSettings) "Done" else "Start Browsing", close, Modifier.align(Alignment.BottomCenter))
        DemoFingers(hands.demo, Modifier.fillMaxSize())
    }
}

/** Brings Android's own back gesture to the lesson. The back button and any other way back leave the lesson instead. */
@Composable
private fun BackSwipes(hands: TourHands, run: TourRun, back: () -> Unit) {
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher ?: return
    val currentBack by rememberUpdatedState(back)
    DisposableEffect(dispatcher, hands, run) {
        val callback = object : OnBackPressedCallback(true) {
            private var following = false
            private val learning get() = hands.edge != null && run.lesson != null && !run.done

            override fun handleOnBackStarted(backEvent: BackEventCompat) {
                following = learning && backEvent.touchX.isFinite() && backEvent.swipeEdge != BackEventCompat.EDGE_NONE
                if (!following) return
                hands.finger = Offset(backEvent.touchX, backEvent.touchY)
                hands.touched = true
                hands.edge?.begin(backEvent.touchX, backEvent.touchY, fromRight = backEvent.swipeEdge == BackEventCompat.EDGE_RIGHT)
            }

            override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                if (!following || !backEvent.touchX.isFinite()) return
                hands.finger = Offset(backEvent.touchX, backEvent.touchY)
                hands.edge?.move(backEvent.touchX, backEvent.touchY)
            }

            override fun handleOnBackCancelled() = end(lifted = false)

            override fun handleOnBackPressed() {
                if (following) return end(lifted = true)
                // Before Android 14, and on some later phones, a swipe says nothing until it is over.
                if (learning && (hands.fromRight || run.lesson == Lesson.Back)) hands.edge?.end(lifted = true, goesBack = true) else currentBack()
            }

            private fun end(lifted: Boolean) {
                if (following) hands.edge?.end(lifted, goesBack = lifted)
                following = false
                hands.touched = false
            }
        }
        dispatcher.addCallback(callback)
        onDispose { callback.remove() }
    }
}

/** Swipes from the edge where Android has no gesture of its own there, by the same rules as on a real page. */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.edgeSwipes(hands: TourHands, width: Float, systemEdge: Float, anywhere: Boolean, run: TourRun) = awaitEachGesture {
    val down = awaitFirstDown()
    val edge = hands.edge
    if (edge == null || run.done || PageSwipe.startsInSystemStrip(down.position.x, width, systemEdge, systemEdge)) return@awaitEachGesture
    var begun = false
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
        if (change == null || change.isConsumed) {
            if (begun) edge.end(lifted = false, goesBack = false)
            break
        }
        if (!change.pressed) {
            if (begun) edge.end(lifted = true, goesBack = null)
            break
        }
        val moved = change.position - down.position
        if (!begun) {
            if (moved.getDistance() <= viewConfiguration.touchSlop) continue
            val way = PageSwipe.direction(!anywhere, moved.x, moved.y, down.position.x, width, PageSwipe.EDGE_DP * density, true, true, false, false, systemLeft = systemEdge, systemRight = systemEdge)
            // On a page a swipe to the left goes forward.
            if (way != SwipeDirection.Back) {
                hands.hint = "Start at the very edge, on the ${if (hands.fromRight) "right" else "left"}."
                break
            }
            begun = true
            hands.finger = change.position
            hands.touched = true
            edge.begin(down.position.x, down.position.y, fromRight = false)
        }
        change.consume()
        hands.finger = change.position
        edge.move(change.position.x, change.position.y)
    }
    hands.touched = false
}

@Composable
private fun TourHeader(run: TourRun, hands: TourHands, close: () -> Unit, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier.graphicsLayer {
            // A bar at the top comes down over it with the page.
            if (AddressBarPlace.top && run.lesson == Lesson.Tabs) hands.small().let { alpha = (abs(it - 0.5f) * 10f - 4f).coerceIn(0f, 1f) }
        }.widthIn(max = 640.dp).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing).padding(top = topBarRoom()).height(TourLayout.header).padding(start = TourLayout.side, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).clearAndSetSemantics { contentDescription = if (run.lesson == null) "Tour finished" else "Step ${run.at + 1} of ${run.lessons.size}" }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            run.lessons.forEachIndexed { index, _ ->
                val current = index == run.at
                val wide by animateFloatAsState(if (current) 28f else 8f, landingSpec(), label = "stepWidth")
                val filled by animateFloatAsState(if (index < run.at || (current && run.done)) 1f else 0f, tween(300), label = "stepFill")
                Box(Modifier.size(wide.dp.coerceAtLeast(0.dp), 8.dp).clip(Corners.pill).background(scheme.onSurface.copy(alpha = if (current) 0.28f else 0.16f))) {
                    Box(Modifier.fillMaxSize().graphicsLayer { alpha = filled }.background(scheme.primary))
                }
            }
        }
        if (run.lesson != null) TextButton(close) { Text("Skip") }
    }
}

@Composable
private fun topBarRoom() = if (AddressBarPlace.top) AddressBarPlace.strip else 0.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TourActions(run: TourRun, hands: TourHands, barRoom: Dp, last: String, close: () -> Unit, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val over = run.lesson == null
    Box(modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = barRoom).widthIn(max = TourLayout.text).fillMaxWidth().heightIn(min = TourLayout.actions).padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
        AnimatedContent(over || run.done, transitionSpec = { fadeIn(tween(200, delayMillis = 60)) togetherWith fadeOut(tween(90)) }, contentAlignment = Alignment.Center, label = "action") { ready ->
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (ready) {
                    val size = ButtonDefaults.MediumContainerHeight
                    Button(if (over) close else run::next, Modifier.fillMaxWidth().heightIn(min = size), colors = ButtonDefaults.buttonColors(scheme.onSurface, scheme.surface), contentPadding = ButtonDefaults.contentPaddingFor(size)) {
                        Text(if (over) last else "Next", style = ButtonDefaults.textStyleFor(size))
                    }
                } else {
                    Button({ hands.show() }, colors = ButtonDefaults.buttonColors(scheme.surfaceContainerLowest, scheme.onSurface)) { Text("Show Me") }
                }
            }
        }
    }
}

/** The real bar, which only takes the one move that is being learned. */
@Composable
private fun BoxScope.PracticeBar(hands: TourHands, run: TourRun) {
    val liquid = rememberLiquidPill()
    val place = remember { Place() }
    val lesson = run.lesson
    val demo = hands.demo
    val density = LocalDensity.current
    val beside = with(density) { (if (AddressBarPlace.top) Bar.topHeight + Bar.gap / 2 else Bar.height + Bar.gap).toPx() }
    /** Pulls the address the way a finger went from [from] to [to] on the screen, along the one line that the lesson is about. */
    val pull: (Offset, Offset) -> Unit = { from, to ->
        val moved = to - from
        liquid.pull(if (lesson == Lesson.Tabs) 0f else moved.x, if (lesson == Lesson.Tabs) moved.y else 0f, to.x - place.onScreen(Offset.Zero).x - beside)
    }
    LaunchedEffect(demo, lesson) {
        if (lesson != Lesson.Bar && lesson != Lesson.Tabs) return@LaunchedEffect
        // The finger fades from the moment it lets go.
        snapshotFlow { if (demo.seen == 1f) demo.reach else null }.collect { reach ->
            val (from, to) = demo.routes[lesson]?.firstOrNull() ?: return@collect
            if (reach == null) { if (!hands.touched) liquid.release() } else pull(from, from + (to - from) * reach)
        }
    }
    Box(Modifier.fillMaxSize().graphicsLayer { if (lesson == Lesson.Tabs) hands.page(this) }) {
        BarPlace(top = AddressBarPlace.top) {
            PageBar(
                PageBarModel(host = "Practice Page", iconUrl = null, pageUrl = null, isPrivate = false, insecure = false, tabCount = 3, progress = 0f, loading = false),
                emptyList(), {}, {}, {}, {}, {}, {}, {}, {},
                modifier = Modifier.clearAndSetSemantics {},
                liquid = liquid,
            )
        }
    }
    // Touches land where the bar rests, wherever the demonstration has taken it.
    Box(Modifier.fillMaxSize()) {
        BarPlace(top = AddressBarPlace.top) {
            Box(
                Modifier.fillMaxWidth().height(barHeight()).onPlaced { place.coordinates = it }.pointerInput(lesson) {
                    val tracker = VelocityTracker()
                    var from = Offset.Zero
                    var last = Offset.Zero
                    val begin: (Offset) -> Unit = {
                        tracker.resetTracking()
                        from = place.onScreen(it)
                        last = from
                        hands.finger = from.takeIf { lesson == Lesson.Tabs }
                        hands.touched = hands.bar != null && !run.done
                    }
                    val end: (Offset, Float) -> Unit = { velocity, span ->
                        if (hands.touched) hands.bar?.end(velocity, span)
                        hands.touched = false
                        liquid.release()
                    }
                    val lift: () -> Unit = { end(tracker.calculateVelocity().let { Offset(it.x, it.y) }, size.width - beside * 2) }
                    val cancel: () -> Unit = { end(Offset.Zero, Float.MAX_VALUE) }
                    val drag: (PointerInputChange, Float) -> Unit = { change, _ ->
                        change.consume()
                        val at = place.onScreen(change.position)
                        place.track(change, tracker)
                        if (hands.touched) {
                            if (lesson == Lesson.Tabs) hands.finger = at
                            hands.bar?.drag(at - last)
                            pull(from, at)
                        }
                        last = at
                    }
                    if (lesson == Lesson.Tabs) detectVerticalDragGestures(begin, lift, cancel, drag) else detectHorizontalDragGestures(begin, lift, cancel, drag)
                },
            )
        }
    }
}

/** A page that says what to do on it. [read] is false for one that only shows from behind. */
@Composable
private fun TourPage(title: String, body: String, scene: Scene?, modifier: Modifier = Modifier, hint: String? = null, read: Boolean = true, onText: (Int) -> Unit = {}, drift: () -> Float = { 0f }) {
    val surface = MaterialTheme.colorScheme.surface
    Box(modifier.fillMaxSize().then(if (read) Modifier else Modifier.clearAndSetSemantics {})) {
        scene?.let { Scenery(it, surface, Modifier.fillMaxSize(), drift = drift) }
        Column(Modifier.align(Alignment.TopCenter).onSizeChanged { onText(it.height) }.windowInsetsPadding(WindowInsets.safeDrawing)) { TourWords(title, body, hint) }
    }
}

@Composable
private fun ColumnScope.TourWords(title: String, body: String, hint: String?) {
    val short = LocalConfiguration.current.screenHeightDp < 560
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.align(Alignment.CenterHorizontally).widthIn(max = 640.dp).fillMaxWidth().padding(top = topBarRoom() + TourLayout.header + 12.dp, start = TourLayout.side, end = TourLayout.side),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, Modifier.semantics { heading() }, style = MaterialType.headlineMedium.copy(fontSize = if (short) 26.sp else 34.sp, lineHeight = if (short) 32.sp else 40.sp, fontWeight = FontWeight.Bold, lineBreak = LineBreak.Heading), color = scheme.onSurface)
        Crossfade(hint ?: body, animationSpec = tween(180), label = "hint") { shown ->
            Text(shown, Modifier.widthIn(max = TourLayout.text).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialType.bodyLarge.copy(fontSize = 18.sp, lineHeight = 26.sp, lineBreak = LineBreak.Heading), color = if (shown == hint) scheme.primary else scheme.onSurfaceVariant)
        }
    }
}

/** How far the demonstration goes, in shares of the width. */
private const val PEEK = 0.42f

/** A point that lies [across] shares of the width away from the edge that the swipe comes from. */
private fun edgePoint(size: Size, fromRight: Boolean, across: Float, down: Float) = Offset(size.width * (if (fromRight) 1f - across else across), size.height * down)

@Composable
private fun BackLesson(hands: TourHands, current: Boolean, done: Boolean, finish: () -> Unit) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val spec = landingSpec()
    val currentFinish by rememberUpdatedState(finish)
    val gone = remember { Animatable(if (done) 1f else 0f) }
    var size by remember { mutableStateOf(Size.Zero) }
    LaunchedEffect(done) { if (!done && gone.value > 0f) gone.animateTo(0f, spec) }
    DisposableEffect(hands, current) {
        if (!current) return@DisposableEffect onDispose {}
        val go: () -> Unit = {
            scope.launch { gone.animateTo(1f, spec) }
            currentFinish()
        }
        val edge = object : TourHands.Edge {
            private val tracker = VelocityTracker()
            private var from = 0f
            private var travel = 0f
            private var turned = false

            override fun begin(x: Float, y: Float, fromRight: Boolean) {
                from = x
                travel = 0f
                turned = fromRight
                tracker.resetTracking()
            }

            override fun move(x: Float, y: Float) {
                // Android also takes the right edge for its back gesture. The page always leaves to the right.
                travel = if (turned) from - x else x - from
                tracker.addPosition(SystemClock.uptimeMillis(), Offset(travel, 0f))
                scope.launch { gone.snapTo((travel / size.width.coerceAtLeast(1f)).coerceIn(0f, 1f)) }
            }

            override fun end(lifted: Boolean, goesBack: Boolean?) {
                val velocity = tracker.calculateVelocity().x / density
                if (lifted && goesBack ?: PageSwipe.commits(travel / density, velocity, PageSwipe.COMMIT_DP, PageSwipe.FLICK_COMMIT_DP)) return go()
                hands.hint = "Almost. Swipe a little further."
                scope.launch { gone.animateTo(0f, spec) }
            }
        }
        hands.edge = edge
        hands.show = go
        onDispose { if (hands.edge === edge) hands.edge = null }
    }
    val demo = hands.demo
    val fromRight = hands.fromRight
    val route = edgePoint(size, fromRight, 0.05f, 0.60f) to edgePoint(size, fromRight, 0.05f + PEEK, 0.57f)
    SideEffect { if (size != Size.Zero) demo.routes[Lesson.Back] = listOf(route) }
    val shown = { (gone.value + demo.reach * PEEK).coerceIn(0f, 1f) }
    Box(
        Modifier.fillMaxSize().onSizeChanged {
            size = Size(it.width.toFloat(), it.height.toFloat())
        },
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer { translationX = -PageSwipe.PARALLAX * size.width * (1f - shown()) }) { TourPage(Lesson.Back.praise, Lesson.Back.praiseBody, Scene.Dawn, read = done, drift = { shown() - 1f }) }
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = PageSwipe.SHADE * (1f - shown()) }.background(Color.Black))
        TourPage(
            Lesson.Back.ask(fromRight).first, Lesson.Back.ask(fromRight).second, Scene.Lake,
            Modifier.graphicsLayer {
                translationX = size.width * shown()
                shadowElevation = if (shown() > 0f) 16.dp.toPx() else 0f
            },
            hint = hands.hint,
            read = !done,
            drift = shown,
        )
    }
}

/** Pulling the bar shrinks the page into its place among the tabs, and closing then throws it out of there. */
@Composable
private fun TabsLesson(lesson: Lesson, current: Boolean, done: Boolean, grid: Boolean, roomy: Boolean, hands: TourHands, feel: (String) -> Unit, finish: () -> Unit) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val spec = landingSpec()
    val closing = lesson == Lesson.Close
    val currentFinish by rememberUpdatedState(finish)
    val currentFeel by rememberUpdatedState(feel)
    val top = AddressBarPlace.top
    val calm = LocalReduceMotion.current
    val screen = LocalWindowInfo.current.containerSize.height.toFloat()
    /** 0 is the whole page and 1 is a card among the others. */
    var shrunk by remember { mutableFloatStateOf(if (closing || done) 1f else 0f) }
    val aside = remember { Animatable(0f) }
    val thrown = remember { Animatable(if (closing && done) 1f else 0f) }
    val lift = remember { Animatable(0f) }
    var words by remember { mutableIntStateOf(0) }
    var way by remember { mutableStateOf<Job?>(null) }
    val settle: (Float) -> Unit = { to ->
        way?.cancel()
        way = scope.launch {
            launch { aside.animateTo(0f, spec) }
            animate(shrunk, to, animationSpec = spec) { value, _ -> shrunk = value }
        }
    }
    LaunchedEffect(closing, done) {
        if (!closing || !done) {
            lift.snapTo(0f)
            launch { thrown.animateTo(0f, spec) }
        }
        settle(if (closing || done) 1f else 0f)
    }
    DisposableEffect(hands, closing, current, screen, calm) {
        if (!current) return@DisposableEffect onDispose {}
        if (closing) {
            hands.show = {
                scope.launch { thrown.animateTo(1f, spec) }
                currentFinish()
            }
            return@DisposableEffect onDispose {}
        }
        val bar = object : TourHands.Bar {
            private var moved = Offset.Zero
            private var opens = false
            private val away get() = (if (top) moved.y else -moved.y).coerceAtLeast(0f)

            private fun opens(speed: Float) = if (calm) away / density.density > BarPull.CALM_OPENS_DP else BarPull.opens(away / density.density, speed / density.density)

            override fun drag(by: Offset) {
                way?.cancel()
                moved += by
                if (!calm) {
                    shrunk = BarPull.progress(away, screen)
                    scope.launch { aside.snapTo(moved.x * 0.6f) }
                }
                val now = opens(0f)
                if (now != opens) currentFeel(if (now) "thresholdArm" else "thresholdDisarm")
                opens = now
            }

            override fun end(velocity: Offset, span: Float) {
                val opened = opens(if (top) velocity.y else -velocity.y)
                moved = Offset.Zero
                opens = false
                settle(if (opened) 1f else 0f)
                if (opened) currentFinish() else hands.hint = "Almost. Pull a little further."
            }
        }
        hands.bar = bar
        hands.show = {
            settle(1f)
            currentFinish()
        }
        onDispose { if (hands.bar === bar) hands.bar = null }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val insets = WindowInsets.safeDrawing
        val room = with(density) { insets.getBottom(this) + (TourLayout.actions + if (roomy) Bar.height else 0.dp).toPx() }
        val above = words + with(density) { 20.dp.toPx() }
        // The cards take what the words and the button leave.
        val scale = ((height - room - above) / height).coerceIn(0.2f, 0.62f)
        val middle = above + (height - room - above) / 2f
        val step = width * scale + with(density) { TourLayout.cardGap.toPx() }
        val demo = hands.demo
        val small = { if (closing) shrunk else (shrunk + demo.reach * HELD).coerceAtMost(1.05f) }
        val raised = { if (closing) demo.reach * height * scale * 0.17f else 0f }
        val route = if (closing) Offset(width / 2f, middle + height * scale * 0.1f).let { it to if (grid) it + Offset(width * 0.22f, 0f) else it - Offset(0f, height * scale * 0.17f) }
        else Offset(width / 2f, density.barMiddle(insets, height)).let { it to it + Offset(0f, height * if (top) PULLED else -PULLED) }
        SideEffect { demo.routes[lesson] = listOf(route) }
        ClassicDeckBackdrop(LocalProfileLook.current, LocalAppDark.current, null, Modifier.fillMaxSize())
        Box(Modifier.graphicsLayer { alpha = ((small() - HELD) / (1f - HELD)).coerceIn(0f, 1f) }) {
            val praises = done || !closing
            TourPage(if (praises) lesson.praise else if (grid) "Swipe a tab aside to close it." else lesson.title, if (praises) lesson.praiseBody else lesson.body, null, hint = hands.hint.takeIf { closing }, read = closing || done, onText = { words = it })
        }
        fun Modifier.card(x: () -> Float, y: () -> Float = { 0f }, size: () -> Float = small, seen: () -> Float = { 1f }) = graphicsLayer {
            val t = size()
            val s = lerp(1f, scale, t)
            scaleX = s
            scaleY = s
            translationX = x()
            translationY = (middle - height / 2f) * t + y()
            alpha = seen()
            shape = Corners.of(TourLayout.cardCorner * t.coerceIn(0f, 1f) / s)
            clip = t > 0f
            shadowElevation = 12.dp.toPx() * t.coerceIn(0f, 1f)
        }
        val away = { (1f - small()) * width * 0.5f }
        Site("A weekend in the dunes", Scene.Desert, Modifier.card({ -step - away() }, size = { 1f }, seen = { small().coerceIn(0f, 1f) }))
        Site("Pine trees, a field guide", Scene.Forest, Modifier.card({ (step + away()) * (1f - thrown.value) }, size = { 1f }, seen = { small().coerceIn(0f, 1f) }))
        val transform: GraphicsLayerScope.() -> Unit = {
            val t = small()
            val s = lerp(1f, scale, t)
            scaleX = s
            scaleY = s
            translationX = aside.value * shrunk.coerceIn(0f, 1f)
            translationY = (middle - height / 2f) * t
            alpha = 1f - (t / HELD).coerceIn(0f, 1f)
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }
        SideEffect {
            if (current && !closing) {
                hands.page = transform
                hands.small = small
            }
        }
        Box(
            Modifier
                .card(
                    x = { aside.value * shrunk.coerceIn(0f, 1f) + if (grid) raised() + lift.value + thrown.value * width * (if (lift.value < 0f) -1f else 1f) else 0f },
                    y = { if (grid) 0f else lift.value - raised() - thrown.value * height },
                    seen = { 1f - thrown.value },
                )
                .pointerInput(closing, done, grid, height, scale) {
                    if (done) return@pointerInput
                    if (!closing) return@pointerInput detectVerticalDragGestures { _, _ -> hands.hint = onTheBar(top) }
                    val tracker = VelocityTracker()
                    var travelled = 0f
                    val begin: (Offset) -> Unit = {
                        tracker.resetTracking()
                        travelled = lift.value
                        hands.touched = true
                    }
                    val drag: (Long, Float) -> Unit = { at, amount ->
                        // The card is drawn smaller, and so are the distances on it.
                        travelled += amount * scale
                        tracker.addPosition(at, Offset(travelled, 0f))
                        scope.launch { lift.snapTo(if (grid || travelled < 0f) travelled else travelled * 0.2f) }
                    }
                    val drop: () -> Unit = {
                        hands.touched = false
                        val velocity = tracker.calculateVelocity().x / density.density
                        val gone = if (grid) TabGridGeometry.swipeCloses(travelled / density.density, velocity, width * scale / density.density) else DeckGeometry.throwsAway(travelled / (height * scale), velocity)
                        if (gone) {
                            scope.launch { thrown.animateTo(1f, spec) }
                            currentFinish()
                        } else {
                            hands.hint = if (grid) "A little further, or a little faster." else if (travelled >= 0f) "The other way. Flick it up." else "A little further up, or a little faster."
                            scope.launch { lift.animateTo(0f, spec) }
                        }
                    }
                    if (grid) detectHorizontalDragGestures(begin, drop, drop) { change, by -> change.consume(); drag(change.uptimeMillis, by) }
                    else detectVerticalDragGestures(begin, drop, drop) { change, by -> change.consume(); drag(change.uptimeMillis, by) }
                },
        ) {
            Crossfade(closing, animationSpec = tween(250), label = "card") { flickable ->
                if (flickable) Site(if (grid) "Swipe me away" else "Flick me up", Scene.Dawn)
                else TourPage(Lesson.Tabs.ask(true).first, Lesson.Tabs.ask(true).second, Scene.Dawn, hint = hands.hint, read = !done)
            }
        }
    }
}

/** How small the page gets in the demonstration before the finger lets go, and how far that finger goes, in heights of the screen. */
private const val HELD = 0.55f
private const val PULLED = 0.2f

/** Where the middle of the address bar lies on a screen of [height]. */
private fun Density.barMiddle(insets: WindowInsets, height: Float): Float =
    if (AddressBarPlace.top) insets.getTop(this) + (Bar.topInset + Bar.topHeight / 2).toPx() else height - insets.getBottom(this) - (Bar.inset + Bar.height / 2).toPx()

private fun onTheBar(top: Boolean) = if (top) "On the address bar, up at the top." else "On the address bar, down at the bottom."

/** Somebody's page, for the tabs. It is drawn small, so its words are large. */
@Composable
private fun Site(title: String, scene: Scene, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Box(modifier.fillMaxSize().clearAndSetSemantics {}) {
        Scenery(scene, scheme.surface, Modifier.fillMaxSize(), top = 0.5f)
        Text(title, Modifier.padding(36.dp).padding(top = 28.dp), style = MaterialType.headlineMedium.copy(fontSize = 52.sp, lineHeight = 56.sp, fontWeight = FontWeight.Bold), color = scheme.onSurface)
    }
}

@Composable
private fun BarLesson(hands: TourHands, current: Boolean, done: Boolean, finish: () -> Unit) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val spec = landingSpec()
    val currentFinish by rememberUpdatedState(finish)
    val offset = remember { Animatable(if (done) -1f else 0f) }
    var width by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(done) { if (!done && offset.value != 0f) offset.animateTo(0f, spec) }
    DisposableEffect(hands, current) {
        if (!current) return@DisposableEffect onDispose {}
        val go: (Float) -> Unit = { side ->
            scope.launch { offset.animateTo(side, spec) }
            currentFinish()
        }
        val bar = object : TourHands.Bar {
            private var at = 0f

            override fun drag(by: Offset) {
                at = (at + by.x).coerceIn(-width, width)
                val shown = at / width
                scope.launch { offset.snapTo(shown) }
            }

            override fun end(velocity: Offset, span: Float) {
                val side = TabSwipePhysics.snapTarget(at, velocity.x, width, true, true, span * TabSwipePhysics.COMMIT_FRACTION, with(density) { TabSwipePhysics.OPPOSING_VELOCITY_DP.dp.toPx() })
                at = 0f
                if (side != 0) return go(side.toFloat())
                hands.hint = "Keep sliding, right across."
                scope.launch { offset.animateTo(0f, spec) }
            }
        }
        hands.bar = bar
        hands.show = { go(-1f) }
        onDispose { if (hands.bar === bar) hands.bar = null }
    }
    val top = AddressBarPlace.top
    val demo = hands.demo
    val shown = { (offset.value - demo.reach * 0.3f).coerceIn(-1f, 1f) }
    val insets = WindowInsets.safeDrawing
    Box(
        Modifier.fillMaxSize().onSizeChanged {
            width = it.width.toFloat()
            val y = density.barMiddle(insets, it.height.toFloat())
            demo.routes[Lesson.Bar] = listOf(Offset(it.width * 0.66f, y) to Offset(it.width * 0.36f, y))
        }.pointerInput(done) {
            if (!done) detectHorizontalDragGestures { _, _ -> hands.hint = onTheBar(top) }
        },
    ) {
        TourPage(
            Lesson.Bar.title, Lesson.Bar.body, Scene.Dusk,
            Modifier.graphicsLayer {
                translationX = TabSwipePhysics.outgoingPose(shown() * size.width, size.width, true, true, 1f).x
            },
            hint = hands.hint,
            read = !done,
        )
        listOf(1f, -1f).forEach { side ->
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    val at = shown()
                    alpha = if (at * side > 0f) 1f else 0f
                    translationX = (at - side) * size.width
                    shadowElevation = 16.dp.toPx()
                },
            ) { TourPage(Lesson.Bar.praise, Lesson.Bar.praiseBody, if (side < 0f) Scene.Forest else Scene.Desert, read = done && offset.targetValue == side, drift = { shown() - side }) }
        }
    }
}

@Composable
private fun Goodbye(roomy: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(scheme.surface)) {
        Scenery(Scene.Dusk, scheme.surface, Modifier.fillMaxSize(), top = 0.72f)
        Column(Modifier.align(Alignment.Center).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = topBarRoom() + TourLayout.header, bottom = TourLayout.actions).widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = TourLayout.side), horizontalAlignment = Alignment.CenterHorizontally) {
            // The kite flies here.
            if (roomy) Spacer(Modifier.height(TourLayout.kite))
            Text("You’ve got it.", Modifier.semantics { heading() }, style = MaterialType.headlineMedium.copy(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold), color = scheme.onSurface)
            Spacer(Modifier.height(8.dp))
            Text("A few more things to find on your way:", style = MaterialType.bodyLarge, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            CardRows(
                listOf<@Composable () -> Unit>(
                    { Find(AiMark, "Browse for Me", "Ask a question and get one clear answer from the web.") },
                    { Find(ArdiaSymbols.ellipsis, "Page Menu", "Sum up a long page, read without clutter, find words, and more.") },
                    { Find(ArdiaSymbols.eyes, "Incognito", "In your tabs, tap the eyes. Nothing is kept.") },
                    { Find(ArdiaSymbols.handDrawFill, "Learn the Gestures", "Do this again any time in Settings, General.") },
                ),
            )
        }
    }
}

@Composable
private fun Find(symbol: ImageVector, title: String, body: String) {
    SettingsNavRow(title, detail = body, leading = { SettingsIconBadge(symbol) })
}
