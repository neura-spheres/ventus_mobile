package com.ardia.android.account

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.ardia.android.chatgpt.ChatGPTAccount
import com.ardia.android.chatgpt.ChatGPTSecrets
import com.ardia.android.core.CoreStore
import com.ardia.android.sync.DurableFile
import com.ardia.mobile.Bookmark
import com.ardia.mobile.BookmarkKind
import com.ardia.mobile.CoreException
import com.ardia.mobile.SettingKey
import com.ardia.mobile.Transition
import com.ardia.mobile.VisitCursor
import com.ardia.mobile.VisitInput
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject

/** Passwords have no switch: without their passphrase there is nothing to read. */
enum class SyncKind { Bookmarks, History, Settings, Passwords, Tabs }

data class AccountState(
    val signedIn: Boolean = false,
    val profile: VentusProfile = VentusProfile(),
    val on: Set<SyncKind> = SyncKind.entries.toSet(),
    val syncing: Boolean = false,
    val lastSyncedAt: Long = 0,
    val problem: String? = null,
    val needsSignIn: Boolean = false,
    val devices: List<DeviceTabs> = emptyList(),
    val passwords: SavedPasswords = SavedPasswords(),
)

internal fun AccountState.syncsHistory(clearOnExit: Boolean) =
    signedIn && SyncKind.History in on && !clearOnExit

/** The Ventus account on this phone, and everything it keeps in step with the person's other devices. */
@OptIn(FlowPreview::class)
class VentusAccount internal constructor(
    private val context: Context,
    private val store: CoreStore,
    private val scope: CoroutineScope,
    private val keys: CloudKeys = CloudKeys.built,
    private val cloud: VentusCloud = VentusCloud.built(keys),
    private val live: VentusLive = VentusLive.built(keys.project),
) {
    val available: Boolean = keys.ready
    val takesPhotos: Boolean = keys.takesPhotos

    private val states = MutableStateFlow(AccountState())
    private val labels = MutableStateFlow<Map<String, String>>(emptyMap())
    val historyLabels = labels.asStateFlow()

    private suspend fun rememberLabels(incoming: Map<String, String>, live: Boolean = false) {
        val previous = labels.value
        val next = joinLabels(previous, incoming, live)
        if (next != previous) {
            editNotes { it.put("historyLabels", JSONObject(next)) }
            labels.value = next
        }
    }

    val state: StateFlow<AccountState> = states.asStateFlow()

    private val folder by lazy { File(context.noBackupFilesDir, "ventus-account") }
    private val secrets = ChatGPTSecrets("Ventus Account Key") { folder }

    private val passwords: AccountPasswords by lazy {
        AccountPasswords(context, store, secrets, { folder }) {
            showPasswords()
            touch(SyncKind.Passwords)
        }
    }

    private val sessions = Mutex()
    private val syncs = Mutex()
    private val notes = Mutex()

    @Volatile private var session: CloudSession? = null
    private var saved: JSONObject? = null
    private var book: BookmarkBook? = null
    private val waiting = MutableStateFlow<Set<SyncKind>>(emptySet())
    private val touches = MutableStateFlow(0L)

    /** The account's records as last heard or saved, so an upload needs no download first. */
    private val known = ConcurrentHashMap<String, CloudDocument>()
    private val front = MutableStateFlow(false)
    private val tabSaves = ArrayDeque<Long>()
    private var resume: Pair<String, ByteString>? = null
    private var retryIn = RETRY_MS
    private var later: Job? = null
    private var again: Job? = null

    @Volatile private var hearing = false
    @Volatile private var caughtUp = false

    fun start() {
        scope.launch(Dispatchers.IO) {
            readNotes().optJSONObject("historyLabels")?.let { saved ->
                labels.value = saved.keys().asSequence().take(256).associateWith { saved.optString(it) }
            }
            if (available) restore()
            watch()
        }
        if (!available) return
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                front.value = true
            }

            override fun onStop(owner: LifecycleOwner) {
                front.value = false
                scope.launch(Dispatchers.IO) { sync(waiting.value, leaving = true) }
            }
        })
        scope.launch(Dispatchers.IO) {
            val account = states.map { (it.signedIn && !it.needsSignIn) to it.on }.distinctUntilChanged()
            combine(front.debounce { if (it) 0 else LINGER_MS }, account) { inFront, (signedIn, on) -> if (inFront && signedIn) on else emptySet() }
                .distinctUntilChanged()
                .collectLatest { on -> if (on.isNotEmpty()) hear(on) }
        }
    }

    // Live updates

    /** Listens for as long as Ventus is in front. */
    private suspend fun hear(on: Set<SyncKind>) {
        // New visits travel with the tabs.
        val names = SyncKind.entries.filter { it in on || it == SyncKind.Passwords || it == SyncKind.Tabs && SyncKind.History in on }.map { it.name.lowercase() }
        var wait = 0L
        while (true) {
            delay(wait)
            val opened = SystemClock.elapsedRealtime()
            var refused = false
            try {
                val session = freshSession()
                val place = "${session.uid} $names"
                live.listen(session, names, resume?.takeIf { it.first == place }?.second, object : VentusLive.Listener {
                    override suspend fun onRecord(name: String, record: CloudDocument) {
                        if (learn(name, record) && caughtUp) kindOf(name)?.let { kind -> scope.launch(Dispatchers.IO) { sync(setOf(kind), upload = false) } }
                    }

                    override suspend fun onUpToDate() {
                        hearing = true
                        val first = !caughtUp
                        caughtUp = true
                        syncSoon(if (first) SyncKind.entries.toSet() else waiting.value)
                    }

                    override fun onProgress(resume: ByteString) {
                        this@VentusAccount.resume = place to resume
                    }
                })
            } catch (ended: VentusLive.Ended) {
                refused = ended.refused
                Log.d(TAG, "live updates paused", ended)
            } catch (problem: CloudProblem) {
                if (problem.signInAgain) states.update { it.copy(needsSignIn = true) }
            } finally {
                hearing = false
            }
            val firstFailure = wait == 0L
            if (SystemClock.elapsedRealtime() - opened > HEALTHY_MS) {
                wait = 1_000
                continue
            }
            resume = null
            wait = if (refused) LONGEST_WAIT_MS else (wait * 2).coerceIn(1_000, LONGEST_WAIT_MS)
            // Some networks do not let live updates through. Look now and then instead.
            if (firstFailure || wait == LONGEST_WAIT_MS) syncSoon()
        }
    }

    /** False when it is no news, such as this phone's own upload. */
    private fun learn(name: String, record: CloudDocument): Boolean = synchronized(known) {
        val before = known[name]
        if (before?.version != null && record.version != null && before.version >= record.version) return false
        known[name] = record
        true
    }

    private fun kindOf(name: String) = SyncKind.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }

    private fun forgetAccount() {
        known.clear()
        caughtUp = false
        resume = null
        tabSaves.clear()
    }

    // Signing in and out

    suspend fun signIn(email: String, password: String) = enter(cloud.signIn(email.trim(), password))

    suspend fun signUp(email: String, password: String) = enter(cloud.signUp(email.trim(), password))

    suspend fun sendPasswordReset(email: String) = cloud.sendPasswordReset(email.trim())

    suspend fun signInWithGoogle(activity: Activity) {
        val google = askGoogle(activity)
        enter(google.session, google.name, google.photoUrl)
    }

    private suspend fun askGoogle(activity: Activity): GoogleAccount {
        val google = withContext(Dispatchers.IO) { GoogleSignIn(keys) }.use { page ->
            val back = ChatGPTAccount.BrowserReturn(activity)
            try {
                if (!ChatGPTAccount.openBrowser(activity, page.url, "Sign in with")) throw CloudProblem("Install a browser such as Chrome to continue with Google.")
                withTimeoutOrNull(GOOGLE_WAIT_MS) {
                    select {
                        page.answer.onAwait { it }
                        back.cameBackEmpty.onAwait { null }
                    }
                } ?: if (page.answer.isCompleted) page.answer.await() else null
            } finally {
                back.stop()
            }
        } ?: throw CloudProblem("Sign-in was canceled.")
        runCatching { activity.startActivity(Intent(activity, activity.javaClass).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
        return google
    }

    private suspend fun enter(next: CloudSession, name: String = "", photoUrl: String = "") = withContext(Dispatchers.IO) {
        val profile = completedProfile(next, name, photoUrl)
        syncs.withLock {
            val before = readNotes().optString("account")
            if (before != next.uid) {
                val here = if (before.isEmpty()) emptyList() else visitsHere(until = 0) { false }
                editBook { it.copy(deleted = emptyMap(), barAt = 0) }
                editNotes(orFail = true) { it.changeAccount(next.uid, here, System.currentTimeMillis()) }
                labels.value = emptyMap()
            }
            forgetAccount()
            passwords.load(next.uid)
            session = next
            if (!saveSession(next, profile)) throw CloudProblem("Ventus couldn’t keep you signed in on this phone. Please try again.")
            states.update { it.copy(signedIn = true, profile = profile, problem = null, needsSignIn = false, devices = emptyList()) }
            showPasswords()
        }
    }

    private suspend fun completedProfile(session: CloudSession, name: String, photoUrl: String): VentusProfile {
        val now = System.currentTimeMillis()
        val country = Locale.getDefault().country
        val old = try {
            cloud.profile(session)
        } catch (error: CloudProblem) {
            return VentusProfile(email = session.email, fullName = name, photoUrl = photoUrl)
        }
        val profile = (old ?: VentusProfile()).let {
            val email = it.email.ifEmpty { session.email }
            val fullName = it.fullName.ifEmpty { name }
            it.copy(email = email, fullName = fullName, username = it.username.ifEmpty { VentusCloud.usernameFor(email, fullName, now) }, photoUrl = it.photoUrl.ifEmpty { photoUrl }, country = it.country.ifEmpty { country })
        }
        if (profile != old) runCatching { cloud.saveProfile(session, profile) }
        return profile
    }

    /** False, and still signed in, when that would delete passwords that may be nowhere else. */
    suspend fun signOut(losePasswords: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        syncs.withLock {
            val saved = withTimeoutOrNull(SIGN_OUT_WAIT_MS) { runCatching { syncPasswords() }.isSuccess } == true && !passwords.waits
            if (!saved && !losePasswords && passwords.holds) return@withContext false
            // The list of open tabs belongs to this phone, so it leaves with it. The visits listed there move to the history.
            withTimeoutOrNull(SIGN_OUT_WAIT_MS) {
                runCatching {
                    if (SyncKind.History in states.value.on) syncHistory(everything = true)
                    exchange("tabs") { before -> deviceId().let { id -> if (TabsBook.parse(before.data).any { it.id == id }) TabsBook.with(before.data, id, null, System.currentTimeMillis()) else null } }
                }
            }
            leave()
            true
        }
    }

    private suspend fun leave() {
        forgetAccount()
        passwords.leave()
        secrets.delete(SESSION)
        session = null
        editNotes { note -> listOf("devices", "synced").forEach(note::remove) }
        states.update { AccountState(on = it.on) }
    }

    // Deleting the account

    suspend fun hasPassword(): Boolean = withContext(Dispatchers.IO) { cloud.hasPassword(freshSession()) }

    suspend fun deleteAccount(password: String) = delete(cloud.signIn(session?.email.orEmpty(), password))

    suspend fun deleteAccountWithGoogle(activity: Activity) = delete(askGoogle(activity).session)

    /** Finishes even when its screen is closed. What is on this phone stays, except the passwords. */
    private suspend fun delete(proven: CloudSession) = withContext(Dispatchers.IO + NonCancellable) {
        syncs.withLock {
            val here = session ?: throw CloudProblem("You’re not signed in.")
            if (proven.uid != here.uid) throw CloudProblem("That’s a different account. Use ${here.email} to delete this one.")
            cloud.deleteAccount(proven)
            leave()
        }
    }

    /** Starts from the newest saved profile, so a change made on another device is kept. */
    suspend fun editProfile(change: (VentusProfile) -> VentusProfile) = withContext(Dispatchers.IO) {
        val session = freshSession()
        val profile = change(cloud.profile(session) ?: states.value.profile)
        cloud.saveProfile(session, profile)
        keepProfile(session, profile)
    }

    private fun keepProfile(session: CloudSession, profile: VentusProfile) {
        saveSession(session, profile)
        states.update { it.copy(profile = profile) }
    }

    suspend fun changePhoto(photo: Uri) = withContext(Dispatchers.IO) {
        val bytes = runCatching { squarePhoto(photo) }.getOrElse { throw CloudProblem("That photo can’t be used. Please choose another one.") }
        val url = cloud.uploadPhoto(freshSession(), bytes)
        editProfile { it.copy(photoUrl = url) }
    }

    suspend fun changePassword(password: String) = withContext(Dispatchers.IO) {
        val next = cloud.changePassword(freshSession(), password)
        session = next
        saveSession(next, states.value.profile)
        Unit
    }

    private fun squarePhoto(photo: Uri): ByteArray {
        val picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, photo)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = PHOTO_SIDE / minOf(info.size.width, info.size.height).toFloat()
            if (scale < 1f) decoder.setTargetSize(maxOf(PHOTO_SIDE, (info.size.width * scale).toInt()), maxOf(PHOTO_SIDE, (info.size.height * scale).toInt()))
        }
        val side = minOf(picture.width, picture.height)
        val square = Bitmap.createBitmap(picture, (picture.width - side) / 2, (picture.height - side) / 2, side, side)
        return ByteArrayOutputStream().also { square.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
    }

    private suspend fun freshSession(): CloudSession = sessions.withLock {
        val current = session ?: throw CloudProblem(VentusCloud.SIGN_IN_AGAIN, signInAgain = true)
        if (current.expiresAt - System.currentTimeMillis() > REFRESH_EARLY_MS) return@withLock current
        val next = cloud.refresh(current.uid, current.email, current.refreshToken)
        session = next
        if (next.refreshToken != current.refreshToken) saveSession(next, states.value.profile)
        next
    }

    private fun saveSession(session: CloudSession, profile: VentusProfile): Boolean {
        val box = JSONObject().put("uid", session.uid).put("account_email", session.email).put("refresh_token", session.refreshToken)
        profile.values().forEach { (name, value) -> box.put(name, value) }
        return secrets.save(box.toString().toByteArray(), SESSION)
    }

    private suspend fun restore() {
        val note = readNotes()
        val off = note.optJSONArray("off")
        val on = SyncKind.entries.filterTo(HashSet()) { kind -> (0 until (off?.length() ?: 0)).none { off?.optString(it) == kind.name } }
        states.update { it.copy(on = on) }
        val box = parseObject(secrets.load(SESSION)?.let { String(it) })
        val uid = box.optString("uid")
        val token = box.optString("refresh_token")
        if (uid.isEmpty() || token.isEmpty()) return
        // Signing in stopped halfway. The notes here are another account's.
        if (note.optString("account").let { it.isNotEmpty() && it != uid }) return
        passwords.load(uid)
        session = CloudSession(uid, box.optString("account_email"), "", token, 0)
        states.update {
            it.copy(signedIn = true, profile = VentusProfile.of(box::optString), lastSyncedAt = note.optLong("synced"), devices = othersIn(note.optString("devices"), note), passwords = passwords.shown(null))
        }
    }

    // When to sync

    fun setSyncs(kind: SyncKind, on: Boolean) {
        if (on) {
            known.remove(kind.name.lowercase())
            waiting.update { it + kind }
        }
        states.update { it.copy(on = if (on) it.on + kind else it.on - kind, devices = if (kind == SyncKind.Tabs && !on) emptyList() else it.devices) }
        scope.launch(Dispatchers.IO) {
            editNotes { it.put("off", JSONArray((SyncKind.entries - states.value.on).map { kind -> kind.name })) }
            if (!on && states.value.signedIn && (kind == SyncKind.Tabs || kind == SyncKind.History)) syncs.withLock { attempt { syncDevice(upload = true, leaving = true) } }
        }
    }

    fun syncSoon(kinds: Set<SyncKind> = SyncKind.entries.toSet()) {
        if (kinds.isNotEmpty() && states.value.signedIn) scope.launch(Dispatchers.IO) { sync(kinds) }
    }

    private fun watch() {
        fun <T> Flow<T>.touches(kind: SyncKind) = scope.launch(Dispatchers.Default) {
            this@touches.distinctUntilChanged().drop(1).collect { touch(kind) }
        }
        store.snapshot.map { it.open.map { tab -> Triple(tab.url, tab.title.isEmpty(), tab.pinnedKey != null) } }.touches(SyncKind.Tabs)
        store.historyRevision.touches(SyncKind.History)
        store.bookmarkRevision.touches(SyncKind.Bookmarks)
        store.settingValues.map { settingsHere() }.touches(SyncKind.Settings)
        scope.launch(Dispatchers.IO) {
            // Changes that come close together go up together.
            touches.drop(1).conflate().collect {
                delay(SETTLE_MS)
                if (states.value.signedIn) sync(waiting.value)
            }
        }
    }

    private fun touch(kind: SyncKind) {
        waiting.update { it + kind }
        touches.update { it + 1 }
    }

    /** With [upload] off it only takes in what another device saved, so two devices never answer each other for ever. */
    private suspend fun sync(kinds: Set<SyncKind>, upload: Boolean = true, leaving: Boolean = false) = syncs.withLock {
        val now = states.value
        if (kinds.isEmpty() || !now.signedIn || now.needsSignIn) return@withLock
        val everything = kinds.size == SyncKind.entries.size
        if (everything && !hearing) known.clear()
        val due = kinds.filter { it in now.on || it == SyncKind.Tabs && SyncKind.History in now.on }
        if (upload) waiting.update { it - kinds }
        if (everything) states.update { it.copy(syncing = true) }
        var problem: String? = null
        suspend fun run(kind: SyncKind, work: suspend () -> Unit) {
            val failure = attempt(work) ?: return
            problem = problem ?: failure
            waiting.update { it + kind }
        }
        if (SyncKind.Bookmarks in due) run(SyncKind.Bookmarks) { syncBookmarks(upload) }
        if (SyncKind.History in due) run(SyncKind.History) { syncHistory(upload) }
        if (SyncKind.Settings in due) run(SyncKind.Settings) { syncSettings(upload) }
        if (SyncKind.Passwords in due) run(SyncKind.Passwords) { syncPasswords(upload) }
        if (SyncKind.Tabs in due || SyncKind.History in due) run(SyncKind.Tabs) { syncDevice(upload, leaving) }
        if (problem == null && everything) attempt { freshSession().let { session -> cloud.profile(session)?.let { keepProfile(session, it) } } }
        val at = if (problem == null) System.currentTimeMillis() else states.value.lastSyncedAt
        if (problem == null && everything) editNotes { it.put("synced", at) }
        states.update { it.copy(syncing = false, lastSyncedAt = at, problem = problem) }
        if (problem == null) retryIn = RETRY_MS else retry()
    }

    private fun retry() {
        val wait = retryIn
        retryIn = (retryIn * 2).coerceAtMost(LONGEST_WAIT_MS)
        again?.cancel()
        again = scope.launch {
            delay(wait)
            if (front.value) syncSoon(waiting.value)
        }
    }

    /** What to tell the person, or null when it worked. */
    private suspend fun attempt(work: suspend () -> Unit): String? = try {
        work()
        null
    } catch (error: CloudProblem) {
        if (error.signInAgain) states.update { it.copy(needsSignIn = true) }
        error.message
    } catch (error: CoreException) {
        Log.w(TAG, "sync could not use the local store", error)
        "Ventus couldn’t update the data on this phone. It will try again."
    }

    /** The record as last heard, or read now. */
    private suspend fun current(name: String): CloudDocument = known[name] ?: cloud.read(freshSession(), name).also { learn(name, it) }

    /** True when something was saved. */
    private suspend fun exchange(name: String, upload: Boolean = true, next: suspend (CloudDocument) -> String?): Boolean {
        repeat(MOST_TRIES) {
            val before = current(name)
            val data = next(before)
            if (data == null || !upload) return false
            cloud.write(freshSession(), name, data, over = before)?.let {
                learn(name, it)
                return true
            }
            known.remove(name)
        }
        throw CloudProblem("Another device is syncing right now. Ventus will try again.")
    }

    // Bookmarks

    suspend fun addBookmark(url: String, title: String, favicon: String?) {
        editBook { it.add(UUID.randomUUID().toString(), url, title, favicon, System.currentTimeMillis()) }
    }

    suspend fun isBookmarked(url: String): Boolean = editBook { it }.holds(url)

    suspend fun removeBookmarkOf(url: String) {
        editBook { it.removePage(url, System.currentTimeMillis()) }
    }

    suspend fun removeBookmark(id: String) {
        editBook { it.remove(id, System.currentTimeMillis()) }
    }

    private suspend fun editBook(change: (BookmarkBook) -> BookmarkBook): BookmarkBook = withContext(Dispatchers.IO) {
        bookLock.withLock {
            // Earlier versions also saved each bookmark in its space, where nothing could delete it.
            if (book == null) store.spaces.value.forEach { store.bookmarks.replaceSpace(it.id, emptyList()) }
            val before = book ?: (DurableFile.read(File(folder, BOOK), LARGEST_FILE).bytes?.let { BookmarkBook.parse(String(it)) } ?: bookFromStore())
            val after = change(before)
            if (after != before) {
                store.bookmarks.replaceSpace(null, rowsOf(after))
                if (!DurableFile.write(File(folder, BOOK), after.json().toByteArray())) throw CloudProblem("Your bookmarks couldn’t be saved on this phone.")
            }
            book = after
            after
        }
    }

    private val bookLock = Mutex()

    private suspend fun bookFromStore(): BookmarkBook {
        val folders = ArrayList<CloudFolder>()
        val items = ArrayList<CloudBookmark>()
        suspend fun walk(parent: String?) {
            store.bookmarks.children(null, parent).forEachIndexed { at, row ->
                val url = row.url
                if (row.kind == BookmarkKind.FOLDER) {
                    folders += CloudFolder(row.id, row.title, parent, at, row.updatedMs, 0)
                    walk(row.id)
                } else if (url != null) {
                    items += CloudBookmark(row.id, url, row.title, folderId = parent, position = at, createdAt = row.updatedMs)
                }
            }
        }
        walk(null)
        return BookmarkBook(items, folders)
    }

    private fun rowsOf(book: BookmarkBook): List<Bookmark> =
        book.folders.map { Bookmark(it.id, it.parentId, null, BookmarkKind.FOLDER, it.name, null, it.position.toDouble(), maxOf(it.createdAt, it.editedAt)) } +
            book.bookmarks.map { Bookmark(it.id, it.folderId, null, BookmarkKind.BOOKMARK, it.title, it.url, it.position.toDouble(), maxOf(it.createdAt, it.editedAt)) }

    private suspend fun syncBookmarks(upload: Boolean) = exchange("bookmarks", upload) { before ->
        val theirs = BookmarkBook.parse(before.data)
        val merged = editBook { it.merge(theirs, System.currentTimeMillis()) }
        merged.json().takeUnless { merged.inOrder() == theirs.inOrder() }
    }

    private fun BookmarkBook.inOrder() = copy(bookmarks = bookmarks.sortedBy { it.id }, folders = folders.sortedBy { it.id })

    // History

    suspend fun forgetVisit(url: String, time: Long) = forget(DeletedSpan.page(url, time, time + 1))

    suspend fun forgetRange(from: Long, until: Long) = forget(DeletedSpan(from, minOf(until, System.currentTimeMillis() + 1)))

    // One bounded marker covers every occurrence of this URL, including visits beyond the first page.
    suspend fun forgetPage(url: String) = forget(DeletedSpan.page(url, 0, System.currentTimeMillis() + 1))

    private suspend fun forget(span: DeletedSpan) {
        if (!states.value.syncsHistory(keepsToItself())) return
        withContext(Dispatchers.IO) {
            editNotes {
                if (states.value.syncsHistory(keepsToItself())) {
                    it.put("spans", spansJson(joinSpans(spansIn(it) + span)))
                }
            }
        }
    }

    private fun spansIn(note: JSONObject) = HistoryBook.parse(note.optString("spans")).deleted

    private fun spansJson(spans: List<DeletedSpan>) = HistoryBook(deleted = spans).json()

    /** This phone forgets its history when Ventus closes, so it stays out of the shared one. */
    private fun keepsToItself() = store.flag(SettingKey.CLEAR_DATA_ON_EXIT)

    /** Uploads only what can't travel with the open tabs: deletions, or many visits at once. */
    private suspend fun syncHistory(upload: Boolean = true, everything: Boolean = false) {
        if (keepsToItself()) return
        exchange("history", upload) { before ->
            val theirs = HistoryBook.parse(before.data)
            val (here, merged) = takeIn(theirs)
            val news = HistoryBook(here).news(theirs, elsewhere(TabsBook.parse(current("tabs").data)))
            val needed = merged.deleted != joinSpans(theirs.deleted) || news.size > LIVE_VISITS || everything && news.isNotEmpty()
            if (needed) merged.copy(names = labels.value + (deviceId() to deviceName()), platforms = merged.platforms + (deviceId() to "android")).json() else null
        }
    }

    private suspend fun elsewhere(devices: List<DeviceTabs>): List<CloudVisit> = deviceId().let { id -> devices.filter { it.id != id }.flatMap { it.visits } }

    private suspend fun visitPage(last: CloudVisit?, phone: String) =
        store.history.page(last?.let { VisitCursor(it.visitedAt, it.id) }, "", HISTORY_PAGE, null)
            .map { CloudVisit(it.url, it.title, it.visitedMs, it.id, device = it.device ?: phone) }

    private suspend fun visitsHere(until: Long, owns: (CloudVisit) -> Boolean): List<CloudVisit> {
        val phone = deviceId()
        return readVisits(until, HISTORY_PAGE.toInt(), owns) { visitPage(it, phone) }
    }

    /** Adds and deletes visits here. Returns the visits of this account that were here, and both sides together. */
    private suspend fun takeIn(theirs: HistoryBook): Pair<List<CloudVisit>, HistoryBook> {
        val now = System.currentTimeMillis()
        val note = JSONObject(readNotes().toString())
        val spans = joinSpans(spansIn(note))
        val phone = deviceId()
        val incoming = HistoryBook(deleted = spans).merge(theirs, now).deleted - spans.toSet()
        applyHistoryDeletions(incoming, note::ownsVisit, HISTORY_PAGE.toInt(), { visitPage(it, phone) }) {
            store.history.deleteVisits(it)
        }
        val until = maxOf(now - KEPT_HISTORY_MS, theirs.visits.minOfOrNull { it.visitedAt } ?: Long.MAX_VALUE)
        val rows = visitsHere(until, note::ownsVisit)
        if (theirs.names.isNotEmpty()) rememberLabels(theirs.names)
        val all = rows.filter { isWebUrl(it.url) }
        val here = all.filter(note::ownsVisit).take(HISTORY_PAGE.toInt())
        val merged = HistoryBook(here, spans).merge(theirs, now)
        editNotes { it.put("spans", spansJson(joinSpans(spansIn(it) + merged.deleted))) }
        val known = all.mapTo(HashSet()) { it.url to it.visitedAt }
        val oldest = maxOf(now - KEPT_HISTORY_MS, if (rows.count(note::ownsVisit) >= HISTORY_PAGE.toInt()) rows.last().visitedAt else 0)
        merged.visits.filter { it.visitedAt > oldest && (it.url to it.visitedAt) !in known }.forEach {
            val visit = VisitInput(it.url, it.title, Transition.OTHER, null, it.visitedAt, false)
            // One that comes back is this phone's own again.
            if (it.device == phone) store.history.recordVisit(visit) else store.history.recordVisitFrom(visit, it.device)
        }
        val nameless = all.filter { it.device.isEmpty() }
        if (nameless.isNotEmpty()) {
            val devices = merged.visits.associate { (it.url to it.visitedAt) to it.device }
            nameless.groupBy({ devices[it.url to it.visitedAt].orEmpty() }, { it.id }).filterKeys { it.isNotEmpty() }.forEach { (device, ids) -> store.history.nameVisitDevice(ids, device) }
        }
        return here.filterNot(HistoryDeletions(merged.deleted)::matches) to merged
    }

    // Settings

    private fun settingsHere() = SharedSettings(
        theme = store.text(SettingKey.SCHEME_CHOICE).let { if (it == null) "system" else it.takeIf { choice -> choice in THEMES } },
        engine = store.text(SettingKey.SEARCH_ENGINE) ?: "google",
        suggestions = store.optionalFlag(SettingKey.SEARCH_SUGGESTIONS) ?: true,
    )

    private suspend fun syncSettings(upload: Boolean) {
        var sent: SharedSettings? = null
        val saved = exchange("settings", upload) { before ->
            // Desktop creates this list, with everything it needs in it.
            val root = before.data?.let(::parseObject)?.takeIf { it.has("appearance") && it.has("search") } ?: return@exchange null
            val theirs = SharedSettings.cloud(root)
            val next = takeIn(theirs)
            agreeOn(theirs)
            sent = next
            if (next == theirs) null else SharedSettings.write(root, next, System.currentTimeMillis())
        }
        if (saved) sent?.let { agreeOn(it) }
    }

    private suspend fun lastSettings() = SharedSettings.saved(readNotes().optString("settings").ifEmpty { null })

    private suspend fun agreeOn(cloud: SharedSettings) {
        val agreed = SharedSettings.agreed(settingsHere(), cloud, lastSettings())
        editNotes { it.put("settings", agreed.json()) }
    }

    /** Uses what changed on other devices. Returns what all of them should have. */
    private suspend fun takeIn(theirs: SharedSettings): SharedSettings {
        val here = settingsHere()
        val next = SharedSettings.settle(here, theirs, lastSettings())
        if (here.theme != null && next.theme in THEMES && next.theme != here.theme) store.setText(SettingKey.SCHEME_CHOICE, next.theme!!)
        if (next.engine != null && next.engine != here.engine) store.setText(SettingKey.SEARCH_ENGINE, next.engine)
        if (next.suggestions != null && next.suggestions != here.suggestions) store.setFlag(SettingKey.SEARCH_SUGGESTIONS, next.suggestions)
        return next
    }

    // Passwords

    private suspend fun syncPasswords(upload: Boolean = true) {
        try {
            session?.let { passwords.load(it.uid) }
            exchange("passwords", upload) { before -> passwords.settle(before.data) }
        } finally {
            showPasswords()
        }
    }

    private fun showPasswords() = states.update { it.copy(passwords = if (it.signedIn) passwords.shown(known["passwords"]?.data) else SavedPasswords()) }

    /** With [replace], it takes the place of passwords whose passphrase was forgotten. */
    suspend fun setUpPasswords(passphrase: String, replace: Boolean) = changePasswords { uid, cloud ->
        val there = PasswordVault.idIn(cloud)
        if (there != null && !replace) throw CloudProblem("Your account already has saved passwords. Enter their passphrase to use them here.")
        PasswordVault.create(uid, passphrase, over = there) to PasswordList()
    }

    suspend fun unlockPasswords(passphrase: String) = changePasswords { uid, cloud ->
        if (PasswordVault.idIn(cloud) == null) throw CloudProblem("Your account has no saved passwords any more.")
        val vault = PasswordVault.unlock(uid, passphrase, cloud.orEmpty()) ?: throw CloudProblem("That passphrase isn’t right. Check it and try again.")
        vault to (vault.open(cloud.orEmpty()) ?: throw CloudProblem(AccountPasswords.UNREADABLE))
    }

    private suspend fun changePasswords(next: (uid: String, cloud: String?) -> Pair<PasswordVault, PasswordList>) = withContext(Dispatchers.IO) {
        syncs.withLock {
            val session = freshSession()
            known.remove("passwords")
            val cloud = current("passwords").data
            showPasswords()
            val (vault, list) = next(session.uid, cloud)
            if (!passwords.begin(vault, list)) throw CloudProblem("Your passwords couldn’t be saved on this phone.")
            if (attempt { syncPasswords() } != null) {
                waiting.update { it + SyncKind.Passwords }
                retry()
            }
        }
    }

    /** They stay in the account, and on the other devices. */
    suspend fun leavePasswords() = withContext(Dispatchers.IO) {
        syncs.withLock {
            syncPasswords()
            // Unless that just found out that the account locked them anew.
            if (passwords.isOn) passwords.leave()
            showPasswords()
        }
    }

    suspend fun removePasswords() = withContext(Dispatchers.IO) {
        syncs.withLock {
            exchange("passwords") { before -> PasswordVault.idIn(before.data)?.let(PasswordVault::off) }
            passwords.leave()
            showPasswords()
        }
    }

    /** Deletes those that wait on this phone for password sync to be on again. */
    suspend fun deleteKeptPasswords() = withContext(Dispatchers.IO) {
        syncs.withLock {
            if (!passwords.isOn) passwords.leave()
            showPasswords()
        }
    }

    suspend fun password(login: LoginName): String? = withContext(Dispatchers.IO) { passwords.password(login) }

    suspend fun deletePassword(login: LoginName) = withContext(Dispatchers.IO) { passwords.delete(login) }

    // Open tabs

    /** This phone's own entry: its open tabs, and the visits that are not in the synced history yet. */
    private suspend fun syncDevice(upload: Boolean, leaving: Boolean) {
        val saved = exchange("tabs", upload) { before ->
            val now = System.currentTimeMillis()
            val id = deviceId()
            val on = states.value.on
            val showsTabs = SyncKind.Tabs in on && !keepsToItself()
            val devices = TabsBook.parse(before.data)
            if (SyncKind.History in on && !keepsToItself()) rememberLabels(devices.associate { it.id to it.name }, live = true)
            val listed = devices.firstOrNull { it.id == id }
            var here = emptyList<CloudVisit>()
            var visits = emptyList<CloudVisit>()
            if (SyncKind.History in on && !keepsToItself()) {
                val others = elsewhere(devices)
                here = takeIn(HistoryBook(others)).first
                visits = HistoryBook(here).localNews(id, HistoryBook.parse(current("history").data), others).take(LIVE_VISITS)
            }
            editNotes { if (showsTabs) it.put("devices", before.data.orEmpty()) else it.remove("devices") }
            states.update { it.copy(devices = if (showsTabs) othersIn(before.data, readNotes()) else emptyList()) }
            val tabs = if (showsTabs) store.snapshot.value.open.map { SavedTab(it.url, it.title, it.faviconUrl, it.pinnedKey != null, it.lastActiveMs) } else emptyList()
            val mine = if (showsTabs || SyncKind.History in on && !keepsToItself()) DeviceTabs(id, deviceName(), "android", now, TabsBook.usable(tabs), visits) else null
            val forgotten = listed != null && !here.containsAllVisits(listed.visits)
            val same = if (mine == null) listed == null else listed != null && listed.showsSame(mine) && !forgotten && now - listed.updatedAt < RESTATE_MS
            if (same) return@exchange null
            while (tabSaves.isNotEmpty() && now - tabSaves.first() > HOUR_MS) tabSaves.removeFirst()
            val due = tabSaves.lastOrNull()?.plus(TabsBook.spacing(tabSaves.size, alone = devices.none { it.id != id })) ?: 0
            if (upload && due > now && !leaving && !forgotten) {
                waiting.update { it + SyncKind.Tabs }
                if (later?.isActive != true) later = scope.launch {
                    delay(due - now)
                    touch(SyncKind.Tabs)
                }
                return@exchange null
            }
            TabsBook.with(before.data, id, mine, now)
        }
        if (saved) tabSaves.addLast(System.currentTimeMillis())
    }

    private fun List<CloudVisit>.containsAllVisits(others: List<CloudVisit>) = mapTo(HashSet()) { it.url to it.visitedAt }.containsAll(others.map { it.url to it.visitedAt })

    private fun othersIn(data: String?, note: JSONObject): List<DeviceTabs> = TabsBook.parse(data).filter { it.id != note.optString("device") && it.tabs.isNotEmpty() }

    private fun deviceName(): String =
        runCatching { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()?.takeIf { it.isNotBlank() } ?: Build.MODEL

    internal suspend fun deviceId(): String {
        readNotes().optString("device").takeIf { it.isNotEmpty() }?.let { return it }
        editNotes { if (it.optString("device").isEmpty()) it.put("device", UUID.randomUUID().toString()) }
        return readNotes().optString("device")
    }

    // What this phone remembers between syncs

    private suspend fun readNotes(): JSONObject = notes.withLock { loadedNotes() }

    private suspend fun editNotes(orFail: Boolean = false, change: suspend (JSONObject) -> Unit) = notes.withLock {
        val note = loadedNotes()
        val before = note.toString()
        change(note)
        if (note.toString() != before && !DurableFile.write(File(folder, NOTES), note.toString().toByteArray()) && orFail) {
            saved = parseObject(before)
            throw CloudProblem("Ventus couldn’t keep you signed in on this phone. Please try again.")
        }
    }

    private fun loadedNotes(): JSONObject = saved ?: parseObject(DurableFile.read(File(folder, NOTES), LARGEST_FILE).bytes?.let { String(it) }).also { saved = it }

    companion object {
        private const val TAG = "VentusAccount"
        private const val SESSION = "session"
        private const val BOOK = "bookmarks.json"
        private const val NOTES = "notes.json"
        private const val LARGEST_FILE = 16 * 1024 * 1024
        private const val PHOTO_SIDE = 512
        private const val MOST_TRIES = 4
        private const val SETTLE_MS = 1_000L
        private const val LINGER_MS = 15_000L
        private const val HEALTHY_MS = 60_000L
        private const val LONGEST_WAIT_MS = 5 * 60_000L
        private const val RETRY_MS = 20_000L
        private const val HOUR_MS = 60 * 60_000L
        private const val REFRESH_EARLY_MS = 5 * 60_000L
        private const val GOOGLE_WAIT_MS = 5 * 60_000L
        private const val SIGN_OUT_WAIT_MS = 5_000L
        private const val RESTATE_MS = 24 * 60 * 60_000L
        private const val KEPT_HISTORY_MS = 90L * 24 * 60 * 60_000L
        private val HISTORY_PAGE = 1000u
        private val THEMES = setOf("system", "light", "dark")
    }
}
