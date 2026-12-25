package com.ardia.android.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ardia.android.browse.Browser
import com.ardia.android.browse.WebApp
import com.ardia.android.browse.WebAppOffers
import com.ardia.android.browse.WebApps
import com.ardia.android.theme.MaterialType
import com.ardia.browser.Page
import com.ardia.browser.SiteOrigin
import com.ardia.design.ArdiaSymbols
import com.ardia.design.Corners
import com.ardia.design.LocalReduceMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

private const val SETTLE_MS = 2_500L
private const val SHOWN_MS = 8_000L

/** What the page can be installed as, once it has loaded. */
@Composable
internal fun rememberWebApp(page: Page?): WebApp? {
    val spot by remember(page) {
        page?.state?.map { SiteOrigin.of(it.url.orEmpty()) to it.loadCompletions }?.distinctUntilChanged() ?: flowOf(null)
    }.collectAsState(null)
    val app by produceState<WebApp?>(null, page, spot) {
        value = if (page == null || (spot?.second ?: 0) == 0L) null else WebApps.of(page)
    }
    return app?.takeIf { it.origin == spot?.first }
}

@Stable
internal class InstallOffer {
    var app by mutableStateOf<WebApp?>(null)
        internal set
    var shows by mutableStateOf(false)
        internal set
}

/** Offers [app] once the page has been still for a moment, and leaves by itself. It only comes while nothing else is [quiet]ly waiting for an answer. */
@Composable
internal fun rememberInstallOffer(app: WebApp?, quiet: Boolean): InstallOffer {
    val context = LocalContext.current
    val accessibility = LocalAccessibilityManager.current
    val offer = remember { InstallOffer() }
    LaunchedEffect(app, quiet) {
        if (app == null || !quiet || offer.app != app) offer.shows = false
        if (app == null || !quiet || offer.shows) return@LaunchedEffect
        delay(SETTLE_MS)
        if (!WebAppOffers.mayOffer(context, app) || WebApps.isInstalled(context, app)) return@LaunchedEffect
        WebAppOffers.rest(context, app, WebAppOffers.UNANSWERED)
        offer.app = app
        offer.shows = true
        delay(accessibility?.calculateRecommendedTimeoutMillis(SHOWN_MS, containsIcons = true, containsText = true, containsControls = true) ?: SHOWN_MS)
        offer.shows = false
    }
    return offer
}

@Composable
internal fun InstallPrompt(browser: Browser, offer: InstallOffer, modifier: Modifier) {
    val context = LocalContext.current
    val still = LocalReduceMotion.current
    val app = offer.app
    AnimatedVisibility(
        visible = offer.shows && app != null,
        modifier = modifier,
        enter = fadeIn(tween(220, easing = EmphasizedDecelerate)) + if (still) fadeIn() else slideInVertically(tween(320, easing = EmphasizedDecelerate)) { it / 3 },
        exit = fadeOut(tween(160, easing = EmphasizedAccelerate)) + if (still) fadeOut() else slideOutVertically(tween(160, easing = EmphasizedAccelerate)) { it / 4 },
        label = "installPrompt",
    ) {
        if (app != null) {
            GlassInk {
                InstallPill(
                    app,
                    onInstall = { offer.shows = false; browser.installWebApp(app) },
                    onClose = { offer.shows = false; WebAppOffers.rest(context, app, WebAppOffers.DECLINED) },
                )
            }
        }
    }
}

@Composable
private fun InstallPill(app: WebApp, onInstall: () -> Unit, onClose: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val side = with(LocalDensity.current) { 30.dp.roundToPx() * 2 }
    val icon by produceState<ImageBitmap?>(null, app.iconUrl) { value = FaviconCache.loadArtwork(app.iconUrl, side, isPrivate = false) }
    Row(
        Modifier.widthIn(max = 340.dp).height(48.dp).glass(CircleShape, scheme.surfaceContainer).padding(start = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val shape = Modifier.size(30.dp).clip(Corners.control)
        icon?.let { Image(it, contentDescription = null, modifier = shape) } ?: Box(shape) { Favicon(null, app.startUrl, 30.dp) }
        Column(Modifier.weight(1f, fill = false).padding(horizontal = 10.dp)) {
            Text(app.name, style = MaterialType.titleSmall, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(shownHost(app.startUrl), style = MaterialType.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier.fillMaxHeight().clip(CircleShape).clickable(role = Role.Button, onClick = onInstall).semantics(mergeDescendants = true) { contentDescription = "Install ${app.name}" },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.height(32.dp).background(scheme.primary, CircleShape).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                Text("Install", style = MaterialType.labelLarge, color = scheme.onPrimary)
            }
        }
        Box(
            Modifier.size(Bar.touchTarget).clip(CircleShape).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = "Not Now" },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(32.dp).background(scheme.onSurface.copy(alpha = 0.1f), CircleShape), contentAlignment = Alignment.Center) {
                Symbol(ArdiaSymbols.xmark, size = 18.dp, tint = scheme.onSurface)
            }
        }
    }
}
