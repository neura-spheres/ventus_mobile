package com.ardia.android.reading

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ardia.android.theme.AiMark
import com.ardia.android.theme.MaterialType
import com.ardia.android.ui.Bar
import com.ardia.android.ui.BarIconButton
import com.ardia.android.ui.BarPlace
import com.ardia.android.ui.BarSurface
import com.ardia.android.ui.Favicon
import com.ardia.android.ui.LocalGlass
import com.ardia.android.ui.Symbol
import com.ardia.android.ui.barPiece
import com.ardia.android.ui.glassSource
import com.ardia.android.ui.pressLift
import com.ardia.android.ui.rememberGlassSource
import com.ardia.android.ui.settingsCard
import com.ardia.android.ui.shownHost
import com.ardia.design.ArdiaSymbols
import com.ardia.design.Corners
import com.ardia.design.LocalReduceMotion

private val LEAD get() = MaterialType.bodyLarge.copy(fontSize = 18.sp, lineHeight = 27.sp)
private const val MOST_SOURCES = 8

/** The page Browse for Me writes, over whatever was open before. Searching again keeps the earlier page to step back to. */
@Composable
fun ResultsHost(reading: Reading) {
    val open by reading.research.collectAsState()
    val still = LocalReduceMotion.current
    AnimatedContent(
        open,
        Modifier.fillMaxSize(),
        transitionSpec = {
            val comes = if (still) fadeIn(tween(150)) else fadeIn(tween(180)) + scaleIn(spring(stiffness = Spring.StiffnessMediumLow), 0.97f) + slideInVertically(spring(stiffness = Spring.StiffnessMediumLow)) { it / 14 }
            ContentTransform(comes, fadeOut(tween(140)), sizeTransform = SizeTransform(clip = false))
        },
        contentKey = { it?.id },
        label = "results",
    ) { session -> if (session != null) ResultsPage(session, reading, current = session === open) }
}

@Composable
private fun ResultsPage(session: BrowseForMe, reading: Reading, current: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val talk by reading.talk.collectAsState()
    val speaking = talk?.talk
    if (speaking != null && current) WatchesTalkToMe(session, speaking)
    val barRoom = if (speaking != null && listenBarShown(session, speaking)) ListenBarLayout.room else 0.dp
    val glass = rememberGlassSource()
    BackHandler(enabled = current) { reading.stepBack() }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().glassSource(glass).background(scheme.surface), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(session.scroll)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(top = 20.dp, bottom = Bar.height + Bar.inset * 2 + 20.dp + barRoom),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) { Page(session, reading) }
            }
            // Keeps the clock and battery readable while the page scrolls under them.
            Spacer(Modifier.align(Alignment.TopCenter).fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(scheme.surface))
        }
        CompositionLocalProvider(LocalGlass provides glass) {
            BarPlace {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (speaking != null) ListenBar(session, speaking)
                    ResultsBar(session, reading)
                }
            }
        }
    }
}

@Composable
private fun Page(session: BrowseForMe, reading: Reading) {
    val scheme = MaterialTheme.colorScheme
    val phase = session.phase
    val sections = remember(session.answer) { ResultsLayout.sections(session.answer) }
    val waits = session.answer.isBlank() && !session.isFinished
    Head(session)
    if (session.pictures.isNotEmpty()) Pictures(session, reading)
    AnimatedVisibility(waits, enter = fadeIn(), exit = fadeOut(tween(120))) { Waiting() }
    when (phase) {
        is BrowseForMe.Phase.Failed -> Notice(phase.message, "Try Again", session::rewrite)
        is BrowseForMe.Phase.NeedsChatGPT -> SetUp(reading)
        else -> Unit
    }
    if (session.isFinished && session.writer == BrowseForMe.Writer.Excerpts && !session.usesCloud && !session.isPrivate) SetUp(reading)
    val setback = session.note.takeIf { session.isFinished && session.chatGPTFellBack }
    if (setback != null) Notice(setback, "Try Again", session::rewrite)
    val cite: (Int) -> (() -> Unit)? = { number -> session.source(number)?.let { source -> { reading.openCited(session, source.url) } } }
    SelectionContainer {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            for (section in sections) {
                if (section.heading.isEmpty()) Parts(section.parts, cite, lead = section.parts.none { it is AnswerPart.Item }) else {
                    Column(Modifier.fillMaxWidth().clip(Corners.card).background(scheme.settingsCard).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(section.heading, Modifier.semantics { heading() }, style = MaterialType.headlineSmall, color = scheme.onSurface)
                        Parts(section.parts, cite)
                    }
                }
            }
        }
    }
    if (session.canUseChatGPTOnPrivate) {
        Notice("This search stayed on your phone because it’s Incognito. Using ${session.cloudOffered} sends it your question and the pages’ text.", "Use ${session.cloudOffered}", session::useChatGPTOnPrivate)
    }
    if (session.isFinished) {
        if (session.related.isNotEmpty()) Related(session, reading)
        if (session.links.isNotEmpty()) Sources(session, reading)
        Footnotes(session, reading)
    }
}

@Composable
private fun Head(session: BrowseForMe) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Symbol(AiMark, size = 20.dp)
            Text(if (session.isPrivate) "Browse for Me · Incognito" else "Browse for Me", Modifier.weight(1f), style = MaterialType.labelLarge, color = scheme.onSurfaceVariant)
            val sites = session.sources.map { it.url }.ifEmpty { session.links.map { it.url }.take(5) }
            AnimatedVisibility(sites.isNotEmpty(), enter = fadeIn() + scaleIn(initialScale = 0.8f)) { SiteStack(sites, session.isPrivate) }
        }
        AnimatedContent(session.title ?: session.query, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) }, label = "title") { title ->
            Text(title.replaceFirstChar(Char::titlecase), Modifier.fillMaxWidth().semantics { heading() }, style = MaterialType.headlineMedium, color = scheme.onSurface)
        }
        val status = when (val phase = session.phase) {
            BrowseForMe.Phase.Searching -> "Searching the web"
            is BrowseForMe.Phase.Reading -> if (phase.done == 0) "Reading the best pages" else "Read ${phase.done} of ${phase.total} pages"
            BrowseForMe.Phase.Writing -> if (session.answer.isBlank()) "Writing your page" else null
            else -> null
        }
        AnimatedVisibility(status != null) {
            Text(status ?: "", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialType.bodyMedium, color = scheme.onSurfaceVariant)
        }
    }
}

/** The sites an answer came from, laid over each other like a small stack of coins. */
@Composable
private fun SiteStack(sites: List<String>, isPrivate: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "${sites.size} pages" }, horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
        for (site in sites) {
            Box(Modifier.size(26.dp).clip(CircleShape).background(scheme.surfaceContainerHigh).border(2.dp, scheme.surface, CircleShape), contentAlignment = Alignment.Center) { Favicon(null, site, 15.dp, isPrivate = isPrivate) }
        }
    }
}

@Composable
private fun Pictures(session: BrowseForMe, reading: Reading) {
    val pictures = session.pictures
    Row(Modifier.fillMaxWidth().height(if (pictures.size == 1) 200.dp else 188.dp).clip(Corners.card).animateContentSize(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Picture(pictures[0], session, reading, Modifier.weight(if (pictures.size == 3) 1.7f else 1f))
        when (pictures.size) {
            2 -> Picture(pictures[1], session, reading, Modifier.weight(1f))
            3 -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { pictures.drop(1).forEach { Picture(it, session, reading, Modifier.weight(1f)) } }
        }
    }
}

@Composable
private fun Picture(picture: BrowseForMe.Picture, session: BrowseForMe, reading: Reading, modifier: Modifier) {
    val site = shownHost(picture.source.url)
    Image(
        picture.image,
        contentDescription = "Picture from $site",
        contentScale = ContentScale.Crop,
        modifier = modifier.fillMaxSize().clip(Corners.control).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClickLabel = "Open $site") { reading.openCited(session, picture.source.url) },
    )
}

@Composable
private fun Parts(parts: List<AnswerPart>, cite: (Int) -> (() -> Unit)?, lead: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val body = if (lead) LEAD else MaterialType.bodyLarge
    for (part in parts) when (part) {
        is AnswerPart.Paragraph -> Text(citedText(part.text, scheme.primary, cite), style = body, color = scheme.onSurface)
        is AnswerPart.Item -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (part.marker.isEmpty()) {
                Box(Modifier.padding(top = 9.dp).size(6.dp).clip(CircleShape).background(scheme.primary))
            } else {
                Text(part.marker, Modifier.widthIn(min = 14.dp), style = body.copy(fontWeight = FontWeight.SemiBold), color = scheme.primary)
            }
            Text(citedText(part.text, scheme.primary, cite), style = body, color = scheme.onSurface)
        }
        is AnswerPart.Table -> Table(part, cite)
    }
}

@Composable
private fun Table(table: AnswerPart.Table, cite: (Int) -> (() -> Unit)?) {
    val scheme = MaterialTheme.colorScheme
    val wide = table.rows[0].size > 3
    Column(if (wide) Modifier.horizontalScroll(rememberScrollState()) else Modifier) {
        table.rows.forEachIndexed { at, row ->
            if (at > 0) HorizontalDivider(if (wide) Modifier.width(COLUMN * row.size) else Modifier, color = scheme.outlineVariant)
            Row(Modifier.padding(vertical = 10.dp)) {
                row.forEachIndexed { column, cell ->
                    Text(
                        citedText(cell, scheme.primary, cite),
                        (if (wide) Modifier.width(COLUMN) else Modifier.weight(1f)).padding(end = 10.dp),
                        style = MaterialType.bodyMedium.copy(fontWeight = if (at == 0 || column == 0) FontWeight.SemiBold else FontWeight.Normal),
                        color = if (at == 0) scheme.onSurfaceVariant else scheme.onSurface,
                    )
                }
            }
        }
    }
}

private val COLUMN = 124.dp

@Composable
private fun Related(session: BrowseForMe, reading: Reading) {
    Group("Keep Exploring") {
        session.related.forEachIndexed { at, search ->
            if (at > 0) Line(48.dp)
            LinkRow({ reading.browseForMe(search, session.isPrivate, from = session) }) {
                Symbol(ArdiaSymbols.magnifyingglass, size = 20.dp, tint = MaterialTheme.colorScheme.primary)
                Text(search, Modifier.weight(1f), style = MaterialType.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                Go()
            }
        }
    }
}

@Composable
private fun Sources(session: BrowseForMe, reading: Reading) {
    val scheme = MaterialTheme.colorScheme
    val read = session.sources
    val others = session.links.filter { link -> read.none { it.url == link.url } }.take((MOST_SOURCES - read.size).coerceAtLeast(0))
    val rows = read.map { source -> Triple(source.id, source.url, source.title) } + others.map { Triple(null, it.url, it.title) }
    Group("From the Web") {
        for ((number, url, title) in rows) {
            LinkRow({ reading.openCited(session, url) }) {
                Box(Modifier.size(34.dp).clip(Corners.tile).background(scheme.surfaceContainerHigh), contentAlignment = Alignment.Center) { Favicon(null, url, 20.dp, isPrivate = session.isPrivate) }
                Column(Modifier.weight(1f)) {
                    Text(title.ifBlank { shownHost(url) }, style = MaterialType.rowTitle, color = scheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(shownHost(url), style = MaterialType.rowDetail, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (number != null) Text(number.toString(), style = MaterialType.labelMedium, color = scheme.primary)
            }
            Line(62.dp)
        }
        LinkRow({ reading.searchInstead(session) }) {
            Text("See All Web Results", Modifier.weight(1f), style = MaterialType.bodyLarge, color = scheme.primary)
            Go()
        }
    }
}

@Composable
private fun Group(title: String, rows: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, Modifier.padding(start = 4.dp).semantics { heading() }, style = MaterialType.headlineSmall, color = scheme.onSurface)
        Column(Modifier.fillMaxWidth().clip(Corners.card).background(scheme.settingsCard)) { rows() }
    }
}

@Composable
private fun LinkRow(onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
private fun Line(start: Dp) = HorizontalDivider(Modifier.padding(start = start), color = MaterialTheme.colorScheme.outlineVariant)

@Composable
private fun Go() = Symbol(ArdiaSymbols.chevronRight, size = 18.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Footnotes(session: BrowseForMe, reading: Reading) {
    val by = when (session.writer) {
        BrowseForMe.Writer.ChatGPT -> "Written by ${session.cloudName} from these pages. Check them for anything important."
        BrowseForMe.Writer.OnDevice -> "Written on this phone by ${reading.model.name}. Check the pages for anything important."
        else -> null
    }
    val stopped = if (session.stoppedEarly) "You stopped this answer early." else null
    Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOfNotNull(session.note.takeUnless { session.chatGPTFellBack }, by, stopped).distinct().forEach { Text(it, style = MaterialType.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (by != null && session.answer.isNotBlank()) ReportAnswer("Browse for Me", session.query, session.answer, if (session.writer == BrowseForMe.Writer.ChatGPT) session.cloudName else reading.model.name)
    }
}

@Composable
private fun SetUp(reading: Reading) {
    val builtIn = BuiltInAi.status.collectAsState().value.now
    val off = reading.ai?.state?.collectAsState()?.value?.on == false
    val text = if (off) "AI is turned off, so Ventus quotes the pages." else when (builtIn) {
        is BuiltInAi.State.Downloading -> "The free AI is still downloading to this phone. Search again when it’s done and it writes the answer for you."
        BuiltInAi.State.Absent, BuiltInAi.State.Removing, is BuiltInAi.State.Failed -> "Download the free AI, or connect ChatGPT, Claude, Gemini or another provider, and Ventus writes the answer for you."
        BuiltInAi.State.Ready -> "The free AI is on this phone. Search again and it writes the answer for you, or connect a provider for better ones."
        else -> "Connect ChatGPT, Claude, Gemini or another provider, and Ventus writes the answer for you."
    }
    Notice(text, if (off || builtIn is BuiltInAi.State.Downloading) "AI Settings" else "Set Up AI", reading.openAiSettings)
}

@Composable
private fun Notice(text: String, action: String, onAction: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(Corners.card).background(scheme.settingsCard).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialType.bodyLarge, color = scheme.onSurface)
        Button(onAction) { Text(action) }
    }
}

/** The shape of the page that is on its way, breathing slowly. */
@Composable
private fun Waiting() {
    val scheme = MaterialTheme.colorScheme
    val still = LocalReduceMotion.current
    val breath = rememberInfiniteTransition(label = "waiting").animateFloat(1f, if (still) 1f else 0.45f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "breath")

    @Composable
    fun Stroke(share: Float) = Box(Modifier.fillMaxWidth(share).height(14.dp).clip(Corners.pill).background(scheme.surfaceContainerHigh))
    Column(Modifier.fillMaxWidth().graphicsLayer { alpha = breath.value }, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { listOf(1f, 0.94f, 0.6f).forEach { Stroke(it) } }
        repeat(2) {
            Column(Modifier.fillMaxWidth().clip(Corners.card).background(scheme.settingsCard).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                listOf(0.42f, 0.9f, 0.82f, 0.68f).forEach { Stroke(it) }
            }
        }
    }
}

/** Close, the search itself and one more button that suits the moment, each its own piece of glass like the browser's bar. */
@Composable
private fun ResultsBar(session: BrowseForMe, reading: Reading) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    BarSurface {
        RoundPiece(ArdiaSymbols.xmark, "Close", reading::closeResearch)
        Row(
            Modifier.weight(1f).pressLift { 1.02f }.barPiece().clickable(onClickLabel = "Change the search") { reading.editSearch(session) }.fillMaxHeight().padding(horizontal = 16.dp)
                .semantics(mergeDescendants = true) { role = Role.Button },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            Symbol(ArdiaSymbols.magnifyingglass, size = 18.dp, tint = scheme.onSurfaceVariant)
            Text(session.query, style = MaterialType.bodyLarge, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        when {
            session.phase == BrowseForMe.Phase.Writing -> RoundPiece(ArdiaSymbols.stopFill, "Stop", session::stopEarly)
            session.isFinished && session.answer.isNotBlank() -> RoundPiece(ArdiaSymbols.squareAndArrowUp, "Share", { shareText(context, session.shareText(), session.title ?: session.query) })
        }
    }
}

@Composable
private fun RoundPiece(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.pressLift { 1.08f }.barPiece().size(Bar.height), contentAlignment = Alignment.Center) {
        BarIconButton(icon, label, onClick, tint = MaterialTheme.colorScheme.onSurface, size = 22.dp)
    }
}
