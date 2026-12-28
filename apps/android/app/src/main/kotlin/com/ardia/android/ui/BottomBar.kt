package com.ardia.android.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.ardia.android.browse.SearchOrigin
import com.ardia.android.theme.LocalBarLook
import com.ardia.android.theme.MaterialType
import com.ardia.design.ArdiaSymbols
import com.ardia.design.Corners
import kotlin.math.roundToInt

val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

fun tabCountLabel(count: Int): String = if (count > 99) "99+" else count.toString()

@Composable
fun BoxScope.BarPlace(modifier: Modifier = Modifier, top: Boolean = false, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = modifier
            .align(if (top) Alignment.TopCenter else Alignment.BottomCenter)
            .windowInsetsPadding(if (top) WindowInsets.statusBars else WindowInsets.navigationBars)
            .padding(horizontal = if (top) Bar.topEdge else Bar.edge)
            .padding(bottom = if (top) 0.dp else Bar.inset)
            .widthIn(max = 640.dp)
            .fillMaxWidth(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        CompositionLocalProvider(LocalFlatBar provides top) { content() }
    }
}

/** A row of separate pieces of glass, each made with [barPiece]. */
@Composable
fun BarSurface(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = modifier.fillMaxWidth().height(barHeight()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(barGap()),
        content = content,
    )
}

@Composable
internal fun barHeight(): Dp = if (LocalFlatBar.current) Bar.topHeight else Bar.height

@Composable
private fun barGap(): Dp = if (LocalFlatBar.current) Bar.gap / 2 else Bar.gap

/**
 * One floating piece of the bar. All of them share a single glass and a single color. In a flat bar only the [field] has a
 * fill, which leaves with [shown]. A finger pulls one with a [liquid] out of shape.
 */
@Composable
fun Modifier.barPiece(field: Boolean = false, liquid: LiquidPill? = null, shown: () -> Float = { 1f }): Modifier {
    if (!LocalFlatBar.current) return glass(CircleShape, barFill(), liquid = liquid)
    val fill = MaterialTheme.colorScheme.onSurface
    val outline = remember { Path() }
    return drawBehind {
        if (!field) return@drawBehind
        liquid.outline(this, CircleShape, outline)
        drawPath(outline, fill.copy(alpha = 0.08f * shown()))
    }.clip(CircleShape)
}

@Composable
fun barFill(): Color = MaterialTheme.colorScheme.surfaceContainer.let { fill -> LocalBarLook.current.tint?.compositeOver(fill) ?: fill }

@Composable
fun plusMenuFill(): Color = MenuDefaults.groupStandardContainerColor.let { fill -> LocalBarLook.current.menuTint?.compositeOver(fill) ?: fill }

@Composable
fun LoadWash(progress: Float, loading: Boolean, modifier: Modifier = Modifier) {
    val shown by animateFloatAsState(if (loading) progress.coerceIn(0.08f, 1f) else 0f, tween(if (loading) 250 else 350, easing = Emphasized), label = "wash")
    val tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    Box(modifier.drawBehind { if (shown > 0f) drawRect(tint, size = Size(size.width * shown, size.height)) })
}

data class PageBarModel(
    val host: String,
    val iconUrl: String?,
    val pageUrl: String?,
    val isPrivate: Boolean,
    val insecure: Boolean,
    val tabCount: Int,
    val progress: Float,
    val loading: Boolean,
)

private val open: State<Float> = mutableFloatStateOf(0f)

/**
 * Tabs, the address and a new tab, each its own piece of glass. As [fold] goes from 0 to 1 the round buttons slip into the
 * address while it shrinks to a small capsule. The address itself is one text that stays in the middle and only scales.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PageBar(
    model: PageBarModel,
    recentTabs: List<Pair<String, String>>,
    onTabs: () -> Unit,
    onPickTab: (String) -> Unit,
    onNewTab: () -> Unit,
    onCloseTab: () -> Unit,
    onAddress: () -> Unit,
    onMenu: () -> Unit,
    onStep: (Int) -> Unit,
    onSwipeToTabs: () -> Unit,
    pager: TabSwipeController? = null,
    modifier: Modifier = Modifier,
    fold: State<Float> = open,
    collapsed: Boolean = false,
    onExpand: () -> Unit = {},
    liquid: LiquidPill = rememberLiquidPill(),
) {
    val haptics = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    var tabsMenu by remember { mutableStateOf(false) }
    val top = LocalFlatBar.current
    val whole = barHeight()
    val gap = barGap()
    Layout(
        content = {
            Box(Modifier.pressLift { 1.08f }.barPiece()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .combinedClickable(
                            enabled = !collapsed,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onTabs()
                            },
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                tabsMenu = true
                            },
                        )
                        .semantics { contentDescription = "Tabs, ${model.tabCount} ${if (model.tabCount == 1) "tab" else "tabs"}" },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
                            .height(20.dp)
                            .border(1.75.dp, scheme.onSurface, Corners.control)
                            .padding(horizontal = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(tabCountLabel(model.tabCount), style = MaterialType.labelSmall, color = scheme.onSurface)
                    }
                }
                ExpressiveMenu(expanded = tabsMenu, onDismissRequest = { tabsMenu = false }) {
                    recentTabs.forEach { (id, title) ->
                        menuItem(text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, onClick = {
                            tabsMenu = false
                            onPickTab(id)
                        })
                    }
                    if (recentTabs.isNotEmpty()) nextGroup()
                    menuItem(text = { Text(if (model.isPrivate) "New Incognito Tab" else "New Tab") }, leadingIcon = { Symbol(ArdiaSymbols.plus) }, onClick = {
                        tabsMenu = false
                        onNewTab()
                    })
                    menuItem(text = { Text("Close Tab") }, leadingIcon = { Symbol(ArdiaSymbols.xmark) }, onClick = {
                        tabsMenu = false
                        onCloseTab()
                    })
                }
            }
            Box(Modifier.barPiece().then(LocalBarLook.current.plusTint?.takeUnless { top }?.let { Modifier.background(it) } ?: Modifier), contentAlignment = Alignment.Center) {
                BarIconButton(ArdiaSymbols.plus, if (model.isPrivate) "New Incognito Tab" else "New Tab", { if (!collapsed) onNewTab() }, tint = scheme.onSurface)
            }
            Box(
                Modifier
                    .pressLift { lerp(1.02f, 1.05f, fold.value.coerceIn(0f, 1f)) }
                    .searchAnchor(SearchOrigin.Page)
                    .barPiece(field = true, liquid) { 1f - fold.value.coerceIn(0f, 1f) }
                    .then(if (pager != null) Modifier.tabSwipeGesture(pager, onStep, onSwipeToTabs, down = top, liquid) else Modifier)
                    .combinedClickable(
                        onClick = if (collapsed) onExpand else onAddress,
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onMenu()
                        },
                    )
                    .semantics { contentDescription = if (collapsed) "Show Toolbar, ${model.host}" else "Address, ${model.host}" },
            ) {
                LoadWash(model.progress, model.loading, Modifier.matchParentSize())
            }
            Row(
                Modifier.clearAndSetSemantics {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AddressGlyph(model)
                Text(model.host, style = MaterialType.bodyLarge, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BarIconButton(ArdiaSymbols.ellipsis, "Page Menu", { if (!collapsed) onMenu() }, tint = scheme.onSurface, size = Bar.fieldIcon, modifier = Modifier.downloadRing().rotate(90f))
        },
        // The address takes its own swipes. This one is for the buttons beside it.
        modifier = modifier
            .deckPullGesture(pager, top, onSwipeToTabs)
            .graphicsLayer {
                // The spring runs a little past its end. The glass stretches with it instead of changing size.
                val past = fold.value.coerceIn(0f, 1f) - fold.value
                scaleX = 1f + past * 0.8f
                scaleY = 1f - past * 0.4f
            },
    ) { pieces, constraints ->
        val (tabs, plus, field, address, menu) = pieces
        val t = fold.value.coerceIn(0f, 1f)
        val tall = whole.roundToPx()
        val beside = tall + gap.roundToPx()
        val inset = Bar.pillSideInset.roundToPx()
        val menuSize = Bar.touchTarget.roundToPx()
        val wide = constraints.maxWidth
        // The icons in the buttons are smaller than their touch area, so a name may reach a little way into it.
        val room = minOf(wide - beside * 2 - inset - (menuSize - 10.dp.roundToPx()), ((Bar.pillMaxWidth.roundToPx() - inset * 2) / PILL_SCALE).roundToInt())
        val name = address.measure(Constraints(maxWidth = room.coerceAtLeast(0)))
        // A flat field has no shape left when it's folded, so it keeps its width and stays easy to tap.
        val folded = if (top) wide - beside * 2 else minOf((name.width * PILL_SCALE).roundToInt() + inset * 2, wide)
        val width = if (top) wide else lerp(wide, folded, t)
        val height = lerp(tall, (if (top) Bar.topFolded else Bar.pillHeight).roundToPx(), t)
        val fieldWidth = lerp(wide - beside * 2, folded, t)
        val middle = field.measure(Constraints.fixed(fieldWidth, height))
        val round = Constraints.fixed(tall, tall)
        val sides = 1f - smoothStep(t / ScrollFold.BUTTONS_GONE)
        layout(width, height) {
            fun side(piece: Placeable, x: Int) = piece.placeRelativeWithLayer(x, (height - tall) / 2) {
                alpha = sides
                translationX = liquid.push(right = x > 0)
                // Glass throws its shadow past its own edge, which any other way of fading would cut off.
                compositingStrategy = CompositingStrategy.ModulateAlpha
                scaleX = lerp(1f, 0.6f, t)
                scaleY = scaleX
            }
            val left = tabs.measure(round)
            val right = plus.measure(round)
            if (sides > 0f) {
                side(left, 0)
                side(right, width - tall)
            }
            middle.placeRelative((width - fieldWidth) / 2, 0)
            // Centered, unless a long address would then run under the menu button.
            val centered = (width - name.width) / 2
            val clear = (width + fieldWidth) / 2 - menuSize + 10.dp.roundToPx() - name.width
            name.placeRelativeWithLayer(lerp(minOf(centered, clear), centered, t), (height - name.height) / 2) {
                scaleX = lerp(1f, PILL_SCALE, t)
                scaleY = scaleX
                translationX = liquid.carriedAcross
                translationY = liquid.carriedAway
            }
            val more = menu.measure(Constraints.fixed(menuSize, menuSize))
            if (sides > 0f) more.placeRelativeWithLayer((width + fieldWidth) / 2 - menuSize, (height - menuSize) / 2) {
                alpha = sides
                translationX = liquid.carriedAcross
                translationY = liquid.carriedAway
            }
        }
    }
}

@Composable
fun AddressGlyph(model: PageBarModel) {
    val size = Bar.fieldIcon
    val scheme = MaterialTheme.colorScheme
    when {
        model.isPrivate -> Symbol(ArdiaSymbols.eyes, size = size * 1.2f, tint = scheme.onSurfaceVariant)
        model.insecure -> Symbol(ArdiaSymbols.lockOpenFill, size = size, tint = scheme.error)
        model.pageUrl != null -> Favicon(model.iconUrl, model.pageUrl, size, isPrivate = model.isPrivate)
        else -> Symbol(ArdiaSymbols.magnifyingglass, size = size * 1.2f, tint = scheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.combinedClickableCompat(onClick: () -> Unit, onLongClick: (() -> Unit)? = null): Modifier =
    this.combinedClickable(onClick = onClick, onLongClick = onLongClick)

internal fun foldingBarHeight(expanded: Int, folded: Int, progress: Float): Int =
    lerp(expanded, folded, progress.coerceIn(0f, 1f))

/** How much smaller the address is in the folded capsule. */
private const val PILL_SCALE = 0.875f

@Composable
fun FoldingPageBar(playerRoom: Dp, fold: State<Float>, beside: @Composable () -> Unit = {}, bar: @Composable () -> Unit) {
    val flat = LocalFlatBar.current
    Row(
        modifier = Modifier.layout { measurable, constraints ->
            val child = measurable.measure(constraints)
            if (flat) {
                val t = fold.value.coerceIn(0f, 1f)
                val height = lerp(AddressBarPlace.strip.roundToPx(), AddressBarPlace.foldedStrip.roundToPx(), t)
                return@layout layout(child.width, height) { child.place(0, lerp(Bar.topInset.roundToPx(), 0, t)) }
            }
            val height = constraints.constrainHeight(
                foldingBarHeight(Bar.height.roundToPx() + playerRoom.roundToPx(), Bar.pillHeight.roundToPx(), fold.value),
            )
            layout(child.width, height) { child.place(0, height - child.height) }
        },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f, fill = false)) { bar() }
        beside()
    }
}

@Composable
fun DeckBar(
    incognito: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    privateCount: Int,
    canReopen: Boolean,
    onIncognito: () -> Unit,
    onCloseIncognito: () -> Unit,
    onNewTab: () -> Unit,
    onNewRegularTab: () -> Unit,
    onNewIncognitoTab: () -> Unit,
    onReopen: () -> Unit,
    onCloseAll: () -> Unit,
    onHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    var incognitoMenu by remember { mutableStateOf(false) }
    var plusMenu by remember { mutableStateOf(false) }
    val barLook = LocalBarLook.current
    BarSurface(modifier) {
        Box {
            Box(
                Modifier
                    .size(Bar.height)
                    .pressLift { 1.08f }
                    .barPiece()
                    .combinedClickable(
                        onClick = onIncognito,
                        onLongClick = if (privateCount > 0) ({
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            incognitoMenu = true
                        }) else null,
                    )
                    .semantics { contentDescription = "Incognito, ${if (incognito) "On" else "Off"}" },
                contentAlignment = Alignment.Center,
            ) {
                Symbol(ArdiaSymbols.eyes, size = Bar.icon, tint = if (incognito) scheme.primary else scheme.onSurface)
            }
            ExpressiveMenu(expanded = incognitoMenu, onDismissRequest = { incognitoMenu = false }) {
                menuItem(text = { Text("Close Incognito Tabs", color = scheme.error) }, leadingIcon = { Symbol(ArdiaSymbols.xmark, tint = scheme.error) }, onClick = {
                    incognitoMenu = false
                    onCloseIncognito()
                })
            }
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .barPiece()
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Symbol(ArdiaSymbols.magnifyingglass, tint = scheme.onSurfaceVariant)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text("Search Tabs", style = MaterialType.bodyLarge, color = scheme.onSurfaceVariant, maxLines = 1)
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = MaterialType.bodyLarge.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.secondary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { }),
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = fieldLabel("Search Tabs"),
                )
            }
            if (query.isNotEmpty()) BarIconButton(ArdiaSymbols.xmark, "Clear Text", { onQuery("") }, width = 40.dp)
        }
        Box {
            Box(
                Modifier
                    .size(Bar.height)
                    .pressLift { 1.08f }
                    .searchAnchor(SearchOrigin.Deck)
                    .barPiece()
                    .then(barLook.plusTint?.let { Modifier.background(it) } ?: Modifier)
                    .combinedClickable(onClick = onNewTab, onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        plusMenu = true
                    })
                    .semantics { contentDescription = if (incognito) "New Incognito Tab" else "New Tab" },
                contentAlignment = Alignment.Center,
            ) {
                Symbol(ArdiaSymbols.plus, tint = scheme.onSurface)
            }
            ExpressiveMenu(
                expanded = plusMenu,
                onDismissRequest = { plusMenu = false },
                containerColor = plusMenuFill(),
            ) {
                menuItem(text = { Text("Open Home") }, leadingIcon = { Symbol(ArdiaSymbols.house) }, onClick = { plusMenu = false; onHome() })
                if (incognito) {
                    menuItem(text = { Text("New Tab") }, leadingIcon = { Symbol(ArdiaSymbols.plus) }, onClick = { plusMenu = false; onNewRegularTab() })
                } else {
                    menuItem(text = { Text("New Incognito Tab") }, leadingIcon = { Symbol(ArdiaSymbols.eyes) }, onClick = { plusMenu = false; onNewIncognitoTab() })
                }
                if (canReopen && !incognito) menuItem(text = { Text("Reopen Closed Tab") }, leadingIcon = { Symbol(ArdiaSymbols.arrowUturnBackward) }, onClick = { plusMenu = false; onReopen() })
                menuItem(text = { Text(if (incognito) "Close All Incognito Tabs" else "Close All Tabs", color = scheme.error) }, leadingIcon = { Symbol(ArdiaSymbols.xmark, tint = scheme.error) }, onClick = { plusMenu = false; onCloseAll() })
            }
        }
    }
}
