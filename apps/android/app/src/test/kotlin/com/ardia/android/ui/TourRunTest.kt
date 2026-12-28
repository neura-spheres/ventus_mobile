package com.ardia.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TourRunTest {
    @Test
    fun goesThroughEveryLessonAndBackAgain() {
        val run = TourRun(Lesson.entries)
        assertEquals(Lesson.Back, run.lesson)
        run.finish()
        assertTrue(run.back())
        assertFalse(run.done)
        assertEquals(Lesson.Back, run.lesson)
        assertFalse(run.back())
        repeat(5) { run.finish(); run.next() }
        assertNull(run.lesson)
        run.next()
        assertTrue(run.back())
        assertEquals(Lesson.Bar, run.lesson)
    }

    @Test
    fun `a phone that swipes back but reports no strip still gets one`() {
        assertEquals(80f, backStrip(reported = 80f, swipesBack = true, usual = 60f))
        assertEquals(60f, backStrip(reported = 0f, swipesBack = true, usual = 60f))
        assertEquals(0f, backStrip(reported = 0f, swipesBack = false, usual = 60f))
    }
}
