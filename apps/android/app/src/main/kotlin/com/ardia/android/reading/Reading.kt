package com.ardia.android.reading

import android.app.Activity
import android.content.Context
import com.ardia.android.ai.Ai
import com.ardia.android.chatgpt.ChatGPTAccount
import com.ardia.android.core.CoreStore
import com.ardia.android.talk.TalkToMeHost
import com.ardia.browser.BrowserUrl
import com.ardia.browser.Page
import com.ardia.browser.PageEngine
import com.ardia.browsing.PageDocument
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class Reading(
    val choices: ReadingChoices,
    private val scope: CoroutineScope,
    private val webFor: (isPrivate: Boolean) -> ResearchWeb,
    private val openSource: (url: String, isPrivate: Boolean) -> String?,
    val model: OnDeviceModel = GeminiNano,
    val ai: Ai? = null,
) {
    private val summaryState = MutableStateFlow<PageSummary?>(null)
    val summary: StateFlow<PageSummary?> = summaryState.asStateFlow()

    private val readerState = MutableStateFlow<PageReader?>(null)
    val reader: StateFlow<PageReader?> = readerState.asStateFlow()

    private val researchState = MutableStateFlow<BrowseForMe?>(null)
    val research: StateFlow<BrowseForMe?> = researchState.asStateFlow()

    private val cloudState = MutableStateFlow<CloudWriter?>(null)
    val cloud: StateFlow<CloudWriter?> = cloudState.asStateFlow()

    private val talkState = MutableStateFlow<TalkToMeHost?>(null)
    val talk: StateFlow<TalkToMeHost?> = talkState.asStateFlow()

    var report: (name: String, fields: Map<String, Any?>) -> Unit = { _, _ -> }

    val chatGPT: ChatGPTAccount? get() = ai?.account

    /** Set by the browser, which owns the settings screen and the search. */
    var openAiSettings: () -> Unit = {}
    var editSearch: (BrowseForMe) -> Unit = {}
    var searchInstead: (BrowseForMe) -> Unit = {}

    init {
        chatGPT?.report = { name, fields -> report(name, fields) }
    }

    private val documents = HashMap<String, PageDocument>()
    private var shownPageId: String? = null
    private var cloudWatch: Job? = null

    val summariesOn: Boolean get() = choices.summariesOn.value

    fun connectCloud(writer: CloudWriter?) {
        cloudWatch?.cancel()
        cloudState.value = writer
        if (writer == null) return cloudChanged(false)
        cloudWatch = scope.launch { writer.isConnected.collect(::cloudChanged) }
    }

    private fun cloudChanged(connected: Boolean) {
        summaryState.value?.cloudConnectivityChanged(connected)
        for (session in held()) session.cloudConnectivityChanged(connected)
    }

    fun document(pageId: String): Long = documents[pageId]?.generation ?: 0L

    fun sawPage(pageId: String, url: String?, isLoading: Boolean) {
        val generation = documents.getOrPut(pageId) { PageDocument() }.saw(url, isLoading)
        summaryState.value?.let { if (it.pageId == pageId && it.document != generation) closeSummary() }
        readerState.value?.let { if (it.pageId == pageId && it.document != generation) closeReader() }
    }

    fun showing(pageId: String?) {
        if (shownPageId == pageId) return
        shownPageId = pageId
        summaryState.value?.let { if (it.pageId != pageId) closeSummary() }
        readerState.value?.let { if (it.pageId != pageId) closeReader() }
    }

    fun mayPinch(page: Page): Boolean {
        if (!summariesOn || readerState.value != null || researchState.value != null) return false
        val open = summaryState.value
        return open == null || open.pageId != page.id || open.document != document(page.id)
    }

    fun summarize(page: Page, trigger: PageSummary.Trigger): Boolean {
        if (!summariesOn) return false
        val state = page.state.value
        if (!BrowserUrl.isWeb(state.url) || state.failure != null || state.isLoading) return false
        val generation = document(page.id)
        summaryState.value?.let { open ->
            if (open.pageId == page.id && open.document == generation && open.phase !is PageSummary.Phase.Failed && open.phase !is PageSummary.Phase.Interrupted) return true
        }
        closeSummary()
        val revision = choices.revision
        var made: PageSummary? = null
        val session = PageSummary(
            trigger = trigger,
            pageId = page.id,
            document = generation,
            isPrivate = page.isPrivate,
            title = state.title,
            url = state.url.orEmpty(),
            choice = choices.writer.value,
            model = model,
            cloud = cloudState.value,
            read = { page.readableContent() },
            isCurrent = { summaryState.value === made && choices.revision == revision && document(page.id) == generation },
        )
        made = session
        session.onSettled = { settled ->
            report(
                "page.summarySettled",
                mapOf(
                    "trigger" to settled.trigger.raw,
                    "outcome" to settled.outcome,
                    "chatGPTFellBack" to settled.chatGPTFellBack,
                    "geminiNanoMissing" to settled.modelMissing,
                    "isPrivate" to settled.isPrivate,
                ),
            )
        }
        summaryState.value = session
        report("page.summaryOpened", mapOf("trigger" to trigger.raw, "isPrivate" to page.isPrivate))
        session.start()
        return true
    }

    fun closeSummary() {
        val open = summaryState.value ?: return
        summaryState.value = null
        open.cancel()
    }

    fun openReader(page: Page): Boolean {
        val state = page.state.value
        if (!BrowserUrl.isWeb(state.url) || state.failure != null) return false
        closeSummary()
        closeReader()
        val generation = document(page.id)
        var made: PageReader? = null
        val session = PageReader(
            pageId = page.id,
            document = generation,
            isPrivate = page.isPrivate,
            title = state.title,
            url = state.url.orEmpty(),
            read = { page.readableContent() },
            isCurrent = { readerState.value === made && document(page.id) == generation },
        )
        made = session
        session.onSettled = { settled -> report("page.readerSettled", mapOf("outcome" to settled.outcome, "isPrivate" to settled.isPrivate)) }
        readerState.value = session
        session.start()
        return true
    }

    fun closeReader() {
        val open = readerState.value ?: return
        readerState.value = null
        open.cancel()
    }

    /** Results pages to step back to, the newest last. */
    private val earlier = ArrayDeque<BrowseForMe>()

    /** The results page a tab was opened from, so going back from that tab leads to it again. */
    private var left: Pair<String, BrowseForMe>? = null

    /** Every results page that is open, whether it is on screen or waiting to be gone back to. */
    private fun held(): List<BrowseForMe> = listOfNotNull(researchState.value, left?.second) + earlier

    /** [from] is the results page this search was picked on. */
    fun browseForMe(query: String, isPrivate: Boolean, from: BrowseForMe? = null): Boolean {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return false
        if (from == null) {
            closeResearch()
        } else {
            talkState.value?.talk?.close(from.id)
            earlier += from
        }
        val session = BrowseForMe(trimmed, isPrivate, webFor(isPrivate), model, cloudState.value)
        session.onSettled = { settled ->
            report(
                "browseForMe.settled",
                mapOf(
                    "outcome" to settled.outcome,
                    "chatGPTFellBack" to settled.chatGPTFellBack,
                    "geminiNanoMissing" to settled.modelMissing,
                    "refusedPrivateAddress" to settled.refusedPrivateAddress,
                    "isPrivate" to settled.isPrivate,
                    "sources" to settled.sources.size,
                ),
            )
        }
        researchState.value = session
        report("browseForMe.opened", mapOf("isPrivate" to isPrivate))
        session.start()
        return true
    }

    fun closeResearch() {
        val open = held()
        researchState.value = null
        left = null
        earlier.clear()
        for (session in open) end(session)
    }

    private fun end(session: BrowseForMe) {
        talkState.value?.talk?.close(session.id)
        session.cancel()
    }

    /** Goes to the results page before this one, or closes the only one. */
    fun stepBack() {
        val open = researchState.value ?: return
        val before = earlier.removeLastOrNull() ?: return closeResearch()
        researchState.value = before
        end(open)
    }

    /** Shows the results page that [tabId] was opened from. False when it wasn't opened from one. */
    fun returnFrom(tabId: String): Boolean {
        val (tab, session) = left ?: return false
        if (tab != tabId) return false
        left = null
        researchState.value = session
        return true
    }

    fun offerTalk(host: TalkToMeHost) {
        if (talkState.value == null) talkState.value = host
    }

    fun connectChatGPT(activity: Activity, then: (Boolean) -> Unit = {}): Job? {
        val account = chatGPT ?: return null
        return scope.launch(Dispatchers.Main.immediate) { then(account.signIn(activity)) }
    }

    fun disconnectChatGPT(): Job? {
        val account = chatGPT ?: return null
        return scope.launch(Dispatchers.Main.immediate) { account.disconnect() }
    }

    fun stepReader(larger: Boolean) {
        if (choices.stepReader(larger)) reportReaderLook()
    }

    fun chooseReaderSerif(serif: Boolean) {
        if (choices.chooseReaderSerif(serif)) reportReaderLook()
    }

    fun chooseReaderTheme(theme: ReaderTheme) {
        if (choices.chooseReaderTheme(theme)) reportReaderLook()
    }

    private fun reportReaderLook() {
        val look = choices.readerLook.value
        report("reader.appearance", mapOf("step" to look.step, "serif" to look.serif, "theme" to (look.theme?.raw ?: "system")))
    }

    fun openCited(session: BrowseForMe, url: String) {
        if (!BrowserUrl.isWeb(url)) return
        val isPrivate = session.isPrivate
        report("browseForMe.sourceOpened", mapOf("isPrivate" to isPrivate))
        talkState.value?.talk?.close(session.id)
        researchState.value = null
        val tab = openSource(url, isPrivate)
        if (tab != null) {
            left = tab to session
        } else {
            end(session)
            closeResearch()
        }
    }

    fun back(): Boolean {
        if (researchState.value != null) {
            stepBack()
            return true
        }
        if (readerState.value != null) {
            closeReader()
            return true
        }
        if (summaryState.value != null) {
            closeSummary()
            return true
        }
        return false
    }

    fun pageClosed(pageId: String) {
        documents.remove(pageId)
        summaryState.value?.let { if (it.pageId == pageId) closeSummary() }
        readerState.value?.let { if (it.pageId == pageId) closeReader() }
        if (left?.first == pageId) closeResearch()
    }

    fun privateBrowsingEnded() {
        if (summaryState.value?.isPrivate == true) closeSummary()
        if (readerState.value?.isPrivate == true) closeReader()
        if (held().any { it.isPrivate }) closeResearch()
    }

    fun turnSummaries(on: Boolean) {
        choices.turnSummaries(on)
        if (!on) closeSummary()
        report("pageSummary.enabled", mapOf("on" to on))
    }

    fun chooseWriter(choice: SummaryWriterChoice) {
        choices.chooseWriter(choice)
        closeSummary()
        report("pageSummary.writer", mapOf("writer" to choice.raw))
    }

    suspend fun modelReadiness(): ModelReadiness = runCatching { model.readiness() }.getOrElse {
        ModelReadiness.Missing("${model.name} didn’t start", "errors", isMomentary = true)
    }

    private var warmedUp = false

    fun warmUp(context: Context, store: CoreStore) {
        if (warmedUp) return
        warmedUp = true
        ai?.let { scope.launch(Dispatchers.Main.immediate) { it.restore() } }
        scope.launch(Dispatchers.Main.immediate) {
            val problem = withContext(Dispatchers.IO) { TalkToMeHost.engineProblem() }
            if (problem == null) offerTalk(TalkToMeHost(context, store) { name, fields -> report(name, fields) })
        }
    }

    companion object {
        fun live(context: Context, engine: PageEngine, scope: CoroutineScope, duckDuckGoFirst: () -> Boolean, openSource: (url: String, isPrivate: Boolean) -> String?): Reading {
            val ai = Ai(context, scope, ChatGPTAccount(context))
            val reading = Reading(
                choices = ReadingChoices(context),
                scope = scope,
                webFor = { isPrivate -> InertResearchWeb(context, if (isPrivate) engine.privateFilter ?: engine.filter else engine.filter, isPrivate, duckDuckGoFirst()) },
                openSource = openSource,
                ai = ai,
            )
            reading.connectCloud(ai)
            return reading
        }
    }
}
