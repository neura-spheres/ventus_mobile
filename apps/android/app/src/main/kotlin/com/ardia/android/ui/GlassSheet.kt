package com.ardia.android.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.ardia.design.Corners
import com.ardia.design.Radius

/** Whether cards here lie on glass, and let some of it through. */
internal val LocalOnGlass = staticCompositionLocalOf { false }

/** [solid], thinned so the panel's glass shows through it. */
@Composable
internal fun onGlass(solid: Color): Color = if (LocalOnGlass.current) solid.copy(alpha = 0.62f) else solid

/** A bottom sheet of frosted glass. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GlassSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    handle: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = Corners.top(Radius.panel)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        shape = shape,
        containerColor = Color.Transparent,
        contentColor = scheme.onSurface,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0) },
    ) {
        Column(Modifier.fillMaxWidth().stillFrost(scheme.surface).glassEdge(shape).windowInsetsPadding(WindowInsets.navigationBars)) {
            if (handle) BottomSheetDefaults.DragHandle(Modifier.align(Alignment.CenterHorizontally))
            CompositionLocalProvider(LocalOnGlass provides GlassLook.on) { content() }
        }
    }
}
