package com.ardia.android.update

import android.app.Activity
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.ardia.android.BuildConfig
import com.ardia.android.telemetry.Counted
import com.ardia.android.telemetry.NativeTelemetry
import com.ardia.phone.AppUpdateHandoff
import com.ardia.phone.AppUpdateInstaller
import java.lang.ref.WeakReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class AppUpdateState(
    val status: UpdateStatus = UpdateStatus.Idle,
    val offer: OfferedRelease? = null,
    val handoff: UpdateHandoff? = null,
    val progress: Double? = null,
    val seenVersion: String? = null,
    val beta: Boolean = false,
    val automatic: Boolean = true,
    val promptedVersion: String? = null,
) {
    /** The version to ask about once it is ready, unless that was already done. */
    val prompt: String? get() = offer?.version?.takeIf { handoff == UpdateHandoff.Ready && it != promptedVersion }
}

object AppUpdates {
    const val UPDATE_NEXT_CHECK_KEY = "app_update_next_check_at"
    const val UPDATE_OFFERED_KEY = "app_update_offered_versions"
    const val UPDATE_UNPUBLISHED_KEY = "app_update_unpublished"
    const val UPDATE_DOWNLOAD_KEY = "app_update_download"
    const val UPDATE_COMMITTED_KEY = "app_update_committed"
    const val UPDATE_SEEN_KEY = "app_update_seen_version"
    private const val UPDATE_BETA_KEY = "app_update_beta"
    private const val UPDATE_AUTOMATIC_KEY = "app_update_automatic"
    private const val UPDATE_PROMPTED_KEY = "app_update_prompted_version"
    private const val PREFS = "ardia_app_update"
    private const val RELEASE_VERSION_RESOURCE = "ardia_release_version"
    private const val LAUNCH_QUIET_MS = 8_000L

    private val stateFlow = MutableStateFlow(AppUpdateState())
    val state: StateFlow<AppUpdateState> = stateFlow.asStateFlow()

    private val aboutPendingFlow = MutableStateFlow(false)
    val aboutPending: StateFlow<Boolean> = aboutPendingFlow.asStateFlow()

    private var context: Context? = null
    private var scope: CoroutineScope? = null
    private var openSettings: (() -> Unit)? = null
    private var saveTabs: () -> Unit = {}
    private var installed: AndroidRelease? = null
    private var started = false
    private var front: WeakReference<Activity>? = null
    private var awayFromFront = false
    private var launchCheckDeferred = false
    private val fetch by lazy { ReleaseFetch() }
    private val noticeLock = Mutex()

    private data class InstallingSession(val downloadId: String, val session: String, val version: String)

    private var startingDownload = false
    private var verifyingId: String? = null
    private var verified: Pair<String, String>? = null
    private var installing: InstallingSession? = null
    private var pendingConfirm: InstallingSession? = null
    private var pendingInstallDownload: String? = null
    private var earlyInstallStatus: InstallStatus? = null
    private var readyNotified: String? = null
    private val autoVerified = mutableSetOf<String>()
    private var awaitingPermissionReturn = false
    private var rowsShowing = 0

    val offered: Boolean get() = installed != null

    fun installedVersionOf(context: Context): AndroidRelease? {
        val id = context.resources.getIdentifier(RELEASE_VERSION_RESOURCE, "string", context.packageName)
        val releaseVersion = if (id == 0) null else runCatching { context.getString(id) }.getOrNull()
        return ReleaseCheck.installedReleaseVersion(releaseVersion, BuildConfig.DEBUG, BuildConfig.ARDIA_SELF_UPDATE_ENABLED)
    }

    fun start(app: Context, owner: CoroutineScope, saveTabs: () -> Unit, open: () -> Unit) {
        if (started) return
        val version = installedVersionOf(app) ?: return
        started = true
        context = app.applicationContext
        scope = owner
        openSettings = open
        this.saveTabs = saveTabs
        installed = version
        stateFlow.update {
            it.copy(
                seenVersion = readStored(UPDATE_SEEN_KEY)?.takeIf(String::isNotEmpty),
                beta = readStored(UPDATE_BETA_KEY)?.toBoolean() ?: (version.channel == ReleaseChannel.PreRelease),
                automatic = readStored(UPDATE_AUTOMATIC_KEY)?.toBoolean() ?: true,
                promptedVersion = readStored(UPDATE_PROMPTED_KEY),
            )
        }
        watchUpdateDownloads(app.applicationContext, owner)
        owner.launch { handleLaunchInstallRequest() }
        owner.launch {
            delay(LAUNCH_QUIET_MS)
            if (inFront()) checkIfDue() else launchCheckDeferred = true
        }
    }

    fun noteLaunchIntent(activity: Activity, intent: Intent?): Boolean {
        if (installedVersionOf(activity) == null) return false
        return AppUpdateHandoff.noteInstallRequest(activity.applicationContext, intent)
    }

    fun cameToFront(activity: Activity) {
        front = WeakReference(activity)
        val owner = scope ?: return
        if (!started) return
        if (!awayFromFront) {
            if (takeInstallRequest()) owner.launch { handlePendingInstallRequest() }
            if (launchCheckDeferred) {
                launchCheckDeferred = false
                checkIfDue()
            }
            return
        }
        awayFromFront = false
        launchCheckDeferred = false
        owner.launch {
            returnedToFront()
            downloadQuietly()
        }
        checkIfDue()
    }

    fun leftFront() {
        front = null
        awayFromFront = true
        refreshShownDownload()
    }

    fun takeAboutRequest(): Boolean = aboutPendingFlow.value.also { aboutPendingFlow.value = false }

    private fun prefs(): SharedPreferences? = context?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun readStored(key: String): String? = runCatching { prefs()?.getString(key, null) }.getOrNull()

    private fun writeStored(key: String, value: String): Boolean =
        runCatching { prefs()?.edit()?.putString(key, value)?.commit() == true }.getOrDefault(false)

    private fun inFront() = front?.get() != null

    private fun frontActivity(): Activity? = front?.get()

    private fun count(field: Counted) = NativeTelemetry.count(field)

    fun dotShown(state: AppUpdateState): Boolean = offered && ReleaseCheck.updateDotShown(state.status, state.offer, state.seenVersion)

    fun setBeta(on: Boolean) {
        writeStored(UPDATE_BETA_KEY, on.toString())
        stateFlow.update { it.copy(beta = on) }
        scope?.launch {
            // A beta that was waiting goes away with the switch, even before the next check can finish.
            val waiting = stateFlow.value.offer
            if (!on && waiting != null && AndroidRelease.parse(waiting.version)?.let { ReleaseCheck.offeredTo(false, it) } != true) dropOffer()
            installed?.let { runCheck(it) }
        }
    }

    fun setAutomatic(on: Boolean) {
        writeStored(UPDATE_AUTOMATIC_KEY, on.toString())
        stateFlow.update { it.copy(automatic = on) }
        scope?.launch { downloadQuietly() }
    }

    fun promptShown(version: String) {
        writeStored(UPDATE_PROMPTED_KEY, version)
        stateFlow.update { it.copy(promptedVersion = version) }
    }

    private suspend fun dropOffer() {
        readyNotified = null
        verified = null
        installing = null
        pendingConfirm = null
        writeStored(UPDATE_COMMITTED_KEY, "")
        storedDownload()?.let { prev ->
            if (isCurrent(prev.id)) forgetDownload()
            discard(prev.id)
        }
        stateFlow.update { it.copy(status = UpdateStatus.Idle, offer = null, handoff = null, progress = null) }
    }

    /** Fetches an update by itself, on Wi-Fi only. */
    private suspend fun downloadQuietly() {
        val current = stateFlow.value
        val offer = current.offer ?: return
        if (!current.automatic || current.handoff != null || current.status != UpdateStatus.Available || storedDownload() != null) return
        val connection = context?.getSystemService(ConnectivityManager::class.java) ?: return
        if (connection.activeNetwork == null || connection.isActiveNetworkMetered) return
        startDownload(offer, asked = false)
    }

    fun markUpdateSeen() {
        val current = stateFlow.value
        val offer = current.offer ?: return
        if (current.status == UpdateStatus.Current || current.seenVersion == offer.version) return
        writeStored(UPDATE_SEEN_KEY, offer.version)
        stateFlow.update { it.copy(seenVersion = offer.version) }
    }

    fun showingUpdateRow(): () -> Unit {
        rowsShowing += 1
        markUpdateSeen()
        return { rowsShowing = maxOf(0, rowsShowing - 1) }
    }

    private fun announceOffer(offer: OfferedRelease) {
        if (rowsShowing > 0) {
            markUpdateSeen()
            return
        }
        if (stateFlow.value.seenVersion == offer.version) return
        val offered = ReleaseCheck.parseOfferedVersions(readStored(UPDATE_OFFERED_KEY))
        if (offered.contains(offer.version)) return
        writeStored(UPDATE_OFFERED_KEY, ReleaseCheck.offeredText(ReleaseCheck.withOfferedVersion(offered, offer.version)))
        count(Counted.AppUpdateOffersShown)
    }

    private fun showOffer(offer: OfferedRelease, status: UpdateStatus): Boolean {
        val same = stateFlow.value.offer?.version == offer.version
        stateFlow.update { it.copy(status = status, offer = offer, handoff = if (same) it.handoff else null, progress = if (same) it.progress else null) }
        announceOffer(offer)
        return same
    }

    private suspend fun runCheck(version: AndroidRelease) {
        stateFlow.update { it.copy(status = UpdateStatus.Checking) }
        count(Counted.AppUpdateChecks)
        val deadline = SystemClock.elapsedRealtime() + ReleaseCheck.UPDATE_CHECK_TIMEOUT_MS
        try {
            val startedAt = System.currentTimeMillis()
            val trackedVersion = storedDownload()?.version
            val known = ReleaseCheck.parseUnpublished(readStored(UPDATE_UNPUBLISHED_KEY), startedAt).let { memo ->
                if (trackedVersion == null) memo else memo - trackedVersion
            }
            val beta = stateFlow.value.beta
            val result = ReleaseCheck.findUpdate(version, { url -> fetch.gitHubJson(url, deadline) }, known, beta)
            // The switch was turned meanwhile, which started a check of its own.
            if (stateFlow.value.beta != beta) return
            val now = System.currentTimeMillis()
            if (result.unpublished.isNotEmpty()) writeStored(UPDATE_UNPUBLISHED_KEY, ReleaseCheck.unpublishedText(ReleaseCheck.rememberUnpublished(known, result.unpublished, now)))
            val next = ReleaseCheck.nextCheckAt(result, now)
            if (result is UpdateCheckResult.Available) {
                val previous = storedDownload()
                var retired = true
                if (previous != null && previous.version != result.offer.version) {
                    if (readyNotified == previous.id) readyNotified = null
                    if (verified?.first == previous.id) verified = null
                    if (installing?.downloadId == previous.id || pendingConfirm?.downloadId == previous.id) {
                        installing = null
                        pendingConfirm = null
                        writeStored(UPDATE_COMMITTED_KEY, "")
                    }
                    retired = !isCurrent(previous.id) || forgetDownload()
                    discard(previous.id)
                }
                if (retired) writeStored(UPDATE_NEXT_CHECK_KEY, next?.toString() ?: "")
                val same = showOffer(result.offer, UpdateStatus.Available)
                if (storedDownload()?.version == result.offer.version && !same) refreshDownload(false)
                downloadQuietly()
                return
            }
            writeStored(UPDATE_NEXT_CHECK_KEY, next?.toString() ?: "")
            val keep = result !is UpdateCheckResult.Current
            val status = when (result) {
                is UpdateCheckResult.Current -> UpdateStatus.Current
                is UpdateCheckResult.Incomplete -> UpdateStatus.Incomplete
                else -> UpdateStatus.Failed
            }
            stateFlow.update { it.copy(status = status, offer = if (keep) it.offer else null, handoff = if (keep) it.handoff else null) }
            if (result is UpdateCheckResult.Current) {
                readyNotified = null
                verified = null
                installing = null
                pendingConfirm = null
                writeStored(UPDATE_COMMITTED_KEY, "")
                storedDownload()?.let { prev ->
                    if (isCurrent(prev.id)) forgetDownload()
                    discard(prev.id)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            stateFlow.update { it.copy(status = UpdateStatus.Failed) }
        }
    }

    fun checkForUpdate() {
        val version = installed ?: return
        if (stateFlow.value.status == UpdateStatus.Checking) return
        scope?.launch { runCheck(version) }
    }

    private fun checkIfDue() {
        val version = installed ?: return
        if (!inFront() || stateFlow.value.status == UpdateStatus.Checking) return
        if (!ReleaseCheck.dueForUpdateCheck(System.currentTimeMillis(), ReleaseCheck.parseCheckAt(readStored(UPDATE_NEXT_CHECK_KEY)))) return
        scope?.launch { runCheck(version) }
    }

    private fun setHandoff(version: String, handoff: UpdateHandoff?) {
        if (stateFlow.value.offer?.version == version) stateFlow.update { it.copy(handoff = handoff) }
    }

    private fun storedDownload() = ReleaseCheck.parseDownloadRecord(readStored(UPDATE_DOWNLOAD_KEY))

    private fun forgetDownload() = writeStored(UPDATE_DOWNLOAD_KEY, "")

    private fun isCurrent(id: String) = storedDownload()?.id == id

    private suspend fun <T> native(fallback: T, work: (Context) -> T): T {
        val app = context ?: return fallback
        return withContext(Dispatchers.IO) { runCatching { work(app) }.getOrDefault(fallback) }
    }

    private fun canInstallPackages(): Boolean = context?.let { AppUpdateHandoff.canInstallPackages(it) } ?: false

    private suspend fun discard(id: String) = noticeLock.withLock { native(false) { AppUpdateHandoff.discard(it, id) } }

    private fun openInstallPermission(): Boolean {
        val app = context ?: return false
        return runCatching { AppUpdateHandoff.openInstallPermission(app, frontActivity()) }.getOrDefault(false)
    }

    private suspend fun handOff(url: String, title: String, asked: Boolean): HandOffResult {
        val activity = frontActivity()
        return ReleaseCheck.handOffResultOf(native(null) { AppUpdateHandoff.start(it, activity, url, title, wifiOnly = !asked) })
    }

    private suspend fun startDownload(offer: OfferedRelease, asked: Boolean = true) {
        val request = ReleaseCheck.updateDownloadRequest(offer) ?: return
        if (startingDownload) return
        startingDownload = true
        try {
            if (asked) count(Counted.AppUpdateOffersOpened)
            storedDownload()?.let { prev ->
                forgetDownload()
                discard(prev.id)
            }
            readyNotified = null
            verified = null
            installing = null
            pendingConfirm = null
            pendingInstallDownload = null
            earlyInstallStatus = null
            when (val result = handOff(request.url, request.title, asked)) {
                is HandOffResult.Downloading -> {
                    if (stateFlow.value.offer?.version != offer.version) {
                        discard(result.id)
                        return
                    }
                    if (!writeStored(UPDATE_DOWNLOAD_KEY, ReleaseCheck.downloadRecordText(offer, result.id))) {
                        discard(result.id)
                        setHandoff(offer.version, UpdateHandoff.Failed)
                        return
                    }
                    stateFlow.update { it.copy(progress = null) }
                    setHandoff(offer.version, UpdateHandoff.Downloading)
                    if (asked) runCatching { AppUpdateHandoff.askForNotifications(frontActivity()) }
                    refreshDownload(false)
                }
                HandOffResult.Browser -> {
                    forgetDownload()
                    setHandoff(offer.version, UpdateHandoff.Browser)
                }
                HandOffResult.Unavailable -> {
                    forgetDownload()
                    setHandoff(offer.version, UpdateHandoff.Unavailable)
                    count(Counted.AppUpdateHandoffsFailed)
                }
            }
        } finally {
            startingDownload = false
        }
    }

    private suspend fun verifyDownloaded(offer: OfferedRelease, id: String): String? {
        val request = ReleaseCheck.updateDownloadRequest(offer) ?: return null
        if (verifyingId == id) return null
        verified?.takeIf { it.first == id }?.let { return it.second }
        verifyingId = id
        setHandoff(offer.version, UpdateHandoff.Verifying)
        val timeout = if (request.sha256 != null) ReleaseCheck.UPDATE_CHECKSUM_WITH_DIGEST_TIMEOUT_MS else ReleaseCheck.UPDATE_CHECKSUM_TIMEOUT_MS
        try {
            val answer = fetch.releaseChecksum(request.checksumUrl, SystemClock.elapsedRealtime() + timeout)
            if (!isCurrent(id)) return null
            val sha256 = when (val verdict = ReleaseCheck.checksumVerdict(answer, request.version, request.sha256)) {
                ChecksumVerdict.Unverified -> {
                    setHandoff(offer.version, UpdateHandoff.Unchecked)
                    return null
                }
                ChecksumVerdict.Refused -> {
                    refuse(offer, id)
                    return null
                }
                is ChecksumVerdict.Verified -> verdict.sha256
            }
            val outcome = noticeLock.withLock {
                if (!isCurrent(id)) return null
                ReleaseCheck.verifyOutcomeOf(native<Any?>("failed") { AppUpdateHandoff.verify(it, id, sha256, request.fileName) })
            }
            if (!isCurrent(id)) return null
            when (outcome) {
                VerifyOutcome.Refused -> {
                    refuse(offer, id)
                    return null
                }
                VerifyOutcome.Gone -> {
                    forgetDownload()
                    setHandoff(offer.version, null)
                    return null
                }
                VerifyOutcome.Verified -> Unit
                else -> {
                    setHandoff(offer.version, UpdateHandoff.Unprepared)
                    return null
                }
            }
            setHandoff(offer.version, UpdateHandoff.Ready)
            verified = id to sha256
            return sha256
        } finally {
            if (verifyingId == id) verifyingId = null
        }
    }

    private suspend fun refuse(offer: OfferedRelease, id: String) {
        count(Counted.AppUpdateChecksumsRefused)
        discard(id)
        if (verified?.first == id) verified = null
        if (pendingConfirm?.downloadId == id) pendingConfirm = null
        if (!isCurrent(id)) return
        forgetDownload()
        setHandoff(offer.version, UpdateHandoff.Refused)
    }

    private suspend fun askForInstallPermission(offer: OfferedRelease) {
        setHandoff(offer.version, UpdateHandoff.NeedsPermission)
        if (!inFront()) return
        awaitingPermissionReturn = openInstallPermission()
    }

    private suspend fun installUpdate(offer: OfferedRelease, id: String) {
        val request = ReleaseCheck.updateDownloadRequest(offer) ?: return
        if (!isCurrent(id) || pendingInstallDownload != null || installing != null) return
        val deferred = pendingConfirm?.takeIf { it.downloadId == id && it.version == offer.version }
        if (deferred != null) {
            pendingConfirm = null
            if (retryPendingConfirmation(deferred)) return
        }
        if (!canInstallPackages()) {
            askForInstallPermission(offer)
            return
        }
        pendingInstallDownload = id
        earlyInstallStatus = null
        val answer = try {
            val sha256 = verifyDownloaded(offer, id) ?: return
            if (!isCurrent(id)) return
            earlyInstallStatus = null
            saveTabs()
            // Android closes the app as soon as this goes through, so what the next version needs to know is written first.
            writeStored(UPDATE_COMMITTED_KEY, ReleaseCheck.committedInstallText(offer.version, "0"))
            native<Any?>("failed") { AppUpdateHandoff.installVerified(it, request.fileName, sha256, id) }
        } finally {
            if (pendingInstallDownload == id) pendingInstallDownload = null
        }
        val outcome = ReleaseCheck.installOutcomeOf(answer)
        if (outcome != InstallOutcome.Installing) writeStored(UPDATE_COMMITTED_KEY, "")
        if (!isCurrent(id)) return
        when (outcome) {
            InstallOutcome.Refused -> {
                refuse(offer, id)
                return
            }
            InstallOutcome.NeedsPermission -> {
                askForInstallPermission(offer)
                return
            }
            InstallOutcome.Gone -> {
                verified = null
                autoVerified.remove(id)
                setHandoff(offer.version, UpdateHandoff.Unprepared)
                return
            }
            else -> Unit
        }
        val session = ReleaseCheck.installSessionOf(answer)
        if (outcome == InstallOutcome.Installing && session != null) {
            installing = InstallingSession(id, session, offer.version)
            writeStored(UPDATE_COMMITTED_KEY, ReleaseCheck.committedInstallText(offer.version, session))
            count(Counted.AppUpdateInstallsStarted)
            setHandoff(offer.version, UpdateHandoff.Installing)
            earlyInstallStatus?.takeIf { it.download == id && it.session == session }?.let { early ->
                earlyInstallStatus = null
                applyInstallStatus(early)
            }
            return
        }
        earlyInstallStatus = null
        setHandoff(offer.version, UpdateHandoff.InstallFailed)
    }

    private fun installStatus(event: Any?) {
        val status = ReleaseCheck.installStatusOf(event) ?: return
        if (status.kind != AppUpdateInstaller.KIND_UPDATE) return
        if (status.status == "confirming") return
        if (installing == null && pendingConfirm == null) {
            if (pendingInstallDownload == status.download) earlyInstallStatus = status
            return
        }
        applyInstallStatus(status)
    }

    private fun retryPendingConfirmation(session: InstallingSession): Boolean {
        val app = context ?: return false
        val sessionId = session.session.toIntOrNull() ?: return false
        if (!isCurrent(session.downloadId) || !AppUpdateInstaller.retryConfirmation(app, frontActivity(), sessionId)) return false
        installing = session
        setHandoff(session.version, UpdateHandoff.Installing)
        return true
    }

    private fun applyInstallStatus(status: InstallStatus) {
        val current = installing?.takeIf { it.session == status.session && it.downloadId == status.download }
            ?: pendingConfirm?.takeIf { it.session == status.session && it.downloadId == status.download }
            ?: return
        if (!isCurrent(current.downloadId)) return
        installing = null
        pendingConfirm = null
        if (status.status == "needs_confirmation") {
            pendingConfirm = current
            setHandoff(current.version, UpdateHandoff.Ready)
            if (readyNotified == current.downloadId) readyNotified = null
            stateFlow.value.offer?.takeIf { it.version == current.version }?.let { offer ->
                scope?.launch { notifyReady(offer, current.downloadId) }
            }
            return
        }
        if (status.status == "success") return
        writeStored(UPDATE_COMMITTED_KEY, "")
        if (status.status == "aborted") {
            count(Counted.AppUpdateInstallsCancelled)
            setHandoff(current.version, UpdateHandoff.Ready)
            return
        }
        count(Counted.AppUpdateInstallsFailed)
        setHandoff(current.version, UpdateHandoff.InstallFailed)
    }

    private suspend fun notifyReady(offer: OfferedRelease, id: String) {
        val request = ReleaseCheck.updateDownloadRequest(offer) ?: return
        noticeLock.withLock {
            // In the app, the prompt says it.
            if (readyNotified == id || !isCurrent(id) || inFront()) return
            val posted = native(false) { AppUpdateHandoff.notifyReady(it, request.fileName, ReleaseCheck.updateReadyMessage(offer), "Tap to restart and update.") }
            if (posted && isCurrent(id)) readyNotified = id
        }
    }

    private suspend fun restoreDownload() {
        val record = storedDownload() ?: return
        val version = installed ?: return
        if (ReleaseCheck.downloadOutlivedBy(record, version)) {
            if (ReleaseCheck.parseCommittedInstall(readStored(UPDATE_COMMITTED_KEY))?.version == version.text) count(Counted.AppUpdateInstallsCompleted)
            writeStored(UPDATE_COMMITTED_KEY, "")
            if (isCurrent(record.id)) forgetDownload()
            discard(record.id)
            return
        }
        val candidate = AndroidRelease.parse(record.version)
        if (candidate == null || !ReleaseCheck.offeredTo(stateFlow.value.beta, candidate)) {
            writeStored(UPDATE_COMMITTED_KEY, "")
            if (isCurrent(record.id)) forgetDownload()
            discard(record.id)
            return
        }
        val current = stateFlow.value
        if (current.offer == null || current.offer.version != record.version) showOffer(record.offer, if (current.status == UpdateStatus.Checking) current.status else UpdateStatus.Available)
        refreshDownload(false)
    }

    fun refreshShownDownload() {
        scope?.launch { refreshDownload(false) }
    }

    fun tapUpdateRow() {
        scope?.launch { openUpdate() }
    }

    private suspend fun refreshDownload(completed: Boolean) {
        if (!started) return
        if (stateFlow.value.offer == null && storedDownload() != null) {
            restoreDownload()
            return
        }
        val offer = stateFlow.value.offer ?: return
        val record = storedDownload() ?: return
        if (record.version != offer.version) return
        val rawStatus = native<Any?>(null) { AppUpdateHandoff.status(it, record.id) } ?: return
        val progress = ReleaseCheck.downloadProgressOf(rawStatus)
        if (!isCurrent(record.id)) return
        when (progress) {
            DownloadProgress.Gone -> {
                if (pendingConfirm?.downloadId == record.id) pendingConfirm = null
                forgetDownload()
                setHandoff(offer.version, null)
                return
            }
            DownloadProgress.Failed -> {
                if (pendingConfirm?.downloadId == record.id) pendingConfirm = null
                discard(record.id)
                if (!isCurrent(record.id)) return
                forgetDownload()
                setHandoff(offer.version, UpdateHandoff.Failed)
                return
            }
            DownloadProgress.Downloading -> {
                if (!ReleaseCheck.isStaleDownloading(record.id, stateFlow.value.handoff, verifyingId, verified?.first, installing?.downloadId ?: pendingConfirm?.downloadId)) {
                    setHandoff(offer.version, UpdateHandoff.Downloading)
                }
                return
            }
            DownloadProgress.Ready -> Unit
        }
        val handoff = stateFlow.value.handoff
        if (handoff == UpdateHandoff.Installing || handoff == UpdateHandoff.Verifying) return
        if (handoff == UpdateHandoff.NeedsPermission && !canInstallPackages()) return
        if (verified?.first == record.id && handoff != UpdateHandoff.Unchecked && handoff != UpdateHandoff.Unprepared && handoff != UpdateHandoff.InstallFailed) {
            setHandoff(offer.version, UpdateHandoff.Ready)
        }
        val firstLook = !autoVerified.contains(record.id) && verified?.first != record.id
        if (!completed && !firstLook) {
            if (verified?.first == record.id && stateFlow.value.handoff == UpdateHandoff.Ready) notifyReady(offer, record.id)
            return
        }
        autoVerified += record.id
        if (verifyDownloaded(offer, record.id) != null) notifyReady(offer, record.id)
    }

    suspend fun pollDownloadProgress() {
        val record = storedDownload() ?: return
        if (stateFlow.value.handoff != UpdateHandoff.Downloading) return
        val fraction = native(-1.0) { AppUpdateHandoff.progress(it, record.id) }
        if (!isCurrent(record.id)) return
        stateFlow.update { it.copy(progress = fraction.takeIf { value -> value in 0.0..1.0 }) }
    }

    private suspend fun openUpdate() {
        val current = stateFlow.value
        val row = ReleaseCheck.updateRow(current.status, current.offer, current.handoff, current.progress)
        if (row.action == UpdateRowAction.Check) {
            checkForUpdate()
            return
        }
        val offer = current.offer ?: return
        val request = ReleaseCheck.updateDownloadRequest(offer) ?: return
        val record = storedDownload()
        when (row.action) {
            UpdateRowAction.Download -> startDownload(offer)
            UpdateRowAction.Install -> if (record != null && record.version == offer.version) installUpdate(offer, record.id) else startDownload(offer)
            UpdateRowAction.Permission ->
                if (canInstallPackages() && record != null && record.version == offer.version) installUpdate(offer, record.id)
                else awaitingPermissionReturn = openInstallPermission()
            UpdateRowAction.Copy -> copyLink(ReleaseCheck.releasePageUrl(request.version))
            UpdateRowAction.Check, UpdateRowAction.None -> Unit
        }
    }

    private fun copyLink(url: String) {
        val app = context ?: return
        runCatching { app.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Ventus", url)) }
    }

    /** Whether the version now running was installed from inside the app, which should then open again. */
    fun wasOwnInstall(app: Context): Boolean {
        val version = installedVersionOf(app) ?: return false
        val stored = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return ReleaseCheck.parseCommittedInstall(stored.getString(UPDATE_COMMITTED_KEY, null))?.version == version.text
    }

    private fun takeInstallRequest(): Boolean {
        val app = context ?: return false
        return runCatching { AppUpdateHandoff.takeInstallRequest(app, frontActivity()) }.getOrDefault(false)
    }

    private suspend fun installRequested(requested: Boolean) {
        if (!requested) return
        aboutPendingFlow.value = true
        openSettings?.invoke()
        if (startingDownload || stateFlow.value.handoff == UpdateHandoff.Downloading) return
        val offer = stateFlow.value.offer ?: return
        val record = storedDownload() ?: return
        if (record.version != offer.version) return
        installUpdate(offer, record.id)
    }

    private suspend fun returnedToFront() {
        installStatus(runCatching { AppUpdateInstaller.takeUnreported() }.getOrNull())
        if (awaitingPermissionReturn) {
            awaitingPermissionReturn = false
            val offer = stateFlow.value.offer
            val record = storedDownload()
            if (offer != null && record != null && record.version == offer.version && canInstallPackages()) {
                installUpdate(offer, record.id)
                return
            }
        }
        val requested = takeInstallRequest()
        refreshDownload(false)
        installRequested(requested)
    }

    private fun watchUpdateDownloads(app: Context, owner: CoroutineScope) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(received: Context, intent: Intent) {
                val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
                if (id > 0 && isCurrent(id.toString())) owner.launch { refreshDownload(true) }
            }
        }
        runCatching { ContextCompat.registerReceiver(app, receiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), ContextCompat.RECEIVER_EXPORTED) }
        AppUpdateInstaller.isForeground = { inFront() }
        AppUpdateInstaller.statusSink = { event -> owner.launch { installStatus(event) } }
    }

    private suspend fun handlePendingInstallRequest() {
        restoreDownload()
        installRequested(true)
    }

    private suspend fun handleLaunchInstallRequest() {
        val requested = takeInstallRequest()
        restoreDownload()
        installRequested(requested)
    }
}
