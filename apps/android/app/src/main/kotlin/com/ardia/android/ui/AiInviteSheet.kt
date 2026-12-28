package com.ardia.android.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.ardia.android.reading.AiInvite
import com.ardia.android.reading.BuiltInAi
import com.ardia.android.theme.AiMark
import com.ardia.android.theme.MaterialType
import com.ardia.android.theme.Scene
import com.ardia.design.Corners
import com.ardia.design.LocalReduceMotion
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Offers to set up AI the first time something needs it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AiInviteSheet(openSettings: () -> Unit) {
    if (AiInvite.asked == null) return
    // It may come up right after typing.
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { keyboard?.hide() }
    val scheme = MaterialTheme.colorScheme
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val status by BuiltInAi.status.collectAsState()
    val coming = status.states.entries.firstOrNull { it.value is BuiltInAi.State.Downloading }
    // The download may end while this is open.
    val ready = status.now == BuiltInAi.State.Ready
    fun leave(then: () -> Unit) {
        scope.launch { sheet.hide() }.invokeOnCompletion { if (it == null) then() }
    }
    GlassSheet(onDismissRequest = { AiInvite.later() }, sheetState = sheet) {
        Column(
            Modifier.align(Alignment.CenterHorizontally).widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (LocalConfiguration.current.screenHeightDp >= 560) PagesToAnswer(Modifier.padding(top = 12.dp, bottom = 24.dp))
            Text("Long pages, short answers.", Modifier.semantics { heading() }, style = MaterialType.headlineMedium, color = scheme.onSurface, textAlign = TextAlign.Center)
            Text(
                when {
                    ready -> "Your free AI is ready on this phone. You can pick another one, or connect your own."
                    coming != null -> "Your free AI is on its way to this phone. You can pick another one, or connect your own."
                    status.recommended != null -> "Choose the AI that writes them. One runs right on your phone, for free."
                    else -> "Choose the AI that writes them. Connect the one you already use."
                },
                Modifier.padding(top = 10.dp), style = MaterialType.bodyLarge, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            val model = coming?.key ?: status.used.takeIf { ready } ?: status.recommended
            if (model != null) {
                val fraction = (coming?.value as? BuiltInAi.State.Downloading)?.fraction
                Column(Modifier.padding(top = 20.dp).settingsCard().fillMaxWidth().padding(16.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(model.title, style = MaterialType.rowTitle, color = scheme.onSurface)
                            Text(if (fraction != null) "Downloading" else if (ready) "Ready" else "The best fit for this phone", style = MaterialType.rowDetail, color = scheme.onSurfaceVariant)
                        }
                        Text(if (fraction == null) model.size else "${(fraction * 100).roundToInt()}%", style = MaterialType.rowDetail, color = scheme.onSurfaceVariant)
                    }
                    if (fraction != null) LinearProgressIndicator({ fraction }, Modifier.fillMaxWidth().clearAndSetSemantics {}, drawStopIndicator = {})
                }
            }
            Button(
                onClick = { leave { AiInvite.setUp(openSettings) } },
                modifier = Modifier.padding(top = 24.dp).fillMaxWidth().heightIn(min = 54.dp),
                shape = Corners.pill,
                colors = ButtonDefaults.buttonColors(containerColor = scheme.onSurface, contentColor = scheme.surface),
            ) { Text("Set Up AI", style = MaterialType.titleMedium) }
            TextButton(onClick = { leave { AiInvite.later() } }, Modifier.padding(top = 4.dp).heightIn(min = 48.dp)) { Text("Not Now", style = MaterialType.titleMedium) }
        }
    }
}

private val PAGE_WIDTH = 100.dp
private val PAGE_HEIGHT = 136.dp
private val PICTURE = 58.dp
private val ANSWER_WIDTH = 264.dp
private val ANSWER_HEIGHT = 128.dp
private const val LENGTH_MS = 2_700

/** What AI does here, once: three pages come together, and their lines become one short answer. */
@Composable
private fun PagesToAnswer(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val still = LocalReduceMotion.current
    val time = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) {
        // The sheet arrives first, and the keyboard leaves.
        delay(420)
        time.animateTo(1f, tween(LENGTH_MS, easing = LinearEasing))
    }
    fun part(from: Float, to: Float) = ((time.value - from) / (to - from)).coerceIn(0f, 1f)
    fun rise(order: Int) = Settle.transform(part(order * 0.05f, 0.24f + order * 0.05f))
    fun gather() = FastOutSlowInEasing.transform(part(0.44f, 0.64f))
    val paper = if (LocalOnGlass.current) scheme.settingsCard.copy(alpha = 1f) else scheme.settingsCard
    val edge = scheme.outlineVariant
    val words = scheme.surfaceContainerHighest
    Box(modifier.fillMaxWidth().height(168.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        listOf(Scene.Dawn to -1f, Scene.Forest to 1f).forEachIndexed { index, (scene, side) ->
            Column(
                Modifier.size(PAGE_WIDTH, PAGE_HEIGHT).graphicsLayer {
                    val up = rise(index)
                    val away = 1f - gather()
                    translationX = side * 84.dp.toPx() * up * away
                    translationY = (1f - up) * 90.dp.toPx() + 8.dp.toPx() * away
                    rotationZ = side * 9f * up * away
                    alpha = up.coerceIn(0f, 1f) * (1f - part(0.54f, 0.64f))
                }.clip(Corners.tile).background(paper).border(1.dp, edge, Corners.tile),
            ) {
                Scenery(scene, paper, Modifier.fillMaxWidth().height(PICTURE), top = 0.4f)
                Canvas(Modifier.fillMaxSize()) { pageLines().forEach { (at, wide) -> drawRoundRect(words, at - Offset(0f, PICTURE.toPx()), wide, CornerRadius(wide.height / 2f)) } }
            }
        }
        // The page in front is drawn whole, because it is the one that turns into the answer.
        Canvas(Modifier.size(ANSWER_WIDTH, ANSWER_HEIGHT).graphicsLayer {
            translationY = (1f - rise(2)) * 90.dp.toPx()
            alpha = rise(2).coerceIn(0f, 1f)
        }) {
            val open = gather()
            val face = Size(lerp(PAGE_WIDTH.toPx(), size.width, open), lerp(PAGE_HEIGHT.toPx(), size.height, open))
            val corner = Offset((size.width - face.width) / 2f, (size.height - face.height) / 2f)
            val round = CornerRadius(lerp(12.dp.toPx(), 22.dp.toPx(), open))
            drawRoundRect(edge, corner - Offset(1.dp.toPx(), 1.dp.toPx()), Size(face.width + 2.dp.toPx(), face.height + 2.dp.toPx()), round)
            drawRoundRect(paper, corner, face, round)
            pageLines().forEachIndexed { index, (at, wide) ->
                val left = 38.dp.toPx()
                val top = 54.dp.toPx() + index * 23.dp.toPx()
                val answers = index < ANSWER.size
                val target = Size(size.width * ANSWER.getOrElse(index) { 0.3f }, 9.dp.toPx())
                val from = corner + at
                val spot = if (answers) Offset(lerp(from.x, left, open), lerp(from.y, top, open)) else from
                val shape = if (answers) Size(lerp(wide.width, target.width, open), lerp(wide.height, target.height, open)) else wide
                drawRoundRect(words, spot, shape, CornerRadius(shape.height / 2f), alpha = if (answers) 1f else 1f - part(0.44f, 0.52f))
                if (!answers) return@forEachIndexed
                val written = FastOutSlowInEasing.transform(part(0.68f + index * 0.07f, 0.84f + index * 0.07f))
                if (written <= 0f) return@forEachIndexed
                drawRoundRect(lerp(paper, scheme.onSurface, 0.72f), spot, Size(shape.width * written, shape.height), CornerRadius(shape.height / 2f))
                drawCircle(scheme.primary, 3.5.dp.toPx() * Settle.transform(part(0.66f + index * 0.07f, 0.76f + index * 0.07f)), Offset(23.dp.toPx(), top + shape.height / 2f))
            }
        }
        Box(Modifier.size(PAGE_WIDTH, PAGE_HEIGHT).graphicsLayer {
            translationY = (1f - rise(2)) * 90.dp.toPx()
            alpha = rise(2).coerceIn(0f, 1f) * (1f - part(0.42f, 0.5f))
        }.clip(Corners.tile)) { Scenery(Scene.Lake, paper, Modifier.fillMaxWidth().height(PICTURE), top = 0.4f) }
        Symbol(
            AiMark,
            Modifier.graphicsLayer {
                val shown = Settle.transform(part(0.58f, 0.74f))
                translationX = -(ANSWER_WIDTH / 2 - 32.dp).toPx()
                translationY = -(ANSWER_HEIGHT / 2 - 29.dp).toPx()
                scaleX = shown
                scaleY = shown
                rotationZ = (1f - shown) * -24f
                alpha = part(0.58f, 0.64f)
            },
            size = 28.dp,
        )
    }
}

/** Where the lines on a page are, from its corner. */
private fun Density.pageLines(): List<Pair<Offset, Size>> = listOf(0.78f, 0.7f, 0.8f, 0.62f, 0.44f).mapIndexed { index, share ->
    Offset(10.dp.toPx(), (PICTURE + 11.dp + 13.dp * index).toPx()) to Size(PAGE_WIDTH.toPx() * share, 5.dp.toPx())
}

private val ANSWER = listOf(0.72f, 0.62f, 0.5f)

/** Goes a little too far and comes back, like paper put down. */
private val Settle = CubicBezierEasing(0.3f, 1.32f, 0.5f, 1f)
