package com.ardia.android.account

import android.app.Activity
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.ardia.android.browse.Browser
import com.ardia.android.theme.MaterialType
import com.ardia.android.ui.DeleteQuestion
import com.ardia.android.ui.DeleteQuestions
import com.ardia.android.ui.SettingsButtonRow
import com.ardia.android.ui.SettingsGroup
import com.ardia.android.ui.SettingsNavRow
import com.ardia.android.ui.SettingsToggleRow
import com.ardia.android.ui.copySecret
import com.ardia.android.ui.settingsMargins
import com.ardia.logins.LoginOrigin
import com.ardia.logins.LoginStore
import com.ardia.logins.NativeLogins
import com.ardia.logins.PasswordsState
import com.ardia.logins.Readiness
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

private object PasswordWords {
    const val locked = "Your passwords are locked with your passphrase before they leave your device, so nobody else can read them, not even Ventus."
    const val choose = "Choose a passphrase with at least 12 characters, different from your account password. You type it once on each device. It can’t be recovered if you forget it."
    const val startOver = "This removes the passwords in your account that are locked with the old passphrase. Passwords saved on your computer are added again when you enter the new passphrase there."
    const val needsScreenLock = "Set a screen lock on this phone to fill passwords."
    const val lockUnavailable = "Your fingerprint and screen lock can’t be checked right now. Try again later."
    const val needsUpdate = "To fill in passwords on websites, update Android System WebView in the Play Store. You can copy them from here until then."
    const val notSaved = "Ventus couldn’t save this setting. Please try again."
}

/** More rows than this and the page asks to search instead. */
private const val MOST_ROWS = 100

/** Null when it is fine. */
internal fun fillProblem(state: PasswordsState): String? = when {
    state.saveFailed || state.offNotSaved -> PasswordWords.notSaved
    state.needsScreenLock -> PasswordWords.needsScreenLock
    state.lockUnavailable -> PasswordWords.lockUnavailable
    else -> null
}

private fun siteName(site: String) = LoginOrigin.shown(site.substringAfter("://").removePrefix("www."))

private enum class PassphraseUse(val title: String, val note: String, val action: String, val new: Boolean) {
    SetUp("Set Up Password Sync", PasswordWords.choose, "Turn On", new = true),
    Unlock("Enter Passphrase", "Type the passphrase you chose when you turned on password sync.", "Unlock", new = false),
    StartOver("Start Over", PasswordWords.startOver + " " + PasswordWords.choose, "Start Over", new = true),
}

@Composable
internal fun PasswordsPane(browser: Browser, openAccount: () -> Unit) {
    val account = browser.account
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val state by account.state.collectAsState()
    var fill by remember { mutableStateOf<PasswordsState?>(null) }
    var using by rememberSaveable { mutableStateOf<PassphraseUse?>(null) }
    var working by remember { mutableStateOf(false) }
    fun ask(change: () -> PasswordsState) {
        scope.launch { fill = withContext(Dispatchers.IO) { change() } }
    }
    fun run(done: String, work: suspend () -> Unit) {
        working = true
        scope.launch {
            try {
                work()
                browser.notice(done)
            } catch (problem: CloudProblem) {
                browser.notice(problem.message)
            } finally {
                working = false
            }
        }
    }
    val changes by NativeLogins.changes.collectAsState()
    LaunchedEffect(changes, state.passwords.sync) { ask { NativeLogins.state(app) } }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { ask { NativeLogins.state(app) } }
    when {
        !state.signedIn || state.needsSignIn -> SettingsGroup(footer = "Sign in to use your saved passwords on all your devices. " + PasswordWords.locked) {
            item { SettingsNavRow("Sign In", onClick = openAccount) }
        }
        state.passwords.sync == PasswordSync.Off -> SettingsGroup(footer = PasswordWords.locked) {
            item { SettingsButtonRow("Set Up Password Sync") { using = PassphraseUse.SetUp } }
        }
        state.passwords.sync == PasswordSync.Locked -> SettingsGroup(header = "Locked", footer = "Enter your passphrase to use your passwords on this phone. " + PasswordWords.locked) {
            item { SettingsButtonRow("Enter Passphrase") { using = PassphraseUse.Unlock } }
            item { SettingsButtonRow("Forgot It? Start Over", destructive = true) { using = PassphraseUse.StartOver } }
        }
        else -> {
            fill?.let { if (it.supported) FillRows(it, ::ask) else PaneNote(PasswordWords.needsUpdate) }
            SavedLogins(browser, state.passwords.logins)
            SettingsGroup(header = "Sync", footer = PasswordWords.locked + " Change the passphrase in Ventus on your computer.") {
                item {
                    SettingsButtonRow("Turn Off on This Phone", enabled = !working) {
                        DeleteQuestions.ask(
                            DeleteQuestion("Turn off passwords here?", "Your passwords leave this phone. They stay in your account and on your other devices.", "Turn Off", everything = true) {
                                run("Passwords turned off") { account.leavePasswords() }
                            },
                        )
                    }
                }
                item {
                    SettingsButtonRow("Remove from Your Account", destructive = true, enabled = !working) {
                        DeleteQuestions.ask(
                            DeleteQuestion("Remove passwords from your account?", "They are deleted from your account and from your phones. Only Ventus on your computers keeps the passwords saved there.", "Remove", everything = true) {
                                run("Passwords removed") { account.removePasswords() }
                            },
                        )
                    }
                }
            }
        }
    }
    val kept = state.passwords.kept
    if (state.signedIn && kept > 0) {
        SettingsGroup(header = "Kept on This Phone", footer = "They were here before password sync changed, and they stay locked. They come back when password sync is on again.") {
            item {
                SettingsButtonRow(if (kept == 1) "Delete 1 Password" else "Delete $kept Passwords", destructive = true, enabled = !working) {
                    DeleteQuestions.ask(
                        DeleteQuestion("Delete the passwords kept here?", "They leave this phone. Any that are not in your account or on another device are gone for good.", "Delete", everything = true) {
                            run("Passwords deleted") { account.deleteKeptPasswords() }
                        },
                    )
                }
            }
        }
    }
    using?.let { use ->
        PassphraseDialog(use, close = { using = null }) { passphrase ->
            if (use == PassphraseUse.Unlock) account.unlockPasswords(passphrase) else account.setUpPasswords(passphrase, replace = use == PassphraseUse.StartOver)
            using = null
            browser.notice("Password sync is on")
            ask { NativeLogins.setEnabled(app, true) }
        }
    }
}

@Composable
private fun FillRows(state: PasswordsState, ask: (() -> PasswordsState) -> Unit) {
    val app = LocalContext.current.applicationContext
    val skipped = when (state.neverSaved) {
        0 -> ""
        1 -> " 1 site is never offered."
        else -> " ${state.neverSaved} sites are never offered."
    }
    SettingsGroup(footer = "Filling in a password asks for your fingerprint, face, or screen lock.$skipped") {
        item { SettingsToggleRow("Fill In Passwords", state.providerEnabled, detail = fillProblem(state)) { on -> ask { NativeLogins.setEnabled(app, on) } } }
        if (state.providerEnabled) item { SettingsToggleRow("Offer to Save Passwords", state.offersToSave, detail = "Never in private tabs") { on -> ask { NativeLogins.setOffersToSave(app, on) } } }
        if (state.neverSaved > 0) {
            item {
                SettingsButtonRow("Clear Never-Saved Sites") {
                    DeleteQuestions.ask(DeleteQuestion("Clear Never-Saved Sites?", "Ventus offers to save passwords on them again.", "Clear", everything = true) { ask { NativeLogins.clearNeverSaved(app) } })
                }
            }
        }
    }
}

@Composable
private fun PaneNote(text: String) {
    Text(text, Modifier.fillMaxWidth().settingsMargins().padding(top = 24.dp, start = 4.dp, end = 4.dp), style = MaterialType.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SavedLogins(browser: Browser, logins: List<LoginName>) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<LoginName?>(null) }
    val found = remember(logins, query) { logins.filter { it.site.contains(query.trim(), ignoreCase = true) || it.user.contains(query.trim(), ignoreCase = true) } }
    if (logins.size > 10) {
        Column(Modifier.fillMaxWidth().settingsMargins().padding(top = 24.dp)) { Field("Search passwords", query, { query = it }, onDone = {}) }
    }
    val footer = when {
        logins.isEmpty() -> "No saved passwords yet. Sign in on a site and Ventus offers to save its password."
        found.isEmpty() -> "No passwords found."
        found.size > MOST_ROWS -> "Showing $MOST_ROWS of ${found.size}. Search to find the others."
        else -> null
    }
    if (found.isEmpty()) {
        PaneNote(footer.orEmpty())
    } else {
        SettingsGroup(header = "Saved Passwords", footer = footer) {
            found.take(MOST_ROWS).forEach { login ->
                item { SettingsNavRow(siteName(login.site), detail = LoginOrigin.shown(login.user).ifEmpty { null }) { open = login } }
            }
        }
    }
    open?.let { login ->
        AlertDialog(
            onDismissRequest = { open = null },
            title = { Text(siteName(login.site)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (login.user.isNotEmpty()) {
                        Text(LoginOrigin.shown(login.user), Modifier.padding(bottom = 8.dp), style = MaterialType.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                        TextButton(contentPadding = PaddingValues(0.dp), onClick = {
                            copySecret(context, login.user)
                            browser.notice("Username copied")
                            open = null
                        }) { Text("Copy Username") }
                    }
                    TextButton(contentPadding = PaddingValues(0.dp), onClick = {
                        open = null
                        scope.launch {
                            if (LoginStore.lock(context) == Readiness.NOT_READY) return@launch browser.notice("Set a screen lock on this phone to copy passwords.")
                            if (activity == null || !confirmed(activity, siteName(login.site))) return@launch
                            browser.account.password(login)?.let {
                                copySecret(context, it)
                                browser.notice("Password copied")
                            }
                        }
                    }) { Text("Copy Password") }
                    TextButton(modifier = Modifier.defaultMinSize(minWidth = 1.dp), contentPadding = PaddingValues(0.dp), onClick = {
                        open = null
                        DeleteQuestions.ask(
                            DeleteQuestion("Delete this password?", "The password for ${siteName(login.site)} is deleted on all your devices.") {
                                scope.launch { browser.account.deletePassword(login) }
                            },
                        )
                    }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(onClick = { open = null }) { Text("Done") } },
        )
    }
}

/** Asks for the fingerprint, face or screen lock. */
private suspend fun confirmed(activity: Activity, site: String): Boolean = suspendCancellableCoroutine { done ->
    val cancel = CancellationSignal()
    done.invokeOnCancellation { cancel.cancel() }
    fun answer(yes: Boolean) {
        if (done.isActive) done.resume(yes)
    }
    val prompt = BiometricPrompt.Builder(activity).setTitle("Copy password").setSubtitle(site).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION")
            setDeviceCredentialAllowed(true)
        }
    }
    try {
        prompt.build().authenticate(cancel, activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = answer(true)

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) = answer(false)
        })
    } catch (error: RuntimeException) {
        answer(false)
    }
}

@Composable
private fun PassphraseDialog(use: PassphraseUse, close: () -> Unit, submit: suspend (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    // Kept in memory only, so it is never written to saved state.
    var passphrase by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var suggested by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val send = {
        problem = when {
            passphrase.isBlank() -> "Enter your passphrase."
            use.new && !longEnough(passphrase) -> "Use at least 12 characters."
            use.new && passphrase != again -> "The passphrases don’t match."
            else -> null
        }
        if (problem == null && !busy) {
            busy = true
            scope.launch {
                try {
                    submit(passphrase)
                } catch (refused: CloudProblem) {
                    problem = refused.message
                } finally {
                    busy = false
                }
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = { Text(use.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(use.note, style = MaterialType.bodyMedium)
                Field("Passphrase", passphrase, { passphrase = it }, enabled = !busy, type = KeyboardType.Password, onDone = if (use.new) null else ({ send() }))
                if (use.new) {
                    Field("Repeat passphrase", again, { again = it }, enabled = !busy, type = KeyboardType.Password, onDone = { send() })
                    suggested?.takeIf { it == passphrase }?.let {
                        SelectionContainer { Text(it, style = MaterialType.titleMedium, color = scheme.onSurface) }
                        Text("Write this passphrase down and keep it safe.", style = MaterialType.bodySmall)
                    }
                    TextButton(enabled = !busy, onClick = {
                        suggested = suggestPassphrase().also {
                            passphrase = it
                            again = it
                        }
                    }) { Text("Suggest One") }
                }
                problem?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialType.bodySmall, color = scheme.error) }
            }
        },
        confirmButton = {
            if (busy) CircularProgressIndicator(Modifier.padding(horizontal = 24.dp), strokeWidth = 2.dp)
            else TextButton(onClick = send) { Text(use.action) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = close) { Text("Cancel") } },
    )
}
