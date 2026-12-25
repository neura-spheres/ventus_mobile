package com.ardia.android

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.ardia.android.browse.Browser
import com.ardia.android.browse.DownloadService
import com.ardia.android.browse.LibrarySection
import com.ardia.android.browse.PrivateScreen
import com.ardia.android.browse.SearchOrigin
import com.ardia.android.share.PhoneSpaces
import com.ardia.android.system.IncomingLinks
import com.ardia.android.system.LinkAction
import com.ardia.android.system.LinkState
import com.ardia.android.telemetry.NativeTelemetry
import com.ardia.appmodel.SystemLink
import com.ardia.android.ui.AppRoot
import com.ardia.android.ui.ElementZapLayer
import com.ardia.android.ui.TabsHold
import com.ardia.android.update.AppUpdates
import com.ardia.browser.PageMediaFloat
import com.ardia.browsing.EdgeSwipeEnd
import com.ardia.mobile.TabOrigin
import com.ardia.mobile.validateExternalUrl
import com.ardia.phone.HostTrips
import com.ardia.phone.NativePictureInPicture
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : PageActivity() {
    private var browser: Browser? = null
    private val tabsHold = TabsHold()

    @Volatile
    private var away = false

    private val voice = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val words = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!words.isNullOrBlank()) browser?.submit(words)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        com.ardia.android.ui.GlassLook.load(this)
        com.ardia.android.ui.AddressBarPlace.load(this)
        com.ardia.android.ui.FontChoice.load(this)
        com.ardia.android.ui.DeleteQuestions.load(this)
        preferHighRefreshRate()
        if (savedInstanceState == null) app.pendingIntent.value = intent
        NativePictureInPicture.created(this)
        if (AppUpdates.noteLaunchIntent(this, intent)) app.launchSearchDecided = true
        setContent {
            Box(Modifier.fillMaxSize()) {
                AppRoot(app, tabsHold, ::chooseFor)
                ElementZapLayer(app)
            }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackStarted(backEvent: BackEventCompat) = tabsHold.backStarted(backEvent)

            override fun handleOnBackProgressed(backEvent: BackEventCompat) = tabsHold.backProgressed(backEvent)

            override fun handleOnBackCancelled() {
                tabsHold.end(lifted = false, goesBack = false)
            }

            override fun handleOnBackPressed() {
                // Android also reports a finger that lifts after the person has left for the home screen.
                val here = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                if (tabsHold.end(lifted = here, goesBack = here) != EdgeSwipeEnd.Back) return
                val handled = browser?.back() ?: false
                if (!handled) moveTaskToBack(true)
            }
        })
        lifecycleScope.launch {
            val ready = app.launch.filterIsInstance<Launch.Ready>().first()
            attach(ready.browser)
        }
    }

    private fun attach(ready: Browser) {
        browser = ready
        ready.attachActivity(this)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            ready.engine.hostStarted(this)
            ready.becameActive()
        }
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) ready.engine.enterFront()
        lifecycleScope.launch { PrivateScreen.shown(ready).collect { PrivateScreen.hideFromRecents(this@MainActivity, it) } }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { ready.externalLinks.collect(::openOutside) }
                app.settled.first { it }
                AppIcons.markTask(this@MainActivity)
                if (app.opensSearchOnLaunch(ready)) ready.newTab()
                app.pendingIntent.collect { next ->
                    if (next != null) {
                        app.pendingIntent.value = null
                        handle(next)
                    }
                }
            }
        }
    }

    private fun openOutside(url: String) {
        val intent = runCatching { Intent.parseUri(url, Intent.URI_INTENT_SCHEME) }.getOrNull() ?: Intent(Intent.ACTION_VIEW, Uri.parse(url))
        intent.addCategory(Intent.CATEGORY_BROWSABLE)
        intent.component = null
        intent.selector = null
        try {
            startActivity(intent)
        } catch (error: ActivityNotFoundException) {
            browser?.notice("No app can open this link")
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (AppUpdates.noteLaunchIntent(this, intent)) app.launchSearchDecided = true
        app.pendingIntent.value = intent
    }

    private fun handle(intent: Intent) {
        val ready = browser ?: return
        val signed = IncomingLinks.signed(this, intent)
        IncomingLinks.counted(intent, signed)?.let(NativeTelemetry::count)
        when (intent.action) {
            Intent.ACTION_PROCESS_TEXT -> {
                val query = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.trim().orEmpty()
                if (query.isNotEmpty()) {
                    dismissCovers(ready)
                    ready.newRegularTab()
                    ready.submit(query)
                }
            }
            Intent.ACTION_VIEW -> view(ready, intent, signed)
            DownloadService.SHOW_LIST -> {
                dismissCovers(ready)
                ready.openLibrary(LibrarySection.Downloads)
            }
            Intent.ACTION_WEB_SEARCH -> {
                val query = intent.getStringExtra("query")?.takeIf { it.isNotBlank() } ?: return
                dismissCovers(ready)
                ready.setIncognito(false)
                ready.submit(query)
            }
        }
    }

    private fun view(ready: Browser, intent: Intent, signed: Boolean) {
        val text = intent.dataString ?: return
        if (!IncomingLinks.fits(text)) return
        val scheme = intent.data?.scheme?.lowercase() ?: return
        val fromShortcut = intent.component?.className == IncomingLinks.SHORTCUT_ACTIVITY
        val source = IncomingLinks.sourceOf(scheme, signed, intent.getStringExtra(IncomingLinks.SOURCE_EXTRA), fromShortcut)
        val link = when (scheme) {
            "http", "https" -> SystemLink.Open(text)
            SystemLink.SCHEME -> SystemLink.parse(text) ?: return
            else -> return
        }
        val state = LinkState(
            syncOffered = IncomingLinks.syncOffered(this),
            syncEnabled = app.sync.value?.state?.value?.isEnabled == true,
            incognitoShown = ready.incognito.value,
            isOpenTab = { id -> ready.tab(id)?.isPrivate == false },
        )
        val space = if (signed) intent.getStringExtra(IncomingLinks.SPACE_EXTRA) else null
        perform(ready, IncomingLinks.actionFor(link, source, state, space))
    }

    private fun dismissCovers(ready: Browser) {
        ready.closeSettings()
        ready.closeLibrary()
        ready.closeArchive()
        ready.reading.closeResearch()
    }

    private fun perform(ready: Browser, action: LinkAction) {
        when (action) {
            is LinkAction.OpenUrl -> {
                val checked = runCatching { validateExternalUrl(action.url, action.source.urlSource) }.getOrNull() ?: return
                dismissCovers(ready)
                ready.cancelSearch()
                if (action.spaceId != null && PhoneSpaces.open(ready, checked.url, action.spaceId)) {
                    ready.setIncognito(false)
                } else if (action.source.fromAnotherApp) {
                    ready.openFromApp(checked.url)
                } else {
                    ready.setIncognito(false)
                    ready.openTab(checked.url, TabOrigin.LINK, isPrivate = false)
                }
            }
            is LinkAction.SearchNow -> {
                dismissCovers(ready)
                ready.cancelSearch()
                ready.setIncognito(false)
                ready.submit(action.query)
            }
            is LinkAction.Tray -> {
                dismissCovers(ready)
                ready.showStart()
                if (ready.setIncognito(action.incognito)) ready.openSearch(SearchOrigin.Start, action.query)
            }
            LinkAction.Voice -> {
                dismissCovers(ready)
                ready.showStart()
                ready.newRegularTab()
                try {
                    voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    })
                } catch (_: ActivityNotFoundException) {
                    ready.notice("Voice search is unavailable")
                }
            }
            is LinkAction.ShowTab -> {
                dismissCovers(ready)
                ready.switchToTab(action.id)
            }
            LinkAction.Spaces -> {
                dismissCovers(ready)
                ready.showSyncedSpaces()
            }
            LinkAction.SyncSettings -> {
                ready.closeLibrary()
                ready.closeArchive()
                ready.openSettings()
            }
            LinkAction.None -> Unit
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        NativePictureInPicture.userLeaving()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        val stage = when {
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) -> PageMediaFloat.Stage.Resumed
            lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) -> PageMediaFloat.Stage.Started
            else -> PageMediaFloat.Stage.Stopped
        }
        NativePictureInPicture.modeChanged(this, isInPictureInPictureMode, stage)
    }

    override fun onStart() {
        away = false
        super.onStart()
        browser?.engine?.hostStarted(this)
        browser?.becameActive()
    }

    override fun onResume() {
        super.onResume()
        NativePictureInPicture.resumed(this)
        AppUpdates.cameToFront(this)
        browser?.let {
            it.attachActivity(this)
            it.cameBack()
            it.engine.enterFront()
            it.runAutoArchive()
        }
    }

    override fun onPause() {
        AppUpdates.leftFront()
        browser?.let {
            if (!isInPictureInPictureMode) it.engine.leaveFront()
            it.persistShown()
        }
        super.onPause()
    }

    override fun onStop() {
        if (!isChangingConfigurations) NativePictureInPicture.stopped(isInPictureInPictureMode)
        browser?.let { ready ->
            if (!isInPictureInPictureMode) ready.engine.hostStopped(this)
            if (!isChangingConfigurations && !isInPictureInPictureMode && !HostTrips.awaitingResult && !ready.engine.hasStartedHost) app.scope.launch { ready.clearOnLeaving() }
        }
        super.onStop()
        if (isChangingConfigurations) return
        away = true
        AppIcons.applyWanted(this) { away }
    }

    override fun onDestroy() {
        browser?.detachActivity(this)
        super.onDestroy()
    }
}
