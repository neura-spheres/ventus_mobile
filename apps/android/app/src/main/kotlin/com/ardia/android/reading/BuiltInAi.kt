package com.ardia.android.reading

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.util.Log
import com.ardia.browser.SystemTrust
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.timeout
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request

/** A model that runs on the phone once it is downloaded. */
// ponytail: served by Hugging Face at pinned revisions. Copy the files to our own releases if that ever goes away.
enum class LocalModel(val title: String, val detail: String, val size: String, internal val room: String, internal val memory: Long, internal val folder: String, internal val file: ModelFile) {
    /** Comes with the first summary or answer that needs it, on Wi-Fi. */
    Qwen(
        "Qwen3", "Small and quick", "343 MB", "700 MB", 3_400_000_000, "BuiltInAI",
        ModelFile(
            "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/8d42ab5f1db14cad987fac57aeb17d070f9e180d/Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm",
            343_490_560,
            "bf1aba9ce8d963124407353c6aa4cbf72eba78db21ae133de983eac672ce83e0",
        ),
    ),

    /** Only comes when someone asks for it. A phone sold with 8 GB reports a little over 7. */
    Gemma(
        "Gemma 4", "Better answers, for phones with 8 GB of memory", "2.5 GB", "5 GB", 7_000_000_000, "BuiltInAI-Gemma",
        ModelFile(
            "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/c6a1202a829ddd234650c1adaebfa7215c935c8b/gemma-4-E2B-it.litertlm",
            2_481_831_936,
            "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415",
        ),
    ),
}

/**
 * The AI that every phone gets without an account or a key: Gemini Nano where the phone has it, and Qwen3 everywhere
 * else. Gemma 4 can take the place of either. They are downloaded once and then run without a connection.
 */
object BuiltInAi : OnDeviceModel {
    sealed interface State {
        /** The phone is too small for it. */
        data object NotOffered : State
        data object Absent : State
        data class Downloading(val fraction: Float) : State
        data class Failed(val message: String) : State
        data object Ready : State
        data object Removing : State
    }

    /** [recommended] is the best one this phone runs well. */
    data class Status(val chosen: LocalModel = LocalModel.Qwen, val states: Map<LocalModel, State> = emptyMap(), val recommended: LocalModel? = null) {
        fun of(model: LocalModel): State = states[model] ?: State.NotOffered

        /** The one that answers: the chosen one, or the other while that isn't here. */
        val used: LocalModel get() = (listOf(chosen) + LocalModel.entries).firstOrNull { of(it) == State.Ready } ?: LocalModel.Qwen
        val now: State get() = of(used)

        /** Gemini Nano stands in for Qwen3, but not for a Gemma 4 that someone chose. */
        val overNano: Boolean get() = chosen == LocalModel.Gemma && of(chosen) == State.Ready
    }

    private const val CONTEXT_TOKENS = 4_096
    private const val ANSWER_TOKENS = 400
    private const val PROMPT_TOKENS = 1_400
    private const val SETTLE_MS = 8_000L
    private const val REST_MS = 5_000L
    private const val READING_MS = 60_000L
    private const val DIRECTLY = "Start with the answer itself. Never repeat or describe the query, the task or these rules."
    private const val REMOVED = "builtin.removed"
    private const val CHOSEN = "builtin.model"
    private const val WANTED = "builtin.gemma.wanted"

    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val statuses = MutableStateFlow(Status())
    val status: StateFlow<Status> = statuses.asStateFlow()

    private var app: Context? = null
    private var store: ChoiceStore? = null
    private var on: () -> Boolean = { true }
    private val downloads = mutableMapOf<LocalModel, Download>()

    private class Download(val job: Job, private val calls: Dispatcher) {
        /** Without the calls, a download that hangs would only notice after a minute. */
        fun stop() {
            job.cancel()
            calls.cancelAll()
        }
    }

    private val turn = Mutex()
    private var engine: Engine? = null
    private var engineOf: LocalModel? = null
    private var rest: Job? = null

    @Volatile
    private var usesNano = false

    /** Whether the phone can answer by itself, as far as is known without asking. */
    val isHere: Boolean get() = usesNano || statuses.value.now == State.Ready

    override val name: String get() = if (usesNano) GeminiNano.name else statuses.value.used.title

    private fun folder(model: LocalModel): File? = app?.let { File(it.noBackupFilesDir, model.folder) }
    private fun fileOf(model: LocalModel): File? = folder(model)?.let { File(it, model.file.sha256.take(16) + ".litertlm") }
    private fun put(model: LocalModel, state: State) = statuses.update { it.copy(states = it.states + (model to state)) }

    /** [on] is the Use AI switch. Opening the browser neither fetches nor loads a model, only asking for an answer does. */
    fun begin(context: Context, choices: ChoiceStore, on: () -> Boolean) {
        app = context.applicationContext
        store = choices
        this.on = on
        statuses.value = Status(
            LocalModel.entries.firstOrNull { it.name == choices.text(CHOSEN) } ?: LocalModel.Qwen,
            LocalModel.entries.associateWith {
                when {
                    !fits(context, it) -> State.NotOffered
                    fileOf(it)?.length() == it.file.bytes -> State.Ready
                    else -> State.Absent
                }
            },
        )
        background.launch {
            val room = context.noBackupFilesDir.usableSpace
            val best = recommend(memory(context), runsFast()) { fileOf(it)?.length() == it.file.bytes || room >= it.file.bytes * 2 }
            statuses.update { it.copy(recommended = best) }
        }
        // Opening the browser comes first.
        background.launch {
            delay(SETTLE_MS)
            resume()
        }
    }

    /** Goes on with a long download that someone asked for, and that closing Ventus or turning off AI cut short. */
    private fun resume() {
        if (on() && store?.flag(WANTED, false) == true && !onMobileData) fetch(LocalModel.Gemma)
    }

    /** Follows the Use AI switch. What has arrived of a download stays. */
    fun turned(on: Boolean) {
        if (on) background.launch { resume() } else synchronized(this) {
            downloads.forEach { (model, download) ->
                if (!download.job.isActive) return@forEach
                download.stop()
                put(model, State.Absent)
            }
        }
    }

    private fun memory(context: Context): Long = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem

    private fun fits(context: Context, model: LocalModel): Boolean = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty() && memory(context) >= model.memory

    /** The largest one with room to spare. Gemma 4 also wants a fast processor, or an answer takes minutes. */
    internal fun recommend(memory: Long, fast: Boolean, hasRoom: (LocalModel) -> Boolean): LocalModel? =
        LocalModel.entries.lastOrNull { memory >= it.memory && hasRoom(it) && (fast || it != LocalModel.Gemma) }

    // The maker says so, or the processor has the matrix instructions (2021 and later) that these models run on.
    private fun runsFast(): Boolean = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Build.VERSION.MEDIA_PERFORMANCE_CLASS >= Build.VERSION_CODES.S) ||
        runCatching { File("/proc/cpuinfo").readText() }.getOrDefault("").contains(" i8mm")

    internal val onMobileData: Boolean get() = app?.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false

    fun choose(model: LocalModel) {
        store?.putText(CHOSEN, model.name)
        statuses.update { it.copy(chosen = model) }
    }

    fun startDownload(model: LocalModel) {
        want(model, true)
        fetch(model)
    }

    private fun want(model: LocalModel, wanted: Boolean) = store?.putFlag(if (model == LocalModel.Qwen) REMOVED else WANTED, wanted != (model == LocalModel.Qwen))

    @Synchronized
    private fun fetch(model: LocalModel) {
        val target = fileOf(model) ?: return
        val now = statuses.value.of(model)
        if (now == State.Ready || now == State.NotOffered || now == State.Removing) return
        val before = downloads[model]?.job
        if (before?.isActive == true) return
        put(model, State.Downloading(0f))
        val calls = Dispatcher()
        val job = background.launch {
            before?.join()
            val ended = try {
                model.file.fetch(target, SystemTrust.client().dispatcher(calls).followSslRedirects(false).readTimeout(60, TimeUnit.SECONDS).build()) {
                    ensureActive()
                    put(model, State.Downloading(it))
                }
                if (model == LocalModel.Gemma) want(model, false)
                State.Ready
            } catch (error: ModelFile.NoRoom) {
                State.Failed("There isn’t enough free storage. It needs about ${model.room}.")
            } catch (error: IOException) {
                State.Failed("The download stopped. Try again to continue.")
            }
            ensureActive()
            put(model, ended)
        }
        downloads[model] = Download(job, calls)
    }

    /** Also stops a download, and takes away what had arrived. */
    fun remove(model: LocalModel) {
        want(model, false)
        val download = synchronized(this) {
            put(model, State.Removing)
            downloads[model]?.also { it.stop() }
        }
        background.launch {
            download?.job?.join()
            turn.withLock {
                if (engineOf == model) close()
                folder(model)?.deleteRecursively()
                if (statuses.value.chosen == model) choose(LocalModel.Qwen)
                put(model, State.Absent)
            }
        }
    }

    override suspend fun readiness(asked: Boolean): ModelReadiness {
        if (!on()) return ModelReadiness.Missing("AI is turned off in Settings", "not_offered", isMomentary = false, isOffered = false)
        if (statuses.value.overNano) {
            usesNano = false
            return ModelReadiness.Ready
        }
        val nano = GeminiNano.readiness()
        usesNano = nano == ModelReadiness.Ready || (nano as? ModelReadiness.Missing)?.isDownloading == true
        if (usesNano) return nano
        if (asked && statuses.value.now != State.Ready && store?.flag(REMOVED, false) != true && !onMobileData) fetch(LocalModel.Qwen)
        return when (statuses.value.now) {
            State.Ready -> ModelReadiness.Ready
            State.NotOffered -> ModelReadiness.Missing("This phone doesn’t have enough memory for the built-in AI", "not_offered", isMomentary = false, isOffered = false)
            is State.Downloading -> ModelReadiness.Missing("$name is still downloading", "downloading", isMomentary = false, isDownloading = true)
            is State.Failed -> ModelReadiness.Missing("$name couldn’t be downloaded", "download_failed", isMomentary = false)
            State.Absent, State.Removing -> ModelReadiness.Missing("The built-in AI isn’t on this phone yet. Get it in Settings > AI", "not_offered", isMomentary = false)
        }
    }

    override suspend fun warmUp() {
        if (readiness() != ModelReadiness.Ready) return
        if (usesNano) return GeminiNano.warmUp()
        turn.withLock {
            rest?.cancel()
            try {
                loaded()
            } finally {
                // The pages are still being read, and the answer comes after that.
                restLater(READING_MS)
            }
        }
    }

    // Leaves room for languages that take a token for every letter; [fit] cuts those shorter.
    override suspend fun characterBudget(): Int = if (usesNano) GeminiNano.characterBudget() else PROMPT_TOKENS * 3

    override suspend fun fit(instructions: String, characters: Int, prompt: (Int) -> String): String {
        if (usesNano) return GeminiNano.fit(instructions, characters, prompt)
        val text = prompt(characters)
        val tokens = tokens(text)
        return if (tokens <= PROMPT_TOKENS) text else prompt((characters.toLong() * PROMPT_TOKENS / tokens).toInt())
    }

    /** A careful guess: three letters to a token in Latin script, one to a token elsewhere. */
    internal fun tokens(text: String): Int = text.count { it.code < 0x250 } / 3 + text.count { it.code >= 0x250 }

    @OptIn(FlowPreview::class)
    override suspend fun stream(instructions: String, prompt: String, onText: (String) -> Unit) {
        if (usesNano) return GeminiNano.stream(instructions, prompt, onText)
        turn.withLock {
            rest?.cancel()
            val config = ConversationConfig(
                systemInstruction = Contents.of("$instructions $DIRECTLY"),
                samplerConfig = SamplerConfig(topK = 20, topP = 0.8, temperature = 0.3),
                maxOutputToken = ANSWER_TOKENS,
                thinkingConfig = ThinkingConfig(enableThinking = false),
            )
            // The engine may stand even when whoever asked has left meanwhile.
            try {
                val loaded = loaded()
                val talk = withContext(Dispatchers.IO) { loaded.createConversation(config) }
                var ended = false
                try {
                    var text = ""
                    talk.sendMessageAsync(prompt).timeout(SILENCE).collect { part ->
                        text += part.toString()
                        val shown = text.substringAfter("</think>").trimStart().replace(GLUED, "\n- ")
                        if (shown.isNotEmpty() && !shown.startsWith("<think>")) onText(shown)
                    }
                    ended = true
                } catch (silent: TimeoutCancellationException) {
                    // LiteRT-LM now and then goes quiet for good (its issue 5289). A new engine answers again.
                    engine = null
                    throw IllegalStateException("The built-in AI stopped answering", silent)
                } finally {
                    withContext(NonCancellable + Dispatchers.IO) {
                        if (engine == null) {
                            background.launch { runCatching { talk.cancelProcess(); talk.close(); loaded.close() } }
                        } else {
                            if (!ended) runCatching { talk.cancelProcess() }
                            runCatching { talk.close() }
                        }
                    }
                }
            } finally {
                restLater()
            }
        }
    }

    override fun writingFailed(error: Exception?): ModelReadiness.Missing {
        if (usesNano) return GeminiNano.writingFailed(error)
        if (error != null) Log.w("VentusAI", "the built-in AI failed", error)
        return ModelReadiness.Missing("$name couldn’t answer this one", "write_failed", isMomentary = true)
    }

    private suspend fun loaded(): Engine = withContext(Dispatchers.IO) {
        val model = statuses.value.used
        engine?.let { if (engineOf == model) return@withContext it }
        close()
        val file = fileOf(model)?.takeIf { statuses.value.of(model) == State.Ready } ?: throw IllegalStateException("${model.title} isn’t on this phone")
        val made = Engine(EngineConfig(modelPath = file.path, backend = Backend.CPU(), maxNumTokens = CONTEXT_TOKENS, cacheDir = file.parent))
        try {
            made.initialize()
        } catch (error: Exception) {
            runCatching { made.close() }
            throw error
        }
        engineOf = model
        made.also { engine = it }
    }

    override fun rest() {
        if (engine != null) restLater()
    }

    /** It holds a lot of memory, so it is let go right after the last answer. The few seconds are for a second try. */
    @Synchronized
    private fun restLater(after: Long = REST_MS) {
        rest?.cancel()
        rest = background.launch {
            delay(after)
            turn.withLock { close() }
        }
    }

    private fun close() {
        runCatching { engine?.close() }
        engine = null
    }

    private val SILENCE = 120.seconds

    /** A small model sometimes forgets the new line before the next point. */
    private val GLUED = Regex("(?<=[.!?])- ")
}

/** A file from the web that has to be exactly this one. */
internal class ModelFile(private val url: String, val bytes: Long, val sha256: String) {
    class NoRoom : IOException("not enough free space")

    /** Continues an earlier try. Nothing stands at [target] until all of it has arrived and been checked. */
    fun fetch(target: File, client: OkHttpClient, progress: (Float) -> Unit) {
        val folder = target.parentFile ?: throw IOException("no folder")
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("the folder can't be made")
        folder.listFiles().orEmpty().filter { it.name != target.name + PART }.forEach { it.deleteRecursively() }
        val part = File(folder, target.name + PART)
        if (part.length() > bytes) part.delete()
        // Twice, because the engine keeps a prepared copy next to it.
        if (folder.usableSpace < bytes * 2 - part.length()) throw NoRoom()
        if (part.length() < bytes) receive(part, client, progress)
        if (part.length() != bytes) throw IOException("the download ended early")
        val digest = MessageDigest.getInstance("SHA-256")
        part.inputStream().use { input ->
            val buffer = ByteArray(BUFFER)
            while (true) digest.update(buffer, 0, input.read(buffer).takeIf { it >= 0 } ?: break)
        }
        if (digest.digest().joinToString("") { "%02x".format(it) } != sha256 || !part.renameTo(target)) {
            part.delete()
            throw IOException("the download isn't the expected file")
        }
    }

    private fun receive(part: File, client: OkHttpClient, progress: (Float) -> Unit) {
        var done = part.length()
        val request = Request.Builder().url(url).header("Accept-Encoding", "identity").apply { if (done > 0) header("Range", "bytes=$done-") }.build()
        client.newCall(request).execute().use { response ->
            if (response.code != 200 && response.code != 206) throw IOException("the server answered ${response.code}")
            if (response.code == 200) done = 0
            val input = response.body?.byteStream() ?: throw IOException("an empty answer")
            FileOutputStream(part, response.code == 206).use { output ->
                val buffer = ByteArray(BUFFER)
                var shown = -1
                while (done < bytes) {
                    val read = input.read(buffer, 0, minOf(buffer.size.toLong(), bytes - done).toInt())
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    done += read
                    val percent = (done * 100 / bytes).toInt()
                    if (percent != shown) progress(percent / 100f)
                    shown = percent
                }
                output.fd.sync()
            }
        }
    }

    private companion object {
        const val PART = ".part"
        const val BUFFER = 1 shl 16
    }
}
