package com.ardia.android.account

import java.time.Instant
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class VentusCloudTest {
    private val keys = CloudKeys("key", "ventus-test", "", "", "photocloud", "", "logkey", "ventus-logs")

    /** Answers like the real account service and database, and keeps what is saved in [documents]. */
    private class Service : Dispatcher() {
        val documents = HashMap<String, JSONObject>()
        val asked = ArrayList<String>()
        var exists = true
        var cleans = true
        private var changes = 0

        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.requestUrl!!.encodedPath
            val body = parseObject(request.body.readUtf8())
            asked += path
            return when {
                path.endsWith(":signInWithPassword") ->
                    if (body.optString("password") == "right") json(200, """{"localId":"u1","email":"a@b.co","idToken":"id","refreshToken":"re","expiresIn":"3600"}""")
                    else json(400, """{"error":{"message":"INVALID_LOGIN_CREDENTIALS"}}""")
                path.endsWith(":lookup") ->
                    if (exists) json(200, """{"users":[{"providerUserInfo":[{"providerId":"google.com"}]}]}""") else json(400, """{"error":{"message":"USER_NOT_FOUND"}}""")
                path.endsWith(":delete") -> json(200, "{}").also { exists = false }
                path.endsWith("/reports") -> json(200, "{}").also { documents[path] = body }
                path.endsWith("/token") -> json(400, """{"error":{"message":"TOKEN_EXPIRED"}}""")
                request.getHeader("Authorization") != "Bearer id" -> json(401, "{}")
                path.endsWith("/cleanup") -> json(if (cleans) 200 else 500, "{}")
                request.method == "GET" -> documents[path]?.let { json(200, it.toString()) } ?: json(404, "{}")
                else -> save(path, body)
            }
        }

        private fun save(path: String, body: JSONObject): MockResponse {
            if (path.endsWith(":commit")) {
                val writes = body.getJSONArray("writes")
                if (writes.getJSONObject(0).has("update")) return commit(writes.getJSONObject(0))
                (0 until writes.length()).forEach { documents.remove("/v1/" + writes.getJSONObject(it).getString("delete")) }
                return json(200, "{}")
            }
            documents[path] = body.put("updateTime", "2026-01-01T00:00:00.00000${changes++}Z")
            return json(200, body.toString())
        }

        private fun commit(write: JSONObject): MockResponse {
            val update = write.getJSONObject("update")
            val path = "/v1/" + update.getString("name")
            val old = documents[path]
            val condition = write.getJSONObject("currentDocument")
            val version = condition.optString("updateTime").ifEmpty { null }
            if (condition.opt("exists") == false && old != null) return json(409, """{"error":{"status":"ALREADY_EXISTS"}}""")
            if (version != null && (old == null || Instant.parse(old.optString("updateTime")) != Instant.parse(version))) return json(400, """{"error":{"status":"FAILED_PRECONDITION"}}""")
            val time = "2026-01-01T00:00:00.00000${changes++}Z"
            documents[path] = update.put("updateTime", time)
            return json(200, """{"writeResults":[{"updateTime":"$time"}]}""")
        }

        private fun json(status: Int, body: String) = MockResponse().setResponseCode(status).setBody(body)
    }

    private fun with(work: suspend (VentusCloud, Service) -> Unit) = MockWebServer().use { server ->
        val service = Service()
        server.dispatcher = service
        val at = server.url("").toString().trimEnd('/')
        runBlocking { work(VentusCloud(keys, "$at/accounts", "$at/token", "$at/v1", "$at/photos", "$at/site"), service) }
    }

    private suspend fun messageOf(work: suspend () -> Unit): CloudProblem {
        try {
            work()
        } catch (error: CloudProblem) {
            return error
        }
        fail("expected a problem")
        throw AssertionError()
    }

    @Test
    fun signsInAndExplainsProblemsInPlainWords() = with { cloud, _ ->
        assertEquals("u1", cloud.signIn("a@b.co", "right").uid)
        assertEquals("Incorrect email or password.", messageOf { cloud.signIn("a@b.co", "wrong") }.message)
        assertTrue(messageOf { cloud.refresh("u1", "a@b.co", "old") }.signInAgain)
    }

    @Test
    fun savesOverTheVersionItReadAndNeverOverANewerOne() = with { cloud, service ->
        val session = cloud.signIn("a@b.co", "right")
        val empty = cloud.read(session, "tabs")
        assertNull(empty.version)
        assertNotNull(cloud.write(session, "tabs", "first", over = empty))
        assertNull("another device saved first", cloud.write(session, "tabs", "lost", over = empty))
        val first = cloud.read(session, "tabs")
        assertEquals("first", first.data)
        assertNotNull(cloud.write(session, "tabs", "second", over = first))
        assertNull(cloud.write(session, "tabs", "lost", over = first))
        assertEquals("second", cloud.read(session, "tabs").data)
        val saved = service.documents.getValue("/v1/projects/ventus-test/databases/(default)/documents/users/u1/sync/tabs").getJSONObject("fields")
        assertEquals("second", saved.getJSONObject("data").getString("stringValue"))
        assertTrue(saved.getJSONObject("updated_at").getString("integerValue").toLong() > 0)
    }

    @Test
    fun keepsAProfile() = with { cloud, _ ->
        val session = cloud.signIn("a@b.co", "right")
        assertNull(cloud.profile(session))
        val profile = VentusProfile("a@b.co", "ann", "Ann Lee", "2000-01-02", "Hello", "https://x.co/p.jpg", "ID")
        cloud.saveProfile(session, profile)
        assertEquals(profile, cloud.profile(session))
    }

    @Test
    fun deletesTheAccountAndNothingFillsItAgain() = with { cloud, service ->
        val session = cloud.signIn("a@b.co", "right")
        assertFalse(cloud.hasPassword(session))
        cloud.saveProfile(session, VentusProfile("a@b.co", photoUrl = "https://res.cloudinary.com/photocloud/image/upload/me.jpg"))
        SyncKind.entries.forEach { assertNotNull(cloud.write(session, it.name.lowercase(), "data", CloudDocument(null, null))) }
        assertEquals(6, service.documents.size)

        service.cleans = false
        assertTrue(messageOf { cloud.deleteAccount(session) }.message.contains("nothing was deleted"))
        assertEquals(6, service.documents.size)
        assertTrue(service.exists)

        service.cleans = true
        cloud.deleteAccount(session)
        assertFalse(service.exists)
        assertTrue(service.documents.isEmpty())
        assertTrue(messageOf { cloud.write(session, "tabs", "again", CloudDocument(null, null)) }.signInAgain)
        assertTrue(service.documents.isEmpty())
    }

    @Test
    fun anAccountWithoutAPhotoNeedsNoWebsite() = with { cloud, service ->
        val session = cloud.signIn("a@b.co", "right")
        cloud.saveProfile(session, VentusProfile("a@b.co", photoUrl = "https://lh3.googleusercontent.com/a/me"))
        service.cleans = false
        cloud.deleteAccount(session)
        assertTrue(!service.exists && service.documents.isEmpty())
    }

    @Test
    fun aReportSaysNothingAboutWhoSentIt() = with { cloud, service ->
        cloud.report("ai_answer", "Wrong or misleading", JSONObject().put("answer", "The moon is a cheese"))
        assertTrue(service.documents.keys.single().contains("/projects/ventus-logs/"))
        val fields = service.documents.values.single().getJSONObject("fields")
        assertEquals("ai_answer", fields.getJSONObject("kind").getString("stringValue"))
        assertTrue(fields.getJSONObject("context").getString("stringValue").contains("cheese"))
        listOf("uid", "email", "deviceId").forEach { assertEquals("", fields.getJSONObject(it).getString("stringValue")) }
    }

    @Test
    fun onlyItsOwnPageCanAnswerAGoogleSignIn() = runBlocking {
        GoogleSignIn(keys, state = "s3cret").use { page ->
            val host = page.url.removePrefix("http://").trimEnd('/')
            val body = """{"uid":"u1","email":"a@b.co","id_token":"id","refresh_token":"re","display_name":"Ann","photo_url":""}"""
            fun post(state: String, origin: String, to: String = host) =
                page.reply(GoogleSignIn.Incoming("POST /complete?state=$state HTTP/1.1", mapOf("host" to to, "origin" to origin), body)).first
            assertEquals("403 Forbidden", post("s3cret", "https://evil.example"))
            assertEquals("403 Forbidden", post("guess", "http://$host"))
            assertEquals("403 Forbidden", post("s3cret", "http://$host", to = "evil.example"))
            assertFalse(page.answer.isCompleted)
            assertEquals("200 OK", post("s3cret", "http://$host"))
            assertEquals("Ann", page.answer.await()?.name)
        }
    }
}
