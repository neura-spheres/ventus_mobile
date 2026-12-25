package com.ardia.android.browse

import android.app.Application
import android.app.Notification
import com.ardia.android.ui.DownloadWords
import com.ardia.browser.DownloadFailure
import com.ardia.browser.DownloadOutcome
import com.ardia.browser.PageDownload
import com.ardia.phone.NoticeDownload
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DownloadFeedbackTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val again = PageDownload("https://a.example/secret.zip", "secret.zip", null, 5, null, null, null, false)

    private fun notice(isPrivate: Boolean = false, id: Long = 1) = NoticeDownload(id = id, fileName = "secret.zip", url = "https://a.example/secret.zip", pageId = "p", isPrivate = isPrivate, privateSession = null)

    private fun running(bytes: Long, total: Long?, left: Long? = null, isPrivate: Boolean = false, id: Long = 1) = RunningDownload(notice(isPrivate, id), bytes, total, secondsLeft = left)

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

    @Test
    fun progressIsToldAsFarAsItIsKnown() {
        assertEquals("3.2 of 12 MB · 8 s left", DownloadWords.progress(running(3_200_000, 12_000_000, 8), Locale.US))
        assertEquals("900 kB of 12 MB", DownloadWords.progress(running(900_000, 12_000_000), Locale.US))
        assertEquals("3.2 MB", DownloadWords.progress(running(3_200_000, null), Locale.US))
        assertEquals("4.0 of 24 MB", DownloadWords.progress(listOf(running(1_000_000, 12_000_000), running(3_000_000, 12_000_000, id = 2)), Locale.US))
        assertEquals("4.0 MB", DownloadWords.progress(listOf(running(1_000_000, 12_000_000), running(3_000_000, null, id = 2)), Locale.US))
    }

    @Test
    fun allDownloadsShareOneRingWhichWaitsForEverySize() {
        assertEquals(0.25f, listOf(running(10, 20), running(0, 20, id = 2)).fraction()!!, 0.001f)
        assertNull(listOf(running(10, 20), running(0, null, id = 2)).fraction())
        assertEquals(1f, listOf(running(30, 20)).fraction()!!, 0f)
        assertNull(emptyList<RunningDownload>().fraction())
    }

    @Test
    fun timeLeftNeedsAFewLooksAndThenHoldsStill() {
        val pace = DownloadPace()
        pace.note(0, 1_000)
        pace.note(1_000, 2_000)
        assertNull("too early to tell", pace.secondsLeft(100_000))
        repeat(9) { pace.note(2_000L + it * 1_000, 3_000L + it * 1_000) }
        assertEquals(90L, pace.secondsLeft(100_000)!!, 1L)
        pace.note(10_000, 13_000)
        assertTrue("one pause doesn't double it", pace.secondsLeft(100_000)!! < 150)
        assertNull(pace.secondsLeft(null))
    }

    private fun assertEquals(expected: Long, actual: Long, within: Long) = assertTrue("$actual", kotlin.math.abs(expected - actual) <= within)

    @Test
    fun theRunningNotificationShowsHowFarItIsAndCanCancel() {
        val shown = DownloadService.ongoing(context, listOf(running(6, 24)))
        assertEquals("secret.zip", shown.title())
        assertEquals(25, shown.extras.getInt(Notification.EXTRA_PROGRESS))
        assertFalse(shown.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        assertTrue(shown.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals(listOf("Cancel"), shown.actions.map { it.title.toString() })
        val several = DownloadService.ongoing(context, listOf(running(6, 24), running(1, null, id = 2)))
        assertEquals("2 downloads", several.title())
        assertTrue(several.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        assertEquals(listOf("Cancel All"), several.actions.map { it.title.toString() })
    }

    @Test
    fun incognitoNamesStayOffTheLockScreen() {
        val failed = EndedDownload(notice(isPrivate = true), DownloadOutcome.Failed("secret.zip", DownloadFailure.entries.first(), true), 5, null)
        for (shown in listOf(DownloadService.ongoing(context, listOf(running(6, 24, isPrivate = true))), DownloadService.ended(context, failed))) {
            assertEquals(Notification.VISIBILITY_PRIVATE, shown.visibility)
            assertFalse(shown.publicVersion.title().orEmpty().contains("secret"))
        }
    }

    @Test
    fun anotherTryIsOfferedOnlyWhereItCanHelp() {
        val outcome = DownloadOutcome.Failed("secret.zip", DownloadFailure.entries.first(), false)
        assertEquals(listOf("Try Again"), DownloadService.ended(context, EndedDownload(notice(), outcome, 5, again)).actions.map { it.title.toString() })
        assertNull(DownloadService.ended(context, EndedDownload(notice(), outcome, 5, null)).actions)
        assertNotNull(DownloadService.ended(context, EndedDownload(notice(), outcome, 5, null)).contentIntent)
    }
}
