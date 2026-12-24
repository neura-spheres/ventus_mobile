package com.ardia.android

import android.content.Context
import com.ardia.android.ai.Ai
import com.ardia.android.browse.AirTrafficStore
import com.ardia.android.browse.SitePermissions
import com.ardia.android.reading.ReadingChoices
import com.ardia.android.telemetry.PreferencesTelemetryStore
import com.ardia.android.ui.GlassLook
import com.ardia.android.ui.StartPreferencesStore
import com.ardia.browser.PageMediaSettingsStore

internal object SettingsFiles {
    private val readAtLaunch = listOf(
        ReadingChoices.FILE,
        AirTrafficStore.PREFERENCES,
        SitePermissions.PREFERENCES,
        PageMediaSettingsStore.FILE,
        PreferencesTelemetryStore.FILE,
        Ai.FILE,
        GlassLook.FILE,
        StartPreferencesStore.PREFERENCES,
    )

    fun load(context: Context) {
        val opened = readAtLaunch.map { name -> runCatching { context.getSharedPreferences(name, Context.MODE_PRIVATE) } }
        opened.forEach { file -> file.mapCatching { it.all } }
    }
}
