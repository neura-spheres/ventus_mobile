package com.ardia.android.ui

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuPlaceTest {
    private val shadow = 20
    private val gap = 15
    private val window = IntSize(1080, 2400)
    private val menu = IntSize(600, 700)
    private val place = MenuPlace(shadow, gap, bottomRoom = 60)

    private fun open(button: IntRect, size: IntSize = menu) = place.calculatePosition(button, window, LayoutDirection.Ltr, size)

    @Test
    fun aMenuOpensRightBelowItsButtonOrRightAboveIt() {
        val top = IntRect(900, 100, 1020, 220)
        assertEquals(top.bottom + gap, open(top).y + shadow)
        assertEquals("its right side lines up", top.right, open(top).x + menu.width - shadow)
        assertTrue("and it grows out of the button", place.transformOrigin.pivotFractionY == 0f && place.transformOrigin.pivotFractionX > 0.8f)
        val bottom = IntRect(60, 2200, 180, 2320)
        assertEquals(bottom.top - gap, open(bottom).y + menu.height - shadow)
        assertEquals(bottom.left, open(bottom).x + shadow)
        assertEquals(1f, place.transformOrigin.pivotFractionY, 0f)
    }

    @Test
    fun aMenuStaysOnTheScreen() {
        for (x in listOf(-40, 0, 480, 1000)) for (y in listOf(0, 1200, 2300)) for (size in listOf(menu, IntSize(1080, 2400), IntSize(900, 1500))) {
            val at = open(IntRect(x, y, x + 120, y + 120), size)
            assertTrue("$x $y $size", at.x >= 0 && at.y >= 0 && at.x + size.width <= window.width && at.y + size.height <= window.height)
        }
    }
}
