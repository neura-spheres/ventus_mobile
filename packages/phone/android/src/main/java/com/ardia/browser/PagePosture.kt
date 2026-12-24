package com.ardia.browser

import android.app.Activity
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Whether the device is folded partway with Ventus across the fold, for the Device Posture API of pages.
 * It says what Chrome says. A device without a hinge is never folded and is not watched.
 */
internal class PagePosture(context: Context, private val changed: () -> Unit) {
    val folds: Boolean by lazy { context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE) != null }
    var folded = false
        private set
    private var watching: Job? = null

    val message: String get() = if (folded) "$MESSAGE:folded" else "$MESSAGE:continuous"

    fun watch(activity: Activity) {
        leave()
        if (!folds) return
        watching = CoroutineScope(Dispatchers.Main.immediate).launch {
            WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).collect { window ->
                val now = window.displayFeatures.any { it is FoldingFeature && it.state == FoldingFeature.State.HALF_OPENED }
                if (now != folded) {
                    folded = now
                    changed()
                }
            }
        }
    }

    fun leave() {
        watching?.cancel()
        watching = null
    }

    companion object {
        /** What a page sends to be told, and the start of what it is told. */
        const val MESSAGE = "devicePosture"
    }
}
