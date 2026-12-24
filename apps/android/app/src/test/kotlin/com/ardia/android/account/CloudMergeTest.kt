package com.ardia.android.account

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same cases as the desktop's cloud_merge.rs, so both sides keep to the same rules. */
class CloudMergeTest {
    private val now = 1_800_000_000_000

    private fun mark(id: String, url: String, title: String = url, folder: String? = null, created: Long = 1, edited: Long = 0) =
        CloudBookmark(id, url, title, folderId = folder, createdAt = created, editedAt = edited)

    private fun folder(id: String, name: String, edited: Long = 0) = CloudFolder(id, name, null, 0, 1, edited)

    @Test
    fun `renames and moves reach a device that has the bookmark`() {
        val old = BookmarkBook(listOf(mark("1", "https://one.test/"), mark("2", "https://two.test/")))
        val phone = old.copy(bookmarks = listOf(old.bookmarks[0].copy(title = "Renamed", folderId = "f", editedAt = 9), old.bookmarks[1]), folders = listOf(folder("f", "Work")), bar = listOf(BarEntry("f", true)), barAt = 9)
        val desktop = old.copy(bookmarks = listOf(old.bookmarks[0], old.bookmarks[1].copy(title = "Second", editedAt = 8)))
        for (merged in listOf(phone.merge(desktop, now), desktop.merge(phone, now))) {
            assertEquals(mapOf("Renamed" to "f", "Second" to null), merged.bookmarks.associate { it.title to it.folderId })
            assertEquals(listOf(BarEntry("f", true)), merged.bar)
        }
        assertEquals("Home", phone.merge(phone.copy(folders = listOf(folder("f", "Home", edited = 20))), now).folders.single().name)
    }

    @Test
    fun `deleted bookmarks stay deleted until they are added again`() {
        val both = BookmarkBook().add("1", "https://one.test/", "One", null, now - 50)
        val removed = both.remove("1", now - 10)
        assertFalse(removed.json().contains("one.test"))
        assertTrue(removed.merge(both, now).bookmarks.isEmpty())
        assertTrue(both.merge(removed, now).bookmarks.isEmpty())
        val again = both.merge(removed, now).add("9", "https://one.test/", "One", null, now - 90)
        assertEquals("9", again.merge(removed, now).bookmarks.single().id)
    }

    @Test
    fun `a page bookmarked on both devices becomes one`() {
        val a = BookmarkBook(listOf(mark("b", "https://one.test/")))
        val b = BookmarkBook(listOf(mark("a", "https://one.test/")), bar = listOf(BarEntry("a", false)), barAt = 3)
        val c = a.copy(bar = listOf(BarEntry("b", false)), barAt = 5)
        assertEquals(listOf("a"), a.merge(b, now).bookmarks.map { it.id })
        assertEquals(listOf(BarEntry("a", false)), b.merge(c, now).bar)
    }

    @Test
    fun `a folder survives when the other device never filed the bookmark`() {
        val filed = BookmarkBook(listOf(mark("a", "https://one.test/").copy(folderId = "f")), listOf(CloudFolder("f", "Reading", null, 0, now - 90, 0)))
        val loose = BookmarkBook(listOf(mark("b", "https://one.test/")))
        assertEquals("f", loose.merge(filed, now).bookmarks.single().folderId)
        assertEquals("f", filed.merge(loose, now).bookmarks.single().folderId)
    }

    @Test
    fun `unsafe or broken items from the cloud are left out`() {
        val cloud = """{"bookmarks":[{"id":"1","url":"javascript:alert(1)","title":"x","position":0,"created_at":1},{"id":"2","url":"https://ok.test/","title":"ok","favicon":"file:///c:/x","folder_id":"gone","position":0,"created_at":1},{"id":"3"}]}"""
        val merged = BookmarkBook().merge(BookmarkBook.parse(cloud), now)
        assertEquals("ok", merged.bookmarks.single().title)
        assertEquals(null, merged.bookmarks.single().favicon)
        assertEquals(null, merged.bookmarks.single().folderId)
        assertEquals(BookmarkBook(), BookmarkBook.parse("not json"))
        assertEquals(merged, BookmarkBook.parse(merged.json()))
    }

    @Test
    fun `deleted history stays deleted and later visits stay`() {
        val one = CloudVisit("https://one.test/", "One", now - 5000)
        val later = CloudVisit("https://later.test/", "Later", now + 500)
        val phone = HistoryBook(listOf(one, later))
        val desktop = HistoryBook(deleted = listOf(DeletedSpan(0, now + 80_000_000)))
        val merged = phone.merge(HistoryBook.parse(desktop.json()), now)
        assertEquals(listOf(later), merged.visits)
        assertEquals(listOf(DeletedSpan(0, now + 1)), merged.deleted)
        assertEquals(listOf(later), merged.merge(phone, now).visits)
        assertEquals(1, HistoryBook(listOf(one)).merge(HistoryBook(listOf(one)), now).visits.size)
    }

    @Test
    fun `deleted spans are joined and limited`() {
        fun spans(vararg pairs: Pair<Long, Long>) = pairs.map { DeletedSpan(it.first, it.second) }
        assertEquals(spans(1L to 4L, 5L to 9L), joinSpans(spans(5L to 9L, 1L to 3L, 3L to 4L, 6L to 7L, 8L to 8L)))
        val kept = joinSpans((0L until 600L).map { DeletedSpan(1000 + it * 2, 1001 + it * 2) } + DeletedSpan(0, 900))
        assertEquals(500, kept.size)
        assertEquals(DeletedSpan(0, 900), kept.first())
    }

    @Test
    fun `each device changes only its own tabs`() {
        val tab = SavedTab("https://one.test/", "One", null, false, 5)
        val phone = DeviceTabs("phone", "Phone", "android", now, listOf(tab, tab.copy(url = "about:blank")))
        val desktop = TabsBook.with(null, "desktop", phone.copy(id = "desktop", name = "Desktop"), now)
        val both = TabsBook.with(desktop, "phone", phone, now)
        assertEquals(setOf("Desktop", "Phone"), TabsBook.parse(both).map { it.name }.toSet())
        assertEquals(listOf(tab), TabsBook.parse(both).first { it.id == "phone" }.tabs)
        assertEquals(listOf("desktop"), TabsBook.parse(TabsBook.with(both, "phone", null, now)).map { it.id })
        assertTrue(phone.showsSame(phone.copy(updatedAt = 9, tabs = phone.tabs.map { it.copy(lastActiveAt = 9) })))
        assertFalse(phone.showsSame(phone.copy(tabs = emptyList())))
        assertTrue(TabsBook.parse(TabsBook.with(both, "phone", null, now + 100L * 24 * 60 * 60 * 1000)).isEmpty())
    }

    @Test
    fun `settings follow the last change and keep what only desktop knows`() {
        val cloud = JSONObject("""{"appearance":{"theme":"dark","accent_color":"#fff"},"search":{"default_engine":"bing","suggestions_enabled":true},"settings_rev":$now,"ai":{"x":1}}""")
        val base = SharedSettings("light", "google", true)
        assertEquals(SharedSettings("dark", "bing", true), SharedSettings.settle(base, SharedSettings.cloud(cloud), null))
        val settled = SharedSettings.settle(base.copy(engine = "duckduckgo"), SharedSettings.cloud(cloud), base)
        assertEquals(SharedSettings("dark", "duckduckgo", true), settled)
        val written = JSONObject(SharedSettings.write(cloud, settled, 5))
        assertEquals(now + 1, written.getLong("settings_rev"))
        assertEquals("#fff", written.getJSONObject("appearance").getString("accent_color"))
        assertEquals(1, written.getJSONObject("ai").getInt("x"))
        assertEquals(base, SharedSettings.saved(base.json()))
    }

    @Test
    fun `an older ventus skips the history markers`() {
        val lines = JSONArray(HistoryBook(deleted = listOf(DeletedSpan(0, 9))).json())
        assertEquals("", lines.getJSONObject(0).getString("url"))
        assertEquals(9L, lines.getJSONObject(0).getLong("until"))
    }
}
