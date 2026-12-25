package com.ardia.android.ui

import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class DeckPhysicsTest {
    private val spacing = 500f

    private fun settling(speed: Float, distance: Float): List<Float> {
        val spring = DeckPhysics.settleSpring(speed, distance)
        val start = DeckPhysics.settleVelocity(-speed * spacing, spacing, distance, spring)
        val animation = TargetBasedAnimation(DeckPhysics.settleSpec(false, spring), Float.VectorConverter, 0f, distance, start)
        return (0..1500).map { animation.getValueFromNanos(it * 1_000_000L) }
    }

    @Test
    fun theDeckComesToRestWithoutBouncing() {
        val positions = settling(speed = 0f, distance = 1f)
        assertTrue("Position at 300 ms: ${positions[300]}", positions[300] >= 0.95f)
        assertTrue(positions.zipWithNext().all { (a, b) -> a <= b && b <= 1f })
    }

    @Test
    fun scrollInsideTheDeckFollowsTheFingerExactly() {
        assertEquals(2f, DeckPhysics.rubberBand(2f, count = 5), 0f)
        assertEquals(1.5f, DeckPhysics.scrollDuringDrag(start = 2f, dx = 250f, spacing = spacing, count = 5), 0.0001f)
    }

    @Test
    fun edgesResistWithTheIosPowerCurve() {
        val past = 1.6f
        assertEquals(-(past.pow(0.7f)) * 0.35f, DeckPhysics.rubberBand(-past, count = 5), 0.0001f)
        assertEquals(4f + past.pow(0.7f) * 0.35f, DeckPhysics.rubberBand(4f + past, count = 5), 0.0001f)
        val near = -DeckPhysics.rubberBand(-0.1f, count = 5)
        val far = -DeckPhysics.rubberBand(-4f, count = 5)
        assertTrue(near > 0.1f * 0.35f)
        assertTrue(far < 4f * 0.35f)
        assertEquals(0f, DeckPhysics.rubberBand(0.3f, count = 1) - 0.3f.pow(0.7f) * 0.35f, 0.0001f)
    }

    @Test
    fun aThrownDeckTravelsWithItsSpeedAndStaysInside() {
        assertEquals(2, DeckPhysics.settleTarget(scroll = 2.2f, velocity = 0f, spacing = spacing, count = 10))
        assertEquals(0, DeckPhysics.settleTarget(scroll = 5f, velocity = 1_000_000f, spacing = spacing, count = 20))
        assertEquals(9, DeckPhysics.settleTarget(scroll = 5f, velocity = -1_000_000f, spacing = spacing, count = 10))
        assertEquals(0, DeckPhysics.settleTarget(scroll = 0f, velocity = 0f, spacing = spacing, count = 0))
        assertTrue(DeckPhysics.settleTarget(2f, -5000f, spacing, 20) > DeckPhysics.settleTarget(2f, -2500f, spacing, 20))
    }

    @Test
    fun aShortFlickAlwaysReachesTheNextCard() {
        assertEquals(3, DeckPhysics.settleTarget(scroll = 2.05f, velocity = -400f, spacing = spacing, count = 10))
        assertEquals(1, DeckPhysics.settleTarget(scroll = 1.95f, velocity = 400f, spacing = spacing, count = 10))
        assertEquals("a slow release goes to the nearest", 2, DeckPhysics.settleTarget(2.05f, -200f, spacing, 10))
    }

    @Test
    fun hardFlingsTravelAtMostEightCards() {
        assertEquals(12, DeckPhysics.settleTarget(scroll = 20f, velocity = 1_000_000f, spacing = spacing, count = 40))
    }

    @Test
    fun aFlingOnlySlowsDownIntoItsCard() {
        for (speed in listOf(0.5f, 2f, 6f, 20f)) {
            val target = DeckPhysics.settleTarget(scroll = 0f, velocity = -speed * spacing, spacing = spacing, count = 100).toFloat()
            if (target == 0f) continue
            val positions = settling(speed, target)
            assertTrue("$speed cards a second", positions.zipWithNext().all { (a, b) -> a <= b + 1e-4f && b <= target + 1e-3f })
        }
    }

    @Test
    fun aFastFlingNearEitherEndCannotCarryTheDeckPastItsLastCard() {
        for (sign in listOf(-1f, 1f)) {
            val positions = settling(speed = 12f * sign, distance = 0.06f * sign).map { it * sign }
            assertTrue(positions.zipWithNext().all { (a, b) -> a <= b + 1e-4f && b <= 0.0601f })
        }
    }

    @Test
    fun aFollowerNeverJumpsAndNeverPassesItsTargetFromRest() {
        val follower = SmoothFollower(response = 0.3f)
        val values = (0..120).map { follower.follow(1f, 1f / 60f); follower.value }
        assertTrue(values.zipWithNext().all { (a, b) -> a <= b && b <= 1f })
        assertTrue(values.first() < 0.2f)
        assertTrue(follower.rests(at = 1f, within = 0.001f))
        // A frame that comes late makes no difference to where it ends up.
        val late = SmoothFollower(0.3f).apply { repeat(4) { follow(1f, 0.05f) } }
        val even = SmoothFollower(0.3f).apply { repeat(20) { follow(1f, 0.01f) } }
        assertEquals(even.value, late.value, 0.001f)
    }

    @Test
    fun onlyNearbyCardsMount() {
        assertTrue(DeckPhysics.mounted(relative = -3.5f, leading = 10f, width = 1080f))
        assertTrue(!DeckPhysics.mounted(relative = -4f, leading = 10f, width = 1080f))
        assertTrue(!DeckPhysics.mounted(relative = 3f, leading = 1700f, width = 1080f))
    }
}
