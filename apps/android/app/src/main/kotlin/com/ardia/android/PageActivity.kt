package com.ardia.android

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.IntentSender
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.ardia.browser.PageRequest
import com.ardia.phone.HostTrips
import com.ardia.phone.InsetHold

/** A window with a page in it: what the browser's own window and the one of an installed website have in common. */
abstract class PageActivity : ComponentActivity() {
    protected val app get() = application as ArdiaRustApp
    private var choosing: PageRequest? = null

    private val chooseFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val request = choosing ?: return@registerForActivityResult
        choosing = null
        request.answer(if (uris.isNullOrEmpty()) PageRequest.Answer.Dismissed else PageRequest.Answer.Files(uris))
    }

    protected fun chooseFor(request: PageRequest) {
        val kind = request.kind as? PageRequest.Kind.FileChooser ?: return
        choosing?.dismiss()
        choosing = request
        val types = kind.acceptTypes.filter { it.contains('/') }.ifEmpty { listOf("*/*") }
        try {
            chooseFiles.launch(types.toTypedArray())
        } catch (error: ActivityNotFoundException) {
            choosing = null
            request.dismiss()
        }
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        HostTrips.forRequest(requestCode) { super.startActivityForResult(intent, requestCode, options) }
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun startIntentSenderForResult(intent: IntentSender, requestCode: Int, fillInIntent: Intent?, flagsMask: Int, flagsValues: Int, extraFlags: Int, options: Bundle?) {
        HostTrips.forRequest(requestCode) { super.startIntentSenderForResult(intent, requestCode, fillInIntent, flagsMask, flagsValues, extraFlags, options) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        InsetHold.window.configurationChanged(newConfig)
        super.onConfigurationChanged(newConfig)
    }

    override fun onResume() {
        super.onResume()
        preferHighRefreshRate()
        HostTrips.returned()
    }

    protected fun preferHighRefreshRate() {
        val activeDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display else null
        val current = activeDisplay?.mode ?: return
        val best = activeDisplay.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .maxByOrNull { it.refreshRate }
            ?: return
        val params = window.attributes
        if (params.preferredDisplayModeId == best.modeId && params.preferredRefreshRate == best.refreshRate) return
        params.preferredDisplayModeId = best.modeId
        params.preferredRefreshRate = best.refreshRate
        window.attributes = params
    }
}
