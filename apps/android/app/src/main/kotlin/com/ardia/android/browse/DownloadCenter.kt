package com.ardia.android.browse

import android.content.Context
import android.os.SystemClock
import com.ardia.android.core.CoreStore
import com.ardia.android.telemetry.Counted
import com.ardia.android.telemetry.NativeTelemetry
import com.ardia.android.ui.DownloadWords
import com.ardia.browser.DownloadFailure
import com.ardia.browser.DownloadOutcome
import com.ardia.browser.DownloadProgress
import com.ardia.browser.DownloadStart
import com.ardia.browser.PageDownload
import com.ardia.browser.PageEngine
import com.ardia.browser.SystemDownloads
import com.ardia.mobile.DownloadRecord
import com.ardia.mobile.DownloadState
import com.ardia.phone.DownloadNotices
import com.ardia.phone.NoticeDownload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** A download that is under way. [secondsLeft] is null until it can be told. */
data class RunningDownload(val notice: NoticeDownload, val bytes: Long, val total: Long?, val isQueued: Boolean = false, val secondsLeft: Long? = null) {
    val id: Long get() = notice.id
}

/** A download that came to its end. [again] is what to start for another try, where that could help. */
class EndedDownload(val notice: NoticeDownload, val outcome: DownloadOutcome, val bytes: Long, val again: PageDownload?)

/** How much of all of them is done, or null while the size of one is unknown. */
fun List<RunningDownload>.fraction(): Float? {
    val total = sumOf { it.total?.takeIf { size -> size > 0 } ?: return null }
    return if (total <= 0) null else (sumOf { it.bytes }.toDouble() / total).coerceIn(0.0, 1.0).toFloat()
}

/** Follows how fast a download goes, evenly enough to say how long it still takes. */
internal class DownloadPace {
    private var at = 0L
    private var bytes = 0L
    private var perMilli = 0.0
    private var samples = 0

    fun note(bytes: Long, now: Long) {
        val passed = now - at
        if (at != 0L && passed < LEAST_MILLIS) return
        if (at != 0L) {
            val latest = (bytes - this.bytes).coerceAtLeast(0L).toDouble() / passed
            perMilli = if (samples == 0) latest else perMilli + (latest - perMilli) * NEWEST
            samples++
        }
        at = now
        this.bytes = bytes
    }

    fun secondsLeft(total: Long?): Long? =
        if (total == null || samples < LEAST_SAMPLES || perMilli <= 0.0) null else ((total - bytes).coerceAtLeast(0L) / perMilli / 1000.0).toLong()

    private companion object {
        const val LEAST_MILLIS = 400L
        const val LEAST_SAMPLES = 3
        const val NEWEST = 0.25
    }
}

class DownloadCenter internal constructor(
    private val context: Context,
    private val save: suspend (DownloadRecord) -> Unit,
    engine: () -> PageEngine?,
    private val scope: CoroutineScope,
) {
    constructor(context: Context, store: CoreStore, engine: () -> PageEngine?, scope: CoroutineScope) :
        this(context, { record -> store.downloads.put(record) }, engine, scope)

    private val system = SystemDownloads(context, engine)
    private val records = ConcurrentHashMap<Long, DownloadRecord>()
    private val countWindows = ConcurrentHashMap<Long, Long>()
    private val asked = ConcurrentHashMap<Long, PageDownload>()
    private val paces = ConcurrentHashMap<Long, DownloadPace>()
    private val endedFlow = MutableSharedFlow<EndedDownload>(extraBufferCapacity = 16)
    val ended = endedFlow.asSharedFlow()
    private val runningState = MutableStateFlow<List<RunningDownload>>(emptyList())
    val running: StateFlow<List<RunningDownload>> = runningState.asStateFlow()

    /** Counts how often incognito browsing ended, after which nothing may show its downloads anymore. */
    val privateEnds = MutableStateFlow(0)

    internal val prompts = PendingDownloads()
    val pending: StateFlow<PageDownload?> = prompts.head

    fun ask(download: PageDownload): Boolean = prompts.offer(download)

    fun confirm(download: PageDownload): Boolean = prompts.takeIfHead(download)?.let(::start) ?: false

    fun decline(download: PageDownload): Boolean = prompts.decline(download)

    init {
        scope.launch {
            system.identifiedOutcomes.collect { identified ->
                val record = records.remove(identified.id) ?: return@collect
                val outcome = identified.outcome
                val done = when (outcome) {
                    is DownloadOutcome.Finished -> record.copy(fileName = outcome.fileName, state = DownloadState.FINISHED, finishedMs = System.currentTimeMillis(), receivedBytes = maxOf(record.receivedBytes, record.expectedBytes ?: 0L))
                    is DownloadOutcome.Failed -> record.copy(state = DownloadState.FAILED, failure = outcome.reason.name, finishedMs = System.currentTimeMillis())
                }
                if (!outcome.isPrivate) put(done)
                val opened = countWindows.remove(identified.id)
                if (!outcome.isPrivate) NativeTelemetry.countIn(if (outcome is DownloadOutcome.Finished) Counted.DownloadsSaved else Counted.DownloadsFailed, opened)
                val download = asked.remove(identified.id)
                paces.remove(identified.id)
                showRunning(system.active.value)
                // Nobody has to be told about downloads that went away with their incognito tabs.
                val hidden = outcome is DownloadOutcome.Failed && outcome.reason == DownloadFailure.PrivateSessionEnded
                if (download != null && !hidden) {
                    val notice = notice(identified.id, download, outcome.fileName)
                    val again = download.takeIf { outcome is DownloadOutcome.Failed && it.source == null && DownloadNotices.retries(notice, outcome.reason) }
                    endedFlow.tryEmit(EndedDownload(notice, outcome, done.receivedBytes, again))
                }
            }
        }
        scope.launch {
            system.active.collect { list ->
                list.forEach { progress ->
                    val record = records[progress.id] ?: return@forEach
                    records[progress.id] = record.copy(receivedBytes = progress.bytes, expectedBytes = progress.total ?: record.expectedBytes)
                }
                showRunning(list)
            }
        }
    }

    fun start(download: PageDownload): Boolean {
        val started = system.start(download)
        if (started !is DownloadStart.Started) return false
        val record = DownloadRecord(
            id = UUID.randomUUID().toString(),
            sourceUrl = download.url,
            fileName = download.fileName,
            mimeType = download.mimeType,
            expectedBytes = download.contentLength.takeIf { it > 0 },
            receivedBytes = 0L,
            state = DownloadState.RUNNING,
            failure = null,
            startedMs = System.currentTimeMillis(),
            finishedMs = null,
        )
        records[started.id] = record
        asked[started.id] = download
        showRunning(system.active.value)
        DownloadService.start(context)
        if (!download.isPrivate) NativeTelemetry.window()?.let { countWindows[started.id] = it }
        if (!download.isPrivate) put(record)
        return true
    }

    fun cancel(id: Long) {
        val opened = countWindows.remove(id)
        val isPrivate = asked.remove(id)?.isPrivate == true
        paces.remove(id)
        val record = records.remove(id)
        if (record != null && !isPrivate) put(record.copy(state = DownloadState.CANCELLED, finishedMs = System.currentTimeMillis()))
        system.cancel(id)
        showRunning(system.active.value)
        NativeTelemetry.countIn(Counted.DownloadsCancelled, opened)
    }

    private fun showRunning(list: List<DownloadProgress>) {
        runningState.value = list.sortedBy { it.id }.mapNotNull { progress ->
            val download = asked[progress.id] ?: return@mapNotNull null
            val pace = paces.getOrPut(progress.id) { DownloadPace() }
            if (progress.bytes > 0) pace.note(progress.bytes, SystemClock.elapsedRealtime())
            RunningDownload(notice(progress.id, download, progress.fileName), progress.bytes, progress.total, progress.isQueued, pace.secondsLeft(progress.total))
        }
    }

    private fun notice(id: Long, download: PageDownload, fileName: String) =
        NoticeDownload(id, DownloadWords.fileName(fileName), download.url, "", download.isPrivate, download.privateSession)

    private fun put(record: DownloadRecord) {
        scope.launch { runCatching { save(record) } }
    }
}

class PendingDownloads(private val most: Int = MOST_WAITING) {
    private val waiting = ArrayDeque<PageDownload>()
    private val headState = MutableStateFlow<PageDownload?>(null)
    val head: StateFlow<PageDownload?> = headState.asStateFlow()

    val size: Int @Synchronized get() = waiting.size

    fun offer(download: PageDownload): Boolean {
        val accepted = synchronized(this) {
            val fits = waiting.size < most && waiting.none { it.url == download.url && it.isPrivate == download.isPrivate }
            if (fits) {
                waiting.addLast(download)
                headState.value = waiting.first()
            }
            fits
        }
        if (!accepted) download.source?.release()
        return accepted
    }

    @Synchronized
    fun take(): PageDownload? {
        val first = waiting.removeFirstOrNull()
        headState.value = waiting.firstOrNull()
        return first
    }

    @Synchronized
    fun takeIfHead(download: PageDownload): PageDownload? {
        if (waiting.firstOrNull() !== download) return null
        return take()
    }

    fun decline(download: PageDownload): Boolean {
        val declined = takeIfHead(download) ?: return false
        declined.source?.release()
        return true
    }

    fun dropWhere(drop: (PageDownload) -> Boolean) {
        val dropped = synchronized(this) {
            val (gone, staying) = waiting.partition(drop)
            waiting.clear()
            waiting.addAll(staying)
            headState.value = waiting.firstOrNull()
            gone
        }
        dropped.forEach { it.source?.release() }
    }

    companion object {
        const val MOST_WAITING = 8
    }
}
