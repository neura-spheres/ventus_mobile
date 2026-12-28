package com.ardia.android.account

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ardia.android.browse.Browser
import com.ardia.android.chatgpt.ChatGPTAccount
import com.ardia.android.chatgpt.ChatGPTHttp
import com.ardia.android.theme.MaterialType
import com.ardia.android.ui.DeleteQuestion
import com.ardia.android.ui.DeleteQuestions
import com.ardia.android.ui.SettingsButtonRow
import com.ardia.android.ui.SettingsGroup
import com.ardia.android.ui.SettingsIconBadge
import com.ardia.android.ui.SettingsNavRow
import com.ardia.android.ui.SettingsToggleRow
import com.ardia.android.ui.Symbol
import com.ardia.android.ui.settingsCard
import com.ardia.android.ui.settingsMargins
import com.ardia.design.AppFont
import com.ardia.design.ArdiaSymbols
import com.ardia.design.BrandPalette
import com.ardia.design.Corners
import com.ardia.design.Radius
import com.ardia.design.Spacing
import java.text.DateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.Request

private object AccountWords {
    const val signInTitle = "Sign in to Ventus"
    const val createTitle = "Create your account"
    const val offer = "Sync your bookmarks, history, open tabs, passwords, and settings securely across every device."
    const val shortOffer = "Sync bookmarks, history, tabs, and passwords across your devices."
}

private val ventusGradient = Brush.linearGradient(BrandPalette.gradient)

private val googleMark: ImageVector = ImageVector.Builder(name = "google", defaultWidth = 20.dp, defaultHeight = 20.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
    listOf(
        0xFF4285F4 to "M22.56 12.25c0-.78-.07-1.53-.2-2.25H12v4.26h5.92c-.26 1.37-1.04 2.53-2.21 3.31v2.77h3.57c2.08-1.92 3.28-4.74 3.28-8.09z",
        0xFF34A853 to "M12 23c2.97 0 5.46-.98 7.28-2.66l-3.57-2.77c-.98.66-2.23 1.06-3.71 1.06-2.86 0-5.29-1.93-6.16-4.53H2.18v2.84C3.99 20.53 7.7 23 12 23z",
        0xFFFBBC05 to "M5.84 14.09c-.22-.66-.35-1.36-.35-2.09s.13-1.43.35-2.09V7.07H2.18C1.43 8.55 1 10.22 1 12s.43 3.45 1.18 4.93l3.66-2.84z",
        0xFFEA4335 to "M12 5.38c1.62 0 3.06.56 4.21 1.64l3.15-3.15C17.45 2.09 14.97 1 12 1 7.7 1 3.99 3.47 2.18 7.07l3.66 2.84c.87-2.6 3.3-4.53 6.16-4.53z",
    ).forEach { (color, path) -> addPath(addPathNodes(path), fill = SolidColor(Color(color))) }
}.build()

private var latestPhoto: Pair<String, Bitmap>? = null

private fun heldPhoto(url: String): Bitmap? = latestPhoto?.takeIf { it.first == url }?.second

private suspend fun loadPhoto(url: String): Bitmap? {
    if (!url.startsWith("https://")) return null
    heldPhoto(url)?.let { return it }
    return try {
        ChatGPTHttp.exchange(Request.Builder().url(url).build(), timeoutSeconds = 20) { reply ->
            val bytes = reply.takeIf { it.isSuccessful }?.peekBody(5L * 1024 * 1024)?.bytes() ?: return@exchange null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 256) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }?.also { latestPhoto = url to it }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        null
    }
}

@Composable
private fun Avatar(profile: VentusProfile?, side: Dp) {
    val scheme = MaterialTheme.colorScheme
    val photo by produceState(profile?.photoUrl?.let(::heldPhoto), profile?.photoUrl) { value = profile?.photoUrl?.let { loadPhoto(it) } }
    val shape = Modifier.size(side).clip(CircleShape)
    val shown = photo
    when {
        shown != null -> Image(shown.asImageBitmap(), contentDescription = null, modifier = shape, contentScale = ContentScale.Crop)
        profile == null -> Box(shape.background(scheme.primary.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) { Symbol(ArdiaSymbols.checkmarkIcloudFill, size = side * 0.5f, tint = scheme.primary) }
        else -> Box(shape.background(ventusGradient), contentAlignment = Alignment.Center) {
            Text(profile.name.take(1).uppercase().ifEmpty { "V" }, style = TextStyle(fontFamily = AppFont.family, fontSize = (side.value * 0.42f).sp, fontWeight = FontWeight.SemiBold), color = Color.White)
        }
    }
}

@Composable
internal fun AccountCard(browser: Browser, selected: Boolean, open: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val state by browser.account.state.collectAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .settingsMargins()
            .padding(top = 4.dp)
            .settingsCard()
            .background(if (selected) scheme.primary.copy(alpha = 0.10f) else Color.Transparent)
            .selectable(selected, role = Role.Button, onClick = open)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Avatar(state.profile.takeIf { state.signedIn }, 52.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(if (state.signedIn) state.profile.name else AccountWords.signInTitle, style = MaterialType.titleMedium, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (state.signedIn) state.profile.email else AccountWords.shortOffer, style = MaterialType.rowDetail, color = scheme.onSurfaceVariant)
            if (state.signedIn) Text(syncStatus(state), style = MaterialType.rowDetail, color = if (state.needsSignIn) scheme.error else scheme.primary)
        }
        Symbol(ArdiaSymbols.chevronRight, size = 14.dp, tint = scheme.onSurfaceVariant)
    }
}

private fun syncStatus(state: AccountState): String = when {
    state.needsSignIn -> VentusCloud.SIGN_IN_AGAIN
    (state.on - SyncKind.Passwords).isEmpty() && state.passwords.sync != PasswordSync.On -> "Sync is off"
    state.syncing -> "Syncing…"
    state.problem != null -> state.problem
    state.lastSyncedAt == 0L -> "Not synced yet"
    System.currentTimeMillis() - state.lastSyncedAt < DateUtils.MINUTE_IN_MILLIS -> "Synced just now"
    else -> "Synced ${DateUtils.getRelativeTimeSpanString(state.lastSyncedAt).toString().replaceFirstChar { it.lowercase() }}"
}

@Composable
internal fun AccountPane(browser: Browser, openPasswords: () -> Unit) {
    val state by browser.account.state.collectAsState()
    if (state.signedIn && !state.needsSignIn) AccountDetails(browser, state, openPasswords) else AccountForm(browser.account, state.profile.email)
}

@Composable
internal fun AccountForm(account: VentusAccount, startingEmail: String = "", done: () -> Unit = {}) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val activity = LocalActivity.current
    val focus = LocalFocusManager.current
    var creating by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf(startingEmail) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    fun attempt(finishes: Boolean = true, work: suspend () -> Unit) {
        if (busy) return
        focus.clearFocus()
        problem = null
        note = null
        busy = true
        scope.launch {
            try {
                work()
                if (finishes) done()
            } catch (error: CloudProblem) {
                problem = error.message
            } finally {
                busy = false
            }
        }
    }
    val submit = {
        if (email.isBlank()) problem = "Enter your email address."
        else if (password.isEmpty()) problem = "Enter your password."
        else if (creating && password.length < 6) problem = "Password should be at least 6 characters."
        else attempt { if (creating) account.signUp(email, password) else account.signIn(email, password) }
    }
    Column(Modifier.fillMaxWidth().settingsMargins().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (creating) AccountWords.createTitle else AccountWords.signInTitle, modifier = Modifier.semantics { heading() }, style = MaterialType.headlineSmall, color = scheme.onSurface)
            Text(AccountWords.offer, style = MaterialType.bodyMedium, color = scheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth().clip(Corners.tile).background(scheme.surfaceContainerHigh).padding(4.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(false to "Sign in", true to "Create account").forEach { (creates, title) ->
                val active = creating == creates
                Box(
                    Modifier.weight(1f).heightIn(min = 40.dp).clip(Corners.of(Radius.concentric(Radius.tile, Spacing.hairline))).background(if (active) scheme.primary else Color.Transparent).selectable(active, enabled = !busy, role = Role.Tab) {
                        creating = creates
                        problem = null
                        note = null
                    },
                    contentAlignment = Alignment.Center,
                ) { Text(title, style = MaterialType.labelLarge, color = if (active) scheme.onPrimary else scheme.onSurfaceVariant) }
            }
        }
        Field("Email", email, { email = it }, enabled = !busy, type = KeyboardType.Email, fills = if (creating) ContentType.NewUsername else ContentType.EmailAddress)
        Field("Password", password, { password = it }, enabled = !busy, type = KeyboardType.Password, fills = if (creating) ContentType.NewPassword else ContentType.Password, hint = if (creating) "At least 6 characters" else null, onDone = submit)
        (problem ?: note)?.let {
            Text(it, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialType.rowDetail, color = if (problem != null) scheme.error else scheme.onSurfaceVariant)
        }
        Button(onClick = submit, enabled = !busy, shape = Corners.tile, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = scheme.onSurfaceVariant, strokeWidth = 2.dp)
            else Text(if (creating) "Create Account" else "Sign In", style = MaterialType.titleSmall.copy(fontWeight = FontWeight.SemiBold))
        }
        if (activity != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HorizontalDivider(Modifier.weight(1f), color = scheme.outlineVariant)
                Text("or", style = MaterialType.bodySmall, color = scheme.onSurfaceVariant)
                HorizontalDivider(Modifier.weight(1f), color = scheme.outlineVariant)
            }
            OutlinedButton(onClick = { attempt { account.signInWithGoogle(activity) } }, enabled = !busy, shape = Corners.tile, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                Image(googleMark, contentDescription = null, modifier = Modifier.padding(end = 12.dp).size(20.dp))
                Text("Continue with Google", style = MaterialType.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = scheme.onSurface)
            }
        }
        if (creating && activity != null) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("By creating an account you agree to the terms and the privacy policy.", style = MaterialType.rowDetail, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
                Row {
                    listOf("Terms" to VentusSite.TERMS, "Privacy Policy" to VentusSite.PRIVACY).forEach { (title, page) ->
                        TextButton(onClick = { ChatGPTAccount.openBrowser(activity, page, "Open with") }) { Text(title) }
                    }
                }
            }
        }
        if (!creating) {
            TextButton(
                onClick = {
                    if (email.isBlank()) problem = "Enter your email address first."
                    else attempt(finishes = false) {
                        account.sendPasswordReset(email)
                        note = "Check your email for a link to reset your password."
                    }
                },
                enabled = !busy,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) { Text("Forgot password?") }
        }
    }
}

@Composable
internal fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    enabled: Boolean = true,
    type: KeyboardType = KeyboardType.Text,
    fills: ContentType? = null,
    hint: String? = null,
    lines: Int = 1,
    onDone: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val secret = type == KeyboardType.Password
    var revealed by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().then(if (fills != null) Modifier.semantics { contentType = fills } else Modifier),
        label = { Text(label) },
        supportingText = hint?.let { { Text(it) } },
        singleLine = lines == 1,
        minLines = lines,
        shape = Corners.tile,
        visualTransformation = if (secret && !revealed) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = if (secret) {
            { RevealButton(revealed) { revealed = !revealed } }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(
            capitalization = if (type == KeyboardType.Text) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
            autoCorrectEnabled = type == KeyboardType.Text,
            keyboardType = type,
            imeAction = if (onDone != null) ImeAction.Done else if (lines > 1) ImeAction.Default else ImeAction.Next,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
    )
}

private enum class ProfileField(val title: String, val lines: Int = 1, val limit: Int = 80) {
    FullName("Full name"),
    Username("Username", limit = 30),
    Birthdate("Birthdate"),
    Country("Country/Region"),
    Bio("Bio", lines = 3, limit = 300),
    ;

    fun of(profile: VentusProfile): String = when (this) {
        FullName -> profile.fullName
        Username -> profile.username
        Birthdate -> profile.birthdate
        Country -> profile.country
        Bio -> profile.bio
    }

    fun set(profile: VentusProfile, value: String): VentusProfile = when (this) {
        FullName -> profile.copy(fullName = value)
        Username -> profile.copy(username = value)
        Birthdate -> profile.copy(birthdate = value)
        Country -> profile.copy(country = value)
        Bio -> profile.copy(bio = value)
    }

    fun shown(profile: VentusProfile): String = of(profile).let { value ->
        when {
            value.isBlank() -> "Not set"
            this == Country -> Locale("", value).displayCountry.ifBlank { value }
            this == Birthdate -> runCatching { DateFormat.getDateInstance(DateFormat.LONG).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(Date.from(LocalDate.parse(value).atStartOfDay(ZoneOffset.UTC).toInstant())) }.getOrDefault(value)
            else -> value
        }
    }
}

private val syncRows = listOf(
    Triple(SyncKind.Tabs, "Open Tabs", "Save your open tabs so you can pick them up on another device") to ArdiaSymbols.squareFillOnSquareFill,
    Triple(SyncKind.Bookmarks, "Bookmarks", null) to ArdiaSymbols.starFill,
    Triple(SyncKind.History, "History", null) to ArdiaSymbols.clockArrowCirclepath,
    Triple(SyncKind.Settings, "Settings", "Light or dark, search engine, and search suggestions") to ArdiaSymbols.gearshapeFill,
)

@Composable
private fun AccountDetails(browser: Browser, state: AccountState, openPasswords: () -> Unit) {
    val account = browser.account
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var editing by rememberSaveable { mutableStateOf<ProfileField?>(null) }
    var changingPassword by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    fun run(done: String?, work: suspend () -> Unit) {
        working = true
        scope.launch {
            try {
                work()
                done?.let(browser::notice)
            } catch (error: CloudProblem) {
                browser.notice(error.message)
            } finally {
                working = false
            }
        }
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { photo -> if (photo != null) run("Photo updated") { account.changePhoto(photo) } }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Avatar(state.profile, 88.dp)
            if (working) CircularProgressIndicator(Modifier.size(96.dp), strokeWidth = 2.dp)
        }
        Text(state.profile.name, modifier = Modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialType.headlineSmall, color = scheme.onSurface, textAlign = TextAlign.Center)
        Text(state.profile.email, style = MaterialType.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (account.takesPhotos) {
            TextButton(onClick = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !working) { Text("Change Photo") }
        }
    }
    SettingsGroup(header = "Sync", footer = syncStatus(state)) {
        syncRows.forEach { (row, icon) ->
            val (kind, title, detail) = row
            item { SettingsToggleRow(title, kind in state.on, detail = detail, leading = { SettingsIconBadge(icon) }) { account.setSyncs(kind, it) } }
        }
        item { SettingsNavRow("Passwords", detail = "Locked with your own passphrase", value = state.passwords.sync.name, leading = { SettingsIconBadge(ArdiaSymbols.keyFill) }, onClick = openPasswords) }
        item { SettingsButtonRow("Sync Now", busy = state.syncing) { account.syncSoon() } }
    }
    SettingsGroup(header = "Profile") {
        ProfileField.entries.forEach { field ->
            item { SettingsNavRow(field.title, detail = field.shown(state.profile), enabled = !working) { editing = field } }
        }
    }
    SettingsGroup(header = "Account", footer = "Deleting your account removes it, and everything saved in it, for good.") {
        item { SettingsNavRow("Change Password") { changingPassword = true } }
        item {
            SettingsButtonRow("Sign Out", destructive = true, enabled = !working) {
                DeleteQuestions.ask(
                    DeleteQuestion("Sign out of Ventus?", "Your bookmarks, history, and tabs stay on this phone and stop syncing until you sign in again. Saved passwords leave this phone.", "Sign Out", everything = true) {
                        run("Signed out") {
                            if (account.signOut()) return@run
                            DeleteQuestions.ask(
                                DeleteQuestion("Sign out and lose passwords?", "Some passwords on this phone may not be in your account yet. Connect to the internet and try again, or sign out and delete them.", "Sign Out Anyway", everything = true) {
                                    run("Signed out") { account.signOut(losePasswords = true) }
                                },
                            )
                            throw CloudProblem("You’re still signed in")
                        }
                    },
                )
            }
        }
        item { SettingsButtonRow("Delete Account", destructive = true, enabled = !working) { deleting = true } }
    }
    if (deleting) {
        DeleteAccountDialog(account, close = { deleting = false }) {
            deleting = false
            browser.notice("Account deleted")
        }
    }
    val field = editing
    if (field != null) {
        ProfileEditor(field, field.of(state.profile), close = { editing = null }) { value ->
            editing = null
            run("Profile saved") { account.editProfile { field.set(it, value) } }
        }
    }
    if (changingPassword) {
        TextDialog("Change Password", "", secret = true, close = { changingPassword = false }) { value ->
            changingPassword = false
            run("Password changed") { account.changePassword(value) }
        }
    }
}

/** Asks for the password, or for Google once more, because the account service only deletes an account right after a sign-in. */
@Composable
private fun DeleteAccountDialog(account: VentusAccount, close: () -> Unit, done: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val activity = LocalActivity.current
    val email = account.state.collectAsState().value.profile.email
    // Kept in memory only, so a password is never written to saved state.
    var password by remember { mutableStateOf("") }
    var hasPassword by remember { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun attempt(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        problem = null
        scope.launch {
            try {
                work()
            } catch (error: CloudProblem) {
                problem = error.message
            } finally {
                busy = false
            }
        }
    }
    fun delete() = attempt {
        if (hasPassword == true) account.deleteAccount(password) else account.deleteAccountWithGoogle(activity ?: return@attempt)
        done()
    }
    LaunchedEffect(Unit) { attempt { hasPassword = account.hasPassword() } }
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        shape = Corners.panel,
        title = { Text("Delete your account?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "This deletes $email and everything saved in it: your profile, bookmarks, history, open tabs, settings, and passwords. Your other devices stop syncing. Nobody can undo this.",
                    style = MaterialType.bodyMedium, color = scheme.onSurfaceVariant,
                )
                Text("Bookmarks and history on this phone stay here. Saved passwords leave this phone too.", style = MaterialType.bodyMedium, color = scheme.onSurfaceVariant)
                when (hasPassword) {
                    true -> Field("Password", password, { password = it }, enabled = !busy, type = KeyboardType.Password, fills = ContentType.Password, onDone = { if (password.isNotEmpty()) delete() })
                    false -> Text("Sign in with Google once more to confirm. Your account is deleted right after.", style = MaterialType.bodyMedium, color = scheme.onSurface)
                    null -> Unit
                }
                problem?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialType.rowDetail, color = scheme.error) }
                if (busy) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).size(24.dp), strokeWidth = 2.dp)
            }
        },
        confirmButton = {
            if (hasPassword == null) {
                TextButton(enabled = !busy, onClick = { attempt { hasPassword = account.hasPassword() } }) { Text("Try Again") }
            } else {
                TextButton(enabled = !busy && (hasPassword == false || password.isNotEmpty()), onClick = ::delete) {
                    Text(if (hasPassword == true) "Delete Account" else "Continue with Google", color = if (busy || hasPassword == true && password.isEmpty()) Color.Unspecified else scheme.error)
                }
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = close) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileEditor(field: ProfileField, value: String, close: () -> Unit, save: (String) -> Unit) = when (field) {
    ProfileField.Birthdate -> {
        val today = System.currentTimeMillis()
        val dates = rememberDatePickerState(
            initialSelectedDateMillis = runCatching { LocalDate.parse(value).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= today
            },
        )
        DatePickerDialog(
            onDismissRequest = close,
            confirmButton = {
                TextButton(enabled = dates.selectedDateMillis != null, onClick = { dates.selectedDateMillis?.let { save(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()) } }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
        ) { DatePicker(dates) }
    }
    ProfileField.Country -> {
        val countries = remember { Locale.getISOCountries().map { it to Locale("", it).displayCountry }.sortedBy { it.second } }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(field.title) },
            text = {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    items(countries, key = { it.first }) { (code, name) ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(Corners.tile).selectable(code == value, role = Role.RadioButton) { save(code) }.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(name, Modifier.weight(1f), style = MaterialType.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                            if (code == value) Symbol(ArdiaSymbols.checkmark, size = 20.dp, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = close) { Text("Cancel") } },
        )
    }
    else -> TextDialog(field.title, value, lines = field.lines, limit = field.limit, close = close, save = save)
}

@Composable
private fun TextDialog(title: String, value: String, secret: Boolean = false, lines: Int = 1, limit: Int = 128, close: () -> Unit, save: (String) -> Unit) {
    // Kept in memory only, so a password is never written to saved state.
    var text by remember { mutableStateOf(value) }
    val ready = if (secret) text.length >= 6 else text.trim() != value
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            Field(
                if (secret) "New password" else title,
                text,
                { text = it.take(limit) },
                type = if (secret) KeyboardType.Password else KeyboardType.Text,
                fills = if (secret) ContentType.NewPassword else null,
                hint = if (secret) "At least 6 characters" else null,
                lines = lines,
                onDone = if (lines == 1) ({ if (ready) save(if (secret) text else text.trim()) }) else null,
            )
        },
        confirmButton = { TextButton(enabled = ready, onClick = { save(if (secret) text else text.trim()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}

@Composable
private fun RevealButton(revealed: Boolean, toggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = toggle).semantics { contentDescription = if (revealed) "Hide password" else "Show password" }, contentAlignment = Alignment.Center) {
        Symbol(ArdiaSymbols.eye, size = 20.dp, tint = if (revealed) scheme.primary else scheme.onSurfaceVariant)
    }
}
