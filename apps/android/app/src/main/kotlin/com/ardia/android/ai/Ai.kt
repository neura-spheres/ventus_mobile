package com.ardia.android.ai

import android.content.Context
import com.ardia.android.chatgpt.ChatGPTAccount
import com.ardia.android.chatgpt.ChatGPTHttp
import com.ardia.android.chatgpt.ChatGPTSecrets
import com.ardia.android.reading.ChoiceStore
import com.ardia.android.reading.CloudFailure
import com.ardia.android.reading.CloudWriter
import com.ardia.android.reading.SharedChoiceStore
import com.ardia.chatgpt.ChatGPTFailure
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

data class AiState(
    val on: Boolean = true,
    val chosen: AiProvider? = null,
    val keys: Set<AiProvider> = emptySet(),
    val addresses: Map<AiProvider, String> = emptyMap(),
    val models: Map<AiProvider, AiModel> = emptyMap(),
    val effort: String = "",
    val chatGPT: Boolean = false,
) {
    fun isReady(provider: AiProvider): Boolean = when (provider) {
        AiProvider.ChatGPT -> chatGPT
        else -> provider in keys || !addresses[provider].isNullOrBlank()
    }

    /** The one that answers: the chosen provider, or another that is set up. */
    val active: AiProvider? get() = chosen?.takeIf(::isReady) ?: AiProvider.entries.firstOrNull(::isReady)

    fun address(provider: AiProvider): String = addresses[provider].orEmpty().ifBlank { provider.base }

    fun model(provider: AiProvider): AiModel? = models[provider] ?: provider.suggested.firstOrNull()?.takeIf { address(provider) == provider.base }
}

/** The AI of Ventus: which provider answers, with which model, and the way to reach it. */
class Ai(context: Context, scope: CoroutineScope, val account: ChatGPTAccount, private val store: ChoiceStore = SharedChoiceStore(context, FILE)) : CloudWriter {
    private val app = context.applicationContext
    private val secrets = ChatGPTSecrets("ventus-ai-keys") { File(app.noBackupFilesDir, "AI") }

    private val saved = MutableStateFlow(
        AiState(
            on = store.flag("on", true),
            chosen = AiProvider.of(store.text("provider")),
            addresses = AiProvider.entries.mapNotNull { provider -> store.text("address.${provider.id}")?.let { provider to it } }.toMap(),
            models = AiProvider.entries.mapNotNull { provider ->
                store.text("model.${provider.id}")?.ifBlank { null }?.let { provider to AiModel(it, store.text("modelName.${provider.id}") ?: it) }
            }.toMap(),
            effort = store.text("effort").orEmpty(),
        ),
    )
    val state: StateFlow<AiState> = combine(saved, account.state) { ours, chatGPT -> ours.copy(chatGPT = chatGPT.isConnected) }
        .stateIn(scope, SharingStarted.Eagerly, saved.value.copy(chatGPT = account.isConnected))

    override val isConnected: StateFlow<Boolean> = state.map { it.on && it.active != null }.stateIn(scope, SharingStarted.Eagerly, false)
    override val name: String get() = state.value.active?.title ?: AiProvider.ChatGPT.title

    suspend fun restore() {
        account.restore()
        val found = AiProvider.entries.filter { it.takesKey && keyOf(it).isNotEmpty() }
        saved.update { it.copy(keys = it.keys + found) }
    }

    fun turn(on: Boolean) {
        store.putFlag("on", on)
        saved.update { it.copy(on = on) }
    }

    fun choose(provider: AiProvider) {
        store.putText("provider", provider.id)
        saved.update { it.copy(chosen = provider) }
    }

    fun chooseEffort(effort: String) {
        store.putText("effort", effort)
        saved.update { it.copy(effort = effort) }
    }

    fun chooseModel(provider: AiProvider, model: AiModel) {
        store.putText("model.${provider.id}", model.id)
        store.putText("modelName.${provider.id}", model.name)
        saved.update { it.copy(models = it.models + (provider to model)) }
    }

    /** Checks a key or an address with the provider and keeps it when it works. An empty [key] keeps the saved one. */
    suspend fun connect(provider: AiProvider, key: String, address: String) {
        val base = AiAddress.clean(provider, address).getOrThrow().takeIf { it != provider.base }.orEmpty()
        val typed = key.trim()
        if (typed.any { it.isWhitespace() || it.code !in 33..126 }) throw AiFailure("That doesn’t look like a key. Copy it again, without spaces.")
        // A saved key belongs to the address it was typed for, so a new address never receives it.
        val moved = base != saved.value.addresses[provider].orEmpty()
        val used = typed.ifEmpty { if (moved) "" else keyOf(provider) }
        if (provider.takesKey && used.isEmpty() && base.isEmpty()) throw AiFailure("Enter your ${provider.title} key.")
        if (provider == AiProvider.Ollama && base.isEmpty()) throw AiFailure("Enter your computer’s address, like 192.168.1.20.")
        val models = fetchModels(provider, used, base.ifEmpty { provider.base }, checking = true)
        // Once started, this finishes even when the person leaves the screen.
        withContext(NonCancellable) {
            withContext(Dispatchers.IO) {
                if (used.isEmpty()) secrets.delete(provider.id) else if (!secrets.save("$base\n$used".toByteArray(), provider.id)) throw AiFailure("Couldn’t save the key on this phone.")
            }
            store.putText("address.${provider.id}", base)
            saved.update { it.copy(keys = if (used.isEmpty()) it.keys - provider else it.keys + provider, addresses = it.addresses + (provider to base)) }
        }
        val current = saved.value.model(provider)
        if (models.isNotEmpty() && models.none { it.id == current?.id }) chooseModel(provider, provider.suggested.firstOrNull { liked -> models.any { it.id == liked.id } } ?: models.first())
        choose(provider)
    }

    suspend fun remove(provider: AiProvider) = withContext(NonCancellable) {
        withContext(Dispatchers.IO) { secrets.delete(provider.id) }
        for (key in listOf("address", "model", "modelName")) store.putText("$key.${provider.id}", "")
        saved.update { it.copy(keys = it.keys - provider, addresses = it.addresses - provider, models = it.models - provider) }
    }

    /** A key is saved together with the address it was typed for, and is only ever used with that one. */
    private suspend fun keyOf(provider: AiProvider): String {
        val address = saved.value.addresses[provider].orEmpty()
        val record = withContext(Dispatchers.IO) { secrets.load(provider.id) } ?: return ""
        return AiAddress.keyFor(address, String(record))
    }

    /** The models to choose from. Ventus’s own short list stands in for a service that won’t say. */
    suspend fun models(provider: AiProvider): List<AiModel> = fetchModels(provider, keyOf(provider), saved.value.address(provider), checking = false).ifEmpty { provider.suggested }

    private suspend fun fetchModels(provider: AiProvider, key: String, base: String, checking: Boolean): List<AiModel> {
        // OpenRouter shows its models to anyone, so only this page tells whether a key works.
        if (checking && provider == AiProvider.OpenRouter) get(provider, key, "$base/key")
        val query = when (provider) {
            AiProvider.Claude -> "?limit=100"
            AiProvider.Gemini -> "?pageSize=1000"
            else -> ""
        }
        val (body, status) = get(provider, key, "$base/models$query", accepts = setOf(404, 405))
        if (status != 200) return emptyList()
        return AiModels.parse(provider, body, official = base == provider.base)
    }

    private suspend fun get(provider: AiProvider, key: String, url: String, accepts: Set<Int> = emptySet()): Pair<String, Int> {
        val request = builder(provider, key, url).get().build()
        val answer = reaching(provider) { ChatGPTHttp.exchange(request, 20) { (ChatGPTHttp.bounded(it, 8L * 1024 * 1024) ?: throw ChatGPTFailure.Network) to it.code } }
        if (answer.second != 200 && answer.second !in accepts) throw AiFailure.of(provider, answer.second, answer.first)
        return answer
    }

    private fun builder(provider: AiProvider, key: String, url: String): Request.Builder {
        val builder = try {
            Request.Builder().url(url)
        } catch (error: IllegalArgumentException) {
            throw AiFailure(AiAddress.NOT_AN_ADDRESS)
        }
        when (provider) {
            AiProvider.Claude -> builder.header("anthropic-version", "2023-06-01").also { if (key.isNotEmpty()) it.header("x-api-key", key) }
            AiProvider.Gemini -> if (key.isNotEmpty()) builder.header("x-goog-api-key", key)
            else -> if (key.isNotEmpty()) builder.header("Authorization", "Bearer $key")
        }
        return builder
    }

    private suspend fun <T> reaching(provider: AiProvider, block: suspend () -> T): T = try {
        block()
    } catch (failure: ChatGPTFailure) {
        throw AiFailure.unreachable(provider)
    }

    /** Browse for Me and page summaries write through here. [onText] gets the answer as it grows. */
    override suspend fun stream(instructions: String, prompt: String, onText: (String) -> Unit): String = try {
        val now = state.value
        val provider = now.active ?: throw AiFailure("Connect a provider in Settings > AI first.")
        if (provider == AiProvider.ChatGPT) account.streamAnswer(instructions, prompt, onText).displayName else ask(provider, now, instructions, prompt, onText)
    } catch (failure: AiFailure) {
        throw CloudFailure(failure.message)
    } catch (failure: ChatGPTFailure) {
        throw CloudFailure(failure.message)
    }

    private suspend fun ask(provider: AiProvider, now: AiState, instructions: String, prompt: String, onText: (String) -> Unit): String {
        val model = now.model(provider) ?: throw AiFailure("Choose a model for ${provider.title} in Settings > AI.")
        val address = now.address(provider)
        val key = keyOf(provider)
        val effort = now.effort.ifEmpty { null }
        try {
            answer(provider, key, address, AiRequest(model.id, instructions, prompt, effort), onText)
        } catch (failure: AiFailure) {
            // Some models don't take a thinking level.
            if (effort == null || !failure.retriesPlainly) throw failure
            answer(provider, key, address, AiRequest(model.id, instructions, prompt), onText)
        }
        return model.name
    }

    private suspend fun answer(provider: AiProvider, key: String, address: String, request: AiRequest, onText: (String) -> Unit) {
        val wire = provider.wire(address)
        val post = builder(provider, key, address + wire.path(request.model)).header("Accept", "text/event-stream").post(wire.body(request).toString().toRequestBody(JSON)).build()
        val text = StringBuilder()
        reaching(provider) {
            ChatGPTHttp.exchange(post, ANSWER_SECONDS) { response ->
                if (response.code != 200) throw AiFailure.of(provider, response.code, ChatGPTHttp.bounded(response, 64 * 1024).orEmpty())
                ChatGPTHttp.events(response) { payload ->
                    if (payload == "[DONE]") {
                        wire.complete = true
                        return@events true
                    }
                    val event = runCatching { JSONObject(payload) }.getOrNull() ?: return@events false
                    val failed = event.optJSONObject("error") ?: event.optJSONObject("response")?.optJSONObject("error")
                    if (failed != null) throw AiFailure.of(provider, failed.opt("code") as? Int ?: STREAM_CODES[failed.text("type")], failed.toString())
                    val added = wire.read(event)
                    if (added.isNotEmpty()) {
                        text.append(added)
                        if (text.length > LONGEST_CHARACTERS) throw AiFailure("The answer grew too long, so Ventus stopped it.")
                        val shown = text.toString()
                        withContext(Dispatchers.Main.immediate) { onText(shown) }
                    }
                    false
                }
            }
        }
        if (!wire.complete) throw AiFailure.stopped(provider)
        if (wire.cutShort && text.isNotBlank()) withContext(Dispatchers.Main.immediate) { onText("$text\n\n$CUT_SHORT") }
        if (text.isBlank()) throw if (wire.refused) AiFailure.declined(provider) else AiFailure("${provider.title} sent an empty answer. Try again or choose another model.")
    }

    companion object {
        const val FILE = "ventus-ai"
        private const val CUT_SHORT = "The answer stops here because it reached the model’s limit."
        private val JSON = "application/json".toMediaType()
        private const val ANSWER_SECONDS = 300L
        private const val LONGEST_CHARACTERS = 256 * 1024
        private val STREAM_CODES = mapOf("overloaded_error" to 529, "rate_limit_error" to 429, "authentication_error" to 401, "api_error" to 500, "server_error" to 500)
    }
}

object AiModels {
    private val other = Regex("audio|realtime|image|tts|transcribe|whisper|embedding|instruct|moderation|dall-e|sora|search|live|robotics|aqa|veo|imagen|lyria|babbage|davinci|computer-use", RegexOption.IGNORE_CASE)

    /** The models that can chat, from what a provider lists. Other services name theirs freely, so theirs are all kept. */
    fun parse(provider: AiProvider, body: String, official: Boolean): List<AiModel> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val entries = (root.optJSONArray("data") ?: root.optJSONArray("models"))?.objects().orEmpty()
        return entries.mapNotNull { entry ->
            val id = entry.text("id").ifEmpty { entry.text("name") }.removePrefix("models/")
            val methods = entry.optJSONArray("supportedGenerationMethods")
            when {
                id.isEmpty() || id.length > 200 -> null
                methods != null && "generateContent" !in methods.toString() -> null
                official && provider != AiProvider.OpenRouter && other.containsMatchIn(id) -> null
                official && provider == AiProvider.OpenAI && !Regex("^(gpt-|o\\d|chatgpt-)").containsMatchIn(id) -> null
                else -> {
                    val named = entry.text("display_name").ifEmpty { entry.text("displayName") }.ifEmpty { if (entry.has("id")) entry.text("name") else "" }
                    AiModel(id, named.ifEmpty { provider.suggested.firstOrNull { it.id == id }?.name ?: id }.take(200))
                }
            }
        }.distinctBy { it.id }.sortedBy { model -> provider.suggested.indexOfFirst { it.id == model.id }.let { if (it < 0) Int.MAX_VALUE else it } }
    }
}
