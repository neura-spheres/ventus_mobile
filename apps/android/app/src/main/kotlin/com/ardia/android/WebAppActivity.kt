package com.ardia.android

import android.app.ActivityManager
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.ardia.android.browse.Browser
import com.ardia.android.browse.DownloadService
import com.ardia.android.theme.ArdiaRustTheme
import com.ardia.android.theme.MaterialType
import com.ardia.android.theme.ThemeChoice
import com.ardia.android.ui.AddressBarPlace
import com.ardia.android.ui.BarIconButton
import com.ardia.android.ui.DownloadConfirmHost
import com.ardia.android.ui.DownloadPill
import com.ardia.android.ui.DownloadPillHost
import com.ardia.android.ui.FontChoice
import com.ardia.android.ui.GlassLook
import com.ardia.android.ui.PageHost
import com.ardia.android.ui.PageRequestDialog
import com.ardia.android.ui.SystemBarInk
import com.ardia.android.ui.UntrustedCertificatePrompt
import com.ardia.android.ui.rememberDismissedCertificates
import com.ardia.android.ui.rememberKeyboardRoom
import com.ardia.android.ui.shownHost
import com.ardia.android.ui.swipeModeOf
import com.ardia.android.ui.themeChoice
import com.ardia.browser.BrowserUrl
import com.ardia.browser.Page
import com.ardia.browser.PageEvent
import com.ardia.browser.PageSecurity
import com.ardia.browser.PageSetup
import com.ardia.browser.SiteOrigin
import com.ardia.browser.VisitKind
import com.ardia.design.ArdiaSymbols
import com.ardia.mobile.SettingKey
import com.ardia.mobile.SettingValue
import com.ardia.phone.HostTrips
import com.ardia.phone.NativePictureInPicture
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** An installed website in a window of its own, without the browser around it. */
class WebAppActivity : PageActivity() {
    private var browser: Browser? = null
    private val home by lazy { intent.dataString.orEmpty() }

    /** The website, and above it the windows it opened, such as one to sign in. */
    private val pages = mutableStateListOf<Page>()
    private val watches = HashMap<String, Job>()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        GlassLook.load(this)
        AddressBarPlace.load(this)
        FontChoice.load(this)
        if (!BrowserUrl.isSecure(home)) return finish()
        describe(null)
        setContent {
            val ready = app.launch.collectAsState().value as? Launch.Ready
            val choice = ready?.let { themeChoice(it.browser) } ?: ThemeChoice(null, null, "system")
            ArdiaRustTheme(choice) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                    val page = pages.lastOrNull()
                    if (ready != null && page != null) key(page.id) { Window(ready.browser, page) }
                }
            }
        }
        onBackPressedDispatcher.addCallback(this) { back() }
        val startAt = savedInstanceState?.getString(ADDRESS)?.takeIf(BrowserUrl::isWeb) ?: home
        lifecycleScope.launch {
            when (val launch = app.launch.first { it !is Launch.Opening }) {
                is Launch.Ready -> open(launch.browser, startAt)
                else -> {
                    startActivity(Intent(this@WebAppActivity, MainActivity::class.java))
                    finish()
                }
            }
        }
    }

    private fun open(ready: Browser, url: String) {
        browser = ready
        ready.attachActivity(this)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            ready.engine.hostStarted(this)
            ready.becameActive()
        }
        val page = ready.engine.open("$PAGE${UUID.randomUUID()}", PageSetup.fresh(url, VisitKind.Typed))
        add(ready, page)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) ready.engine.enterFront()
        lifecycleScope.launch { page.state.map { it.favicon }.distinctUntilChanged().collect(::describe) }
    }

    private fun add(ready: Browser, page: Page) {
        pages += page
        show(ready)
        watches[page.id] = lifecycleScope.launch {
            launch { ready.followFullscreen(page.id, page) }
            page.events.collect { event ->
                when (event) {
                    is PageEvent.OpenWindow -> runCatching { ready.engine.openPopup("$PAGE${UUID.randomUUID()}", event.popup) }.getOrNull()?.let { add(ready, it) }
                    is PageEvent.Download -> ready.downloads.ask(event.download)
                    PageEvent.CloseRequested, is PageEvent.PopupBlocked -> if (page !== pages.firstOrNull()) close(page)
                    is PageEvent.ExternalAppMissing -> Toast.makeText(this@WebAppActivity, "No app can open this link", Toast.LENGTH_SHORT).show()
                    else -> Unit
                }
            }
        }
    }

    private fun show(ready: Browser) {
        val id = pages.lastOrNull()?.id
        ready.webAppPageId = id
        ready.engine.show(id)
    }

    private fun close(page: Page) {
        val ready = browser ?: return
        pages -= page
        show(ready)
        ready.forgetPage(page.id)
        watches.remove(page.id)?.cancel()
    }

    private fun back() {
        val page = pages.lastOrNull()
        val video = page?.fullscreen?.value
        when {
            NativePictureInPicture.isFullscreenShowing -> video?.exit() ?: NativePictureInPicture.hideFullscreen("back")
            page?.goBack() == true -> Unit
            page != null && pages.size > 1 -> close(page)
            else -> moveTaskToBack(true)
        }
    }

    /** What the list of recent apps shows. */
    @Suppress("DEPRECATION")
    private fun describe(icon: Bitmap?) {
        runCatching { setTaskDescription(ActivityManager.TaskDescription(intent.getStringExtra(NAME) ?: shownHost(home), icon)) }
    }

    @Composable
    private fun Window(ready: Browser, page: Page) {
        val state by page.state.collectAsState()
        val request by page.request.collectAsState()
        val values by ready.store.settingValues.collectAsState()
        val surface = MaterialTheme.colorScheme.surface
        val top = (state.topColor ?: state.themeColor ?: state.backgroundColor)?.let { Color(it) } ?: surface
        val bottom = (state.bottomBarColor ?: state.backgroundColor)?.let { Color(it) } ?: surface
        // Without an address bar, someone has to be told when they are no longer where the app says they are.
        val away = state.url.let { it != null && SiteOrigin.of(it) != SiteOrigin.of(home) }
        val keyboard by rememberKeyboardRoom()
        val density = LocalDensity.current
        val room = with(density) { maxOf(keyboard, WindowInsets.navigationBars.getBottom(density)).toDp() }
        LaunchedEffect(page) { page.setFooterClearance(0f) }
        SystemBarInk((if (away) surface else top).luminance() < 0.5f, bottom.luminance() < 0.5f)
        Column(Modifier.fillMaxSize().background(bottom)) {
            Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(if (away) surface else top))
            if (away) AwayBar(shownHost(state.url), state.security == PageSecurity.Secure) { if (pages.size > 1) close(page) else page.load(home) }
            Box(Modifier.fillMaxWidth().weight(1f).padding(bottom = room)) {
                PageHost(page, swipeModeOf((values[SettingKey.SWIPE_NAVIGATION] as? SettingValue.Text)?.v1), ::back)
            }
        }
        request?.let { PageRequestDialog(it, ::chooseFor) }
        if (request == null) UntrustedCertificatePrompt(page, rememberDismissedCertificates())
        DownloadConfirmHost(ready)
        Box(Modifier.fillMaxSize().padding(bottom = room + 16.dp, start = 16.dp, end = 16.dp), contentAlignment = Alignment.BottomCenter) {
            DownloadPillHost(ready, remember { DownloadPill() }, quiet = false, hasMenu = false, Modifier) { startActivity(DownloadService.listIntent(this@WebAppActivity)) }
        }
    }

    @Composable
    private fun AwayBar(host: String, secure: Boolean, onClose: () -> Unit) {
        val scheme = MaterialTheme.colorScheme
        Row(Modifier.fillMaxWidth().background(scheme.surface).height(48.dp).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            BarIconButton(ArdiaSymbols.xmark, "Close", onClose, size = 20.dp)
            Text(
                if (secure) host else "Not Secure · $host",
                style = MaterialType.titleSmall,
                color = if (secure) scheme.onSurface else scheme.error,
                maxLines = 1,
                // The end of an address says whose it is.
                overflow = TextOverflow.StartEllipsis,
            )
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pages.firstOrNull()?.state?.value?.url?.let { outState.putString(ADDRESS, it) }
    }

    override fun onStart() {
        super.onStart()
        browser?.engine?.hostStarted(this)
        browser?.becameActive()
    }

    override fun onResume() {
        super.onResume()
        browser?.let {
            it.attachActivity(this)
            show(it)
            it.engine.enterFront()
        }
    }

    override fun onPause() {
        browser?.engine?.leaveFront()
        super.onPause()
    }

    override fun onStop() {
        browser?.let { ready ->
            ready.engine.hostStopped(this)
            if (!isChangingConfigurations && !HostTrips.awaitingResult && !ready.engine.hasStartedHost) app.scope.launch { ready.clearOnLeaving() }
        }
        super.onStop()
    }

    override fun onDestroy() {
        browser?.let { ready ->
            if (ready.webAppPageId in pages.map { it.id }) ready.webAppPageId = null
            pages.forEach { ready.forgetPage(it.id) }
            ready.detachActivity(this)
        }
        super.onDestroy()
    }

    companion object {
        const val NAME = "name"
        private const val ADDRESS = "address"
        private const val PAGE = "web-app-"
    }
}
