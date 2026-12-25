package com.ardia.design

import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

object ArdiaType {
    val largeTitle by style(34.sp, 41.sp)
    val title by style(28.sp, 34.sp)
    val title2 by style(22.sp, 28.sp)
    val title3 by style(20.sp, 25.sp)
    val headline by style(17.sp, 22.sp, FontWeight.SemiBold)
    val body by style(17.sp, 22.sp)
    val callout by style(16.sp, 21.sp)
    val subheadline by style(15.sp, 20.sp)
    val footnote by style(13.sp, 18.sp)
    val caption by style(12.sp, 16.sp)
    val caption2 by style(11.sp, 13.sp)

    private fun style(size: TextUnit, lineHeight: TextUnit, weight: FontWeight = FontWeight.Normal) = inAppFont(
        TextStyle(
            fontSize = size,
            lineHeight = lineHeight,
            fontWeight = weight,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        ),
    )
}

enum class TextRole(private val styled: () -> TextStyle) {
    Hero({ ArdiaType.largeTitle.bold }),
    Display({ ArdiaType.title.semibold }),
    Heading({ ArdiaType.title3.semibold }),
    Title({ ArdiaType.headline }),
    Label({ ArdiaType.body.semibold }),
    Body({ ArdiaType.body }),
    Supporting({ ArdiaType.subheadline }),
    Caption({ ArdiaType.footnote }),
    Tiny({ ArdiaType.caption.medium }),
    Badge({ ArdiaType.caption2.semibold }),
    ;

    val style: TextStyle get() = styled()
}

fun TextStyle.weight(weight: FontWeight): TextStyle = copy(fontWeight = weight)

val TextStyle.semibold: TextStyle get() = weight(FontWeight.SemiBold)

val TextStyle.bold: TextStyle get() = weight(FontWeight.Bold)

val TextStyle.medium: TextStyle get() = weight(FontWeight.Medium)

val TextStyle.monospacedDigits: TextStyle get() = copy(fontFeatureSettings = "tnum")
