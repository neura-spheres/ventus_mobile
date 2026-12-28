package com.ardia.android.ui

import com.ardia.mobile.Tab
import com.ardia.mobile.TabOrigin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckTransitionTest {
    private val page = DeckRect(left = 0f, top = 0f, width = 1080f, height = 2400f)
    private val card = DeckRect(left = 162f, top = 360f, width = 751f, height = 1669f)
    private val pose = DeckTransitionPose(pageFrame = page, cardFrame = card, cardCornerDp = 24f)

    private fun tab(id: String) = Tab(
        id = id,
        url = "https://example.com/$id",
        title = "Tab $id",
        faviconUrl = null,
        themeColor = null,
        snapshotFile = null,
        isPrivate = false,
        pinnedKey = null,
        position = 0.0,
        createdMs = 0L,
        lastActiveMs = 0L,
        origin = TabOrigin.TYPED,
        archivedAtMs = null,
        spaceId = null,
        receivedKey = null,
        receivedFromDevice = null,
    )

    @Test
    fun aFlickHandsItsSpeedToTabsOnlyOnce() {
        val transition = DeckTransitionController()
        val enter = { transition.prepareEnterDeck(tab("a"), page, card, 24f, 10f) }
        val pull = BarPull()
        pull.stage = HoldStage(CoroutineScope(Job()), 1f, 1000f, 2000f, false, transition, { transition.holdPage(tab("a"), page, card, 24f, 10f) }, {}, enter)
        assertTrue(pull.begin())
        pull.move(200f, 0f)
        pull.end(2000f)
        assertEquals(DeckTransitionPhase.EnteringDeck, transition.active?.phase)
        assertTrue(transition.thrown > 0f)
        transition.cancel()
        enter()
        assertEquals("the Tabs button starts at rest", 0f, transition.thrown, 0f)
    }

    @Test
    fun poseInterpolatesFrameCornerAndShadowBetweenPageAndCard() {
        assertEquals(page, pose.frame(0f))
        assertEquals(card, pose.frame(1f))
        val mid = pose.frame(0.5f)
        assertEquals(81f, mid.left, 0.01f)
        assertEquals(180f, mid.top, 0.01f)
        assertEquals(915.5f, mid.width, 0.01f)
        assertEquals(2034.5f, mid.height, 0.01f)

        assertEquals(0f, pose.cornerDp(0f), 0.001f)
        assertEquals(12f, pose.cornerDp(0.15f), 0.001f)
        assertEquals(24f, pose.cornerDp(1f), 0.001f)

        assertEquals(0f, pose.shadowElevationDp(0f, 10f), 0.001f)
        assertEquals(5f, pose.shadowElevationDp(0.15f, 10f), 0.001f)
        assertEquals(10f, pose.shadowElevationDp(1f, 10f), 0.001f)

        assertEquals(0f, pose.chromeAlpha(0f), 0.001f)
        assertEquals(0f, pose.chromeAlpha(0.55f), 0.001f)
        assertEquals("the two bars never lie over each other", 0f, pose.pageBarAlpha(0.55f), 0.001f)
        assertEquals(1f, pose.chromeAlpha(1f), 0.001f)

        assertEquals(0f, pose.backdropAlpha(0f), 0.001f)
        assertEquals(1f, pose.backdropAlpha(0.45f), 0.001f)
        assertEquals(1f, pose.backdropAlpha(1f), 0.001f)
    }

    @Test
    fun cardsRiseFromBelowTheScreenOneAfterAnother() {
        for (place in 0..9) {
            assertEquals(1f, DeckTransitionPose.below(0f, place), 0.001f)
            assertEquals(0f, DeckTransitionPose.below(1f, place), 0.001f)
        }
        assertTrue(DeckTransitionPose.below(0.3f, 0) < DeckTransitionPose.below(0.3f, 1))
        assertTrue(DeckTransitionPose.below(0.3f, 1) < DeckTransitionPose.below(0.3f, 2))
        assertEquals(0f, DeckTransitionPose.dip(0f), 0.001f)
        assertEquals(0f, DeckTransitionPose.dip(1f), 0.001f)
    }

    @Test
    fun cardsFlyForAPageThatWasTappedAwayAndNotForAHeldOne() {
        val controller = DeckTransitionController()
        controller.prepareEnterDeck(tab("t1"), page, card, 24f, 10f)
        assertTrue(controller.flies)
        assertEquals(1f, controller.below(0), 0.001f)
        assertEquals(0f, controller.rightAway(), 0.001f)
        controller.finish(requireNotNull(controller.active).serial)
        assertFalse(controller.flies)
        assertEquals(0f, controller.below(0), 0.001f)

        controller.holdPage(tab("t1"), page, card, 24f, 10f)
        controller.carry(0.4f, androidx.compose.ui.geometry.Offset.Zero)
        controller.prepareEnterDeck(tab("t1"), page, card, 24f, 10f)
        assertFalse(controller.flies)
    }

    @Test
    fun aHeldPageStaysWhereItIsWhenTheTabsOpen() {
        val controller = DeckTransitionController()
        controller.holdPage(tab("t1"), page, card, 24f, 10f)
        controller.carry(0.4f, androidx.compose.ui.geometry.Offset(30f, 12f))
        assertTrue(controller.isHoldingPage)
        val held = requireNotNull(controller.frame())
        controller.prepareEnterDeck(tab("t1"), page, card, 24f, 10f)
        val entering = requireNotNull(controller.frame())
        assertEquals(held.left, entering.left, 0.01f)
        assertEquals(held.top, entering.top, 0.01f)
        assertEquals(held.width, entering.width, 0.01f)
    }

    @Test
    fun aHeldPageGoesOnToTheTileThatTheGridNamed() {
        val controller = DeckTransitionController()
        val tile = DeckRect(left = 48f, top = 420f, width = 460f, height = 1020f)
        controller.holdPage(tab("t1"), page, card, 24f, 10f)
        controller.carry(0.55f, androidx.compose.ui.geometry.Offset.Zero)
        controller.retargetCard("t1", tile, 15f)
        val held = controller.frame()
        controller.prepareEnterDeck(tab("t1"), page, card, 24f, 10f)
        assertEquals(tile, controller.active?.pose?.cardFrame)
        assertEquals(held, controller.frame())
    }

    @Test
    fun controllerTracksEnterDeckAndOpenTabPhasesAndHidesTargetCard() {
        val controller = DeckTransitionController()
        val first = tab("t1")
        assertFalse(controller.isActive)
        assertNull(controller.hiddenTabId)

        controller.prepareEnterDeck(first, page, card, 24f, 10f)
        assertTrue(controller.isActive)
        assertTrue(controller.isEnteringDeck)
        assertFalse(controller.keepDeckVisible)
        assertEquals("t1", controller.hiddenTabId)
        assertEquals(0f, controller.currentProgress(), 0.001f)
        assertEquals(1f, controller.currentOverlayAlpha(), 0.001f)

        val enterSerial = requireNotNull(controller.active).serial
        val retargeted = DeckRect(left = 48f, top = 420f, width = 460f, height = 1020f)
        controller.retargetCard("t1", retargeted, 15f)
        assertEquals(retargeted, controller.active?.pose?.cardFrame)
        assertEquals(15f, controller.active?.pose?.cardCornerDp ?: 0f, 0.001f)

        controller.finish(enterSerial)
        assertFalse(controller.isActive)
        assertNull(controller.hiddenTabId)

        controller.startOpenTab(first, page, card, 24f, 10f)
        assertTrue(controller.isOpeningTab)
        assertTrue(controller.keepDeckVisible)
        assertTrue(controller.isHandling("t1"))
        assertEquals("t1", controller.hiddenTabId)
        assertEquals(1f, controller.currentProgress(), 0.001f)

        val openSerial = requireNotNull(controller.active).serial
        controller.markExpanded(openSerial)
        assertTrue(controller.isSettlingTab)
        assertFalse(controller.keepDeckVisible)
        assertTrue(controller.isHandling("t1"))
        assertNull(controller.hiddenTabId)

        controller.finish(openSerial)
        assertFalse(controller.isActive)
        assertFalse(controller.isHandling("t1"))
    }
}
