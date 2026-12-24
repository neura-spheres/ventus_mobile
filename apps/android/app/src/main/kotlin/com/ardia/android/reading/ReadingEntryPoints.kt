package com.ardia.android.reading

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ardia.android.theme.AiMark
import com.ardia.android.theme.MaterialType
import com.ardia.android.ui.GlassLook
import com.ardia.android.ui.MenuGroupScope
import com.ardia.android.ui.MenuRow
import com.ardia.android.ui.Symbol
import com.ardia.android.ui.glassPlate
import com.ardia.browser.BrowserUrl
import com.ardia.browser.Page
import com.ardia.design.ArdiaSymbols
import com.ardia.design.Corners
import com.ardia.design.SemanticColors
import com.ardia.design.Spacing

@Composable
fun ReadingOverlays(reading: Reading, page: Page?, browsing: Boolean) {
    val summary by reading.summary.collectAsState()
    val reader by reading.reader.collectAsState()
    val research by reading.research.collectAsState()
    LaunchedEffect(page?.id, browsing) { reading.showing(if (browsing) page?.id else null) }
    Box(Modifier.fillMaxSize()) {
        val card = summary?.takeIf { browsing && it.pageId == page?.id && reader == null }
        BackHandler(enabled = card != null && research == null) { reading.closeSummary() }
        AnimatedVisibility(
            visible = card != null,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(220)) { it / 3 } + fadeIn(tween(150)),
            exit = slideOutVertically(tween(150)) { it / 3 } + fadeOut(tween(120)),
        ) {
            val last = remember { arrayOfNulls<PageSummary>(1) }
            if (card != null) last[0] = card
            last[0]?.let { SummaryCard(it, onClose = reading::closeSummary) }
        }
        reader?.let { open -> if (browsing && open.pageId == page?.id) ReaderScreen(open, reading) }
    }
}

data class ReadingMenuState(val readable: Boolean, val summariesOn: Boolean, val isLoading: Boolean)

@Composable
fun rememberReadingMenuState(reading: Reading, page: Page?): ReadingMenuState {
    val summariesOn by reading.choices.summariesOn.collectAsState()
    val state = page?.state?.collectAsState()?.value
    val readable = page != null && state != null && BrowserUrl.isWeb(state.url) && state.failure == null
    return ReadingMenuState(readable = readable, summariesOn = summariesOn, isLoading = state?.isLoading == true)
}

fun MenuGroupScope.readingMenuRows(reading: Reading, page: Page?, state: ReadingMenuState, dismiss: (() -> Unit) -> Unit) {
    if (state.summariesOn) {
        item {
            MenuRow(AiMark, "Summarize Page", enabled = state.readable && !state.isLoading) {
                dismiss { page?.let { reading.summarize(it, PageSummary.Trigger.Menu) } }
            }
        }
    }
}

/** Stands above the suggestions and answers what was typed instead of listing pages for it. */
@Composable
fun BrowseForMeRow(query: String, onBrowse: () -> Unit, modifier: Modifier = Modifier) {
    val typed = query.trim()
    if (typed.isEmpty()) return
    val colors = SemanticColors.current
    Row(
        modifier
            .fillMaxWidth()
            .glassPlate(Corners.card, if (GlassLook.on) colors.panel.copy(alpha = 0.8f) else colors.panel)
            .clickable(role = Role.Button, onClick = onBrowse)
            .heightIn(min = 64.dp)
            .padding(horizontal = Spacing.small, vertical = Spacing.tight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.small),
    ) {
        Box(Modifier.size(40.dp).clip(Corners.tile).background(colors.rest), contentAlignment = Alignment.Center) {
            Symbol(AiMark, size = 26.dp)
        }
        Column(Modifier.weight(1f)) {
            Text("Browse for Me", style = MaterialType.titleMedium, color = colors.text)
            Text("Get one answer for “$typed”", style = MaterialType.rowDetail, color = colors.supporting, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Symbol(ArdiaSymbols.chevronRight, size = 20.dp, tint = colors.icon)
    }
}
