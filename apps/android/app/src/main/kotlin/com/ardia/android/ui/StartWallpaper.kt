package com.ardia.android.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntSize
import com.ardia.browser.SystemTrust
import com.ardia.design.LocalReduceMotion
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request

/** The pictures behind the home screen: the nature photos of Ventus for desktop, or one of the user's own. */
object Wallpapers {
    /** A new nature photo every day, the same one the desktop shows. */
    const val DAILY = "daily"
    const val NONE = "none"
    private const val OWN = "own-"
    private const val LONGEST_SIDE = 2400
    private const val MAX_BYTES = 12L * 1024 * 1024
    private const val STORED_BYTES = 60L * 1024 * 1024

    val nature = listOf(
        "1500530855697-b586d89ba3ee",
        "1464822759023-fed622ff2c3b",
        "1470770841072-f978cf4d019e",
        "1501785888041-af3ef285b470",
        "1441974231531-c6227db76b6e",
        "1507525428034-b723cf961d3e",
        "1439853949127-fa647821eba0",
        "1470252649378-9c29740c9fa8",
        "1447752875215-b2761acb3c5d",
        "1500534623283-312aade485b7",
        "1506744038136-46273834b3fb",
        "1469474968028-56623f02e42e",
        "1511497584788-876760111969",
        "1433086966358-54859d0ed716",
        "1428908728789-d2de25dbd4e2",
        "1472396961693-142e6e269027",
        "1513836279014-a89f7a76ae86",
        "1470071459604-3b5ec3a7fe05",
        "1501854140801-50d01698950b",
        "1473448912268-2022ce9509d8",
    )

    /** What a new install shows. */
    val DEFAULT = nature.first()

    private var web: OkHttpClient? = null
    private var kept by mutableStateOf<Pair<String, ImageBitmap>?>(null)

    fun known(choice: String?): Boolean = choice == DAILY || choice == NONE || choice in nature || isOwn(choice)

    fun isOwn(choice: String?): Boolean = choice != null && choice.startsWith(OWN) && choice.drop(OWN.length).toLongOrNull() != null

    fun daily(day: LocalDate): String = nature[(day.dayOfMonth + (day.monthValue - 1) * 31) % nature.size]

    /** The photo [choice] stands for on [day], or null where the theme is shown instead. */
    fun photo(choice: String, day: LocalDate): String? = when (choice) {
        DAILY -> daily(day)
        NONE -> null
        else -> choice
    }

    internal fun address(photo: String, size: IntSize): String =
        "https://images.unsplash.com/photo-$photo?fm=webp&fit=crop&w=${size.width}&h=${size.height}&q=80"

    /** [window] kept under what a photo needs, so a tablet doesn't download more than it can show. */
    internal fun fitted(window: IntSize): IntSize {
        val scale = minOf(1f, LONGEST_SIDE / maxOf(window.width, window.height, 1).toFloat())
        return IntSize((window.width * scale).toInt().coerceAtLeast(1), (window.height * scale).toInt().coerceAtLeast(1))
    }

    private fun ownFile(context: Context, choice: String) = File(context.filesDir, "wallpaper-$choice.jpg")

    /** The picture last shown in full, so the home screen comes back without a flash. */
    internal fun kept(key: String): ImageBitmap? = kept?.takeIf { it.first == key }?.second

    internal suspend fun load(context: Context, photo: String, size: IntSize, keep: Boolean): ImageBitmap? = withContext(Dispatchers.IO) {
        try {
            val source = if (isOwn(photo)) ImageDecoder.createSource(ownFile(context, photo)) else ImageDecoder.createSource(ByteBuffer.wrap(download(context, address(photo, size))))
            decode(source, size).asImageBitmap().also { if (keep) kept = "$photo $size" to it }
        } catch (_: IOException) {
            null
        }
    }

    /** Puts a photo in the cache ahead of time. */
    internal suspend fun fetch(context: Context, photo: String, size: IntSize) = withContext(Dispatchers.IO) {
        runCatching { download(context, address(photo, size)) }
        Unit
    }

    private fun decode(source: ImageDecoder.Source, size: IntSize): Bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val scale = maxOf(size.width / info.size.width.toFloat(), size.height / info.size.height.toFloat())
        if (scale < 1f) decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
    }

    private fun download(context: Context, address: String): ByteArray {
        val request = Request.Builder().url(address).build()
        return client(context).newCall(request).execute().use { answer ->
            val body = answer.body
            if (!answer.isSuccessful || body == null) throw IOException("No photo")
            if (body.source().request(MAX_BYTES + 1)) throw IOException("Photo too large")
            body.source().buffer.readByteArray()
        }
    }

    @Synchronized
    private fun client(context: Context): OkHttpClient = web
        ?: SystemTrust.client().cache(Cache(File(context.cacheDir, "wallpapers"), STORED_BYTES)).build().also { web = it }

    /**
     * Copies [photo] into the app, hands [choose] the choice that shows it and only then drops the one before. False when it
     * can't be read. Goes on when the page that asked is closed meanwhile.
     */
    suspend fun keepOwn(context: Context, photo: Uri, choose: (String) -> Unit): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        runCatching {
            val picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, photo)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val scale = LONGEST_SIDE / maxOf(info.size.width, info.size.height).toFloat()
                if (scale < 1f) decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
            }
            val choice = "$OWN${System.currentTimeMillis()}"
            ownFile(context, choice).outputStream().use { if (!picture.compress(Bitmap.CompressFormat.JPEG, 90, it)) throw IOException("No room") }
            withContext(Dispatchers.Main) { choose(choice) }
            context.filesDir.listFiles { file -> file.name.startsWith("wallpaper-$OWN") && file.name != ownFile(context, choice).name }?.forEach(File::delete)
        }.isSuccess
    }
}

/** What the home screen shows behind everything: the photo once it is here, and [fallback] until then. */
@Composable
internal fun WallpaperBackdrop(photo: String, tomorrow: String?, modifier: Modifier = Modifier, fallback: @Composable () -> Unit) {
    val context = LocalContext.current
    val size = Wallpapers.fitted(LocalWindowInfo.current.containerSize)
    val key = "$photo $size"
    var shown by remember { mutableStateOf(Wallpapers.kept(key)) }
    LaunchedEffect(key) {
        var wait = FIRST_RETRY_MS
        while (true) {
            val loaded = Wallpapers.kept(key) ?: Wallpapers.load(context, photo, size, keep = true)
            if (loaded != null) {
                shown = loaded
                break
            }
            delay(wait)
            wait = minOf(wait * 2, LAST_RETRY_MS)
        }
        tomorrow?.let { Wallpapers.fetch(context, it, size) }
    }
    val scrim = remember { Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.38f), 0.35f to Color.Black.copy(alpha = 0.16f), 0.6f to Color.Black.copy(alpha = 0.26f), 1f to Color.Black.copy(alpha = 0.58f)) }
    Box(modifier.fillMaxSize()) {
        fallback()
        // The words on it are white from the start, so it is dark until the photo is here.
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
        Crossfade(shown, animationSpec = tween(if (LocalReduceMotion.current) 0 else FADE_MS), label = "wallpaper") { picture ->
            if (picture != null) Image(picture, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Box(Modifier.fillMaxSize().background(scrim))
    }
}

private const val FADE_MS = 420
private const val FIRST_RETRY_MS = 5_000L
private const val LAST_RETRY_MS = 120_000L
