package com.ardia.android.ui

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PageStackTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private var stack by mutableStateOf(listOf("list"))
    private val shown = sortedSetOf<String>()

    /** How often each page was made anew. A page that kept its place still has the number it got first. */
    private val numbers = mutableMapOf<String, Int>()
    private var made = 0
    private var swallowed = 0

    @Before
    fun show() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        activity.setContent {
            PageStack(stack, onBack = { stack = stack.dropLast(1) }) { page ->
                var number by rememberSaveable { mutableIntStateOf(0) }
                BackHandler(enabled = page == "search") { swallowed++ }
                DisposableEffect(Unit) {
                    if (number == 0) number = ++made
                    numbers[page] = number
                    shown += page
                    onDispose { shown -= page }
                }
            }
        }
        rest()
    }

    @After
    fun rest() = wait(2_000)

    private fun wait(millis: Int) = repeat(millis / 50) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)) }

    private fun back() = activity.onBackPressedDispatcher.onBackPressed()

    @Test
    fun `a page covers the one below, which is as it was when it comes back`() {
        stack = listOf("list", "ai")
        wait(100)
        assertEquals("both are there while one slides in", setOf("ai", "list"), shown)
        rest()
        assertEquals(setOf("ai"), shown)
        back()
        wait(100)
        assertEquals(setOf("ai", "list"), shown)
        rest()
        assertEquals(setOf("list"), shown)
        assertEquals("the list kept its place", 1, numbers["list"])
        stack = listOf("list", "ai")
        rest()
        assertEquals("a page that was closed starts anew", 3, numbers["ai"])
    }

    @Test
    fun `going back over several pages at once leaves only the one asked for`() {
        stack = listOf("list", "ai")
        rest()
        stack = listOf("list", "ai", "browse")
        rest()
        stack = listOf("list", "ai", "browse", "provider")
        rest()
        stack = listOf("list", "ai")
        rest()
        assertEquals(setOf("ai"), shown)
        assertEquals(2, numbers["ai"])
    }

    @Test
    fun `quick steps back all count, also over a page that answers back itself`() {
        stack = listOf("list", "search")
        rest()
        stack = listOf("list", "search", "ai")
        wait(100)
        back()
        wait(100)
        assertEquals(listOf("list", "search"), stack)
        assertEquals(0, swallowed)
        rest()
        assertEquals(setOf("search"), shown)
        back()
        assertEquals("at rest the page answers itself", 1, swallowed)
    }

    @Test
    fun `another set of pages is there at once`() {
        stack = listOf("list", "ai")
        rest()
        stack = listOf("list", "about")
        wait(100)
        assertEquals(setOf("about"), shown)
        rest()
        back()
        rest()
        assertEquals(setOf("list"), shown)
    }
}
