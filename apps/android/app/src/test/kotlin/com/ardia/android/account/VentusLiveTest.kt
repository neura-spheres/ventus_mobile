package com.ardia.android.account

import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.decodeHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class VentusLiveTest {
    private class Heard : VentusLive.Listener {
        val records = Channel<Pair<String, CloudDocument>>(Channel.UNLIMITED)
        val upToDate = Channel<Unit>(Channel.UNLIMITED)
        var resume: ByteString? = null

        override suspend fun onRecord(name: String, record: CloudDocument) {
            records.send(name to record)
        }

        override suspend fun onUpToDate() = upToDate.send(Unit)

        override fun onProgress(resume: ByteString) {
            this.resume = resume
        }
    }

    @Test
    fun readsARecordAndRefusesABrokenOne() = runBlocking {
        val time = Buffer().writeByte(0x08).write("80a4a7da06".decodeHex()).writeByte(0x10).write("8094ef3a".replace(" ", "").decodeHex())
        val value = Buffer().write("8a0102".decodeHex()).writeUtf8("hi")
        val entry = Buffer().write("0a04".decodeHex()).writeUtf8("data").writeByte(0x12).writeByte(value.size.toInt()).apply { writeAll(value) }
        val document = Buffer().write("0a0b".decodeHex()).writeUtf8("u/sync/tabs").writeByte(0x12).writeByte(entry.size.toInt()).apply { writeAll(entry) }
            .writeByte(0x22).writeByte(time.size.toInt()).apply { writeAll(time) }
        val inner = Buffer().writeByte(0x0a).writeByte(document.size.toInt()).apply { writeAll(document) }
        val message = Buffer().writeByte(0x1a).writeByte(inner.size.toInt()).apply { writeAll(inner) }
        val broken = message.clone().let { Buffer().apply { write(it, it.size - 1) } }
        val heard = Heard()
        VentusLive.read(message, heard)
        assertEquals("tabs" to CloudDocument("hi", 1_800_000_000_123_456_000), heard.records.receive())
        assertThrows(IOException::class.java) { runBlocking { VentusLive.read(broken, heard) } }
        // target_change { type: REMOVE, cause { code: 8 } }
        val ended = assertThrows(VentusLive.Ended::class.java) { runBlocking { VentusLive.read(Buffer().write("120608021a020808".decodeHex()), heard) } }
        assertTrue(ended.refused)
    }

    /** Runs against the Firebase emulators. See docs/ARCHITECTURE.md. */
    @Test
    fun hearsWhatAnotherDeviceSaves() = runBlocking {
        assumeTrue(System.getenv("VENTUS_TEST_SYNC") != null)
        val keys = CloudKeys("demo", "demo-ventus", "", "", "", "")
        val cloud = VentusCloud(keys, "http://127.0.0.1:9399/identitytoolkit.googleapis.com/v1/accounts", "http://127.0.0.1:9399/securetoken.googleapis.com/v1/token", "http://127.0.0.1:8380/v1")
        val session = cloud.signUp("${UUID.randomUUID()}@example.com", "throwaway-1")
        val heard = Heard()
        val names = listOf("bookmarks", "tabs")
        val first = launch(Dispatchers.Default) { VentusLive("demo-ventus", "http://127.0.0.1:8380").listen(session, names, null, heard) }
        withTimeout(10_000) { heard.upToDate.receive() }
        val saved = cloud.write(session, "bookmarks", "one", CloudDocument(null, null))
        val at = System.nanoTime()
        withTimeout(5_000) { while (heard.records.receive() != "bookmarks" to saved) Unit }
        println("heard after ${(System.nanoTime() - at) / 1_000_000} ms")
        assertEquals("the second save needs the newest version", null, cloud.write(session, "bookmarks", "two", CloudDocument(null, null)))
        first.cancel()
        // What was saved while away comes with the next stream.
        val missed = cloud.write(session, "bookmarks", "two", saved!!)
        val second = launch(Dispatchers.Default) { VentusLive("demo-ventus", "http://127.0.0.1:8380").listen(session, names, heard.resume, heard) }
        withTimeout(10_000) { while (heard.records.receive() != "bookmarks" to missed) Unit }
        second.cancel()
    }

    /** Runs against the Firebase emulators. See docs/ARCHITECTURE.md. */
    @Test
    fun aDeletedAccountStaysEmpty() = runBlocking {
        assumeTrue(System.getenv("VENTUS_TEST_SYNC") != null)
        val keys = CloudKeys("demo", "demo-ventus", "", "", "", "")
        val cloud = VentusCloud(keys, "http://127.0.0.1:9399/identitytoolkit.googleapis.com/v1/accounts", "http://127.0.0.1:9399/securetoken.googleapis.com/v1/token", "http://127.0.0.1:8380/v1", site = "http://127.0.0.1:1")
        val email = "${UUID.randomUUID()}@example.com"
        val session = cloud.signUp(email, "throwaway-1")
        assertTrue(cloud.hasPassword(session))
        cloud.saveProfile(session, VentusProfile(email))
        SyncKind.entries.forEach { assertTrue(cloud.write(session, it.name.lowercase(), "data", CloudDocument(null, null)) != null) }
        cloud.deleteAccount(cloud.signIn(email, "throwaway-1"))
        assertThrows(CloudProblem::class.java) { runBlocking { cloud.write(session, "tabs", "again", CloudDocument(null, null)) } }
        SyncKind.entries.forEach { assertEquals(CloudDocument(null, null), cloud.read(session, it.name.lowercase())) }
        assertEquals(null, cloud.profile(session))
        assertThrows(CloudProblem::class.java) { runBlocking { cloud.signIn(email, "throwaway-1") } }
        cloud.report("ai_answer", "Something else", org.json.JSONObject().put("answer", "test"))
    }
}
