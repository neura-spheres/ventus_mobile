package com.ardia.design

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import kotlin.properties.ReadOnlyProperty

/** The font of the app's own text: Google Sans, or the one the phone uses. Websites keep their own fonts. */
object AppFont {
    var googleSans by mutableStateOf(true)

    @OptIn(ExperimentalTextApi::class)
    private val google = FontFamily(
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map {
            Font(R.font.google_sans, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
        },
    )

    val family: FontFamily get() = if (googleSans) google else FontFamily.Default

    internal fun google(style: TextStyle): TextStyle = style.copy(fontFamily = google)
}

/** A text style that follows [AppFont]. */
fun inAppFont(style: TextStyle): ReadOnlyProperty<Any?, TextStyle> {
    val google = AppFont.google(style)
    return ReadOnlyProperty { _, _ -> if (AppFont.googleSans) google else style }
}
