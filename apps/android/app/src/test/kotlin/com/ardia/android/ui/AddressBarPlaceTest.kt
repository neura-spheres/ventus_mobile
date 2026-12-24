package com.ardia.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AddressBarPlaceTest {
    @Test
    fun aPageBelowTheBarIsResizedOncePerFold() {
        val heights = listOf(160, 155, 120, 90, 72, 90, 120, 158, 160).map { pageHeightBelow(it, whole = 160, folded = 72, room = 1000, slack = 3) }
        assertEquals(listOf(840, 928, 928, 928, 928, 928, 928, 840, 840), heights)
        assertEquals("nothing is folded while a video fills the screen", 840, pageHeightBelow(0, 160, 72, 1000, 3))
        assertEquals("never negative", 0, pageHeightBelow(160, 160, 72, 100, 3))
    }
}
