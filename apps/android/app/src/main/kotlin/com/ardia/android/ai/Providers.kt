package com.ardia.android.ai

import java.net.URI

data class AiModel(val id: String, val name: String)

/** The same providers as Ventus for desktop. */
enum class AiProvider(
    val id: String,
    val title: String,
    val base: String,
    val detail: String,
    val keyPage: String?,
    val suggested: List<AiModel>,
) {
    ChatGPT("chatgpt", "ChatGPT", "", "Your ChatGPT Plus or Pro plan", null, emptyList()),
    OpenAI(
        "openai", "OpenAI", "https://api.openai.com/v1", "With an API key, or a compatible service", "https://platform.openai.com/api-keys",
        listOf(AiModel("gpt-6.2-sol", "GPT-6.2 Sol"), AiModel("gpt-6.3-astra", "GPT-6.3 Astra"), AiModel("gpt-6.1-terra", "GPT-6.1 Terra"), AiModel("gpt-6-luna", "GPT-6 Luna")),
    ),
    Claude(
        "anthropic", "Claude", "https://api.anthropic.com/v1", "With an Anthropic API key, or a compatible service", "https://platform.claude.com/settings/keys",
        listOf(AiModel("claude-sonnet-5-6", "Claude Sonnet 5.6"), AiModel("claude-opus-5-6", "Claude Opus 5.6"), AiModel("claude-haiku-5-5", "Claude Haiku 5.5"), AiModel("claude-fable-5-2", "Claude Fable 5.2")),
    ),
    Gemini(
        "gemini", "Gemini", "https://generativelanguage.googleapis.com/v1beta", "With a Google AI Studio key", "https://aistudio.google.com/apikey",
        listOf(AiModel("gemini-4-neon", "Gemini 4 Neon"), AiModel("gemini-4-carbon", "Gemini 4 Carbon"), AiModel("gemini-4-hydrogen", "Gemini 4 Hydrogen")),
    ),
    OpenRouter(
        "openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "One key for models from many companies", "https://openrouter.ai/settings/keys",
        listOf(
            AiModel("openai/gpt-6.2-sol", "GPT-6.2 Sol"), AiModel("openai/gpt-6.3-astra", "GPT-6.3 Astra"), AiModel("anthropic/claude-sonnet-5.5", "Claude Sonnet 5.5"),
            AiModel("anthropic/claude-opus-5.5", "Claude Opus 5.5"), AiModel("google/gemini-4-neon", "Gemini 4 Neon"),
        ),
    ),
    Ollama("ollama", "Ollama", "", "Models that run on your own computer", null, emptyList()),
    ;

    val takesKey: Boolean get() = this != ChatGPT && this != Ollama
    val takesAddress: Boolean get() = this != ChatGPT && this != OpenRouter

    /** OpenAI's own service gets its newer format. Services that copy it mostly know the older one. */
    internal fun wire(address: String): Wire = when (this) {
        ChatGPT -> ResponsesWire()
        OpenAI -> if (address.isBlank() || address == base) ResponsesWire() else ChatWire()
        Claude -> MessagesWire()
        Gemini -> GeminiWire()
        OpenRouter, Ollama -> ChatWire()
    }

    companion object {
        fun of(id: String?): AiProvider? = entries.firstOrNull { it.id == id }
    }
}

object AiAddress {
    const val NOT_AN_ADDRESS = "Enter a full address, like https://example.com/v1."
    const val NOT_PRIVATE = "Use an address that starts with https. Plain http only works on your own network."

    private val private4 = Regex("""^(?:127\.|10\.|192\.168\.|169\.254\.|172\.(?:1[6-9]|2\d|3[01])\.|100\.(?:6[4-9]|[7-9]\d|1[01]\d|12[0-7])\.)[\d.]+$""")

    /** The address to save, or a [Result] that failed with a sentence to show. Keys never travel unprotected outside the home network. */
    fun clean(provider: AiProvider, typed: String): Result<String> {
        var text = typed.trim().trimEnd('/')
        if (text.isEmpty()) return Result.success("")
        if ("://" !in text) text = (if (isLocal(text.substringBefore('/').substringBefore(':'))) "http://" else "https://") + text
        val uri = runCatching { URI(text) }.getOrNull()
        val host = uri?.host
        if (uri == null || host.isNullOrEmpty() || uri.scheme !in setOf("http", "https") || uri.userInfo != null || uri.query != null || uri.fragment != null) {
            return Result.failure(AiFailure(NOT_AN_ADDRESS))
        }
        if (uri.scheme == "http" && !isLocal(host)) return Result.failure(AiFailure(NOT_PRIVATE))
        for (ending in listOf("/chat/completions", "/responses", "/messages", "/models")) text = text.removeSuffix(ending)
        if (provider == AiProvider.Ollama) {
            if (uri.port == -1 && uri.scheme == "http") text = text.replaceFirst(host, "$host:11434")
            if (!text.endsWith("/v1")) text += "/v1"
        }
        return Result.success(text)
    }

    /** The key in a saved [record], which starts with the address it belongs to. Empty when that isn't [address]. */
    fun keyFor(address: String, record: String): String = if (record.substringBefore('\n', "\n") == address) record.substringAfter('\n') else ""

    fun isLocal(host: String): Boolean = host.equals("localhost", true) || host.endsWith(".local", true) || host == "[::1]" ||
        private4.matches(host) || ('.' !in host && ':' !in host && host.isNotEmpty())
}

/** Something went wrong, in words for the person using Ventus. */
class AiFailure(override val message: String, internal val retriesPlainly: Boolean = false) : Exception(message) {
    companion object {
        private val tooLong = Regex("context.{0,12}(length|window)|too long|too many tokens|maximum context|exceeds? the (max|limit)|token limit", RegexOption.IGNORE_CASE)
        private val noMoney = Regex("insufficient_quota|credit balance|insufficient credits", RegexOption.IGNORE_CASE)
        private val extras = Regex("reasoning|effort|thinking|output_config", RegexOption.IGNORE_CASE)

        fun of(provider: AiProvider, status: Int?, body: String): AiFailure {
            val name = provider.title
            return AiFailure(
                when {
                    status == 401 || status == 403 || (status == 400 && "API key not valid" in body) -> "$name didn’t accept your key. Check it and try again."
                    status == 402 || noMoney.containsMatchIn(body) -> "Your $name account is out of credit."
                    status == 429 -> "You’ve reached $name’s limit for now. Try again in a moment."
                    tooLong.containsMatchIn(body) || status == 413 -> "This is too long for the model. Choose another model."
                    status == 404 -> "$name doesn’t have this model. Choose another one."
                    status != null && status >= 500 -> "$name is busy right now. Try again in a moment."
                    else -> "$name couldn’t answer this. Try again or choose another model."
                },
                retriesPlainly = (status == 400 || status == 404 || status == 422) && extras.containsMatchIn(body),
            )
        }

        fun unreachable(provider: AiProvider): AiFailure = AiFailure(
            if (provider == AiProvider.Ollama) "Couldn’t reach Ollama. Check that your computer is on, on the same Wi-Fi, and that Ollama is open to your network."
            else "Couldn’t reach ${provider.title}. Check your connection.",
        )

        fun stopped(provider: AiProvider): AiFailure = AiFailure("${provider.title} stopped before finishing the answer.")
        fun declined(provider: AiProvider): AiFailure = AiFailure("${provider.title} declined to answer this.")
    }
}
