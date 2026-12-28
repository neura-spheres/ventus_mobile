package com.ardia.android.account

import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Run between the two desktop android_history_round_trip invocations. Local emulators only. */
class DesktopHistoryTest {
    @Test
    fun aMissingNameIsNotADeviceRename() {
        val listed = TabsBook.parse("""{"devices":{"pc":{},"phone":{"name":" "}}}""")
        assertEquals(2, listed.size)
        assertTrue(listed.all { it.name.isBlank() })
    }

    @Test
    fun labelsDoNotMultiplyWithVisitsOrCauseRepeatUploads() {
        val now = 1_800_000_000_000L
        val ids = listOf(UUID.randomUUID().toString(), UUID.randomUUID().toString())
        val names = ids.zip(listOf("Desktop Test", "Pixel Test")).toMap()
        val visits = (0 until 1000).map {
            CloudVisit("https://news.example.test/articles/reading-list/story-$it",
                "An example page title for a saved history entry $it", now - it, device = ids[it % 2])
        }
        val book = HistoryBook(visits, names = names)
        val full = book.json()
        val size = full.toByteArray().size
        val overhead = size - book.copy(names = emptyMap()).json().toByteArray().size
        assertEquals(2, Regex("device_name").findAll(full).count())
        assertTrue(overhead in 1..128)
        val parsed = HistoryBook.parse(full)
        assertEquals(book, parsed)
        assertTrue(book.copy(names = emptyMap()).news(parsed, emptyList()).isEmpty())
        var tabs: String? = null
        for (id in ids) {
            val local = visits.filter { it.device == id }.take(LIVE_VISITS)
            val open = local.take(5).map { SavedTab(it.url, it.title, null, false, it.visitedAt) }
            tabs = TabsBook.with(tabs, id, DeviceTabs(id, names.getValue(id), "android", now, open, local), now)
        }
        assertTrue(TabsBook.parse(tabs).all { device -> device.visits.all { it.device == device.id } })
    }

    @Test
    fun exchangeVisitsWithWindows() = runBlocking {
        val dir = System.getenv("VENTUS_HISTORY_EXCHANGE")
        assumeTrue(dir != null)
        val info = JSONObject(File(dir, "history-test.json").readText())
        val keys = CloudKeys("demo", info.getString("project"), "", "", "", "")
        val auth = "http://127.0.0.1:9399"
        val cloud = VentusCloud(keys, "$auth/identitytoolkit.googleapis.com/v1/accounts",
            "$auth/securetoken.googleapis.com/v1/token", "http://127.0.0.1:8380/v1")
        val session = cloud.signIn(info.getString("email"), "throwaway-1")
        val history = cloud.read(session, "history")
        val tabs = cloud.read(session, "tabs")
        val pc = TabsBook.parse(tabs.data).single()
        val book = HistoryBook.parse(history.data)
        assertEquals(info.getString("id"), pc.id)
        assertEquals(info.getString("name"), pc.name)
        assertEquals(pc.name, book.names[pc.id])
        assertEquals("https://pc.test/live", pc.visits.single().url)
        assertEquals(41, book.visits.size)
        assertTrue((pc.visits + book.visits).all { it.device == pc.id })

        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val name = "Pixel Test"
        val visits = (0..LIVE_VISITS).map { CloudVisit("https://phone.test/$it", "Phone", now - it - 1, device = id) }
        val here = HistoryBook(visits + pc.visits, names = mapOf(id to name))
        assertEquals(visits, here.localNews(id, book, emptyList()))
        val all = here.merge(book, now)
        val payload = all.json()
        assertEquals(83, all.visits.size)
        assertEquals(2, Regex("device_name").findAll(payload).count())
        assertNotNull(cloud.write(session, "history", payload, history))
        val live = CloudVisit("https://phone.test/live", "Live", now, device = id)
        val local = HistoryBook(all.visits + live)
        val pending = local.localNews(id, HistoryBook.parse(payload), pc.visits)
        assertEquals(listOf(live), pending)
        val phone = DeviceTabs(id, name, "android", now, emptyList(), pending)
        val merged = TabsBook.with(tabs.data, id, phone, now)
        assertNotNull(cloud.write(session, "tabs", merged, tabs))
        val listed = TabsBook.parse(merged).single { it.id == id }
        assertTrue(listed.showsSame(phone))
        assertTrue(local.news(HistoryBook.parse(payload), listed.visits).isEmpty())
    }
}
