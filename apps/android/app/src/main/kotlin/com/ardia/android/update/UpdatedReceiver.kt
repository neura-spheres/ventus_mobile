package com.ardia.android.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.ardia.phone.AppUpdateHandoff

/** Opens Ventus again after it updated itself, or offers to where Android doesn't allow that. */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED || !AppUpdates.wasOwnInstall(context)) return
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (open != null && Settings.canDrawOverlays(context) && runCatching { context.startActivity(open) }.isSuccess) return
        AppUpdateHandoff.notifyUpdated(context)
    }
}
