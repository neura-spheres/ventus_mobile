package com.ardia.android.theme

import androidx.compose.ui.graphics.Color

/** A place to practice in: hills that get lighter the further away they are. */
internal enum class Scene(val low: Color, val far: Color, val near: Color, val seed: Float) {
    Lake(Color(0xFFC4E3F8), Color(0xFFA5CDEB), Color(0xFF17507F), 0.4f),
    Dawn(Color(0xFFFFDCC2), Color(0xFFF2B79B), Color(0xFF7C3654), 2.1f),
    Forest(Color(0xFFDDECCF), Color(0xFFAFD0A6), Color(0xFF214F40), 3.7f),
    Dusk(Color(0xFFDCD0FB), Color(0xFFB6A3EC), Color(0xFF35257A), 5.2f),
    Desert(Color(0xFFFCE5BC), Color(0xFFEBBC83), Color(0xFF7E4026), 1.2f),
}

/** What the scenes darken toward in dark mode. */
internal val SceneNight = Color(0xFF070B1C)
internal val IncognitoBackdrop = Color(0xFF202124)

internal object KiteColors {
    val violet = Color(0xFF8A2BF5)
    val indigo = Color(0xFF3A12C9)
    val blue = Color(0xFF0A6CFF)
    val cyan = Color(0xFF2FCBFF)
    val lilac = Color(0xFFA85CFF)
    val iris = Color(0xFF7A6BFF)

    /** The dot that shows where a finger goes. */
    val finger = Color(0xFF1C2230)
}
