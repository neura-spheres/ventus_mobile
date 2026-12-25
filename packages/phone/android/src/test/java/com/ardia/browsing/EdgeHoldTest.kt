package com.ardia.browsing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeHoldTest {
    private val hold = EdgeHold()

    /** Swipes 120 dp in over 100 ms and then rests there for [rest] ms. */
    private fun swipe(rest: Long) {
        hold.begin(500f, at = 0)
        for (step in 1..10) hold.move(step * 12f, 500f, at = step * 10L)
        hold.passTime(100 + rest)
    }

    @Test
    fun aQuickSwipeGoesBackOrDoesNothingAsBefore() {
        swipe(rest = 0)
        assertEquals(EdgeSwipeEnd.Back, hold.end(lifted = true, goesBack = true))
        assertEquals(EdgeSwipeEnd.Cancel, hold.end(lifted = true, goesBack = false))
    }

    @Test
    fun holdingStillOpensTheTabsEvenWhereNothingIsLeftToGoBackTo() {
        swipe(rest = EdgeHold.HOLD_MILLIS - 1)
        assertFalse(hold.isArmed)
        swipe(rest = EdgeHold.HOLD_MILLIS)
        assertTrue(hold.isArmed)
        assertEquals(EdgeSwipeEnd.Tabs, hold.end(lifted = true, goesBack = true))
        assertEquals(EdgeSwipeEnd.Tabs, hold.end(lifted = true, goesBack = false))
    }

    @Test
    fun aSwipeThatKeepsMovingNeverTurnsIntoAHold() {
        hold.begin(500f, at = 0)
        for (step in 1..40) hold.move(step * 10f, 500f, at = step * 50L)
        assertFalse(hold.isArmed)
        assertEquals(EdgeSwipeEnd.Back, hold.end(lifted = true, goesBack = true))
    }

    @Test
    fun aTremblingFingerIsStillHolding() {
        swipe(rest = 0)
        for (step in 1..50) hold.move(120f + if (step % 2 == 0) 3f else -3f, 500f + step % 3, at = 100 + step * 10L)
        assertTrue(hold.isArmed)
    }

    @Test
    fun restingAtTheEdgeIsNoSwipeYet() {
        hold.begin(500f, at = 0)
        hold.move(EdgeHold.LEAST_TRAVEL - 1f, 500f, at = 20)
        hold.passTime(5_000)
        assertFalse(hold.isArmed)
        assertEquals(0f, hold.pull(5_000), 0f)
    }

    @Test
    fun bringingTheFingerBackToTheEdgeCallsItOff() {
        swipe(rest = EdgeHold.HOLD_MILLIS)
        hold.move(10f, 500f, at = 700)
        assertFalse(hold.opensTabs)
        assertTrue(hold.pull(700) < 0.05f)
        assertEquals("and it doesn't go back either", EdgeSwipeEnd.Cancel, hold.end(lifted = true, goesBack = true))
        hold.move(120f, 500f, at = 800)
        assertEquals(EdgeSwipeEnd.Tabs, hold.end(lifted = true, goesBack = true))
    }

    @Test
    fun anInterruptedSwipeOpensNothing() {
        swipe(rest = EdgeHold.HOLD_MILLIS)
        assertEquals(EdgeSwipeEnd.Cancel, hold.end(lifted = false, goesBack = false))
    }

    @Test
    fun thePageLeansALittleBeforeItLetsGo() {
        swipe(rest = 0)
        assertEquals(0f, hold.pull(100), 0f)
        val pulls = (0..EdgeHold.HOLD_MILLIS - 1 step 20).map { hold.pull(100 + it) }
        assertTrue(pulls.zipWithNext().all { (a, b) -> a <= b })
        assertTrue(pulls.last() in 0.1f..EdgeHold.HINT)
    }

    @Test
    fun everySwipeStartsAnew() {
        swipe(rest = EdgeHold.HOLD_MILLIS)
        hold.begin(500f, at = 2_000)
        assertFalse(hold.isArmed)
        assertFalse(hold.opensTabs)
    }
}
