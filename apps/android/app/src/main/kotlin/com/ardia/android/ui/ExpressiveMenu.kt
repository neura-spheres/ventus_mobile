package com.ardia.android.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.DropdownMenuPopupPositionProvider
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.MenuItemShapes
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ardia.design.ArdiaSymbols
import com.ardia.design.Corners

private val MenuShape = Corners.panel

internal class MenuItems {
    private val groups = mutableListOf<MutableList<@Composable (MenuItemShapes) -> Unit>>()

    fun nextGroup() {
        groups.add(mutableListOf())
    }

    fun menuItem(
        text: @Composable () -> Unit,
        onClick: () -> Unit,
        leadingIcon: @Composable (() -> Unit)? = null,
        enabled: Boolean = true,
        selected: Boolean? = null,
    ) {
        if (groups.isEmpty()) nextGroup()
        groups.last().add { shapes ->
            if (selected == null) {
                DropdownMenuItem(onClick = onClick, text = text, shape = shapes.shape, leadingIcon = leadingIcon, enabled = enabled)
            } else {
                SelectableDropdownMenuItem(
                    selected = selected,
                    onClick = onClick,
                    text = text,
                    shapes = shapes,
                    leadingIcon = leadingIcon,
                    selectedLeadingIcon = { Symbol(ArdiaSymbols.checkmark, size = 18.dp) },
                    enabled = enabled,
                )
            }
        }
    }

    @Composable
    fun Content(containerColor: Color) {
        val visible = groups.filter { it.isNotEmpty() }
        Column(
            modifier = Modifier
                .padding(MenuPlace.SHADOW_ROOM)
                .shadow(12.dp, MenuShape, ambientColor = Color.Black.copy(alpha = 0.3f), spotColor = Color.Black.copy(alpha = 0.3f))
                .clip(MenuShape)
                .stillFrost(containerColor)
                .glassEdge(MenuShape)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 4.dp, vertical = 6.dp),
        ) {
            visible.forEachIndexed { index, items ->
                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 18.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                Column(Modifier.fillMaxWidth()) {
                    items.forEachIndexed { position, item ->
                        val first = index == 0 && position == 0
                        val last = index == visible.lastIndex && position == items.lastIndex
                        val shape = when {
                            first && last -> MenuDefaults.selectedItemShape
                            first -> MenuDefaults.leadingItemShape
                            last -> MenuDefaults.trailingItemShape
                            else -> MenuDefaults.middleItemShape
                        }
                        item(MenuDefaults.itemShapes(shape = shape))
                    }
                }
            }
        }
    }
}

@Composable
internal fun ExpressiveMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    containerColor: Color = MenuDefaults.groupStandardContainerColor,
    content: MenuItems.() -> Unit,
) {
    val density = LocalDensity.current
    val place = remember(density) { with(density) { MenuPlace(MenuPlace.SHADOW_ROOM.roundToPx(), MenuPlace.GAP.roundToPx(), MenuPlace.BOTTOM_ROOM.roundToPx()) } }
    DropdownMenuPopup(expanded = expanded, onDismissRequest = onDismissRequest, popupPositionProvider = place) {
        MenuItems().apply(content).Content(containerColor)
    }
}

/**
 * Puts a menu right next to the button that opens it, lined up with its nearer side, and lets it grow out of that corner.
 * Material keeps menus so far from the edges of the screen that those of a bar at the bottom ended up well above it.
 * The menu has [shadow] around it that can't be seen. [gap] is what shows between it and the button.
 */
internal class MenuPlace(private val shadow: Int, private val gap: Int, private val bottomRoom: Int) : DropdownMenuPopupPositionProvider {
    override var transformOrigin by mutableStateOf(TransformOrigin.Center)
        private set

    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val (width, height) = popupContentSize
        val fromLeft = anchorBounds.left - shadow
        val fromRight = anchorBounds.right + shadow - width
        val starts = if (layoutDirection == LayoutDirection.Ltr) listOf(fromLeft, fromRight) else listOf(fromRight, fromLeft)
        val x = (starts.firstOrNull { it >= -shadow && it + width <= windowSize.width + shadow } ?: starts.first())
            .coerceIn(0, (windowSize.width - width).coerceAtLeast(0))
        val below = anchorBounds.bottom + gap - shadow
        val above = anchorBounds.top - gap + shadow - height
        val y = when {
            below + height - shadow <= windowSize.height - bottomRoom -> below
            above + shadow >= 0 -> above
            // Something as tall as a card has no room beside it, so the menu lies on its lower end.
            else -> minOf(anchorBounds.bottom, windowSize.height - bottomRoom) - height
        }.coerceIn(0, (windowSize.height - height).coerceAtLeast(0))
        fun share(at: Int, size: Int) = if (size <= 0) 0.5f else (at.toFloat() / size).coerceIn(0f, 1f)
        transformOrigin = TransformOrigin(share(anchorBounds.center.x - x, width), share(anchorBounds.center.y - y, height))
        return IntOffset(x, y)
    }

    companion object {
        val SHADOW_ROOM = 8.dp
        val GAP = 6.dp
        val BOTTOM_ROOM = 24.dp
    }
}
