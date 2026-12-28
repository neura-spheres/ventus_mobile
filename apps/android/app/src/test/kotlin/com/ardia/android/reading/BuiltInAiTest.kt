package com.ardia.android.reading

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BuiltInAiTest {
    @get:Rule val folder = TemporaryFolder()
    private val content = ByteArray(300_000) { (it * 7).toByte() }
    private val hash = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }

    private fun body(bytes: ByteArray) = MockResponse().setBody(Buffer().write(bytes))

    @Test
    fun continuesAnInterruptedDownload() = MockWebServer().use { server ->
        val target = File(folder.root, "ai/model")
        val file = ModelFile(server.url("/m").toString(), content.size.toLong(), hash)
        server.enqueue(body(content).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
        assertThrows(IOException::class.java) { file.fetch(target, OkHttpClient()) {} }
        assertFalse(target.exists())
        val had = File(folder.root, "ai/model.part").length().toInt()
        assertTrue(had in 1 until content.size)
        server.enqueue(body(content.copyOfRange(had, content.size)).setResponseCode(206))
        file.fetch(target, OkHttpClient()) {}
        server.takeRequest()
        assertEquals("bytes=$had-", server.takeRequest().getHeader("Range"))
        assertArrayEquals(content, target.readBytes())
    }

    @Test
    fun keepsNothingThatIsNotTheExpectedFile() = MockWebServer().use { server ->
        val target = File(folder.root, "ai/model")
        server.enqueue(body(content.copyOf().also { it[5]++ }))
        assertThrows(IOException::class.java) { ModelFile(server.url("/m").toString(), content.size.toLong(), hash).fetch(target, OkHttpClient()) {} }
        assertEquals(emptyList<String>(), target.parentFile!!.list()!!.toList())
    }

    @Test
    fun recommendsWhatThePhoneRunsWell() {
        val gb = 1_000_000_000L
        assertEquals(LocalModel.Gemma, BuiltInAi.recommend(12 * gb, fast = true) { true })
        assertEquals(LocalModel.Qwen, BuiltInAi.recommend(12 * gb, fast = false) { true })
        assertEquals(LocalModel.Qwen, BuiltInAi.recommend(12 * gb, fast = true) { it == LocalModel.Qwen })
        assertEquals(LocalModel.Qwen, BuiltInAi.recommend(6 * gb, fast = true) { true })
        assertEquals(null, BuiltInAi.recommend(2 * gb, fast = true) { true })
        assertEquals(null, BuiltInAi.recommend(12 * gb, fast = true) { false })
    }

    @Test
    fun whatWaitedForAiHappensOnce() {
        var times = 0
        AiInvite.offer { times++ }
        AiInvite.setUp {}
        assertEquals(0, times)
        AiInvite.goOn()
        AiInvite.goOn()
        assertEquals(1, times)
        AiInvite.offer { times++ }
        AiInvite.later()
        AiInvite.offer { times++ }
        AiInvite.forget()
        AiInvite.goOn()
        assertEquals(2, times)
    }

    @Test
    fun answersWithTheOtherModelWhileTheChosenOneIsNotHere() {
        val ready = BuiltInAi.State.Ready
        val absent = BuiltInAi.State.Absent
        fun status(chosen: LocalModel, qwen: BuiltInAi.State, gemma: BuiltInAi.State) = BuiltInAi.Status(chosen, mapOf(LocalModel.Qwen to qwen, LocalModel.Gemma to gemma))
        assertEquals(LocalModel.Gemma, status(LocalModel.Gemma, ready, ready).used)
        assertEquals(LocalModel.Qwen, status(LocalModel.Qwen, ready, ready).used)
        assertEquals(LocalModel.Qwen, status(LocalModel.Gemma, ready, absent).used)
        assertEquals(LocalModel.Gemma, status(LocalModel.Qwen, absent, ready).used)
        assertEquals(LocalModel.Qwen, status(LocalModel.Gemma, absent, absent).used)
        assertTrue(status(LocalModel.Gemma, absent, ready).overNano)
        assertFalse(status(LocalModel.Gemma, ready, absent).overNano)
        assertFalse(status(LocalModel.Qwen, absent, ready).overNano)
    }

    @Test
    fun cutsPagesInOtherScriptsShorter() = runBlocking {
        val room = BuiltInAi.characterBudget()
        for (letter in listOf("a", "漢", "ж")) assertTrue(letter, BuiltInAi.tokens(BuiltInAi.fit("", room) { letter.repeat(it) }) <= 1_400)
    }
}
