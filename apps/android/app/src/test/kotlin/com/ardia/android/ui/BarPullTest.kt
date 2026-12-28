package com.ardia.android.ui

import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BarPullTest {
    @Test
    fun thePageGoesNearItsCardButNeverAllTheWay() {
        val ways = (0..20).map { BarPull.progress(it * 100f, 2000f) }
        assertEquals(0f, ways.first(), 0f)
        assertTrue(ways.zipWithNext().all { (a, b) -> b >= a })
        assertTrue(ways.last() in 0.9f..0.95f)
        assertEquals(0f, BarPull.progress(100f, 0f), 0f)
    }

    @Test
    fun aFlickDecidesBeforeTheDistanceDoes() {
        assertTrue(BarPull.opens(awayDp = 12f, speedDp = 900f))
        assertFalse(BarPull.opens(awayDp = 300f, speedDp = -900f))
        assertFalse(BarPull.opens(awayDp = 40f, speedDp = 0f))
        assertTrue(BarPull.opens(awayDp = 80f, speedDp = 0f))
    }

    @Test
    fun aDropReachesAfterTheFingerAndThinsBehind() {
        val size = Size(600f, 130f)
        val right = Drop.of(size, across = 40f, away = 0f, at = 300f)
        assertEquals(640f, right.box.right, 0.01f)
        assertTrue(right.box.left in 1f..39f)
        assertTrue(right.flow.top(0f, right.box.width) > 0f)
        assertEquals(0f, right.flow.top(right.box.width, right.box.width), 0.01f)

        val up = Drop.of(size, across = 0f, away = 50f, at = 300f)
        val middle = 300f - up.box.left
        assertEquals("it rises to the finger", -50f, up.flow.top(middle, up.box.width), 0.01f)
        assertTrue("the far edge follows less", up.flow.bottom(middle, up.box.width) in -20f..-1f)
        assertTrue("the ends stay low", up.flow.top(0f, up.box.width) > -8f)
    }
}
