package com.ardia.android.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.ardia.android.browse.Surface

/**
 * Where the address bar sits. At the bottom it floats over the page. At the top it has a strip of its own in the color of the
 * page, and the page starts below it, so it never covers what a site keeps at its own top.
 */
object AddressBarPlace {
    private const val TOP = "address_bar_top"

    var top by mutableStateOf(false)
        private set

    fun load(context: Context) {
        top = context.getSharedPreferences(GlassLook.FILE, Context.MODE_PRIVATE).getBoolean(TOP, false)
    }

    fun choose(context: Context, top: Boolean) {
        this.top = top
        context.getSharedPreferences(GlassLook.FILE, Context.MODE_PRIVATE).edit { putBoolean(TOP, top) }
    }

    /** The strip under the status bar, with the whole bar in it or with the folded one. */
    val strip = Bar.topInset + Bar.topHeight + Bar.inset
    val foldedStrip = Bar.topFolded + Bar.topFoldedGap

    /** What a bar at the bottom of [surface] takes up there. */
    fun bottomRoom(surface: Surface): Dp = if (top && surface == Surface.Browsing) 0.dp else Bar.height
}

/** Whether this is the bar at the top. It lies flat on its strip: plain buttons and a tinted field instead of pieces of glass. */
internal val LocalFlatBar = compositionLocalOf { false }

/** The height of a page below the strip. The page is resized once per fold and only moves in between, as a site lays itself out anew each time. */
internal fun pageHeightBelow(strip: Int, whole: Int, folded: Int, room: Int, slack: Int): Int =
    (room - if (strip == 0 || strip >= whole - slack) whole else folded).coerceAtLeast(0)
