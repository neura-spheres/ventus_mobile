package com.ardia.android.account

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same cases as the desktop's cloud_merge.rs, so both sides keep to the same rules. */
class CloudMergeTest {
    @Test
    fun `only local visits can ride with tabs and names survive history compaction`() {
        val here = CloudVisit("https://a.test/", "A", 10, device = "phone")
        val book = HistoryBook(listOf(here, here.copy(visitedAt = 9), here.copy(visitedAt = 8, device = "pc"), here.copy(visitedAt = 7, device = "")), names = mapOf("phone" to "Pixel"))
        assertEquals(listOf(10L, 9L), book.localNews("phone", HistoryBook(), emptyList()).map { it.visitedAt })
        assertEquals(book, HistoryBook.parse(book.json()))
        assertEquals(1, Regex("device_name").findAll(book.json()).count())
    }

    private fun visit(id: Long, at: Long) = CloudVisit("https://a.test/$id", "", at, id, device = "phone")

    @Test
    fun `history does not follow into another account`() {
        val note = JSONObject()
        // The last one comes from a device whose clock runs ahead.
        val old = listOf(visit(3, 900), visit(2, 20), visit(1, 10))
        note.changeAccount("first", emptyList(), 20)
        assertTrue("the first account gets what is here", old.all(note::ownsVisit))
        note.put("spans", "x")
        note.changeAccount("first", old, 25)
        assertTrue(note.has("spans") && old.all(note::ownsVisit))

        note.changeAccount("second", old, 30)
        assertFalse(note.has("spans"))
        assertTrue(old.none(note::ownsVisit))
        assertTrue("also when the clock was set back", note.ownsVisit(visit(4, 5)))
        assertTrue("an id that came back", note.ownsVisit(visit(1, 901)))
        note.changeAccount("first", old + visit(4, 40), 50)
        assertTrue((old + visit(4, 40)).none(note::ownsVisit))
    }

    @Test
    fun `an account deletes only its own visits`() = runBlocking {
        val note = JSONObject().put("account", "first")
        val old = listOf(visit(3, 50), visit(2, 30), visit(1, 10))
        note.changeAccount("second", old, 60)
        val here = (old + visit(4, 70) + visit(5, 40) + visit(6, 35) + visit(7, 5)).sortedByDescending { it.visitedAt }
        val removed = mutableListOf<Long>()
        applyHistoryDeletions(listOf(DeletedSpan(0, 65)), note::ownsVisit, 1000, { here }) { removed += it }
        assertEquals(listOf(5L, 6L, 7L), removed)
        assertEquals(old + visit(4, 70), (old + here.filter { it.id >= 4 && it.id !in removed }))
    }

    @Test
    fun localClearsNeverQueueRemoteDeletions() {
        val signedIn = AccountState(signedIn = true)
        assertTrue(signedIn.syncsHistory(false))
        assertFalse(signedIn.syncsHistory(true))
        assertFalse(signedIn.copy(on = setOf(SyncKind.Tabs)).syncsHistory(false))
        assertFalse(AccountState().syncsHistory(false))
    }

    @Test
    fun targetedDeletionPreservesOtherPagesAtTheSameMillisecond() {
        val first = visit(1, 10)
        val second = visit(2, 10)
        val later = first.copy(visitedAt = 11)
        val marker = DeletedSpan.page(first.url, 10, 11)
        val serialized = HistoryBook(deleted = listOf(marker)).json()
        assertFalse(serialized.contains(first.url))
        assertFalse("old clients must never delete a whole millisecond", serialized.contains("until"))
        val gone = HistoryBook.parse(serialized)
        assertEquals(listOf(marker), gone.deleted)
        val both = HistoryBook(listOf(first, second, later))
        assertEquals(listOf(later, second), both.merge(gone, 20).visits)
        assertEquals(listOf(later, second), gone.merge(both, 20).visits)
        assertEquals(2, joinSpans(listOf(marker, DeletedSpan.page(second.url, 10, 11))).size)
    }

    @Test
    fun deletionsTraverseAllPagesEvenAfterFillingTheUploadWindow() = runBlocking {
        val url = "https://frequent.test/"
        val visits = (1L..2100L).map { visit(it, it).copy(url = url) }.reversed() + visit(0, 1)
        val removed = mutableListOf<Long>()
        suspend fun apply(span: DeletedSpan) {
            removed.clear()
            applyHistoryDeletions(listOf(span), { true }, 1000, { last ->
                visits.dropWhile { last != null && it.id >= last.id }.take(1000)
            }) { removed += it }
        }
        apply(DeletedSpan(2, 3))
        assertEquals(listOf(2L), removed)
        apply(DeletedSpan.page(url, 0, 2100))
        assertEquals((2099L downTo 1L).toList(), removed)
    }

    @Test
    fun changingDuplicateTabCountsRequiresAnUpload() {
        val tab = SavedTab("https://example.test/", "Example", null, false, 10)
        val one = DeviceTabs("id", "phone", "android", 10, listOf(tab))
        val two = one.copy(tabs = listOf(tab, tab))
        assertFalse(two.showsSame(one))
        assertFalse(one.showsSame(two))
        assertTrue(two.showsSame(two.copy(tabs = listOf(tab.copy(title = "New"), tab))))
    }

    @Test
    fun `visits behind those of an earlier account are found`() = runBlocking {
        val all = (1L..10L).map { visit(it, it) }.reversed()
        var pages = 0
        suspend fun read(until: Long, owns: (CloudVisit) -> Boolean) = readVisits(until, 3, owns) { last ->
            pages++
            all.filter { last == null || it.visitedAt < last.visitedAt }.take(3)
        }
        assertEquals(3, read(1) { true }.size)
        assertEquals(1, pages)
        assertEquals(6, read(6) { false }.size)
        assertEquals(9, read(5) { false }.size)
        assertEquals(all, read(0) { false })
    }

    @Test
    fun `a device names itself, and an old name does not replace it`() {
        val known = joinLabels(emptyMap(), mapOf("pc" to "Desk", "" to "x", "tablet" to " "), live = true)
        assertEquals(mapOf("pc" to "Desk"), known)
        assertEquals(mapOf("pc" to "Desk", "old" to "Laptop"), joinLabels(known, mapOf("pc" to "Before", "old" to "Laptop"), live = false))
        assertEquals("Renamed", joinLabels(known, mapOf("pc" to "Renamed"), live = true)["pc"])
    }

    @Test
    fun `what desktop says about its devices stays, and both apps cut at the same visit`() {
        // The form desktop writes. See json() in its src/storage/cloud_merge.rs.
        val desktop = HistoryBook.parse("""[{"id":0,"url":"https://a.test/","title":"A","visited_at":10,"device":"pc","device_name":"Desk","platform":"windows"}]""")
        val first = JSONArray(HistoryBook(names = desktop.names).merge(desktop, now).json()).getJSONObject(0)
        assertEquals("Desk windows", first.getString("device_name") + " " + first.getString("platform"))

        val long = HistoryBook((1L..1000L).map { CloudVisit("https://p.test/" + "x".repeat(1500), "", it, device = "pc") })
        val named = long.copy(names = mapOf("pc" to "n".repeat(80)), platforms = mapOf("pc" to "windows"))
        assertEquals(HistoryBook.parse(long.json()).visits, HistoryBook.parse(named.json()).visits)
    }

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
    fun `the bookmark button turns a page on and off`() {
        val twice = BookmarkBook(listOf(mark("a", "https://one.test/"), mark("b", "https://one.test"), mark("c", "https://two.test/")))
        assertTrue(twice.holds("https://one.test"))
        val off = twice.removePage("https://one.test/", now)
        assertFalse(off.holds("https://one.test"))
        assertEquals(listOf("c"), off.merge(twice, now).bookmarks.map { it.id })
        assertTrue(off.add("d", "https://one.test/", "One", null, now).merge(off, now).holds("https://one.test/"))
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
    fun `the same import on two devices settles on one time`() {
        fun book(id: String, created: Long) = BookmarkBook(
            listOf(mark("same", "https://one.test/", folder = "f", created = created), mark(id, "https://two.test/", folder = "f", created = created)),
            listOf(CloudFolder("f", "Imported", null, 0, created, 0)),
        )
        val a = book("a", now - 90)
        val b = book("b", now - 50)
        val merged = a.merge(b, now)
        assertEquals(book("a", now - 50), merged)
        assertEquals(merged, b.merge(a, now))
        for (old in listOf(a, b, merged)) {
            assertEquals(merged, merged.merge(old, now))
            assertEquals(merged, old.merge(merged, now))
        }
    }

    @Test
    fun `a folder survives when the other device never filed the bookmark`() {
        val filed = BookmarkBook(listOf(mark("a", "https://one.test/").copy(folderId = "f")), listOf(CloudFolder("f", "Reading", null, 0, now - 90, 0)))
        val loose = BookmarkBook(listOf(mark("b", "https://one.test/")))
        assertEquals("f", loose.merge(filed, now).bookmarks.single().folderId)
        assertEquals("f", filed.merge(loose, now).bookmarks.single().folderId)
        // Filed in two places at the same moment: both devices settle on one of them, the same one.
        val other = BookmarkBook(listOf(mark("a", "https://one.test/").copy(folderId = "g")), listOf(CloudFolder("g", "Later", null, 0, now - 90, 0)))
        assertEquals("g", other.merge(filed, now).bookmarks.single().folderId)
        assertEquals("g", filed.merge(other, now).bookmarks.single().folderId)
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
    fun `a visit keeps its device everywhere`() {
        val known = CloudVisit("https://one.test/", "One", now - 5, device = "pc")
        val unknown = known.copy(device = "")
        val phone = CloudVisit("https://two.test/", "Two", now - 9, device = "phone")
        val both = HistoryBook(listOf(known, phone))
        assertEquals(both, HistoryBook.parse(both.json()))
        assertFalse(HistoryBook(listOf(unknown)).json().contains("device"))
        fun read(id: String) = HistoryBook.parse("""[{"url":"https://one.test/","visited_at":1,"device":"$id"}]""").visits.single().device
        assertEquals("x".repeat(64), read("x".repeat(64)))
        assertEquals("", read("x".repeat(65)))

        // An older Ventus saves the history without the devices. They come back from whoever knows them.
        val old = HistoryBook(listOf(unknown, phone.copy(device = "")))
        assertEquals(both, old.merge(both, now))
        assertEquals(both, both.merge(old, now))
        assertEquals("the first one stays", both, both.merge(HistoryBook(listOf(known.copy(device = "other"))), now))

        // Or old and new versions would answer each other for ever.
        assertTrue(both.news(old, emptyList()).isEmpty())
        assertTrue(old.news(HistoryBook(), both.visits).isEmpty())
        fun listed(book: HistoryBook) = DeviceTabs("phone", "Phone", "android", now, emptyList(), book.visits)
        assertTrue(listed(old).showsSame(listed(both)))
    }

    @Test
    fun `visits listed with the tabs of a device were made there`() {
        fun entry(id: String) = DeviceTabs(id, "PC", "windows", now, emptyList(), listOf(CloudVisit("https://one.test/", "One", now - 5)))
        fun read(id: String) = TabsBook.parse(TabsBook.with(null, id, entry(id), now)).single().visits.single().device
        assertEquals("pc", read("pc"))
        assertEquals("", read("x".repeat(65)))
    }

    @Test
    fun `deleted spans are joined and limited`() {
        fun spans(vararg pairs: Pair<Long, Long>) = pairs.map { DeletedSpan(it.first, it.second) }
        assertEquals(spans(1L to 4L, 5L to 9L), joinSpans(spans(5L to 9L, 1L to 3L, 3L to 4L, 6L to 7L, 8L to 8L)))
        val kept = joinSpans((0L until 5000L).map { DeletedSpan(1000 + it * 2, 1001 + it * 2) } + DeletedSpan(0, 900))
        assertEquals(4000, kept.size)
        assertEquals(DeletedSpan(0, 900), kept.first())
        assertEquals("the oldest go first", DeletedSpan(3002, 3003), kept[1])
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
        val listed = TabsBook.parse(both).first { it.id == "phone" }
        assertTrue("a title that blinks is no upload", listed.showsSame(phone.copy(tabs = listOf(tab.copy(title = "(1) ${tab.title}")))))
        assertFalse(listed.showsSame(phone.copy(tabs = listOf(tab), visits = listOf(CloudVisit("https://new.test/", "", now)))))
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
        // Not uploaded yet, for example offline: the change here is still news the next time.
        val here = settled.copy(theme = "dark")
        val there = SharedSettings("dark", "bing", true)
        val agreed = SharedSettings.agreed(here, there, base)
        assertEquals(SharedSettings("dark", "google", true), agreed)
        assertEquals(settled, SharedSettings.settle(here, there, agreed))
        assertEquals(settled, SharedSettings.agreed(here, settled, agreed))
    }

    @Test
    fun `an older ventus skips the history markers`() {
        val lines = JSONArray(HistoryBook(deleted = listOf(DeletedSpan(0, 9))).json())
        assertEquals("", lines.getJSONObject(0).getString("url"))
        assertEquals(9L, lines.getJSONObject(0).getLong("until"))
    }

    @Test
    fun onlyVisitsNobodyKnowsTravelWithTheTabs() {
        fun visit(at: Long) = CloudVisit("https://p.test/$at", "", at)
        val here = HistoryBook((1L..400L).map(::visit))
        assertEquals(listOf(398L, 400L), here.news(HistoryBook((1L..397L).map(::visit)), listOf(visit(399))).map { it.visitedAt })
        // An older Ventus keeps the newest 150 only. The rest is not sent again and again.
        assertEquals(emptyList<CloudVisit>(), here.news(HistoryBook((251L..400L).map(::visit)), emptyList()))
        assertEquals(400, here.news(HistoryBook(), emptyList()).size)
    }

    @Test
    fun aLongHistoryStaysBelowTheLimitOfARecord() {
        val long = HistoryBook((1L..1000L).map { CloudVisit("https://p.test/" + "x".repeat(1500), "", it) }, listOf(DeletedSpan(1, 2)))
        val text = long.json()
        assertTrue(text.length < 700_000)
        assertEquals(long.deleted, HistoryBook.parse(text).deleted)
    }

    @Test
    fun aBookmarkSavedWithoutHttpsArrives() {
        val desktop = """{"bookmarks":[{"id":"a","url":"www.example.com/x","title":"X","position":0,"created_at":1},{"id":"b","url":"not a page","title":"Y","position":0,"created_at":1}]}"""
        assertEquals(listOf("https://www.example.com/x"), BookmarkBook().merge(BookmarkBook.parse(desktop), 5).bookmarks.map { it.url })
    }

    @Test
    fun theNewestOrderWinsAsAWhole() {
        val a = CloudBookmark("a", "https://a.test/", "A", position = 0, createdAt = 1)
        val b = CloudBookmark("b", "https://b.test/", "B", position = 1, createdAt = 1)
        val moved = BookmarkBook(listOf(a.copy(position = 1), b.copy(position = 0)), barAt = 9)
        assertEquals(listOf("b", "a"), BookmarkBook(listOf(a, b), barAt = 3).merge(moved, 10).bookmarks.sortedBy { it.position }.map { it.id })
        assertEquals(listOf("a", "b"), BookmarkBook(listOf(a, b), barAt = 10).merge(moved, 10).bookmarks.sortedBy { it.position }.map { it.id })
    }
}
