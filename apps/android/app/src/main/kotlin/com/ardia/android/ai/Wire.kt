package com.ardia.android.ai

import org.json.JSONArray
import org.json.JSONObject

class AiRequest(val model: String, val system: String, val prompt: String, val effort: String? = null)

internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull(::optJSONObject)
internal fun JSONObject.text(key: String): String = (opt(key) as? String).orEmpty()
private fun json(vararg pairs: Pair<String, Any>): JSONObject = JSONObject().apply { pairs.forEach { (key, value) -> put(key, value) } }
private fun list(vararg items: Any): JSONArray = JSONArray().apply { items.forEach(::put) }

/** Writes a request and reads the streamed answer in the form one service uses. One instance per answer. */
internal sealed class Wire {
    /** Whether the service said it was done, so an answer that broke off isn't taken for a whole one. */
    var complete = false
    var refused = false
        protected set

    /** Whether the answer ended only because it grew as long as the model allows. */
    var cutShort = false
        protected set

    abstract fun path(model: String): String
    abstract fun body(request: AiRequest): JSONObject

    /** Takes one event and returns the text it adds. */
    abstract fun read(event: JSONObject): String

    companion object {
        /** Thinking counts toward this too, so it has to be generous. */
        const val LONGEST_ANSWER = 16_000
    }
}

internal class ChatWire : Wire() {
    override fun path(model: String) = "/chat/completions"

    override fun body(request: AiRequest): JSONObject = json(
        "model" to request.model,
        "messages" to list(json("role" to "system", "content" to request.system), json("role" to "user", "content" to request.prompt)),
        "stream" to true,
    ).apply { request.effort?.let { put("reasoning_effort", it) } }

    override fun read(event: JSONObject): String {
        val choice = event.optJSONArray("choices")?.optJSONObject(0) ?: return ""
        val reason = choice.text("finish_reason")
        if (reason.isNotEmpty()) complete = true
        if (reason == "content_filter") refused = true
        if (reason == "length") cutShort = true
        val delta = choice.optJSONObject("delta") ?: return ""
        return delta.text("content") + delta.text("refusal")
    }
}

internal class ResponsesWire : Wire() {
    override fun path(model: String) = "/responses"

    override fun body(request: AiRequest): JSONObject = json(
        "model" to request.model, "instructions" to request.system, "input" to request.prompt,
        "store" to false, "stream" to true, "max_output_tokens" to LONGEST_ANSWER,
    ).apply { request.effort?.let { put("reasoning", json("effort" to it)) } }

    override fun read(event: JSONObject): String {
        when (event.text("type")) {
            "response.output_text.delta", "response.refusal.delta" -> return event.text("delta")
            "response.completed", "response.incomplete" -> {
                complete = true
                when (event.optJSONObject("response")?.optJSONObject("incomplete_details")?.text("reason")) {
                    "content_filter" -> refused = true
                    "max_output_tokens" -> cutShort = true
                }
            }
        }
        return ""
    }
}

internal class MessagesWire : Wire() {
    override fun path(model: String) = "/messages"

    override fun body(request: AiRequest): JSONObject = json(
        "model" to request.model, "system" to request.system, "messages" to list(json("role" to "user", "content" to request.prompt)),
        "max_tokens" to LONGEST_ANSWER, "stream" to true,
    ).apply { request.effort?.let { put("output_config", json("effort" to it)) } }

    override fun read(event: JSONObject): String {
        when (event.text("type")) {
            "content_block_start" -> return event.optJSONObject("content_block")?.text("text").orEmpty()
            "content_block_delta" -> return event.optJSONObject("delta")?.text("text").orEmpty()
            "message_delta" -> when (event.optJSONObject("delta")?.text("stop_reason")) {
                "refusal" -> refused = true
                "max_tokens" -> cutShort = true
            }
            "message_stop" -> complete = true
        }
        return ""
    }
}

internal class GeminiWire : Wire() {
    override fun path(model: String) = "/models/${model.removePrefix("models/")}:streamGenerateContent?alt=sse"

    override fun body(request: AiRequest): JSONObject {
        val config = json("maxOutputTokens" to LONGEST_ANSWER)
        request.effort?.let { config.put("thinkingConfig", json("thinkingLevel" to it)) }
        return json(
            "system_instruction" to json("parts" to list(json("text" to request.system))),
            "contents" to list(json("role" to "user", "parts" to list(json("text" to request.prompt)))),
            "generationConfig" to config,
        )
    }

    override fun read(event: JSONObject): String {
        if (event.optJSONObject("promptFeedback")?.text("blockReason").orEmpty().isNotEmpty()) {
            refused = true
            complete = true
        }
        val candidate = event.optJSONArray("candidates")?.optJSONObject(0) ?: return ""
        val reason = candidate.text("finishReason")
        if (reason.isNotEmpty()) complete = true
        if (reason == "MAX_TOKENS") cutShort = true
        if (reason in setOf("SAFETY", "PROHIBITED_CONTENT", "BLOCKLIST", "RECITATION", "SPII")) refused = true
        return candidate.optJSONObject("content")?.optJSONArray("parts")?.objects().orEmpty().filterNot { it.optBoolean("thought") }.joinToString("") { it.text("text") }
    }
}
