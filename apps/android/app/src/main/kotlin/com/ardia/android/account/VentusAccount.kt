package com.ardia.android.account

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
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
import com.ardia.mobile.VisitInput
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
import org.json.JSONArray
import org.json.JSONObject

enum class SyncKind { Bookmarks, History, Settings, Tabs }

data class AccountState(
    val signedIn: Boolean = false,
    val profile: VentusProfile = VentusProfile(),
    val on: Set<SyncKind> = SyncKind.entries.toSet(),
    val syncing: Boolean = false,
    val lastSyncedAt: Long = 0,
    val problem: String? = null,
    val needsSignIn: Boolean = false,
    val devices: List<DeviceTabs> = emptyList(),
)

/** The Ventus account on this phone, and everything it keeps in step with the person's other devices. */
@OptIn(FlowPreview::class)
class VentusAccount internal constructor(
    private val context: Context,
    private val store: CoreStore,
    private val scope: CoroutineScope,
    private val keys: CloudKeys = CloudKeys.built,
    private val cloud: VentusCloud = VentusCloud(keys),
) {
    val available: Boolean = keys.ready
    val takesPhotos: Boolean = keys.takesPhotos

    private val states = MutableStateFlow(AccountState())
    val state: StateFlow<AccountState> = states.asStateFlow()

    private val folder by lazy { File(context.noBackupFilesDir, "ventus-account") }
    private val secrets = ChatGPTSecrets("Ventus Account Key") { folder }

    private val sessions = Mutex()
    private val syncs = Mutex()
    private val notes = Mutex()

    @Volatile private var session: CloudSession? = null
    private var saved: JSONObject? = null
    private var book: BookmarkBook? = null
    private val waiting = MutableStateFlow<Set<SyncKind>>(emptySet())
    private val touches = MutableStateFlow(0L)

    fun start() {
        scope.launch(Dispatchers.IO) {
            if (available) restore()
            watch()
        }
        if (!available) return
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                if (System.currentTimeMillis() - states.value.lastSyncedAt > FRESH_MS) syncSoon(SyncKind.entries.toSet())
            }

            override fun onStop(owner: LifecycleOwner) = syncSoon(waiting.value)
        })
        scope.launch {
            while (true) {
                delay(REPEAT_MS)
                if (inFront()) syncSoon(SyncKind.entries.toSet())
            }
        }
    }

    // Signing in and out

    suspend fun signIn(email: String, password: String) = enter(cloud.signIn(email.trim(), password))

    suspend fun signUp(email: String, password: String) = enter(cloud.signUp(email.trim(), password))

    suspend fun sendPasswordReset(email: String) = cloud.sendPasswordReset(email.trim())

    suspend fun signInWithGoogle(activity: Activity) {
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
        enter(google.session, google.name, google.photoUrl)
    }

    private suspend fun enter(next: CloudSession, name: String = "", photoUrl: String = "") = withContext(Dispatchers.IO) {
        val profile = completedProfile(next, name, photoUrl)
        syncs.withLock {
            editNotes { note ->
                // Deletions belong to one account. Without this, signing in to another one would delete its data too.
                if (note.optString("account") != next.uid) {
                    note.put("account", next.uid)
                    listOf("spans", "settings", "devices", "synced").forEach(note::remove)
                    editBook { it.copy(deleted = emptyMap(), barAt = 0) }
                }
            }
            session = next
            if (!saveSession(next, profile)) throw CloudProblem("Ventus couldn’t keep you signed in on this phone. Please try again.")
            states.update { it.copy(signedIn = true, profile = profile, problem = null, needsSignIn = false, devices = emptyList()) }
        }
        syncSoon(SyncKind.entries.toSet())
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

    suspend fun signOut() = withContext(Dispatchers.IO) {
        syncs.withLock {
            // The list of open tabs belongs to this phone, so it leaves with it.
            withTimeoutOrNull(SIGN_OUT_WAIT_MS) { runCatching { syncTabs(keep = false) } }
            secrets.delete(SESSION)
            session = null
            editNotes { note -> listOf("devices", "synced").forEach(note::remove) }
            states.update { AccountState(on = it.on) }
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
        val url = cloud.uploadPhoto(bytes)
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
        val box = secrets.load(SESSION)?.let { parseObject(String(it)) } ?: return
        val uid = box.optString("uid")
        val token = box.optString("refresh_token")
        if (uid.isEmpty() || token.isEmpty()) return
        session = CloudSession(uid, box.optString("account_email"), "", token, 0)
        states.update {
            it.copy(signedIn = true, profile = VentusProfile.of(box::optString), lastSyncedAt = note.optLong("synced"), devices = othersIn(note.optString("devices"), note))
        }
        syncSoon(SyncKind.entries.toSet())
    }

    // When to sync

    fun setSyncs(kind: SyncKind, on: Boolean) {
        states.update { it.copy(on = if (on) it.on + kind else it.on - kind, devices = if (kind == SyncKind.Tabs && !on) emptyList() else it.devices) }
        scope.launch(Dispatchers.IO) {
            editNotes { it.put("off", JSONArray((SyncKind.entries - states.value.on).map { kind -> kind.name })) }
            if (on) sync(setOf(kind)) else if (kind == SyncKind.Tabs) syncs.withLock { attempt { syncTabs(keep = false) } }
        }
    }

    fun syncSoon(kinds: Set<SyncKind> = SyncKind.entries.toSet()) {
        if (kinds.isNotEmpty() && states.value.signedIn) scope.launch(Dispatchers.IO) { sync(kinds) }
    }

    private fun watch() {
        fun <T> Flow<T>.touches(kind: SyncKind) = scope.launch(Dispatchers.Default) {
            this@touches.distinctUntilChanged().drop(1).collect {
                waiting.update { it + kind }
                touches.update { it + 1 }
            }
        }
        store.snapshot.map { it.open.map { tab -> Triple(tab.url, tab.title, tab.pinnedKey != null) } }.touches(SyncKind.Tabs)
        store.historyRevision.touches(SyncKind.History)
        store.bookmarkRevision.touches(SyncKind.Bookmarks)
        store.settingValues.map { settingsHere() }.touches(SyncKind.Settings)
        scope.launch { touches.debounce(SETTLE_MS).collect { syncSoon(waiting.value) } }
    }

    private suspend fun sync(kinds: Set<SyncKind>) = syncs.withLock {
        val now = states.value
        if (!now.signedIn || now.needsSignIn) return@withLock
        val due = kinds.filter { it in now.on }
        waiting.update { it - kinds }
        states.update { it.copy(syncing = true) }
        var problem: String? = null
        for (kind in due) {
            val failure = attempt {
                when (kind) {
                    SyncKind.Bookmarks -> syncBookmarks()
                    SyncKind.History -> syncHistory()
                    SyncKind.Settings -> syncSettings()
                    SyncKind.Tabs -> syncTabs(keep = !store.flag(SettingKey.CLEAR_DATA_ON_EXIT))
                }
            } ?: continue
            problem = problem ?: failure
            waiting.update { it + kind }
        }
        if (problem == null && due.size == now.on.size) attempt { freshSession().let { session -> cloud.profile(session)?.let { keepProfile(session, it) } } }
        val at = if (problem == null) System.currentTimeMillis() else states.value.lastSyncedAt
        if (problem == null) editNotes { it.put("synced", at) }
        states.update { it.copy(syncing = false, lastSyncedAt = at, problem = problem) }
        if (problem != null) retry()
    }

    private fun retry() {
        scope.launch {
            delay(RETRY_MS)
            if (inFront()) syncSoon(waiting.value)
        }
    }

    private fun inFront() = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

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

    private suspend fun exchange(name: String, next: suspend (CloudDocument) -> String?) {
        repeat(MOST_TRIES) {
            val session = freshSession()
            val before = cloud.read(session, name)
            val data = next(before) ?: return
            if (cloud.write(session, name, data, over = before)) return
        }
        throw CloudProblem("Another device is syncing right now. Ventus will try again.")
    }

    // Bookmarks

    suspend fun addBookmark(url: String, title: String, favicon: String?) {
        editBook { it.add(UUID.randomUUID().toString(), url, title, favicon, System.currentTimeMillis()) }
    }

    suspend fun removeBookmark(id: String) {
        editBook { it.remove(id, System.currentTimeMillis()) }
    }

    private suspend fun editBook(change: (BookmarkBook) -> BookmarkBook): BookmarkBook = withContext(Dispatchers.IO) {
        bookLock.withLock {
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

    private suspend fun syncBookmarks() = exchange("bookmarks") { before ->
        val theirs = BookmarkBook.parse(before.data)
        val merged = editBook { it.merge(theirs, System.currentTimeMillis()) }
        merged.json().takeUnless { merged.inOrder() == theirs.inOrder() }
    }

    private fun BookmarkBook.inOrder() = copy(bookmarks = bookmarks.sortedBy { it.id }, folders = folders.sortedBy { it.id })

    // History

    /** Call before the visits are deleted here, so they also go away on the other devices. */
    suspend fun forgetVisits(times: List<Long>) = forget(times.map { DeletedSpan(it, it + 1) })

    suspend fun forgetRange(from: Long, until: Long) = forget(listOf(DeletedSpan(from, minOf(until, System.currentTimeMillis() + 1))))

    suspend fun forgetPage(url: String) = withContext(Dispatchers.IO) {
        forgetVisits(store.history.page(null, url, HISTORY_PAGE, null).filter { it.url == url }.map { it.visitedMs })
    }

    private suspend fun forget(spans: List<DeletedSpan>) = withContext(Dispatchers.IO) {
        editNotes { it.put("spans", spansJson(joinSpans(spansIn(it) + spans))) }
    }

    private fun spansIn(note: JSONObject) = HistoryBook.parse(note.optString("spans")).deleted

    private fun spansJson(spans: List<DeletedSpan>) = HistoryBook(deleted = spans).json()

    private suspend fun syncHistory() {
        // This phone forgets its history when Ventus closes, so it stays out of the shared one.
        if (store.flag(SettingKey.CLEAR_DATA_ON_EXIT)) return
        exchange("history") { before ->
            val now = System.currentTimeMillis()
            val theirs = HistoryBook.parse(before.data)
            val rows = store.history.page(null, "", HISTORY_PAGE, null)
            val here = rows.filter { isWebUrl(it.url) }.map { CloudVisit(it.url, it.title, it.visitedMs, it.id) }
            val merged = HistoryBook(here, spansIn(readNotes())).merge(theirs, now)
            merged.deleted.filter { span -> rows.any { it.visitedMs >= span.from && it.visitedMs < span.until } }.forEach { store.history.deleteRange(it.from, it.until) }
            editNotes { it.put("spans", spansJson(joinSpans(spansIn(it) + merged.deleted))) }
            val known = here.mapTo(HashSet()) { it.url to it.visitedAt }
            val oldest = maxOf(now - KEPT_HISTORY_MS, if (rows.size.toUInt() == HISTORY_PAGE) rows.minOf { it.visitedMs } else 0)
            merged.visits.filter { it.visitedAt > oldest && (it.url to it.visitedAt) !in known }.forEach {
                store.history.recordVisit(VisitInput(it.url, it.title, Transition.OTHER, null, it.visitedAt, false))
            }
            val next = merged.copy(visits = merged.visits.take(UPLOADED_HISTORY))
            fun HistoryBook.outline() = visits.mapTo(HashSet()) { it.url to it.visitedAt } to deleted
            next.json().takeUnless { next.outline() == theirs.outline() }
        }
    }

    // Settings

    private fun settingsHere() = SharedSettings(
        theme = store.text(SettingKey.SCHEME_CHOICE).let { if (it == null) "system" else it.takeIf { choice -> choice in THEMES } },
        engine = store.text(SettingKey.SEARCH_ENGINE) ?: "google",
        suggestions = store.optionalFlag(SettingKey.SEARCH_SUGGESTIONS) ?: true,
    )

    private suspend fun syncSettings() = exchange("settings") { before ->
        // Desktop creates this list, with everything it needs in it.
        val root = before.data?.let(::parseObject)?.takeIf { it.has("appearance") && it.has("search") } ?: return@exchange null
        val theirs = SharedSettings.cloud(root)
        val here = settingsHere()
        val next = SharedSettings.settle(here, theirs, SharedSettings.saved(readNotes().optString("settings").ifEmpty { null }))
        if (here.theme != null && next.theme in THEMES && next.theme != here.theme) store.setText(SettingKey.SCHEME_CHOICE, next.theme!!)
        if (next.engine != null && next.engine != here.engine) store.setText(SettingKey.SEARCH_ENGINE, next.engine)
        if (next.suggestions != null && next.suggestions != here.suggestions) store.setFlag(SettingKey.SEARCH_SUGGESTIONS, next.suggestions)
        editNotes { it.put("settings", settingsHere().json()) }
        if (next == theirs) null else SharedSettings.write(root, next, System.currentTimeMillis())
    }

    // Open tabs

    private suspend fun syncTabs(keep: Boolean) = exchange("tabs") { before ->
        val now = System.currentTimeMillis()
        val id = deviceId()
        val tabs = store.snapshot.value.open.map { SavedTab(it.url, it.title, it.faviconUrl, it.pinnedKey != null, it.lastActiveMs) }
        val mine = if (keep) DeviceTabs(id, deviceName(), "android", now, TabsBook.usable(tabs)) else null
        val listed = TabsBook.parse(before.data).firstOrNull { it.id == id }
        editNotes { if (keep) it.put("devices", before.data.orEmpty()) else it.remove("devices") }
        states.update { it.copy(devices = if (keep) othersIn(before.data, readNotes()) else emptyList()) }
        val current = if (mine == null) listed == null else listed != null && listed.showsSame(mine) && now - listed.updatedAt < RESTATE_MS
        if (current) null else TabsBook.with(before.data, id, mine, now)
    }

    private fun othersIn(data: String?, note: JSONObject): List<DeviceTabs> = TabsBook.parse(data).filter { it.id != note.optString("device") && it.tabs.isNotEmpty() }

    private fun deviceName(): String =
        runCatching { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()?.takeIf { it.isNotBlank() } ?: Build.MODEL

    private suspend fun deviceId(): String {
        readNotes().optString("device").takeIf { it.isNotEmpty() }?.let { return it }
        editNotes { if (it.optString("device").isEmpty()) it.put("device", UUID.randomUUID().toString()) }
        return readNotes().optString("device")
    }

    // What this phone remembers between syncs

    private suspend fun readNotes(): JSONObject = notes.withLock { loadedNotes() }

    private suspend fun editNotes(change: suspend (JSONObject) -> Unit) = notes.withLock {
        val note = loadedNotes()
        val before = note.toString()
        change(note)
        if (note.toString() != before) DurableFile.write(File(folder, NOTES), note.toString().toByteArray())
        Unit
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
        private const val SETTLE_MS = 4_000L
        private const val FRESH_MS = 30_000L
        private const val REPEAT_MS = 5 * 60_000L
        private const val RETRY_MS = 20_000L
        private const val REFRESH_EARLY_MS = 5 * 60_000L
        private const val GOOGLE_WAIT_MS = 5 * 60_000L
        private const val SIGN_OUT_WAIT_MS = 5_000L
        private const val RESTATE_MS = 24 * 60 * 60_000L
        private const val KEPT_HISTORY_MS = 90L * 24 * 60 * 60_000L
        private val HISTORY_PAGE = 1000u
        private val THEMES = setOf("system", "light", "dark")
    }
}
