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
    private val keys = CloudKeys("key", "ventus-test", "", "", "", "")

    /** Answers like the real account service and database, and keeps what is saved in [documents]. */
    private class Service : Dispatcher() {
        val documents = HashMap<String, JSONObject>()
        private var changes = 0

        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.requestUrl!!.encodedPath
            val body = parseObject(request.body.readUtf8())
            return when {
                path.endsWith(":signInWithPassword") ->
                    if (body.optString("password") == "right") json(200, """{"localId":"u1","email":"a@b.co","idToken":"id","refreshToken":"re","expiresIn":"3600"}""")
                    else json(400, """{"error":{"message":"INVALID_LOGIN_CREDENTIALS"}}""")
                path.endsWith("/token") -> json(400, """{"error":{"message":"TOKEN_EXPIRED"}}""")
                request.getHeader("Authorization") != "Bearer id" -> json(401, "{}")
                request.method == "GET" -> documents[path]?.let { json(200, it.toString()) } ?: json(404, "{}")
                else -> save(path, body)
            }
        }

        private fun save(path: String, body: JSONObject): MockResponse {
            if (path.endsWith(":commit")) return commit(body.getJSONArray("writes").getJSONObject(0))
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
        runBlocking { work(VentusCloud(keys, "$at/accounts", "$at/token", "$at/v1", "$at/photos"), service) }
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
