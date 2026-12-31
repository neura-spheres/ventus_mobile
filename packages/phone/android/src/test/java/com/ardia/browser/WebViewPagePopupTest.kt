package com.ardia.browser

import android.content.Context
import android.net.Uri
import android.os.Looper
import android.os.Message
import android.webkit.WebResourceRequest
import android.webkit.WebView
import com.ardia.blocking.NetworkAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowWebView

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebViewPagePopupTest {
    @Test
    fun localReplacementsAreInertAndUncached() {
        assertNull(replacementResponse(NetworkAction.ALLOW))
        assertNull(replacementResponse(NetworkAction.BLOCK))
        for ((action, type) in mapOf(
            NetworkAction.SCRIPT to "application/javascript", NetworkAction.CSS to "text/css",
            NetworkAction.EMPTY to "text/plain", NetworkAction.GIF to "image/gif",
        )) {
            val response = requireNotNull(replacementResponse(action))
            assertEquals(200, response.statusCode)
            assertEquals(type, response.mimeType)
            assertEquals("no-store", response.responseHeaders["Cache-Control"])
            val data = response.data.readBytes()
            if (action == NetworkAction.GIF) assertEquals("GIF89a", String(data, 0, 6))
            else assertEquals(if (action == NetworkAction.SCRIPT) ";" else "", String(data))
        }
    }

    private lateinit var context: Context
    private lateinit var engine: DevelopmentWebViewEngine
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val events = ArrayList<PageEvent>()

    private object PopupFilter : PageFilter {
        override fun blocks(requestUrl: String, pageUrl: String?, isMainFrame: Boolean, accept: String?): Boolean = false
        override fun blocksPopup(popupUrl: String, openerUrl: String?): Boolean =
            openerUrl == "https://news.test/" && popupUrl.startsWith("https://ads.")
        override fun scriptsAtDocumentStart(pageUrl: String): List<String> = emptyList()
        override fun scriptsAtDocumentEnd(pageUrl: String): List<String> = emptyList()
    }

    private class Request(private val address: String, private val redirect: Boolean = false) : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(address)
        override fun isForMainFrame(): Boolean = true
        override fun isRedirect(): Boolean = redirect
        override fun hasGesture(): Boolean = false
        override fun getMethod(): String = "GET"
        override fun getRequestHeaders(): Map<String, String> = emptyMap()
    }

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        engine = DevelopmentWebViewEngine(context)
        engine.filter = PopupFilter
    }

    @After
    fun tearDown() = scope.cancel()

    private fun page(popup: PopupRequest?): Pair<WebViewPage, WebView> {
        val page = WebViewPage("tab-2", false, engine, PageSetup.fresh("https://ads.test/", VisitKind.Typed), popup)
        val web = WebView(context)
        WebViewPage::class.java.getDeclaredField("webView").apply { isAccessible = true }.set(page, web)
        scope.launch { page.events.collect { events += it } }
        return page to web
    }

    private fun popup() = PopupRequest(null, true, false, "tab-1", Message.obtain(), "https://news.test/")

    @Test
    fun aNewWindowThatLoadsAnAdIsAnsweredWithNothingAndClosesOnce() {
        val (page, web) = page(popup())
        val client = WebViewPageClient(page)
        assertEquals(403, client.shouldInterceptRequest(web, Request("https://ads.test/"))?.statusCode)
        assertEquals(403, client.shouldInterceptRequest(web, Request("https://ads.test/"))?.statusCode)
        page.emit(PageEvent.Visited("https://ads.test/", "Ad", VisitKind.Link))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf<PageEvent>(PageEvent.PopupBlocked("tab-1")), events)
    }

    @Test
    fun aNewWindowThatRedirectsToAnAdCloses() {
        val (page, web) = page(popup())
        val client = WebViewPageClient(page)
        assertFalse(client.shouldOverrideUrlLoading(web, Request("https://go.test/")))
        assertTrue(client.shouldOverrideUrlLoading(web, Request("https://ads.test/", redirect = true)))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf<PageEvent>(PageEvent.PopupBlocked("tab-1")), events)
    }

    @Test
    fun anAddressTypedIntoANewWindowIsNotAPopup() {
        val (page, web) = page(popup())
        page.load("https://ads.test/")
        assertNull(WebViewPageClient(page).shouldInterceptRequest(web, Request("https://ads.test/")))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(events.isEmpty())
    }

    @Test
    fun aTappedLinkToAnAdOpensNoWindow() {
        val (page, web) = page(popup = null)
        page.filterPageUrl = "https://news.test/"
        fun opens(link: String): Boolean {
            shadowOf(web).setHitTestResult(ShadowWebView.createHitTestResult(WebView.HitTestResult.SRC_ANCHOR_TYPE, link))
            return WebViewPageChromeClient(page).onCreateWindow(web, false, true, Message.obtain())
        }
        assertFalse(opens("https://ads.test/"))
        assertTrue(events.isEmpty())
        assertTrue(opens("https://shop.test/"))
        assertTrue(events.single() is PageEvent.OpenWindow)
    }

    @Test
    fun anAddressOpenedOnPurposeIsNotAPopup() {
        val (page, web) = page(popup = null)
        val client = WebViewPageClient(page)
        assertFalse(client.shouldOverrideUrlLoading(web, Request("https://ads.test/")))
        assertNull(client.shouldInterceptRequest(web, Request("https://ads.test/")))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(events.isEmpty())
    }
}
