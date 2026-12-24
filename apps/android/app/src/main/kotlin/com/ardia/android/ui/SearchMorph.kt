package com.ardia.android.ui

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.ardia.android.browse.SearchOrigin

class SearchAnchors {
    private val rects = HashMap<SearchOrigin, Rect>()

    fun note(origin: SearchOrigin, rect: Rect) {
        if (rect.width > 0f && rect.height > 0f) rects[origin] = rect
    }

    fun rect(origin: SearchOrigin): Rect? = rects[origin]

    fun forget(origin: SearchOrigin) {
        rects.remove(origin)
    }

    companion object {
        val app = SearchAnchors()
    }
}

val LocalSearchAnchors = staticCompositionLocalOf { SearchAnchors.app }

fun Modifier.searchAnchor(origin: SearchOrigin): Modifier = composed {
    val anchors = LocalSearchAnchors.current
    val placed = remember { PlacedRect() }
    this
        .onGloballyPositioned { coordinates ->
            val bounds = coordinates.rootRect()
            placed.rect = bounds
            anchors.note(origin, bounds)
        }
        .pointerInput(origin, anchors) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                placed.rect?.let { anchors.note(origin, it) }
            }
        }
}

private class PlacedRect(var rect: Rect? = null)

fun smoothStep(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** The search panel is one shape that grows out of the control that opened it and shrinks back into it. */
object SearchMorph {
    const val SCRIM_ALPHA = 0.32f

    fun spec(open: Boolean, reduceMotion: Boolean): AnimationSpec<Float> = when {
        reduceMotion -> BrowserMotion.fade.spec()
        open -> BrowserMotion.morph.spec(visibilityThreshold = 0.001f)
        else -> BrowserMotion.settle.spec(visibilityThreshold = 0.004f)
    }

    /** Where the shape starts: the control, or a lower panel at the same edge when there is none on screen. */
    fun leadFrame(anchor: Rect?, panel: Rect, atTop: Boolean = false): Rect = when {
        anchor != null && anchor.width > 0f && anchor.height > 0f -> anchor
        atTop -> panel.copy(bottom = panel.bottom - panel.height / 3f)
        else -> panel.copy(top = panel.top + panel.height / 3f)
    }

    fun frame(lead: Rect, panel: Rect, progress: Float): Rect = lerp(lead, panel, progress.coerceIn(0f, 1f))

    fun panelAlpha(progress: Float): Float = smoothStep(progress / 0.15f)

    fun fieldAlpha(progress: Float): Float = smoothStep((progress - 0.1f) / 0.4f)

    fun contentAlpha(progress: Float): Float = smoothStep((progress - 0.35f) / 0.6f)

    fun scrimAlpha(progress: Float): Float = progress.coerceIn(0f, 1f) * SCRIM_ALPHA
}

/** Clips the panel to [frame]. The corners at the edge of the screen are pushed past it as it opens, so the finished panel sits flat. */
class PanelShape(private val frame: Rect, private val radius: Float, private val progress: Float, private val atTop: Boolean = false) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(if (atTop) frame.copy(top = frame.top - radius * progress) else frame.copy(bottom = frame.bottom + radius * progress), CornerRadius(radius)))
}
