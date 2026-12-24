package com.ardia.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardRoomTest {
    /** What a page is told while the keyboard goes through [frames], each what it covers now and where it is going. */
    private fun steps(vararg frames: Pair<Int, Int>) = frames.runningFold(0) { kept, (now, target) -> keyboardStep(kept, now, target) }.drop(1)

    @Test
    fun aPageChangesOnceWhenTheKeyboardOpensAndOnceWhenItLeaves() {
        assertEquals(listOf(0, 0, 0, 900), steps(0 to 900, 300 to 900, 800 to 900, 900 to 900))
        assertEquals(listOf(900, 0, 0, 0), steps(900 to 900, 900 to 0, 300 to 0, 0 to 0))
    }

    @Test
    fun aKeyboardThatChangesHeightNeverGivesThePageItsRoomBackInBetween() {
        assertEquals(listOf(700, 700, 700, 900), steps(700 to 700, 700 to 900, 800 to 900, 900 to 900))
        assertEquals(listOf(900, 700, 700), steps(900 to 900, 900 to 700, 700 to 700))
    }
}
