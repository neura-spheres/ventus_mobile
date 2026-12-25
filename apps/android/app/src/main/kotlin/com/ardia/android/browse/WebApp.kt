package com.ardia.android.browse

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import androidx.core.content.edit
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import com.ardia.android.WebAppActivity
import com.ardia.android.ui.HomeScreenLabel
import com.ardia.android.ui.findWebView
import com.ardia.browser.BrowserUrl
import com.ardia.browser.Page
import com.ardia.browser.SiteOrigin
import com.ardia.design.FaviconAnswer
import com.ardia.design.FaviconPixels
import com.ardia.design.FaviconTone
import com.ardia.design.HttpFaviconFetcher
import java.net.URI
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** A website that says, in its manifest, that it works as an app. */
data class WebApp(val name: String, val startUrl: String, val iconUrl: String, val fillsIcon: Boolean) {
    val origin: String? get() = SiteOrigin.of(startUrl)

    companion object {
        private val WINDOWS = setOf("standalone", "fullscreen", "minimal-ui")
        private const val SMALLEST_ICON = 144
        private const val GOOD_ICON = 192
        private val SIZE = Regex("""(\d{1,5})x(\d{1,5})""", RegexOption.IGNORE_CASE)

        /** Null for a site that doesn't ask for a window of its own, or whose manifest speaks for another site. */
        fun parse(manifest: String, manifestUrl: String, pageUrl: String): WebApp? = runCatching {
            val json = JSONObject(manifest)
            val display = listOf(json.optString("display")) + strings(json.optJSONArray("display_override"))
            if (display.none { it in WINDOWS }) return null
            val start = URI(manifestUrl).resolve(json.optString("start_url").trim().ifEmpty { pageUrl }).toString()
            if (!BrowserUrl.isSecure(start) || SiteOrigin.of(start) != SiteOrigin.of(pageUrl)) return null
            val name = json.optString("short_name").ifBlank { json.optString("name") }
            if (name.isBlank()) return null
            val (icon, maskable) = icon(json.optJSONArray("icons"), manifestUrl) ?: return null
            WebApp(HomeScreenLabel.of(name, start), start, icon, maskable)
        }.getOrNull()

        private fun icon(icons: JSONArray?, base: String): Pair<String, Boolean>? {
            class Icon(val url: String, val side: Int, val maskable: Boolean)
            return (0 until (icons?.length() ?: 0)).mapNotNull { at ->
                val icon = icons?.optJSONObject(at) ?: return@mapNotNull null
                val src = icon.optString("src").ifBlank { return@mapNotNull null }
                val side = SIZE.findAll(icon.optString("sizes")).maxOfOrNull { minOf(it.groupValues[1].toInt(), it.groupValues[2].toInt()) } ?: 0
                val purpose = icon.optString("purpose").ifBlank { "any" }.lowercase().split(' ')
                val drawable = "svg" !in icon.optString("type") && !src.substringBefore('?').endsWith(".svg", ignoreCase = true)
                if (side < SMALLEST_ICON || side > FaviconPixels.MAXIMUM_SIDE || !drawable || purpose.none { it == "any" || it == "maskable" }) return@mapNotNull null
                val url = runCatching { URI(base).resolve(src).toString() }.getOrNull()?.takeIf(BrowserUrl::isSecure) ?: return@mapNotNull null
                Icon(url, side, "maskable" in purpose)
            }.minWithOrNull(compareBy({ !it.maskable }, { it.side < GOOD_ICON }, { it.side }))?.let { it.url to it.maskable }
        }

        private fun strings(array: JSONArray?): List<String> = (0 until (array?.length() ?: 0)).map { array!!.optString(it) }
    }
}

object WebApps {
    private const val MANIFEST = "(function(){var l=document.querySelector('link[rel~=\"manifest\"]');return l&&typeof l.href==='string'&&l.href.length<4096?l.href:''})()"
    private const val ICON_SIDE = 432
    private const val KEPT = 32
    private const val LIGHT_GLYPH_BACKDROP = 0xFF202124.toInt()
    private val manifests = HttpFaviconFetcher(httpsOnly = true, accept = "application/manifest+json, application/json, */*")
    private val icons = HttpFaviconFetcher(httpsOnly = true)

    /** What was read before, so that moving around a site asks it only once. */
    private val read = object : LinkedHashMap<String, WebApp?>() {
        override fun removeEldestEntry(eldest: Map.Entry<String, WebApp?>): Boolean = size > KEPT
    }

    /** What [page] can be installed as. Never asked for Incognito pages. Call on the main thread. */
    suspend fun of(page: Page): WebApp? {
        val url = page.state.value.url?.takeIf(BrowserUrl::isSecure) ?: return null
        if (page.isPrivate) return null
        val web = findWebView(page.view.value) ?: return null
        val answer = suspendCancellableCoroutine { waiting -> web.evaluateJavascript(MANIFEST) { if (waiting.isActive) waiting.resume(it) } }
        val address = runCatching { JSONArray("[$answer]").getString(0) }.getOrNull()?.takeIf(BrowserUrl::isSecure) ?: return null
        val key = "${SiteOrigin.of(url)} $address"
        if (key in read) return read[key]
        val app = when (val found = manifests.answer(address)) {
            FaviconAnswer.Unreachable -> return null
            FaviconAnswer.Gone -> null
            is FaviconAnswer.Found -> WebApp.parse(found.bytes.decodeToString().removePrefix("\uFEFF"), address, url)
        }
        read[key] = app
        return app
    }

    fun forget() = read.clear()

    private fun id(app: WebApp) = "app-${app.startUrl}"

    suspend fun isInstalled(context: Context, app: WebApp): Boolean = withContext(Dispatchers.IO) {
        runCatching { ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED).any { it.id == id(app) } }.getOrDefault(false)
    }

    /** Asks Android to put [app] on the home screen. Android then asks the person. */
    suspend fun install(context: Context, app: WebApp): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
        val icon = withContext(Dispatchers.IO) { icons.fetch(app.iconUrl)?.let { FaviconPixels.decode(it, ICON_SIDE) }?.let { tile(it, app.fillsIcon) } } ?: return false
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(app.startUrl), context, WebAppActivity::class.java)
            .putExtra(WebAppActivity.NAME, app.name)
        val shortcut = ShortcutInfoCompat.Builder(context, id(app))
            .setShortLabel(app.name)
            .setLongLabel(app.name)
            .setIcon(IconCompat.createWithAdaptiveBitmap(icon))
            .setIntent(intent)
            .build()
        return runCatching { ShortcutManagerCompat.requestPinShortcut(context, shortcut, null) }.getOrDefault(false)
    }

    /** Launchers show the middle two thirds and cut a shape out of it. An icon made for that fills it, any other sits inside it on a plate. */
    private fun tile(icon: Bitmap, fills: Boolean): Bitmap {
        val tile = createBitmap(ICON_SIDE, ICON_SIDE)
        val canvas = Canvas(tile)
        val tone = FaviconTone.measure(icon)
        canvas.drawColor(
            when {
                fills || tone == FaviconTone.Opaque -> icon.getPixel(0, 0) or Color.BLACK
                tone == FaviconTone.LightOnClear -> LIGHT_GLYPH_BACKDROP
                else -> Color.WHITE
            },
        )
        val side = ICON_SIDE * if (fills) 2f / 3f else if (tone == FaviconTone.Opaque) 0.56f else 0.44f
        val scale = side / maxOf(icon.width, icon.height)
        val left = (ICON_SIDE - icon.width * scale) / 2
        val top = (ICON_SIDE - icon.height * scale) / 2
        canvas.drawBitmap(icon, null, RectF(left, top, ICON_SIDE - left, ICON_SIDE - top), Paint(Paint.FILTER_BITMAP_FLAG))
        return tile
    }
}

/** How long the question about a website stays away once it was seen. */
object WebAppOffers {
    private const val FILE = "ventus-web-app-offers"
    private const val DAY = 24 * 60 * 60 * 1000L
    const val UNANSWERED = 14 * DAY
    const val DECLINED = 90 * DAY

    fun mayOffer(context: Context, app: WebApp, now: Long = System.currentTimeMillis()): Boolean = now >= saved(context).getLong(app.origin, 0)

    fun rest(context: Context, app: WebApp, millis: Long, now: Long = System.currentTimeMillis()) = saved(context).edit {
        saved(context).all.forEach { (site, until) -> if ((until as? Long ?: 0) < now) remove(site) }
        putLong(app.origin, now + millis)
    }

    /** The names of the sites are history too. */
    fun forget(context: Context) {
        saved(context).edit { clear() }
        WebApps.forget()
    }

    private fun saved(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
