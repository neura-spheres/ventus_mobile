package com.ardia.android.ui

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ardia.android.browse.SearchOrigin
import com.ardia.android.theme.MaterialType
import com.ardia.design.AppFont
import com.ardia.design.ArdiaLogoMark
import com.ardia.design.ArdiaSymbols
import com.ardia.design.Corners
import com.ardia.design.Spacing
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

enum class ClockStyle(val wire: String, val label: String, private val family: FontFamily?, private val weight: FontWeight, private val spacing: Float) {
    Serif("serif", "Serif", FontFamily.Serif, FontWeight.Normal, -0.045f),
    Thin("thin", "Thin", FontFamily.SansSerif, FontWeight.ExtraLight, -0.05f),
    /** In the font of the app. */
    Bold("bold", "Bold", null, FontWeight.Bold, -0.05f),
    Mono("mono", "Mono", FontFamily.Monospace, FontWeight.Light, -0.08f),
    ;

    fun at(size: TextUnit): TextStyle = TextStyle(fontFamily = family ?: AppFont.family, fontWeight = weight, fontSize = size, lineHeight = size, letterSpacing = spacing.em, fontFeatureSettings = "tnum")

    companion object {
        fun of(wire: String?): ClockStyle = entries.firstOrNull { it.wire == wire } ?: Bold
    }
}

internal fun greeting(hour: Int): String = when {
    hour < 12 -> "Good morning"
    hour < 17 -> "Good afternoon"
    else -> "Good evening"
}

/** The time to the minute, kept right while the screen is in use. */
@Composable
internal fun rememberNow(): LocalDateTime {
    val owner = LocalLifecycleOwner.current
    val now by produceState(LocalDateTime.now(), owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = LocalDateTime.now()
                delay(60_000L - System.currentTimeMillis() % 60_000L)
            }
        }
    }
    return now
}

@Composable
internal fun clockText(now: LocalDateTime): String {
    val context = LocalContext.current
    val pattern = if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm"
    return remember(now, pattern) { now.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault())) }
}

internal fun dateText(now: LocalDateTime): String = now.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEMMMMd"), Locale.getDefault()))

/** Date, clock, greeting and search box, sized to the room above the shelves. */
@Composable
internal fun StartHead(preferences: StartPreferences, now: LocalDateTime, plate: Color, ink: Color, onPhoto: Boolean, enabled: Boolean, onSearch: () -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val roomy = maxHeight >= HeadLayout.roomy
        val fitsSearch = maxHeight >= HeadLayout.searchRoom
        val clock = (maxHeight * HeadLayout.CLOCK_SHARE).coerceIn(HeadLayout.smallestClock, HeadLayout.largestClock).coerceAtMost(maxWidth * HeadLayout.CLOCK_WIDTH)
        val shadow = if (onPhoto) Shadow(Color.Black.copy(alpha = 0.18f), Offset(0f, 1f), 14f) else null
        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.large), horizontalAlignment = Alignment.CenterHorizontally) {
            if (preferences.date && (roomy || !preferences.clock)) HeadLine(dateText(now), ink, MaterialType.titleMedium.copy(shadow = shadow, fontWeight = FontWeight.Medium))
            if (preferences.clock) {
                Text(
                    clockText(now),
                    style = preferences.clockStyle.at(clock.fixedSp()).copy(shadow = shadow),
                    color = ink,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (preferences.greeting && (roomy || !preferences.clock)) HeadLine(greeting(now.hour), ink, MaterialType.bodyLarge.copy(shadow = shadow))
            if (preferences.search && (fitsSearch || !preferences.clock)) {
                Spacer(Modifier.height(if (roomy) Spacing.large else Spacing.small))
                StartSearchBox(plate, ink, enabled, onSearch, Modifier.widthIn(max = HeadLayout.widestSearch).fillMaxWidth())
            }
        }
    }
}

@Composable
private fun HeadLine(text: String, ink: Color, style: TextStyle) {
    Text(text, modifier = Modifier.padding(vertical = Spacing.hairline), style = style, color = ink.copy(alpha = 0.88f), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun StartSearchBox(plate: Color, ink: Color, enabled: Boolean, onSearch: () -> Unit, modifier: Modifier) {
    Row(
        modifier
            .pressLift { 1.02f }
            .searchAnchor(SearchOrigin.Start)
            .height(HeadLayout.search)
            .startPane(Corners.pill, plate)
            .clickable(enabled = enabled, role = Role.Button, onClick = onSearch)
            .semantics(mergeDescendants = true) { contentDescription = "Search or type address" }
            .padding(horizontal = Spacing.page),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.small),
    ) {
        Symbol(ArdiaSymbols.magnifyingglass, size = 18.dp, tint = ink)
        Text("Search the web", modifier = Modifier.weight(1f), style = MaterialType.bodyLarge, color = ink.copy(alpha = 0.92f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        ArdiaLogoMark(Modifier.size(26.dp))
    }
}

/** The clock is a picture of the time: its size follows the screen, not the text size setting. */
@Composable
internal fun Dp.fixedSp(): TextUnit = with(LocalDensity.current) { toSp() }

private object HeadLayout {
    val roomy = 220.dp
    val searchRoom = 132.dp
    val smallestClock = 48.dp
    val largestClock = 104.dp
    val search = 52.dp
    val widestSearch = 560.dp
    const val CLOCK_SHARE = 0.3f
    const val CLOCK_WIDTH = 0.3f
}
