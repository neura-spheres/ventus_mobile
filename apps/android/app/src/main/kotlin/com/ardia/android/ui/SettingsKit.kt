package com.ardia.android.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ardia.android.theme.MaterialType
import com.ardia.design.ArdiaSymbols
import com.ardia.design.BadgePalette
import com.ardia.design.Corners
import com.ardia.design.LocalReduceMotion
import com.ardia.design.Spacing

internal object SettingsLayout {
    val rowInset = 16.dp
    val rowMinHeight = 56.dp
    val icon = 20.dp
    val badge = 34.dp
    val badgeIcon = 18.dp
    val badgeRadius = 10.dp
    val avatar = 36.dp
    val heroTile = 52.dp
    val swatch = 24.dp
    val swatchRing = 2.dp
    val swatchGap = 2.5.dp
}


internal typealias SettingsBadgeTints = BadgePalette

internal enum class SettingsPaneSide { Single, List, Detail }

internal val LocalSettingsPaneSide = compositionLocalOf { SettingsPaneSide.Single }

private val cardShape = Corners.field

/** Cards sit on the page as white paper in light mode and as a slightly raised black in dark mode. */
internal val ColorScheme.settingsCard: Color get() = if (surface.luminance() < 0.5f) surfaceContainer else surfaceContainerLowest

@Composable
internal fun Modifier.settingsCard(): Modifier {
    val scheme = MaterialTheme.colorScheme
    return clip(cardShape).background(onGlass(scheme.settingsCard)).border(1.dp, scheme.outlineVariant.copy(alpha = 0.7f), cardShape)
}

internal class SettingsGroupScope {
    internal val items = mutableListOf<@Composable () -> Unit>()

    fun item(content: @Composable () -> Unit) {
        items.add(content)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsFrame(
    title: String,
    back: (() -> Unit)?,
    close: (() -> Unit)?,
    bottomBar: (@Composable () -> Unit)? = null,
    scrollState: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val topColors = TopAppBarDefaults.topAppBarColors(
        containerColor = scheme.surface,
        scrolledContainerColor = scheme.surface,
    )
    val navIcon: @Composable () -> Unit = {
        val action = back ?: close
        if (action != null) SettingsBarBackButton(action)
    }
    Scaffold(
        modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = scheme.surface,
        topBar = {
            MaterialTheme(typography = MaterialTheme.typography.copy(titleLarge = MaterialType.barTitle, headlineSmall = MaterialType.headlineMedium)) {
                MediumTopAppBar(
                    title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = navIcon,
                    colors = topColors,
                    collapsedHeight = 56.dp,
                    expandedHeight = 104.dp,
                    scrollBehavior = scrollBehavior,
                )
            }
        },
        bottomBar = { bottomBar?.invoke() },
    ) { innerPadding ->
        val body = Modifier.fillMaxSize()
        val scrollable = if (bottomBar == null) {
            body.verticalScroll(scrollState).padding(innerPadding)
        } else {
            body.padding(innerPadding).verticalScroll(scrollState)
        }
        Column(
            scrollable.padding(bottom = 24.dp),
            content = content,
        )
    }
}

@Composable
internal fun SettingsBarBackButton(onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(40.dp).semantics { contentDescription = "Back" },
    ) {
        Symbol(ArdiaSymbols.chevronLeft, size = 20.dp)
    }
}

@Composable
private fun hairline(): Dp = with(LocalDensity.current) { 1f.toDp() }

@Composable
internal fun Modifier.settingsMargins(): Modifier {
    val side = LocalSettingsPaneSide.current
    return padding(
        start = if (side == SettingsPaneSide.Detail) Spacing.page / 2 else Spacing.page,
        end = if (side == SettingsPaneSide.List) Spacing.page / 2 else Spacing.page,
    )
}

@Composable
internal fun SettingsGroup(
    header: String? = null,
    footer: String? = null,
    content: SettingsGroupScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val items = SettingsGroupScope().apply(content).items
    if (items.isEmpty()) return
    Column(Modifier.fillMaxWidth().settingsMargins().padding(top = if (header != null) 24.dp else 12.dp)) {
        if (header != null) SettingsGroupLabel(header)
        CardRows(items)
        if (footer != null) {
            Text(
                footer,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 10.dp),
                style = MaterialType.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

/** One card with a hairline between its rows, shared by settings, menus and setup. */
@Composable
internal fun CardRows(items: List<@Composable () -> Unit>) {
    Column(Modifier.fillMaxWidth().settingsCard()) {
        items.forEachIndexed { index, row ->
            row()
            if (index < items.lastIndex) {
                HorizontalDivider(Modifier.padding(horizontal = SettingsLayout.rowInset), thickness = hairline(), color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

@Composable
internal fun SettingsGroupLabel(title: String) {
    Text(
        title.uppercase(),
        modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp).semantics {
            heading()
            contentDescription = title
        },
        style = MaterialType.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun SettingsIconBadge(vector: ImageVector) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier.size(SettingsLayout.badge).clip(Corners.of(SettingsLayout.badgeRadius)).background(scheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Symbol(vector, size = SettingsLayout.badgeIcon, tint = scheme.onSurface)
    }
}

@Composable
internal fun SettingsHeroTile(vector: ImageVector, side: Dp = SettingsLayout.heroTile) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.size(side).clip(Corners.field).background(scheme.primary.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
        Symbol(vector, size = side * 0.52f, tint = scheme.primary)
    }
}

@Composable
internal fun SettingsAvatarTile(vector: ImageVector, side: Dp = SettingsLayout.avatar) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.size(side).clip(CircleShape).background(scheme.secondaryContainer), contentAlignment = Alignment.Center) {
        Symbol(vector, size = side * 0.56f, tint = scheme.onSecondaryContainer)
    }
}

@Composable
private fun SettingsSegmentedRow(
    title: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    enabled: Boolean = true,
    selected: Boolean = false,
    checked: Boolean? = null,
    titleColor: Color? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val interactive = enabled && onClick != null
    val alpha = if (!enabled) 0.38f else 1f
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (selected) Modifier.background(scheme.primary.copy(alpha = 0.10f)) else Modifier)
            .then(
                when {
                    onClick == null -> Modifier
                    checked != null -> Modifier.toggleable(checked, enabled = interactive, role = Role.Switch) { onClick() }
                    else -> Modifier.selectable(selected = selected, enabled = interactive, role = Role.Button, onClick = onClick)
                },
            )
            .heightIn(min = SettingsLayout.rowMinHeight)
            .padding(horizontal = SettingsLayout.rowInset, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        leading?.let {
            Box(Modifier.alpha(alpha)) { it() }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = MaterialType.rowTitle,
                color = (titleColor ?: scheme.onSurface).copy(alpha = alpha),
            )
            if (supporting != null) {
                Text(
                    supporting,
                    style = MaterialType.rowDetail,
                    color = scheme.onSurfaceVariant.copy(alpha = alpha),
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
internal fun SettingsNavRow(
    title: String,
    detail: String? = null,
    value: String? = null,
    valueActs: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    opensOutside: Boolean = false,
    enabled: Boolean = true,
    dot: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val valueColor = if (valueActs) scheme.primary else scheme.onSurfaceVariant
    val showChevron = onClick != null && !opensOutside && !valueActs
    SettingsSegmentedRow(
        title = title,
        onClick = onClick,
        supporting = detail,
        enabled = enabled,
        leading = leading,
        trailing = if (value != null || dot || opensOutside || showChevron) {
            {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (value != null) {
                        Text(value, style = MaterialType.rowDetail, color = valueColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (dot) NoticeDot()
                    if (opensOutside) Symbol(ArdiaSymbols.arrowUpForward, size = 16.dp, tint = scheme.onSurfaceVariant)
                    if (showChevron) Symbol(ArdiaSymbols.chevronRight, size = 14.dp, tint = scheme.onSurfaceVariant.copy(alpha = 0.65f))
                }
            }
        } else {
            null
        },
    )
}

const val UPDATE_DOT_WORDS = "update available"

@Composable
internal fun NoticeDot(modifier: Modifier = Modifier, described: Boolean = true, fill: Color = MaterialTheme.colorScheme.primary) {
    val dot = modifier.size(7.dp).clip(CircleShape).background(fill)
    Box(if (described) dot.semantics { contentDescription = UPDATE_DOT_WORDS } else dot)
}

@Composable
internal fun SettingsToggleRow(
    title: String,
    on: Boolean,
    detail: String? = null,
    leading: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    SettingsSegmentedRow(
        title = title,
        onClick = { onChange(!on) },
        supporting = detail,
        enabled = enabled,
        checked = on,
        leading = leading,
        trailing = { VentusSwitch(on, enabled) },
    )
}

/** With [onChange] it takes its own taps. Without, the row around it does. The thumb swells and clears as it crosses. */
@Composable
internal fun VentusSwitch(on: Boolean, enabled: Boolean = true, onChange: ((Boolean) -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    val at by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 420f), label = "switch")
    val still = LocalReduceMotion.current
    val taps = if (onChange == null) Modifier else Modifier.minimumInteractiveComponentSize().toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange)
    Canvas(taps.size(60.dp, 28.dp).alpha(if (enabled) 1f else 0.4f)) {
        val inset = 2.dp.toPx()
        val lift = if (still) 0f else (4f * at * (1f - at)).coerceIn(0f, 1f)
        val rest = Size(37.dp.toPx(), size.height - inset * 2)
        val x = inset + (size.width - rest.width - inset * 2) * (if (layoutDirection == LayoutDirection.Rtl) 1 - at else at)
        val grow = 6.dp.toPx() * lift
        val thumb = Size(rest.width + grow * 2, rest.height + grow * 2)
        val corner = CornerRadius(thumb.height / 2)
        val place = Offset(x - grow, inset - grow)
        drawRoundRect(lerp(scheme.controlRest, scheme.primary, at.coerceIn(0f, 1f)), cornerRadius = CornerRadius(size.height / 2))
        drawRoundRect(Color.White.copy(alpha = 1f - 0.45f * lift), place, thumb, corner)
        if (lift > 0f) drawRoundRect(Color.White.copy(alpha = lift), place, thumb, corner, style = Stroke(1.dp.toPx()))
    }
}

/** From 0 to 1. Held, the thumb swells and clears so the track shows through. [bare] leaves the track to whatever is behind. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VentusSlider(
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    bare: Boolean = false,
    onSettle: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val touch = remember { MutableInteractionSource() }
    val dragged by touch.collectIsDraggedAsState()
    val pressed by touch.collectIsPressedAsState()
    val lift by animateFloatAsState(if ((dragged || pressed) && !LocalReduceMotion.current) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 500f), label = "thumb")
    val thumbSize = DpSize(38.dp, 24.dp)
    val state = remember { SliderState(value) }
    if (state.value != value) state.value = value
    Slider(
        state = state,
        onValueChange = onChange,
        modifier = modifier,
        enabled = enabled,
        onValueChangeFinished = onSettle,
        interactionSource = touch,
        thumb = {
            Box(
                Modifier
                    .size(thumbSize)
                    .graphicsLayer {
                        scaleX = 1f + 0.3f * lift
                        scaleY = scaleX
                        shadowElevation = 3.dp.toPx() * (1f - lift).coerceIn(0f, 1f)
                        shape = CircleShape
                    }
                    .background(Color.White.copy(alpha = 1f - 0.5f * lift.coerceIn(0f, 1f)), CircleShape)
                    .border(1.dp, Color.White.copy(alpha = lift.coerceIn(0f, 1f)), CircleShape),
            )
        },
        track = {
            Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                if (bare) return@Canvas
                // The slider keeps half a thumb free at either end. The track fills that too.
                val past = thumbSize.width.toPx() / 2
                val whole = size.width + past * 2
                val filled = past + size.width * value.coerceIn(0f, 1f)
                val corner = CornerRadius(size.height / 2)
                drawRoundRect(scheme.controlRest, Offset(-past, 0f), Size(whole, size.height), corner)
                val from = if (layoutDirection == LayoutDirection.Rtl) size.width + past - filled else -past
                drawRoundRect(scheme.primary, Offset(from, 0f), Size(filled, size.height), corner)
            }
        },
    )
}

/** The part of a switch or slider that is off. */
private val ColorScheme.controlRest: Color get() = lerp(outlineVariant, onSurfaceVariant, 0.25f)

@Composable
internal fun SettingsCheckRow(
    title: String,
    checked: Boolean,
    detail: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    SettingsSegmentedRow(
        title = title,
        onClick = onClick,
        supporting = detail,
        enabled = enabled,
        selected = checked,
        trailing = { if (checked) Symbol(ArdiaSymbols.checkmark, size = 20.dp, tint = scheme.primary) else Spacer(Modifier.size(20.dp)) },
    )
}

@Composable
internal fun <T> SettingsPickerRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    leading: (@Composable () -> Unit)? = null,
    onSelect: (T) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    val chosen = options.firstOrNull { it.first == selected }?.second.orEmpty()
    SettingsSegmentedRow(
        title = title,
        onClick = { open = true },
        modifier = Modifier.semantics { stateDescription = chosen },
        leading = leading,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (chosen.isNotEmpty()) {
                    Text(chosen, style = MaterialType.rowDetail, color = scheme.onSurfaceVariant, maxLines = 1)
                }
                Symbol(ArdiaSymbols.chevronUpChevronDown, size = 13.dp, tint = scheme.onSurfaceVariant.copy(alpha = 0.7f))
            }
        },
    )
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(title) },
            text = {
                Column(Modifier.fillMaxWidth().selectableGroup()) {
                    options.forEach { (id, name) ->
                        val isSelected = id == selected
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clip(Corners.tile)
                                .selectable(selected = isSelected, role = Role.RadioButton) {
                                    open = false
                                    if (id != selected) onSelect(id)
                                }
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(selected = isSelected, onClick = null)
                            Text(name, style = MaterialType.bodyLarge, color = scheme.onSurface)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { open = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
internal fun SettingsButtonRow(
    title: String,
    destructive: Boolean = false,
    enabled: Boolean = true,
    busy: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val color = if (destructive) scheme.error else scheme.primary
    SettingsSegmentedRow(
        title = title,
        onClick = onClick,
        enabled = enabled && !busy,
        titleColor = if (enabled) color else null,
        leading = leading,
        trailing = if (busy) {
            { CircularProgressIndicator(Modifier.size(20.dp), color = scheme.primary, strokeWidth = 2.dp) }
        } else {
            null
        },
    )
}

@Composable
internal fun SettingsHero(
    title: String,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
    leading: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        leading()
        Text(title, modifier = Modifier.semantics { heading() }, style = MaterialType.headlineSmall, color = scheme.onSurface, textAlign = TextAlign.Center)
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, style = MaterialType.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        action?.let {
            Box(Modifier.padding(top = 6.dp), contentAlignment = Alignment.Center) { it() }
        }
    }
}

@Composable
internal fun ColorSwatch(color: Color, name: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val outer = SettingsLayout.swatch + (SettingsLayout.swatchRing + SettingsLayout.swatchGap) * 2
    Box(
        Modifier
            .size(outer)
            .clip(CircleShape)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name }
            .then(if (selected) Modifier.border(SettingsLayout.swatchRing, color, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(SettingsLayout.swatch).clip(CircleShape).background(color).border(hairline(), scheme.outlineVariant, CircleShape))
    }
}
