package com.ardia.android.ai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiTest {
    private fun body(wire: Wire, effort: String? = "low") = wire.body(AiRequest("m", "Be brief", "Hi", effort))

    /** Feeds [events] to the format and returns the text it shows. */
    private fun Wire.play(vararg events: String): String = events.joinToString("") { read(JSONObject(it)) }

    @Test
    fun everyFormatAsksItsOwnWay() {
        val chat = body(ChatWire())
        assertEquals(listOf("Be brief", "Hi"), chat.getJSONArray("messages").objects().map { it.getString("content") })
        assertEquals("low", chat.getString("reasoning_effort"))
        val responses = body(ResponsesWire())
        assertEquals("Be brief", responses.getString("instructions"))
        assertFalse(responses.getBoolean("store"))
        val messages = body(MessagesWire())
        assertEquals("Be brief", messages.getString("system"))
        assertTrue(messages.getInt("max_tokens") > 0)
        assertEquals("low", messages.getJSONObject("output_config").getString("effort"))
        val gemini = body(GeminiWire())
        assertEquals("low", gemini.getJSONObject("generationConfig").getJSONObject("thinkingConfig").getString("thinkingLevel"))
        assertEquals("/models/m:streamGenerateContent?alt=sse", GeminiWire().path("models/m"))
        // A model that takes no thinking level is asked again without one.
        for (wire in listOf(ChatWire(), ResponsesWire(), MessagesWire(), GeminiWire())) assertFalse("$wire", "low" in body(wire, effort = null).toString())
    }

    @Test
    fun everyFormatReadsItsAnswer() {
        val answers = mapOf(
            ChatWire() to listOf(
                """{"choices":[{"delta":{"content":"Hel"}}]}""",
                """{"choices":[{"delta":{"content":"lo"}}]}""",
                """{"choices":[{"delta":{},"finish_reason":"stop"}]}""",
            ),
            ResponsesWire() to listOf(
                """{"type":"response.output_text.delta","delta":"Hello"}""",
                """{"type":"response.completed","response":{"status":"completed"}}""",
            ),
            MessagesWire() to listOf(
                """{"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"hm"}}""",
                """{"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"Hello"}}""",
                """{"type":"message_stop"}""",
            ),
            GeminiWire() to listOf(
                """{"candidates":[{"content":{"parts":[{"text":"hm","thought":true},{"text":"Hello"}]}}]}""",
                """{"candidates":[{"finishReason":"STOP"}]}""",
            ),
        )
        for ((wire, events) in answers) {
            assertEquals("$wire", "Hello", wire.play(*events.dropLast(1).toTypedArray()))
            assertFalse("$wire broke off", wire.complete)
            wire.play(events.last())
            assertTrue("$wire", wire.complete)
            assertFalse("$wire", wire.refused || wire.cutShort)
        }
    }

    @Test
    fun everyFormatNoticesARefusal() {
        val refusals = mapOf(
            ChatWire() to """{"choices":[{"delta":{},"finish_reason":"content_filter"}]}""",
            ResponsesWire() to """{"type":"response.incomplete","response":{"incomplete_details":{"reason":"content_filter"}}}""",
            MessagesWire() to """{"type":"message_delta","delta":{"stop_reason":"refusal"}}""",
            GeminiWire() to """{"promptFeedback":{"blockReason":"SAFETY"}}""",
        )
        for ((wire, event) in refusals) assertTrue("$wire", wire.apply { play(event) }.refused)
    }

    @Test
    fun everyFormatNoticesAnAnswerCutShort() {
        val cut = mapOf(
            ChatWire() to """{"choices":[{"delta":{},"finish_reason":"length"}]}""",
            ResponsesWire() to """{"type":"response.incomplete","response":{"incomplete_details":{"reason":"max_output_tokens"}}}""",
            MessagesWire() to """{"type":"message_delta","delta":{"stop_reason":"max_tokens"}}""",
            GeminiWire() to """{"candidates":[{"finishReason":"MAX_TOKENS"}]}""",
        )
        for ((wire, event) in cut) assertTrue("$wire", wire.apply { play(event) }.let { it.cutShort && !it.refused })
    }

    @Test
    fun aBusyMinuteIsNotAnEmptyAccount() {
        fun said(provider: AiProvider, status: Int, body: String) = AiFailure.of(provider, status, body).message
        val gemini = """{"error":{"code":429,"message":"You exceeded your current quota, please check your plan and billing details.","status":"RESOURCE_EXHAUSTED"}}"""
        assertTrue("limit for now" in said(AiProvider.Gemini, 429, gemini))
        val openAi = """{"error":{"message":"You exceeded your current quota, please check your plan and billing details.","type":"insufficient_quota","code":"insufficient_quota"}}"""
        assertTrue("out of credit" in said(AiProvider.OpenAI, 429, openAi))
        assertTrue("out of credit" in said(AiProvider.Claude, 400, """{"error":{"type":"invalid_request_error","message":"Your credit balance is too low to access the Anthropic API."}}"""))
        assertTrue("out of credit" in said(AiProvider.OpenRouter, 402, "{}"))
        assertTrue("too long" in said(AiProvider.OpenAI, 400, """{"error":{"code":"context_length_exceeded"}}"""))
        assertTrue("your key" in said(AiProvider.Gemini, 400, "API key not valid. Please pass a valid API key."))
    }

    @Test
    fun aKeyStaysWithItsAddress() {
        assertEquals("sk-1", AiAddress.keyFor("", "\nsk-1"))
        assertEquals("sk-1", AiAddress.keyFor("https://example.com/v1", "https://example.com/v1\nsk-1"))
        assertEquals("", AiAddress.keyFor("", "https://example.com/v1\nsk-1"))
        assertEquals("", AiAddress.keyFor("https://example.com/v1", "\nsk-1"))
        assertEquals("", AiAddress.keyFor("", "sk-1"))
    }

    @Test
    fun keysOnlyTravelProtectedOrAtHome() {
        fun clean(provider: AiProvider, typed: String) = AiAddress.clean(provider, typed)
        assertEquals("https://example.com/v1", clean(AiProvider.OpenAI, "example.com/v1/chat/completions").getOrThrow())
        assertEquals("http://192.168.1.20:11434/v1", clean(AiProvider.Ollama, "192.168.1.20").getOrThrow())
        assertTrue(clean(AiProvider.OpenAI, "http://example.com/v1").isFailure)
        assertTrue(clean(AiProvider.OpenAI, "https://user:pass@example.com").isFailure)
        assertTrue(clean(AiProvider.OpenAI, "http://192.168.1.20.example.com/v1").isFailure)
        assertTrue(clean(AiProvider.OpenAI, "ftp://example.com").isFailure)
    }

    @Test
    fun listsOnlyModelsThatChat() {
        val listed = AiModels.parse(AiProvider.OpenAI, """{"data":[{"id":"gpt-6-luna"},{"id":"text-embedding-4"},{"id":"gpt-realtime"},{"id":"gpt-6.2-sol"}]}""", official = true)
        assertEquals(listOf("gpt-6.2-sol", "gpt-6-luna"), listed.map { it.id })
        val gemini = AiModels.parse(AiProvider.Gemini, """{"models":[{"name":"models/gemini-4-neon","displayName":"Gemini 4 Neon","supportedGenerationMethods":["generateContent"]},{"name":"models/x","supportedGenerationMethods":["embedContent"]}]}""", official = true)
        assertEquals(listOf(AiModel("gemini-4-neon", "Gemini 4 Neon")), gemini)
    }
}
