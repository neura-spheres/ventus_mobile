package com.ardia.android.filtering

import com.ardia.blocking.*
import java.io.File
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BraveCompilerTest {
    @get:Rule val folder = TemporaryFolder()
    private val page = "https://news.example/story"

    @Test
    fun listSafetyBeforeNativeCompilation() {
        val rules = listOf("*", "||ads.example^", "!#if env_firefox", "||inactive.example^", "!#endif") +
            List(140) { "/[0-9]+/" }
        val parsed = FilterParser.parse(rules.joinToString("\n"), "custom", compiler = BraveCompiler(folder.root))
        assertEquals(1, parsed.skipped[SkipReason.TOO_BROAD])
        assertEquals(12, parsed.skipped[SkipReason.UNINDEXED_REGEX])
        assertEquals(129, parsed.networkRuleCount)
    }

    @Test
    fun resourceTypesMethodsExceptionsAndPopups() {
        val compiler = BraveCompiler(folder.root)
        val ads = compiler.prepare(
            listOf(
                "||ad.example^", "||images.example^\$image,third-party",
                "||force.example^\$important", "||disabled.example^",
                "||post.example^\$method=POST", "||pop.example^\$popup",
                "||replace.example^\$script,redirect=noop.js",
                "||style.example^\$redirect=noop.css", "||pixel.example^\$redirect=1x1.gif",
                "||text.example^\$redirect=empty", "||pass.example^\$redirect-rule=noop.js",
            ).joinToString("\n"),
        )
        val trackers = compiler.prepare("@@||ad.example^\$domain=good.example\n||disabled.example^\$badfilter\n||stats.example^")
        val mine = compiler.prepare("@@||force.example^\n@@||stats.example^\$image")
        compiler.compile(ads, trackers, "||notice.example^", mine).use { engine ->
            fun action(host: String, type: RequestType = RequestType.SCRIPT, mask: Int = 15, from: String = page, method: String = "GET") =
                engine.decide("https://$host.example/path", from, type, method, mask)
            assertEquals(NetworkAction.BLOCK, action("ad"))
            assertEquals(NetworkAction.ALLOW, action("ad", from = "https://good.example/"))
            assertEquals(NetworkAction.ALLOW, action("ad", mask = 14))
            assertEquals(NetworkAction.BLOCK, action("force"))
            assertEquals(NetworkAction.ALLOW, action("disabled"))
            assertEquals(NetworkAction.ALLOW, action("disabled", RequestType.POPUP))
            assertEquals(NetworkAction.BLOCK, action("ad", RequestType.POPUP))
            assertEquals(NetworkAction.ALLOW, action("stats", RequestType.POPUP))
            assertEquals(NetworkAction.ALLOW, action("stats", RequestType.IMAGE))
            assertEquals(NetworkAction.BLOCK, action("pop", RequestType.POPUP))
            assertEquals(NetworkAction.ALLOW, action("pop"))
            assertEquals(NetworkAction.ALLOW, action("images"))
            assertEquals(NetworkAction.BLOCK, action("images", RequestType.IMAGE))
            assertEquals(NetworkAction.ALLOW, action("images", RequestType.IMAGE, from = "https://images.example/"))
            assertEquals(NetworkAction.ALLOW, action("notice", mask = 11))
            assertEquals(NetworkAction.BLOCK, action("notice"))
            assertEquals(NetworkAction.ALLOW, action("post"))
            assertEquals(NetworkAction.BLOCK, action("post", method = "POST"))
            assertEquals(NetworkAction.SCRIPT, action("replace"))
            assertEquals(NetworkAction.CSS, action("style", RequestType.STYLESHEET))
            assertEquals(NetworkAction.GIF, action("pixel", RequestType.IMAGE))
            assertEquals(NetworkAction.EMPTY, action("text"))
            assertEquals(NetworkAction.ALLOW, action("pass"))
        }
    }

    private suspend fun load(
        scope: CoroutineScope,
        catalog: FilterListCatalog,
        files: Map<String, String>,
        compiler: NetworkCompiler? = BraveCompiler(folder.root),
    ): ContentBlocker {
        val store = InMemoryBlockingStore()
        val lists = FilterLists(folder.root, store, HttpFilterListDownloader(), languages = listOf("id"),
            catalog = catalog, scope = scope, networkCompiler = compiler)
        for ((id, text) in files) lists.sourceFile(id).apply {
            parentFile?.mkdirs()
            writeText(text)
        }
        val blocker = ContentBlocker(BlockingSettings(store), lists, scope)
        blocker.prepare()
        assertTrue(blocker.state.value.toString(), blocker.state.value is ContentBlockerState.Ready)
        return blocker
    }

    @Test
    fun staticDecisionsStayWithinTheSameEngineOriginAndSettings() = runBlocking {
        var calls = 0
        val compiler = object : NetworkCompiler {
            override fun prepare(text: String) = text
            override fun compile(ads: String, trackers: String, cookies: String, personal: String) =
                NetworkDecider { _, _, _, _, _ ->
                    calls++
                    NetworkAction.BLOCK
                }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val blocker = load(scope, FilterListCatalog("test", emptyList()), emptyMap(), compiler)
            val regular = blocker.pageFilter()
            val privateTab = blocker.pageFilter(true)
            val script = "https://static.example/app.js"
            fun check(url: String = script, from: String = page, method: String = "GET") {
                assertEquals(NetworkAction.BLOCK, regular.decide(url, from, false, null, method))
            }
            check()
            check(from = "$page/next")
            assertEquals(1, calls)
            repeat(2) { privateTab.decide(script, page, false, null, "GET") }
            assertEquals(3, calls)
            check(from = "https://another.example/home")
            check(method = "POST")
            repeat(2) { check("$script?token=example") }
            blocker.settings.blocksAds = false
            check()
            assertEquals(8, calls)
            repeat(130) { check("https://static.example/$it.js") }
            check()
            assertEquals(139, calls)
            val previous = blocker.engine
            blocker.filterLists.applyMyFilters("||custom.example^")
            withTimeout(10000) { while (blocker.engine === previous) delay(10) }
            check()
            assertEquals(140, calls)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun subscriptionCacheSettingsAndPrivateTabs() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val catalog = FilterListCatalog("test", listOf(FilterListCatalog.Entry("ads", "Ads", "ads", urls = listOf("https://list.example/"))))
            val rules = "0.0.0.0 ads.example\n!#if env_firefox\n||skip.example^\n!#endif\nnews.example##.ad-slot\n||script.example^\$script,redirect=noop.js"
            val url = "https://ads.example/ad.js"
            val blocker = load(scope, catalog, mapOf("ads" to rules))
            val filter = blocker.pageFilter()
            assertTrue(filter.blocks(url, page, false))
            assertFalse(filter.blocks("https://skip.example/ad.js", page, false))
            assertTrue(filter.scriptsAtDocumentStart(page).any { ".ad-slot" in it })
            assertEquals(NetworkAction.SCRIPT, filter.decide("https://script.example/ad.js", page, false, null, "GET"))
            blocker.settings.blocksAds = false
            assertFalse(filter.blocks(url, page, false))
            blocker.settings.blocksAds = true
            blocker.setBlockersEnabled(page, false, isPrivate = true)
            assertFalse(blocker.pageFilter(true).blocks(url, page, false))
            assertTrue(filter.blocks(url, page, false))
            val cache = folder.root.listFiles()!!.first { it.name.startsWith("brave-") && it.name.endsWith("-0.bin") }
            cache.writeText("truncated")
            val warm = load(scope, catalog, emptyMap())
            assertTrue(warm.pageFilter().blocks(url, page, false))
            assertTrue(cache.length() > 32)
            val readers = List(4) {
                async(Dispatchers.Default) {
                    val reader = warm.pageFilter()
                    repeat(500) {
                        reader.blocks(url, page, false)
                        assertTrue(reader.blocks("https://doubleclick.net/ad.js", page, false))
                    }
                }
            }
            warm.filterLists.applyMyFilters("@@||ads.example^")
            withTimeout(10000) { while (warm.pageFilter().blocks(url, page, false)) delay(10) }
            readers.awaitAll()
            Unit
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun localSubscriptionReplay() = replay(BraveCompiler(folder.root))

    @Test
    fun legacySubscriptionBaseline() = replay(null)

    private fun replay(compiler: NetworkCompiler?) = runBlocking {
        val path = System.getenv("VENTUS_FILTER_FIXTURES")
        assumeTrue(path != null)
        val files = File(path!!).listFiles()!!.filter { it.extension == "txt" }.associate { it.nameWithoutExtension to it.readText() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            for (round in 0..1) {
                val start = System.nanoTime()
                val blocker = load(scope, FilterListCatalog.bundled, if (round == 0) files else emptyMap(), compiler)
                val elapsed = (System.nanoTime() - start) / 1000000
                val count = blocker.filterLists.state.value.enabledRuleCount
                println(blocker.filterLists.lastBuildStats)
                println(blocker.filterLists.state.value.enabledLists.map { it.id to it.ruleCount })
                assertTrue("count=$count", count > 50000)
                val filter = blocker.pageFilter()
                val samples = LongArray(5000) { i ->
                    val url = if (i % 2 == 0) "https://doubleclick.net/ad.js?$i" else "https://news.example/assets/main-$i.js"
                    val before = System.nanoTime()
                    val blocked = filter.blocks(url, page, false)
                    val ns = System.nanoTime() - before
                    assertEquals(url, i % 2 == 0, blocked)
                    ns
                }.sorted()
                val matcher = if (compiler == null) "Kotlin" else "Brave"
                println("matcher=$matcher round=$round rules=$count loadMs=$elapsed p50us=${samples[2500]/1000} p95us=${samples[4750]/1000} p99us=${samples[4950]/1000}")
            }
        } finally {
            scope.cancel()
        }
    }
}
