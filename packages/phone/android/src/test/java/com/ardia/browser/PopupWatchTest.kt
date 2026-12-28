package com.ardia.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PopupWatchTest {
    private var now = 0L
    private val asked = ArrayList<String>()
    private val watch = PopupWatch("https://news.test/") { now }

    private fun blocks(url: String) = watch.blocks(url) { address, opener ->
        assertEquals("https://news.test/", opener)
        asked += address
        address.startsWith("https://ads.")
    }

    @Test
    fun followsRedirectsUntilOneIsAnAdAndAnswersOnce() {
        assertFalse(blocks("about:blank"))
        assertFalse(blocks("https://redirect.test/"))
        assertTrue(blocks("https://ads.test/"))
        assertTrue(watch.isBlocked)
        assertFalse(blocks("https://ads.test/"))
        assertEquals(3, asked.size)
    }

    @Test
    fun aTouchedPageIsNoLongerAPopup() {
        watch.touched()
        assertFalse(blocks("https://ads.test/"))
        assertTrue(asked.isEmpty())
    }

    @Test
    fun stopsWatchingWhenTheTimeIsUp() {
        now = PopupWatch.WATCH_MILLIS + 1
        assertFalse(blocks("https://ads.test/"))
        assertTrue(asked.isEmpty())
    }
}
