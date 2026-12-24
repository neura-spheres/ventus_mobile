package com.ardia.android.reading

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.view.View
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.ardia.browser.BrowserUserAgent
import com.ardia.browser.PageScripts
import com.ardia.research.ResearchSearch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray

/** Opens a search engine's results out of sight and reads the links on it. It has cookies of its own, which are gone afterwards. */
class SearchResultsPage(context: Context) {
    private val app = context.applicationContext
    private val script: String by lazy { app.assets.open("ardia-browser/search-results.js").bufferedReader().use { it.readText() } }

    /** Whether searches can be kept apart from the person's own cookies, which an Incognito search needs. */
    val staysApart: Boolean get() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    @SuppressLint("SetJavaScriptEnabled", "RequiresFeature")
    suspend fun read(query: String): List<ResearchSearch.RawResult> = withContext(Dispatchers.Main.immediate) {
        val url = Uri.parse(ADDRESS).buildUpon().appendQueryParameter("q", query).build().toString()
        val web = WebView(app)
        val apart = staysApart
        var loaded = false
        var failed = false
        try {
            if (apart) WebViewCompat.setProfile(web, PROFILE)
            web.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            web.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                blockNetworkImage = true
                allowFileAccess = false
                allowContentAccess = false
                mediaPlaybackRequiresUserGesture = true
                setGeolocationEnabled(false)
                userAgentString = BrowserUserAgent.mobile(WebSettings.getDefaultUserAgent(app))
                cacheMode = WebSettings.LOAD_NO_CACHE
            }
            val metrics = app.resources.displayMetrics
            web.measure(View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.EXACTLY))
            web.layout(0, 0, metrics.widthPixels, metrics.heightPixels)
            web.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    request.url.scheme != "https" || request.url.host?.let { it == HOST || it.endsWith(".$HOST") } != true

                override fun onPageFinished(view: WebView, url: String) {
                    loaded = true
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) failed = true
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    failed = true
                    return true
                }
            }
            web.loadUrl(url)
            var found = emptyList<ResearchSearch.RawResult>()
            var agreed = 0
            withTimeoutOrNull(TIMEOUT_MS) {
                while (!failed) {
                    delay(LOOK_AGAIN_MS)
                    val now = look(web)
                    // The page fills in from the top, so it is done once two looks in a row agree. A page with little on it gets a few more.
                    agreed = if (now.size == found.size) agreed + 1 else 0
                    if (agreed > 0 && (now.size >= ENOUGH || loaded && agreed >= LOOKS_ONCE_LOADED)) break
                    if (now.size >= found.size) found = now
                }
            }
            found
        } finally {
            web.stopLoading()
            web.destroy()
            if (apart) forget()
        }
    }

    private suspend fun look(web: WebView): List<ResearchSearch.RawResult> {
        val raw = CompletableDeferred<String?>()
        web.evaluateJavascript(script) { raw.complete(it) }
        val list = PageScripts.decodeEvaluationResult(withTimeoutOrNull(LOOK_MS) { raw.await() })?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
        return List(list.length()) { at -> list.getJSONObject(at).let { ResearchSearch.RawResult(it.getString("url"), it.getString("title"), it.getString("snippet")) } }
    }

    @SuppressLint("RequiresFeature")
    private fun forget() {
        val profile = runCatching { ProfileStore.getInstance().getProfile(PROFILE) }.getOrNull() ?: return
        val cookies: CookieManager = profile.cookieManager
        runCatching { cookies.removeAllCookies { cookies.flush() } }
        runCatching { profile.webStorage.deleteAllData() }
    }

    private companion object {
        const val HOST = "bing.com"
        const val ADDRESS = "https://www.bing.com/search"
        const val PROFILE = "ventus-research"
        const val TIMEOUT_MS = 12_000L
        const val LOOK_AGAIN_MS = 300L
        const val LOOK_MS = 2_000L
        const val LOOKS_ONCE_LOADED = 5
        const val ENOUGH = 3
    }
}
