package com.ardia.android.browse

import android.app.Application
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import com.ardia.android.core.CoreStore
import com.ardia.android.core.ExpoDatabase
import com.ardia.android.core.ExpoUpgradeReport
import com.ardia.android.filtering.AndroidBlocking
import com.ardia.browser.DevelopmentWebViewEngine
import com.ardia.mobile.Core
import com.ardia.mobile.CoreConfig
import com.ardia.mobile.TabOrigin
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, shadows = [BlockedPopupTest.Darkening::class], instrumentedPackages = ["androidx.webkit"])
class BlockedPopupTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** Robolectric's WebView has no algorithmic darkening. */
    @Implements(WebSettingsCompat::class)
    object Darkening {
        @JvmStatic
        @Implementation
        fun setAlgorithmicDarkeningAllowed(settings: WebSettings, allow: Boolean) = Unit
    }

    private class Request(private val address: String) : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(address)
        override fun isForMainFrame(): Boolean = true
        override fun isRedirect(): Boolean = false
        override fun hasGesture(): Boolean = false
        override fun getMethod(): String = "GET"
        override fun getRequestHeaders(): Map<String, String> = emptyMap()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun anAdInANewTabGivesWayToTheTabItCameFromAndIsNotArchived() {
        val context = RuntimeEnvironment.getApplication()
        val core = runBlocking {
            Core.open(CoreConfig(
                dataDir = File(folder.root, "core").absolutePath,
                appGroupDir = folder.newFolder("group").absolutePath,
                legacyExpoDb = null,
                workerThreads = 2u,
                checkIntegrity = true,
            ))
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val store = CoreStore(core, scope, ExpoUpgradeReport(ExpoDatabase.NoExpoData, 0, 0))
        val engine = DevelopmentWebViewEngine(context)
        lateinit var browser: Browser
        val downloads = DownloadCenter(context, store, { engine }, scope)
        browser = Browser(context, store, engine, downloads, TabPictures(context), AndroidBlocking(context, store, scope), scope)
        try {
            val opener = checkNotNull(browser.openTab("https://news.test/", TabOrigin.TYPED, false, select = true))
            browser.openTab("https://other.test/", TabOrigin.TYPED, false, select = true)
            browser.showTab(opener)
            idle()
            val web = browser.pageOf(opener)!!.view.value as WebView
            val message = Message.obtain(Handler(Looper.getMainLooper())).apply { obj = web.WebViewTransport() }
            assertTrue(shadowOf(web).webChromeClient!!.onCreateWindow(web, false, true, message))
            idle()
            val popup = store.snapshot.value.selectedId!!
            assertNotEquals(opener, popup)

            val popupWeb = browser.pageOf(popup)!!.view.value as WebView
            assertEquals(403, shadowOf(popupWeb).webViewClient!!.shouldInterceptRequest(popupWeb, Request("https://popads.net/x"))?.statusCode)
            idle()
            assertEquals(opener, store.snapshot.value.selectedId)
            assertEquals(opener, browser.shownPage.value?.id)
            assertEquals(2, store.snapshot.value.open.size)
            assertTrue(browser.recentlyClosedTabs().isEmpty())
        } finally {
            scope.cancel()
            runBlocking { core.shutdown() }
        }
    }
}
