package com.ardia.phone

import com.ardia.browser.PageState
import com.ardia.browsing.PullToRefreshRules
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PullReloadTest {
    @Test
    fun theIndicatorEndsWhenTheReloadCommitsWhileTheLoadGoesOn() = runTest {
        val pulled = PageState(loadCompletions = 4, visibleCommits = 2)
        val state = MutableStateFlow(pulled)
        val ending = async { state.awaitPullReload(pulled) }
        testScheduler.runCurrent()
        state.value = state.value.copy(isLoading = true)
        testScheduler.advanceTimeBy(1_500)
        testScheduler.runCurrent()
        assertFalse(ending.isCompleted)

        state.value = state.value.copy(visibleCommits = 3)
        assertEquals(PullEnd.Committed, ending.await())
        assertEquals(1_500L, currentTime)
        assertEquals(true, state.value.isLoading)
    }

    @Test
    fun theRingFillsUpToTheReloadAndLoadsOnFromThere() {
        val sweeps = (0..PullToRefreshRules.TRIGGER_DP.toInt()).map { PullRing.sweep(it.toFloat()) }
        assertEquals(0f, sweeps[5], 0f)
        assertEquals("it only ever grows", sweeps.sorted(), sweeps)
        val full = PullRing.sweep(PullToRefreshRules.TRIGGER_DP)
        assertEquals(full, PullRing.sweep(PullToRefreshRules.LIMIT_DP), 0f)
        assertEquals("no jump when the finger lets go", 0f to full, PullRing.loading(0f))
        val (turned, sweep) = PullRing.loading(1f)
        assertEquals("nor when a cycle starts over", 0f, turned % PullRing.FULL, 0.01f)
        assertEquals(full, sweep, 0.01f)
        assertEquals(0f, PullRing.corner(0f), 0f)
    }

    @Test
    fun aReloadThatFinishedBeforeObservationEndsAtOnce() = runTest {
        val pulled = PageState(loadCompletions = 4)
        val state = MutableStateFlow(pulled)
        state.value = state.value.copy(isLoading = true)
        state.value = state.value.copy(isLoading = false, loadCompletions = 5)

        assertEquals(PullEnd.Committed, state.awaitPullReload(pulled))
        assertEquals(0L, currentTime)
    }

    @Test
    fun aFailedReloadWithoutACommitStillEndsWhenTheLoadStops() = runTest {
        val pulled = PageState(loadCompletions = 4, visibleCommits = 7)
        val state = MutableStateFlow(pulled.copy(isLoading = true))
        val ending = async { state.awaitPullReload(pulled) }
        testScheduler.runCurrent()
        assertFalse(ending.isCompleted)

        state.value = state.value.copy(isLoading = false, loadCompletions = 5)
        assertEquals(PullEnd.Committed, ending.await())
    }

    @Test
    fun aReloadThatNeverStartsEndsAfterTheStartGrace() = runTest {
        val pulled = PageState(loadCompletions = 4)
        val state = MutableStateFlow(pulled)

        assertEquals(PullEnd.Unstarted, state.awaitPullReload(pulled))
        assertEquals(PullToRefreshRules.START_GRACE_MILLIS, currentTime)
    }

    @Test
    fun aStartedReloadThatNeverCommitsTimesOut() = runTest {
        val pulled = PageState(loadCompletions = 4)
        val state = MutableStateFlow(pulled.copy(isLoading = true))

        assertEquals(PullEnd.TimedOut, state.awaitPullReload(pulled))
        assertEquals(PullToRefreshRules.TIMEOUT_MILLIS, currentTime)
    }

    @Test
    fun aReloadThatStartsLateStillTimesOutWithinOneCapFromThePull() = runTest {
        val pulled = PageState(loadCompletions = 4)
        val state = MutableStateFlow(pulled)
        val ending = async { state.awaitPullReload(pulled) }
        testScheduler.advanceTimeBy(1_500)
        testScheduler.runCurrent()
        state.value = state.value.copy(isLoading = true)

        assertEquals(PullEnd.TimedOut, ending.await())
        assertEquals(PullToRefreshRules.TIMEOUT_MILLIS, currentTime)
    }
}
