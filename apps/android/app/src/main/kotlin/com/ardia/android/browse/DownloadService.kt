package com.ardia.android.browse

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Size
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.ardia.android.ArdiaRustApp
import com.ardia.android.Launch
import com.ardia.android.MainActivity
import com.ardia.android.R
import com.ardia.android.ui.DownloadWords
import com.ardia.browser.DownloadOutcome
import com.ardia.browser.PageDownload
import com.ardia.phone.DownloadNotices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Keeps downloads going while Ventus isn't on screen, and shows them in the notifications. */
class DownloadService : Service() {
    private val work = MainScope()
    private var latestStart = 0
    private var inForeground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        work.launch {
            val downloads = downloads(application as ArdiaRustApp)
            while (true) {
                val running = downloads.running.value
                // A download that began in the meantime started the service once more, and then it stays.
                if (running.isNotEmpty()) show(ongoing(this@DownloadService, running)) else if (stopSelfResult(latestStart)) break
                delay(UPDATE_PAUSE_MS)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStart = startId
        val app = application as ArdiaRustApp
        // These outlive the service, which has nothing to do until the download is there.
        when (intent?.action) {
            CANCEL -> app.scope.launch { downloads(app).run { running.value.filter { it.id == intent.getLongExtra(ID, 0L) || !intent.hasExtra(ID) }.forEach { cancel(it.id) } } }
            RETRY -> {
                NotificationManagerCompat.from(this).cancel(intent.identifier, ENDED)
                intent.download()?.let { again -> app.scope.launch { downloads(app).start(again) } }
            }
        }
        return START_NOT_STICKY
    }

    private fun show(notification: Notification) {
        if (inForeground) return post(this, null, ONGOING, notification)
        // Android can refuse, such as after hours of downloading. They go on as long as Ventus is open.
        inForeground = runCatching { ServiceCompat.startForeground(this, ONGOING, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) }.isSuccess
    }

    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        work.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        const val SHOW_LIST = "com.ardia.android.download.SHOW"
        private const val CANCEL = "com.ardia.android.download.CANCEL"
        private const val RETRY = "com.ardia.android.download.RETRY"
        private const val ID = "id"
        private const val PRIVATE = "com.ardia.android.download.private"
        private const val RUNNING_CHANNEL = "ardia-downloads-running"
        private const val ONGOING = 5101
        private const val ENDED = 5102
        private const val UPDATE_PAUSE_MS = 500L
        private const val PICTURE_SIDE = 256

        private suspend fun downloads(app: ArdiaRustApp): DownloadCenter = app.launch.filterIsInstance<Launch.Ready>().first().browser.downloads

        fun start(context: Context) {
            runCatching { context.startService(Intent(context, DownloadService::class.java)) }
        }

        /** Says how each download ended. */
        fun watch(context: Context, downloads: DownloadCenter, scope: CoroutineScope) {
            ensureChannel(context)
            scope.launch {
                downloads.ended.collect { ended ->
                    val before = downloads.privateEnds.value
                    val picture = withContext(Dispatchers.IO) { pictureOf(context, ended) }
                    if (!ended.notice.isPrivate || downloads.privateEnds.value == before) post(context, tagOf(ended), ENDED, ended(context, ended, picture))
                }
            }
        }

        /** Asked with a download, when it's clear what it is for, until it has been answered. */
        fun askToNotify(activity: Activity) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || maySee(activity)) return
            // True once somebody has said no, and that is an answer.
            if (ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)) return
            runCatching { ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.POST_NOTIFICATIONS), ENDED) }
        }

        /** For one that was answered in the app. */
        fun dismiss(context: Context, ended: EndedDownload) = NotificationManagerCompat.from(context).cancel(tagOf(ended), ENDED)

        /** Takes away what is left of incognito downloads. */
        fun forgetPrivate(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            runCatching {
                manager.activeNotifications.filter { it.id == ENDED && it.notification.extras.getBoolean(PRIVATE) }.forEach { manager.cancel(it.tag, it.id) }
            }
        }

        fun listIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).setAction(SHOW_LIST).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        internal fun ongoing(context: Context, running: List<RunningDownload>): Notification {
            val only = running.singleOrNull()
            val isPrivate = running.any { it.notice.isPrivate }
            val fraction = running.fraction()
            val percent = ((fraction ?: 0f) * 100).toInt()
            val cancel = Intent(context, DownloadService::class.java).setAction(CANCEL)
            only?.let { cancel.putExtra(ID, it.id) }
            return builder(context, R.drawable.ic_notice_download, isPrivate, if (only != null) DownloadNotices.PRIVATE_TITLE else DownloadWords.title(running), RUNNING_CHANNEL)
                .setContentTitle(DownloadWords.title(running))
                .setContentText(DownloadWords.progress(running))
                .setSubText(fraction?.let { "$percent%" })
                .setProgress(100, percent, fraction == null)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                // Android 16 can keep it in the status bar with the percentage beside it.
                .setRequestPromotedOngoing(!isPrivate)
                .setShortCriticalText(fraction?.let { "$percent%" })
                .setContentIntent(PendingIntent.getActivity(context, 0, listIntent(context), KEPT))
                .addAction(0, if (only != null) "Cancel" else "Cancel All", PendingIntent.getService(context, 0, cancel, KEPT))
                .build()
        }

        internal fun ended(context: Context, ended: EndedDownload, picture: Bitmap? = null): Notification {
            val notice = ended.notice
            val outcome = ended.outcome
            val builder = when (outcome) {
                is DownloadOutcome.Finished -> builder(context, R.drawable.ic_notice_done, notice.isPrivate, DownloadNotices.PRIVATE_TITLE)
                    .setContentTitle(notice.fileName)
                    .setContentText(listOfNotNull(DownloadNotices.COMPLETE_TITLE, DownloadWords.size(ended.bytes)).joinToString(" · "))
                    .setLargeIcon(picture)
                    .setContentIntent(PendingIntent.getActivity(context, 0, outcome.uri?.let { DownloadOpenActivity.intent(context, it) } ?: listIntent(context), KEPT))
                is DownloadOutcome.Failed -> builder(context, R.drawable.ic_notice_failed, notice.isPrivate, DownloadNotices.PRIVATE_TITLE)
                    .setContentTitle(DownloadNotices.failedTitle(notice.fileName))
                    .setContentText(DownloadNotices.FAILURE_WHY[outcome.reason])
                    .setContentIntent(PendingIntent.getActivity(context, 0, listIntent(context), KEPT))
            }
            ended.again?.let {
                val retry = Intent(context, DownloadService::class.java).setAction(RETRY).setIdentifier(tagOf(ended)).put(it)
                builder.addAction(0, "Try Again", PendingIntent.getService(context, 0, retry, KEPT))
            }
            return builder.setAutoCancel(true).setCategory(NotificationCompat.CATEGORY_STATUS).build()
        }

        private const val KEPT = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

        private fun builder(context: Context, icon: Int, isPrivate: Boolean, publicTitle: String, channel: String = DownloadNotices.CHANNEL): NotificationCompat.Builder {
            val builder = NotificationCompat.Builder(context, channel).setSmallIcon(icon)
            if (!isPrivate) return builder
            return builder
                .addExtras(Bundle().apply { putBoolean(PRIVATE, true) })
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(NotificationCompat.Builder(context, channel).setSmallIcon(icon).setContentTitle(publicTitle).build())
        }

        private fun tagOf(ended: EndedDownload): String = (ended.outcome as? DownloadOutcome.Finished)?.uri?.toString() ?: ended.notice.url.take(200)

        private fun pictureOf(context: Context, ended: EndedDownload): Bitmap? {
            val uri = (ended.outcome as? DownloadOutcome.Finished)?.uri?.takeUnless { ended.notice.isPrivate } ?: return null
            return runCatching {
                if (context.contentResolver.getType(uri)?.startsWith("image/") == true) context.contentResolver.loadThumbnail(uri, Size(PICTURE_SIDE, PICTURE_SIDE), null) else null
            }.getOrNull()
        }

        private fun maySee(context: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        @SuppressLint("MissingPermission")
        private fun post(context: Context, tag: String?, id: Int, notification: Notification) {
            if (!maySee(context)) return
            runCatching { NotificationManagerCompat.from(context).notify(tag, id, notification) }
        }

        private fun ensureChannel(context: Context) {
            val done = NotificationChannel(DownloadNotices.CHANNEL, DownloadNotices.CHANNEL_NAME, NotificationManager.IMPORTANCE_LOW)
            // Android folds quiet notifications of one app together, which would hide the progress. This one makes no sound either.
            val running = NotificationChannel(RUNNING_CHANNEL, "Downloads in Progress", NotificationManager.IMPORTANCE_DEFAULT)
            running.setSound(null, null)
            running.enableVibration(false)
            listOf(done, running).forEach { it.setShowBadge(false) }
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannels(listOf(done, running))
        }

        private fun Intent.put(download: PageDownload): Intent = this
            .putExtra("url", download.url)
            .putExtra("name", download.fileName)
            .putExtra("type", download.mimeType)
            .putExtra("agent", download.userAgent)
            .putExtra("disposition", download.contentDisposition)
            .putExtra("referer", download.referer)

        private fun Intent.download(): PageDownload? {
            val url = getStringExtra("url") ?: return null
            return PageDownload(
                url = url,
                fileName = getStringExtra("name").orEmpty(),
                mimeType = getStringExtra("type"),
                contentLength = -1L,
                userAgent = getStringExtra("agent"),
                contentDisposition = getStringExtra("disposition"),
                referer = getStringExtra("referer"),
                isPrivate = false,
            )
        }
    }
}

/** Opens a downloaded file from its notification, and says so when that isn't possible. */
class DownloadOpenActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent.data?.let { open(this, it) }?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
        finish()
    }

    companion object {
        fun intent(context: Context, uri: Uri): Intent =
            Intent(context, DownloadOpenActivity::class.java).setData(uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)

        /** Null once it's open, else why not. */
        fun open(context: Context, uri: Uri): String? {
            val type = context.contentResolver.getType(uri) ?: return "This file isn’t in Downloads anymore"
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            return if (runCatching { context.startActivity(view) }.isSuccess) null else "No app can open this file"
        }
    }
}
