package com.ardia.android.theme

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The mark of Ventus' AI, the same drawing as `ventus-assistant.svg` in Ventus for desktop. It keeps its own colours wherever it stands. */
val AiMark: ImageVector by lazy {
    fun ramp(from: Offset, to: Offset, vararg stops: Pair<Float, Color>) = Brush.linearGradient(*stops, start = from, end = to)
    val wing = "M35 77C44 87 53 52 66 35C75 23 86 18 96 16"
    ImageVector.Builder(name = "ventus.ai", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 100f, viewportHeight = 100f)
        .addPath(
            addPathNodes("M5 27C26 26 35 35 45 54L57 78Q54 94 42 87C31 78 26 47 5 30Q3 28 5 27Z"),
            fill = ramp(Offset(10f, 27f), Offset(50f, 92f), 0f to Color(0xFF1C78FF), 0.3f to Color(0xFF02BFD8), 0.59f to Color(0xFF0AC482), 0.84f to Color(0xFF209A4B), 1f to Color(0xFF739327)),
        )
        .addPath(
            addPathNodes(wing + "Q99 16 97 19C80 36 74 63 60 83C52 95 42 93 35 77Z"),
            fill = ramp(Offset(37f, 84f), Offset(88f, 16f), 0f to Color(0xFFFFE134), 0.32f to Color(0xFFFF902A), 0.75f to Color(0xFFFF4262), 1f to Color(0xFFD348FA)),
        )
        .addPath(
            addPathNodes(wing + "C84 21 77 29 70 40C57 61 45 93 35 77Z"),
            fill = ramp(Offset(41f, 82f), Offset(89f, 18f), 0f to Color(0x33FFD696), 0.45f to Color(0x80FFBCB7), 1f to Color(0x14FFFFFF)),
        )
        .addPath(
            addPathNodes("M46 6Q47 2 49 6C52 18 55 21 66 24Q70 25 66 27C55 30 52 34 49 45Q47 49 46 45C43 34 40 30 29 27Q25 25 29 24C40 21 43 18 46 6Z"),
            fill = ramp(Offset(35f, 11f), Offset(56f, 41f), 0f to Color(0xFF37CAFF), 0.47f to Color(0xFF2576FF), 1f to Color(0xFF7258FF)),
        )
        .build()
}
