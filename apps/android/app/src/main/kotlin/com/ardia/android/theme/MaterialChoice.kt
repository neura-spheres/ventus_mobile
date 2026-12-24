package com.ardia.android.theme

import androidx.compose.ui.graphics.Color
import com.ardia.mobile.SettingKey
import com.ardia.mobile.SettingValue

fun materialYouOn(values: Map<SettingKey, SettingValue>): Boolean =
    (values[SettingKey.MATERIAL_YOU] as? SettingValue.Bool)?.v1 == true ||
        (values[SettingKey.INTERFACE_STYLE] as? SettingValue.Text)?.v1 != "classic"

/** The error color that reads on a light or dark surface, whatever the app's own scheme is. */
fun errorInk(dark: Boolean): Color = if (dark) Color(0xFFFFB4AB) else Color(0xFFBA1A1A)

/** The busy page behind the glass sample under Appearance. */
val glassSamplePage = listOf(Color(0xFF0EA5E9), Color(0xFF2563EB), Color(0xFF06B6D4), Color(0xFFF59E0B))
