package com.ardia.android.reading

import com.ardia.browser.ReadableContent
import com.ardia.research.ResearchLink
import com.ardia.research.ResearchSearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingSessionsTest {
    private val article = listOf(
        "Sourdough bread rises because wild yeast and lactic acid bacteria ferment the flour over many hours.",
        "Bakers keep a starter alive by feeding it equal weights of flour and water every day at room temperature.",
        "A longer cold proof in the fridge gives the loaf a more sour flavour and a crust that blisters in the oven.",
        "Most home bakers bake sourdough in a heavy covered pot so the steam stays in while the crust sets.",
    )

    private fun content(url: String) = ReadableContent(
        url = url, title = "Sourdough", siteName = "Bread", byline = null, excerpt = null, leadImage = null,
        language = "en", paragraphs = article, html = "", wordCount = 80, isArticle = true,
    )

    private class FakeModel(private val ready: ModelReadiness) : OnDeviceModel {
        var calls = 0
        override val name = "Test Model"
        override suspend fun readiness() = ready
        override suspend fun warmUp() {}
        override suspend fun characterBudget() = 4_000
        override suspend fun fit(instructions: String, characters: Int, prompt: (Int) -> String) = prompt(characters)
        override suspend fun stream(instructions: String, prompt: String, onText: (String) -> Unit) {
            calls++
            onText("- Wild yeast ferments the dough [1]")
        }
        override fun writingFailed(error: Exception?) = ModelReadiness.Missing("Test Model couldn’t answer", "write_failed", isMomentary = true)
    }

    private class FakeCloud(override var name: String = "Claude", var fails: Boolean = false) : CloudWriter {
        override val isConnected = MutableStateFlow(true)
        var calls = 0
        override suspend fun stream(instructions: String, prompt: String, onText: (String) -> Unit): String {
            calls++
            if (fails) throw CloudFailure("$name is busy right now.")
            onText("- Written on the plan [1]")
            return "gpt-test"
        }
    }

    private inner class FakeWeb : ResearchWeb {
        var searches = 0
        override suspend fun search(query: String) = listOf(ResearchLink("https://bread.example/a", "Bread")).also { searches++ }
        override suspend fun read(link: ResearchLink) = content(link.url)
        override fun finish() {}
        override fun takeRefusedPrivateAddress() = false
    }

    private val missing = ModelReadiness.Missing("Test Model isn’t on this phone", "not_offered", isMomentary = false, isOffered = false)

    @Test
    fun summaryQuotesKeyLinesWhenNoModelCanWrite() = runTest {
        val session = PageSummary(PageSummary.Trigger.Pinch, "p", 0, false, "", "https://bread.example/a", SummaryWriterChoice.OnDevice, FakeModel(missing), null, { content("https://bread.example/a") }, { true }, StandardTestDispatcher(testScheduler))
        session.start()
        testScheduler.advanceUntilIdle()
        assertEquals(PageSummary.Phase.Done, session.phase)
        assertEquals(PageSummary.Writer.Excerpts, session.writer)
        assertTrue(session.text.startsWith("- "))
    }

    @Test
    fun incognitoSummaryStaysOnPhoneUntilAsked() = runTest {
        val cloud = FakeCloud()
        val model = FakeModel(ModelReadiness.Ready)
        val session = PageSummary(PageSummary.Trigger.Menu, "p", 0, true, "", "https://bread.example/a", SummaryWriterChoice.ChatGPT, model, cloud, { content("https://bread.example/a") }, { true }, StandardTestDispatcher(testScheduler))
        session.start()
        testScheduler.advanceUntilIdle()
        assertEquals(0, cloud.calls)
        assertEquals(PageSummary.Writer.OnDevice, session.writer)
        assertTrue(session.canUseChatGPTOnPrivate)
        session.useChatGPTOnPrivate()
        testScheduler.advanceUntilIdle()
        assertEquals(1, cloud.calls)
        assertEquals(PageSummary.Writer.ChatGPT("gpt-test"), session.writer)
    }

    @Test
    fun chosenChatGPTWritesNormalPages() = runTest {
        val cloud = FakeCloud()
        val session = PageSummary(PageSummary.Trigger.Menu, "p", 0, false, "", "https://bread.example/a", SummaryWriterChoice.ChatGPT, FakeModel(ModelReadiness.Ready), cloud, { content("https://bread.example/a") }, { true }, StandardTestDispatcher(testScheduler))
        session.start()
        testScheduler.advanceUntilIdle()
        assertEquals(1, cloud.calls)
        assertEquals(PageSummary.Writer.ChatGPT("gpt-test"), session.writer)
    }

    @Test
    fun browseForMeQuotesCitedLinesWithoutAModel() = runTest {
        val session = BrowseForMe("why does sourdough rise", false, FakeWeb(), FakeModel(missing), null, StandardTestDispatcher(testScheduler))
        session.start()
        testScheduler.advanceUntilIdle()
        assertEquals(BrowseForMe.Phase.Done, session.phase)
        assertEquals(BrowseForMe.Writer.Excerpts, session.writer)
        assertTrue(session.answer.contains("[1]"))
    }

    @Test
    fun incognitoBrowseForMeNeverReachesTheCloudUnasked() = runTest {
        val cloud = FakeCloud()
        val session = BrowseForMe("why does sourdough rise", true, FakeWeb(), FakeModel(ModelReadiness.Ready), cloud, StandardTestDispatcher(testScheduler))
        session.start()
        testScheduler.advanceUntilIdle()
        assertEquals(0, cloud.calls)
        assertEquals(BrowseForMe.Writer.OnDevice, session.writer)
        assertTrue(session.canUseChatGPTOnPrivate)
    }

    @Test
    fun anIncognitoYesIsForOneProvider() = runTest {
        val cloud = FakeCloud()
        val session = BrowseForMe("why does sourdough rise", true, FakeWeb(), FakeModel(missing), cloud, StandardTestDispatcher(testScheduler))
        session.start()
        testScheduler.advanceUntilIdle()
        session.useChatGPTOnPrivate()
        testScheduler.advanceUntilIdle()
        assertEquals(BrowseForMe.Writer.ChatGPT, session.writer)
        cloud.name = "Gemini"
        assertEquals("Claude", session.cloudName)
        session.rewrite()
        testScheduler.advanceUntilIdle()
        assertEquals(1, cloud.calls)
        assertEquals(BrowseForMe.Writer.Excerpts, session.writer)
        assertTrue(session.canUseChatGPTOnPrivate)
    }

    @Test
    fun tryingAgainKeepsThePagesAlreadyRead() = runTest {
        val cloud = FakeCloud(fails = true)
        val web = FakeWeb()
        val session = BrowseForMe("why does sourdough rise", false, web, FakeModel(missing), cloud, StandardTestDispatcher(testScheduler))
        session.start()
        testScheduler.advanceUntilIdle()
        assertTrue(session.chatGPTFellBack)
        cloud.fails = false
        session.rewrite()
        testScheduler.advanceUntilIdle()
        assertEquals(BrowseForMe.Writer.ChatGPT, session.writer)
        assertEquals(1, web.searches)
        session.retry()
        testScheduler.advanceUntilIdle()
        assertEquals(2, web.searches)
        assertEquals(BrowseForMe.Phase.Done, session.phase)
    }

    @Test
    fun stopsReadingOnceEnoughPagesAreRead() = runTest {
        val links = (1..12).map { ResearchLink("https://bread.example/$it", "Bread $it") }
        val web = object : ResearchWeb by FakeWeb() {
            override suspend fun search(query: String) = links
            override suspend fun read(link: ResearchLink) = if (link == links[1]) awaitCancellation() else content(link.url)
        }
        val session = BrowseForMe("why does sourdough rise", false, web, FakeModel(missing), null, StandardTestDispatcher(testScheduler))
        session.start()
        testScheduler.advanceUntilIdle()
        assertEquals(BrowseForMe.Phase.Done, session.phase)
        assertEquals(ResearchSearch.RESULT_LIMIT, session.sources.size)
        assertTrue(testScheduler.currentTime < BrowseForMe.READING_MS)
    }

    private object NoChoices : ChoiceStore {
        override fun flag(key: String, fallback: Boolean) = fallback
        override fun text(key: String): String? = null
        override fun number(key: String, fallback: Float) = fallback
        override fun putFlag(key: String, value: Boolean) {}
        override fun putText(key: String, value: String) {}
        override fun putNumber(key: String, value: Float) {}
    }

    @Test
    fun resultsPagesWaitToBeGoneBackTo() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val cloud = FakeCloud()
            val reading = Reading(ReadingChoices(NoChoices), backgroundScope, { FakeWeb() }, { _, _ -> "tab" }, FakeModel(missing))
            reading.connectCloud(cloud)
            reading.browseForMe("bread", isPrivate = false)
            testScheduler.advanceUntilIdle()
            val first = reading.research.value!!
            reading.browseForMe("rye bread", isPrivate = false, from = first)
            testScheduler.advanceUntilIdle()
            val second = reading.research.value!!
            reading.openCited(second, "https://bread.example/a")
            assertNull(reading.research.value)
            // Pages that aren't on screen still have to know that the provider is gone.
            cloud.isConnected.value = false
            testScheduler.runCurrent()
            assertFalse(first.cloudConnected || second.cloudConnected)
            assertFalse(reading.returnFrom("another tab"))
            assertTrue(reading.returnFrom("tab"))
            assertSame(second, reading.research.value)
            reading.stepBack()
            assertSame(first, reading.research.value)
            reading.openCited(first, "https://bread.example/a")
            reading.pageClosed("tab")
            assertFalse(reading.returnFrom("tab"))
            reading.browseForMe("bread", isPrivate = true)
            reading.openCited(reading.research.value!!, "https://bread.example/a")
            reading.privateBrowsingEnded()
            assertFalse(reading.returnFrom("tab"))
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun sharedSummariesAndAnswersCarryCleanAddresses() = runTest {
        val tracked = "https://bread.example/a?utm_source=mail"
        val summary = PageSummary(PageSummary.Trigger.Menu, "p", 0, false, "", tracked, SummaryWriterChoice.OnDevice, FakeModel(missing), null, { content(tracked).copy(title = tracked) }, { true }, StandardTestDispatcher(testScheduler))
        summary.start()
        val web = object : ResearchWeb by FakeWeb() {
            override suspend fun search(query: String) = listOf(ResearchLink(tracked, "Bread"))
        }
        val answer = BrowseForMe("why does sourdough rise", false, web, FakeModel(missing), null, StandardTestDispatcher(testScheduler))
        answer.start()
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("https://bread.example/a", "https://bread.example/a"), summary.shareText().lines().let { listOf(it.first(), it.last()) })
        assertEquals("[1] https://bread.example/a", answer.shareText().lines().last())
    }

    @Test
    fun excerptsSkipDuplicatesAndShortLines() {
        val lines = PageExcerpts.lines(content("https://bread.example/a").copy(excerpt = article[0], paragraphs = listOf("Short.") + article))
        assertEquals(4, lines.lines().size)
        assertEquals(1, lines.lines().count { it.contains("wild yeast") })
    }
}
