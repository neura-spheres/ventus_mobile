package com.ardia.android.ui

import com.ardia.browser.PageScroll
import com.ardia.mobile.BarGestureKind
import com.ardia.mobile.BarPresentation
import com.ardia.mobile.ScrollDirection as MobileScrollDirection
import com.ardia.mobile.barGestureIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BarFoldUxTest {
    @Test
    fun pageClearanceTracksTheFoldInBothDirections() {
        val progress = listOf(0f, 0.25f, 0.5f, 0.75f, 1f, 0.5f, 0f)
        assertEquals(listOf(168, 152, 135, 119, 102, 135, 168), progress.map { foldingBarHeight(168, 102, it) })
        assertEquals(195, foldingBarHeight(288, 102, 0.5f))
    }


    private fun present(
        collapses: Boolean = true,
        direction: MobileScrollDirection = MobileScrollDirection.DOWN,
        fullscreen: Boolean = false,
        finding: Boolean = false,
        failed: Boolean = false,
        pillTapped: Boolean = false,
        atTop: Boolean = false,
    ): BarPresentation = browsingBarPresentation(collapses, direction, fullscreen, finding, failed, pillTapped, atTop)

    @Test
    fun barPresentationFoldsAndExpandsAcrossSurfaceStates() {
        assertEquals(BarPresentation.FOLDED, present())
        assertEquals(BarPresentation.EXPANDED, present(direction = MobileScrollDirection.UP))
        assertEquals(BarPresentation.EXPANDED, present(collapses = false))
        assertEquals(BarPresentation.EXPANDED, present(failed = true))
        assertEquals(BarPresentation.EXPANDED, present(pillTapped = true))
        assertEquals(BarPresentation.EXPANDED, present(atTop = true))
        assertEquals(BarPresentation.HIDDEN, present(fullscreen = true))
        assertEquals(BarPresentation.HIDDEN, present(finding = true))
    }

    /** Scrolls a [ScrollFold] in steps of 10 at most, a frame each. */
    private class Finger(var at: Double = 0.0) {
        val fold = ScrollFold()
        var now = 0L

        fun report(touched: Boolean = true, atEnd: Boolean = false, scroller: String = "root") {
            now += 16
            fold.scrolled(PageScroll(scroller, at * 2, atEnd, touched), density = 2f, nowMs = now)
        }

        fun to(offset: Double, touched: Boolean = true, scroller: String = "root") {
            report(touched, scroller = scroller)
            while (at != offset) {
                at += (offset - at).coerceIn(-10.0, 10.0)
                report(touched, scroller = scroller)
            }
        }
    }

    @Test
    fun theBarMovesWithTheFingerInBothDirections() {
        val finger = Finger()
        finger.to(28.0)
        assertEquals("after a slack of 4 the way is 48 long", 0.5f, finger.fold.progress, 0.001f)
        finger.to(400.0)
        assertEquals(1f, finger.fold.progress, 0f)
        assertTrue(finger.fold.folded)
        finger.to(397.0)
        assertEquals("a thumb that isn't quite still moves nothing", 1f, finger.fold.progress, 0f)
        finger.to(372.0)
        assertEquals(0.5f, finger.fold.progress, 0.001f)
        finger.to(300.0)
        assertEquals(0f, finger.fold.progress, 0f)
        assertFalse(finger.fold.folded)
    }

    @Test
    fun theBarSettlesWhereTheScrollWasGoing() {
        fun settled(vararg stops: Double) = Finger(500.0).run {
            stops.forEach(::to)
            report(touched = false)
            fold.settle()
            fold.progress
        }
        assertEquals("too little to fold", 0f, settled(514.0), 0f)
        assertEquals(1f, settled(522.0), 0f)
        assertEquals("too little to open", 1f, settled(700.0, 686.0), 0f)
        assertEquals(0f, settled(700.0, 678.0), 0f)
    }

    @Test
    fun onlyAFingerAndItsFlingFoldTheBar() {
        val finger = Finger()
        finger.to(900.0, touched = false)
        assertEquals("a page that goes back to where it was read", 0f, finger.fold.progress, 0f)
        finger.report(touched = true)
        finger.to(930.0, touched = false)
        assertTrue("a fling", finger.fold.progress > 0.5f)
        finger.to(1_000.0, touched = false)
        finger.now += 400
        finger.to(800.0, touched = false)
        assertEquals("a page that moves by itself later", 1f, finger.fold.progress, 0f)
        finger.fold.open()
        finger.to(900.0, touched = false)
        assertEquals("a tap on the capsule", 0f, finger.fold.progress, 0f)
        finger.to(1_000.0)
        assertEquals(1f, finger.fold.progress, 0f)
        finger.to(0.0, touched = false)
        assertEquals("the top of the page", 0f, finger.fold.progress, 0f)
    }

    @Test
    fun theEndOfAPageOpensTheBarForGood() {
        val finger = Finger()
        finger.to(1_200.0)
        finger.report(atEnd = true)
        assertEquals(0f, finger.fold.progress, 0f)
        // At the top of the screen the open bar takes room from the page, which then has a little way left to its end.
        finger.to(1_190.0)
        finger.to(1_230.0)
        assertEquals(0f, finger.fold.progress, 0f)
        // More was loaded.
        finger.to(1_400.0)
        assertEquals(1f, finger.fold.progress, 0f)
    }

    @Test
    fun anAreaInsideThePageFoldsTheBarToo() {
        val finger = Finger(700.0)
        finger.report()
        finger.at = 5.0
        finger.report(scroller = "a.1")
        assertEquals("changing over is no scroll", 0f, finger.fold.progress, 0f)
        finger.to(100.0, scroller = "a.1")
        assertEquals(1f, finger.fold.progress, 0f)
        finger.to(0.0, scroller = "a.1")
        assertEquals(0f, finger.fold.progress, 0f)
    }

    @Test
    fun barGestureIntentArbitratesPagerAndDeckPull() {
        assertEquals(BarGestureKind.PAGER, barGestureIntent(24.0, -6.0, pullEnabled = true, pagerEnabled = true))
        assertEquals(BarGestureKind.DECK_PULL, barGestureIntent(6.0, -24.0, pullEnabled = true, pagerEnabled = true))
        assertEquals(BarGestureKind.NONE, barGestureIntent(6.0, 24.0, pullEnabled = true, pagerEnabled = true))
        assertEquals(BarGestureKind.NONE, barGestureIntent(6.0, -24.0, pullEnabled = false, pagerEnabled = true))
    }
}
