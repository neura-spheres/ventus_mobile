package com.ardia.android.ui

import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.widthIn
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings as SystemSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.ardia.android.browse.Browser
import com.ardia.android.theme.LocalAppDark
import com.ardia.android.theme.MaterialType
import com.ardia.android.account.AccountForm
import com.ardia.design.AppFont
import com.ardia.design.ArdiaLogoMark
import com.ardia.design.ArdiaSymbols
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import com.ardia.mobile.SettingKey
import com.ardia.mobile.SettingValue
import kotlinx.coroutines.delay
import com.ardia.design.BrandPalette
import com.ardia.design.LocalProfileLook
import com.ardia.design.Corners
import com.ardia.design.Radius
import com.ardia.design.MenuLayout

private enum class OnboardingStep(val key: String) {
    Welcome("welcome"),
    Blocking("blocking"),
    DefaultBrowser("defaultBrowser"),
    Account("account"),
    AllSet("allSet");

    companion object {
        fun of(key: String?): OnboardingStep? = entries.firstOrNull { it.key == key }
    }
}

private object OnboardingLayout {
    val welcomeIcon = 104.dp
    val welcomeIconBottom = 24.dp
    val welcomeActionsTop = 24.dp
    val heroTile = 104.dp
    val heroGlyph = 50.dp
    val heroRadius = Radius.panel
    val sketchIcon = 60.dp
    val heroGap = 24.dp
    val illustrationInset = 16.dp
    val wordsTop = 20.dp
    val wordsInset = 32.dp
    val wordsGap = 12.dp
    val actionsTop = 24.dp
    val actionsInset = 24.dp
    val actionsBottom = 12.dp
    val actionsGap = 8.dp
    val minPage = 560.dp
    val minWidth = 320.dp
    val maxWidth = 640.dp
    val browserSheetRadius = MenuLayout.sheetRadius
    val browserSheetTop = 16.dp
    val browserSheetBottom = 12.dp
    val browserColumnGap = 24.dp
    val browserWordsGap = 8.dp
    val artInset = 32.dp
    val stepShift = 25.dp
}

private object OnboardingMotion {
    const val stepInMs = 200
    const val stepOutMs = 100
    const val reducedStepMs = 150
    const val closeMs = 150
    const val riseDelayMs = 50L
    const val riseMs = 360
    const val riseReducedMs = 300
    const val sheetStiffness = 305f
    const val reducedSheetInMs = 150
    const val reducedSheetOutMs = 100
    val easeOut = CubicBezierEasing(0f, 0f, 0.58f, 1f)
    const val scaleFrom = 0.7f
    val wordsRise = 16.dp
}

private object OnboardingWords {
    const val setDefault = "Set as Default Browser"
    const val openDefaultApps = "Open Default Apps"
}

private data class ListToggle(val checked: Boolean, val onChange: (Boolean) -> Unit)

private data class ListRow(val title: String, val toggle: ListToggle? = null)

private data class DefaultBrowserStatus(val isDefault: Boolean, val canAsk: Boolean)

@Composable
fun NativeOnboarding(browser: Browser, visible: Boolean) {
    AnimatedVisibility(visible = visible, enter = EnterTransition.None, exit = fadeOut(tween(OnboardingMotion.closeMs))) {
        OnboardingFlow(browser)
    }
}

private fun shownSteps(offersAccount: Boolean): List<OnboardingStep> =
    OnboardingStep.entries.filter { it != OnboardingStep.Account || offersAccount }

private fun restoredStep(raw: String?, offersAccount: Boolean): OnboardingStep {
    val step = OnboardingStep.of(raw) ?: OnboardingStep.Welcome
    return if (step == OnboardingStep.Account && !offersAccount) OnboardingStep.AllSet else step
}

private fun nextStep(step: OnboardingStep, steps: List<OnboardingStep>): OnboardingStep? =
    OnboardingStep.entries.drop(step.ordinal + 1).firstOrNull { it in steps }

private fun previousStep(step: OnboardingStep, steps: List<OnboardingStep>): OnboardingStep? {
    val at = steps.indexOf(step)
    return if (at <= 0) null else steps[at - 1]
}

@Composable
private fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        SystemSettings.Global.getFloat(context.contentResolver, SystemSettings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

@Composable
private fun OnboardingFlow(browser: Browser) {
    val store = browser.store
    val account by browser.account.state.collectAsState()
    val offersAccount = browser.account.available
    val reduced = rememberReducedMotion()
    val keyboard = LocalSoftwareKeyboardController.current
    val steps = shownSteps(offersAccount)
    var step by rememberSaveable { mutableStateOf(restoredStep(store.text(SettingKey.ONBOARDING_STEP), offersAccount)) }
    var forward by rememberSaveable { mutableStateOf(true) }
    var connecting by rememberSaveable { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    LaunchedEffect(step) {
        keyboard?.hide()
        if (!finished) store.setText(SettingKey.ONBOARDING_STEP, step.key)
    }
    val finish: () -> Unit = {
        finished = true
        connecting = false
        store.set(SettingKey.ONBOARDING_STEP, SettingValue.Unset)
        store.setFlag(SettingKey.FINISHED_ONBOARDING, true)
    }
    val advance: () -> Unit = {
        val next = nextStep(step, steps)
        if (next == null) finish() else {
            forward = true
            step = next
        }
    }
    BackHandler(enabled = !finished && !connecting) {
        val previous = previousStep(step, steps)
        if (previous == null) finish() else {
            forward = false
            step = previous
        }
    }
    val scheme = MaterialTheme.colorScheme
    val shift = with(LocalDensity.current) { OnboardingLayout.stepShift.roundToPx() }
    Box(
        Modifier
            .fillMaxSize()
            .background(scheme.surface)
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
    ) {
        ClassicDeckBackdrop(LocalProfileLook.current, LocalAppDark.current, null, Modifier.fillMaxSize())
        AnimatedContent(
            targetState = step,
            transitionSpec = { stepTransition(forward, reduced, shift) },
            label = "onboardingStep",
        ) { shown ->
            // Carries the panel under the navigation bar.
            if (shown == OnboardingStep.DefaultBrowser) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    Spacer(Modifier.widthIn(max = OnboardingLayout.maxWidth).fillMaxWidth().windowInsetsBottomHeight(WindowInsets.systemBars).background(scheme.surfaceContainerLow))
                }
            }
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
                when (shown) {
                    OnboardingStep.Welcome -> StepFrame { Welcome(reduced, advance) }
                    OnboardingStep.Blocking -> StepFrame { Blocking(browser, advance) }
                    OnboardingStep.DefaultBrowser -> StepFrame { DefaultBrowser(advance) }
                    OnboardingStep.Account -> StepFrame { AccountStep(account.signedIn, advance) { connecting = true } }
                    OnboardingStep.AllSet -> StepFrame { AllSet(browser, finish) }
                }
            }
        }
        if (offersAccount) {
            AccountSheet(browser, visible = connecting && step == OnboardingStep.Account, reduced = reduced, close = { connecting = false }) {
                connecting = false
                advance()
            }
        }
    }
}

private fun stepTransition(forward: Boolean, reduced: Boolean, shift: Int): ContentTransform {
    if (reduced) {
        return fadeIn(tween(OnboardingMotion.reducedStepMs, easing = OnboardingMotion.easeOut)) togetherWith
            fadeOut(tween(OnboardingMotion.reducedStepMs, easing = OnboardingMotion.easeOut))
    }
    val direction = if (forward) 1 else -1
    val enter = slideInHorizontally(tween(OnboardingMotion.stepInMs, easing = EmphasizedDecelerate)) { direction * shift } +
        fadeIn(tween(OnboardingMotion.stepInMs, easing = EmphasizedDecelerate))
    val exit = slideOutHorizontally(tween(OnboardingMotion.stepOutMs, easing = EmphasizedAccelerate)) { -direction * shift } +
        fadeOut(tween(OnboardingMotion.stepOutMs, easing = EmphasizedAccelerate))
    return enter togetherWith exit
}

@Composable
private fun StepFrame(content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val column = when {
            maxWidth <= OnboardingLayout.minWidth -> maxWidth
            else -> maxWidth.coerceIn(OnboardingLayout.minWidth, OnboardingLayout.maxWidth)
        }
        val height = if (maxHeight > OnboardingLayout.minPage) maxHeight else OnboardingLayout.minPage
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.width(column).heightIn(min = height), content = content)
        }
    }
}

@Composable
private fun AppIconImage(side: Dp, modifier: Modifier = Modifier) {
    ArdiaLogoMark(modifier.size(side))
}

@Composable
private fun Heading(text: AnnotatedString, style: TextStyle, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.fillMaxWidth().semantics { heading() },
        style = style.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun accented(before: String, accent: String, after: String): AnnotatedString {
    val ink = MaterialTheme.colorScheme.primary
    return buildAnnotatedString {
        append(before)
        withStyle(SpanStyle(color = ink)) { append(accent) }
        append(after)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PrimaryAction(title: String, onClick: () -> Unit) {
    val size = ButtonDefaults.MediumContainerHeight
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = size),
        contentPadding = ButtonDefaults.contentPaddingFor(size),
    ) {
        Text(title, style = ButtonDefaults.textStyleFor(size), textAlign = TextAlign.Center)
    }
}

@Composable
private fun SecondaryAction(title: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(title, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Actions(top: Dp = OnboardingLayout.actionsTop, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(start = OnboardingLayout.actionsInset, end = OnboardingLayout.actionsInset, top = top, bottom = OnboardingLayout.actionsBottom),
        verticalArrangement = Arrangement.spacedBy(OnboardingLayout.actionsGap),
        content = content,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OnboardingList(rows: List<ListRow>) {
    CardRows(
        rows.map { row ->
            {
                val toggle = row.toggle
                if (toggle != null) {
                    SettingsToggleRow(row.title, toggle.checked, onChange = toggle.onChange)
                } else {
                    Text(row.title, Modifier.fillMaxWidth().padding(horizontal = SettingsLayout.rowInset, vertical = 18.dp), style = MaterialType.rowTitle, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        },
    )
}

@Composable
private fun ColumnScope.Page(
    title: AnnotatedString,
    subtitle: String,
    hero: ImageVector? = null,
    illustration: @Composable () -> Unit,
    actions: @Composable ColumnScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Spacer(Modifier.weight(1f))
    Column(
        Modifier.fillMaxWidth().padding(horizontal = OnboardingLayout.illustrationInset),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (hero != null) HeroTile(hero)
        illustration()
    }
    Spacer(Modifier.weight(1f))
    Column(
        Modifier.fillMaxWidth().padding(start = OnboardingLayout.wordsInset, end = OnboardingLayout.wordsInset, top = OnboardingLayout.wordsTop),
        verticalArrangement = Arrangement.spacedBy(OnboardingLayout.wordsGap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Heading(title, MaterialType.headlineMedium)
        Crossfade(targetState = subtitle, animationSpec = tween(OnboardingMotion.closeMs), label = "onboardingSubtitle") { shown ->
            Text(shown, modifier = Modifier.fillMaxWidth(), style = MaterialType.bodyLarge, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
    Actions(content = actions)
}

@Composable
private fun HeroTile(symbol: ImageVector) {
    val primary = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .padding(bottom = OnboardingLayout.heroGap)
            .size(OnboardingLayout.heroTile)
            .clip(Corners.of(OnboardingLayout.heroRadius))
            .background(primary.copy(alpha = 0.12f))
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Symbol(symbol, size = OnboardingLayout.heroGlyph, tint = primary)
    }
}

@Composable
private fun ColumnScope.Welcome(reduced: Boolean, advance: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val appear = remember { Animatable(0f) }
    LaunchedEffect(appear) {
        if (reduced) {
            appear.animateTo(1f, tween(OnboardingMotion.riseReducedMs, easing = OnboardingMotion.easeOut))
        } else {
            delay(OnboardingMotion.riseDelayMs)
            appear.animateTo(1f, tween(OnboardingMotion.riseMs, easing = Emphasized))
        }
    }
    val rise = with(LocalDensity.current) { OnboardingMotion.wordsRise.toPx() }
    Spacer(Modifier.weight(1f))
    Box(
        Modifier
            .align(Alignment.CenterHorizontally)
            .padding(bottom = OnboardingLayout.welcomeIconBottom)
            .graphicsLayer {
                val shown = appear.value.coerceIn(0f, 1f)
                alpha = shown
                val scale = if (reduced) 1f else OnboardingMotion.scaleFrom + (1f - OnboardingMotion.scaleFrom) * appear.value
                scaleX = scale
                scaleY = scale
            },
    ) {
        AppIconImage(OnboardingLayout.welcomeIcon)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = OnboardingLayout.wordsInset)
            .graphicsLayer {
                alpha = appear.value.coerceIn(0f, 1f)
                translationY = if (reduced) 0f else (1f - appear.value) * rise
            },
        verticalArrangement = Arrangement.spacedBy(OnboardingLayout.wordsGap),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Heading(AnnotatedString("Meet your new favorite browser"), MaterialType.headlineMedium)
        Text("Fewer ads. Tidier tabs. Always in sync.", modifier = Modifier.fillMaxWidth(), style = MaterialType.bodyLarge, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
    Spacer(Modifier.weight(1f))
    Actions(top = OnboardingLayout.welcomeActionsTop, modifier = Modifier.graphicsLayer { alpha = appear.value.coerceIn(0f, 1f) }) {
        PrimaryAction("Get Started", advance)
    }
}

@Composable
private fun ColumnScope.Blocking(browser: Browser, advance: () -> Unit) {
    val values by browser.store.settingValues.collectAsState()
    fun on(key: SettingKey) = (values[key] as? SettingValue.Bool)?.v1 ?: true
    val rows = listOf(
        "Block Ads" to SettingKey.BLOCKING_ADS,
        "Block Trackers" to SettingKey.BLOCKING_TRACKERS,
        "Block Cookie Banners" to SettingKey.BLOCKING_COOKIE_BANNERS,
    ).map { (title, key) -> ListRow(title, ListToggle(on(key)) { browser.store.setFlag(key, it) }) }
    Page(
        title = accented("See fewer ", "ads", "."),
        subtitle = "And fewer trackers and cookie banners.",
        hero = ArdiaSymbols.handRaisedFill,
        illustration = { OnboardingList(rows) },
    ) {
        PrimaryAction("Continue", advance)
    }
}

private fun browserRoleManager(context: Context): RoleManager? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) context.getSystemService(RoleManager::class.java) else null

private fun defaultBrowserStatus(context: Context): DefaultBrowserStatus {
    val roles = browserRoleManager(context)
    if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_BROWSER)) {
        val held = roles.isRoleHeld(RoleManager.ROLE_BROWSER)
        return DefaultBrowserStatus(isDefault = held, canAsk = !held)
    }
    val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
    val handler = context.packageManager.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    return DefaultBrowserStatus(isDefault = handler == context.packageName, canAsk = false)
}

@Composable
private fun ColumnScope.DefaultBrowser(advance: () -> Unit) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    var status by remember { mutableStateOf(defaultBrowserStatus(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { status = defaultBrowserStatus(context) }
    val askRole = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        status = defaultBrowserStatus(context)
        if (status.isDefault) advance()
    }
    val action = when {
        status.isDefault -> null
        status.canAsk -> OnboardingWords.setDefault
        else -> OnboardingWords.openDefaultApps
    }
    val ask: () -> Unit = {
        val roles = browserRoleManager(context)
        if (status.canAsk && roles != null) {
            runCatching { askRole.launch(roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER)) }.onFailure { advance() }
        } else {
            runCatching { context.startActivity(Intent(SystemSettings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }.onFailure { advance() }
        }
    }
    Spacer(Modifier.weight(1f))
    Box(Modifier.fillMaxWidth().padding(horizontal = OnboardingLayout.artInset), contentAlignment = Alignment.Center) {
        LinkBubble()
    }
    Spacer(Modifier.weight(1f))
    Column(
        Modifier
            .fillMaxWidth()
            .clip(Corners.top(OnboardingLayout.browserSheetRadius))
            .background(scheme.surfaceContainerLow)
            .padding(top = OnboardingLayout.browserSheetTop, bottom = OnboardingLayout.browserSheetBottom),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = OnboardingLayout.actionsInset).padding(top = OnboardingLayout.illustrationInset),
            verticalArrangement = Arrangement.spacedBy(OnboardingLayout.browserColumnGap),
        ) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OnboardingLayout.browserWordsGap), horizontalAlignment = Alignment.CenterHorizontally) {
                Heading(
                    AnnotatedString(if (status.isDefault) "Ventus is your default browser" else "Make Ventus your default browser"),
                    TextStyle(fontFamily = AppFont.family, fontSize = 28.sp, lineHeight = 34.sp),
                )
                Text(
                    if (status.isDefault) "Links from other apps open in Ventus." else "Open links from other apps in Ventus.",
                    modifier = Modifier.fillMaxWidth(),
                    style = TextStyle(fontFamily = AppFont.family, fontSize = 17.sp, lineHeight = 22.sp),
                    color = scheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            if (action != null) {
                val second = if (status.canAsk) "Select Ventus" else "Choose Browser app"
                OnboardingList(listOf(ListRow("1. Tap “$action”"), ListRow("2. $second")))
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OnboardingLayout.actionsGap)) {
                if (action != null) {
                    PrimaryAction(action, ask)
                    SecondaryAction("Maybe Later", advance)
                } else {
                    PrimaryAction("Continue", advance)
                }
            }
        }
    }
}

@Composable
private fun LinkBubble() {
    val scheme = MaterialTheme.colorScheme
    val cardShape = Corners.field
    Row(
        Modifier.clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Column(
            Modifier
                .width(210.dp)
                .dropShadow(cardShape, Shadow(radius = 16.dp, color = Color.Black.copy(alpha = 0.10f), offset = DpOffset(0.dp, 4.dp)))
                .clip(cardShape)
                .background(scheme.surfaceContainer),
        ) {
            Box(Modifier.fillMaxWidth().height(64.dp).background(Brush.verticalGradient(BrandPalette.gradient)))
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "The best tapas in Lisbon",
                    style = TextStyle(fontFamily = AppFont.family, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text("timeout.com", style = TextStyle(fontFamily = AppFont.family, fontSize = 12.sp, lineHeight = 16.sp), color = scheme.onSurfaceVariant)
            }
        }
        Box(Modifier.padding(bottom = 26.dp)) {
            Symbol(ArdiaSymbols.arrowRight, size = 22.dp, tint = scheme.primary)
        }
        Box(
            Modifier
                .padding(bottom = 8.dp),
        ) {
            AppIconImage(OnboardingLayout.sketchIcon)
        }
    }
}

@Composable
private fun ColumnScope.AccountStep(signedIn: Boolean, advance: () -> Unit, signIn: () -> Unit) {
    Page(
        title = accented("Every tab, ", "anywhere", "."),
        subtitle = if (signedIn) "You’re signed in. Everything is up to date on all your devices." else "Sign in to bring your bookmarks, history, open tabs, and settings with you.",
        hero = ArdiaSymbols.checkmarkIcloudFill,
        illustration = { OnboardingList(listOf("Bookmarks and history", "Open tabs from your other devices", "Your search engine and look").map { ListRow(it) }) },
    ) {
        if (signedIn) {
            PrimaryAction("Continue", advance)
        } else {
            PrimaryAction("Sign In or Create Account", signIn)
            SecondaryAction("Not Now", advance)
        }
    }
}

@Composable
private fun AccountSheet(browser: Browser, visible: Boolean, reduced: Boolean, close: () -> Unit, done: () -> Unit) {
    BackHandler(enabled = visible) { close() }
    val rise = spring<IntOffset>(dampingRatio = 1f, stiffness = OnboardingMotion.sheetStiffness)
    val fade = spring<Float>(dampingRatio = 1f, stiffness = OnboardingMotion.sheetStiffness)
    AnimatedVisibility(
        visible = visible,
        enter = if (reduced) fadeIn(tween(OnboardingMotion.reducedSheetInMs)) else slideInVertically(rise) { it } + fadeIn(fade),
        exit = if (reduced) fadeOut(tween(OnboardingMotion.reducedSheetOutMs)) else slideOutVertically(rise) { it } + fadeOut(fade),
    ) {
        val scheme = MaterialTheme.colorScheme
        Box(
            Modifier
                .fillMaxSize()
                .background(BrandPalette.scrim)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = close),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(top = 10.dp)
                    .clip(Corners.top(Radius.panel))
                    .background(scheme.surface)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            ) {
                Row(Modifier.fillMaxWidth().height(Bar.topAppBar).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    BarIconButton(ArdiaSymbols.xmark, "Close", close, tint = scheme.onSurface)
                }
                Column(Modifier.fillMaxWidth().weight(1f).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                    AccountForm(browser.account, done = done)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.AllSet(browser: Browser, finish: () -> Unit) {
    val values by browser.store.settingValues.collectAsState()
    val interval = (values[SettingKey.AUTO_ARCHIVE_INTERVAL] as? SettingValue.Text)?.v1 ?: "never"
    val tips = listOf("Tap + to search.", "Flick a tab up to close it.", "Swipe a page to go back.", archiveTip(interval))
    Page(
        title = AnnotatedString("You’re all set!"),
        subtitle = "Happy browsing.",
        illustration = { OnboardingList(tips.map { ListRow(it) }) },
    ) {
        PrimaryAction("Start Browsing", finish)
    }
}

private fun archiveTip(interval: String): String {
    val title = when (interval) {
        "oneHour" -> "after 1 hour"
        "fourHours" -> "after 4 hours"
        "twelveHours" -> "after 12 hours"
        "day" -> "after 1 day"
        "threeDays" -> "after 3 days"
        "week" -> "after 7 days"
        else -> null
    }
    return if (title == null) "Old tabs stay open until you close them." else "Old tabs archive $title."
}
