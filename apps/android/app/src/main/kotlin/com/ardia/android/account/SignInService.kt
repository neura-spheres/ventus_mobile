package com.ardia.android.account

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.ardia.android.MainActivity
import com.ardia.android.R

/**
 * Keeps Ventus awake while someone signs in on a page in the phone's browser. Android freezes an app that isn't on
 * screen after a few seconds, and then the page waits for an answer that only comes once Ventus is opened again.
 */
class SignInService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, "Signing In", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        )
        val back = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val notice = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notice_done)
            .setContentTitle("Signing in to Ventus")
            .setContentText("Finish in your browser, or tap to go back.")
            .setContentIntent(PendingIntent.getActivity(this, 0, back, PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(true)
            .build()
        // Android can refuse. The page then offers the way back itself.
        runCatching { ServiceCompat.startForeground(this, NOTICE, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE) }.onFailure { stopSelf() }
        return START_NOT_STICKY
    }

    /** Android allows about three minutes. */
    override fun onTimeout(startId: Int) = stopSelf()

    companion object {
        private const val CHANNEL = "ventus-sign-in"
        private const val NOTICE = 5201

        fun start(context: Context) {
            runCatching { context.startService(Intent(context, SignInService::class.java)) }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SignInService::class.java))
        }
    }
}
