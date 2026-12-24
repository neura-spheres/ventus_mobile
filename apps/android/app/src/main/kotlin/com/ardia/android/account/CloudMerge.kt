package com.ardia.android.account

import java.security.MessageDigest
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

// The same rules and the same JSON as Ventus for desktop (src/storage/cloud_merge.rs): the newest
// edit wins, and a deletion leaves a marker so an old copy elsewhere can't bring the item back.
// Change both together.

private const val KEEP_DELETIONS_MS = 365L * 24 * 60 * 60 * 1000
private const val MOST_HISTORY_DELETIONS = 500
internal const val UPLOADED_HISTORY = 150

internal fun isWebUrl(url: String?): Boolean = url?.toHttpUrlOrNull() != null

internal fun bookmarkKey(url: String): String =
    MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }

private fun JSONObject.textOrNull(name: String): String? = opt(name) as? String

private fun JSONArray?.objects(): List<JSONObject> = this?.let { list -> (0 until list.length()).mapNotNull { list.optJSONObject(it) } }.orEmpty()

internal fun parseObject(text: String?): JSONObject = runCatching { JSONObject(text.orEmpty()) }.getOrDefault(JSONObject())

internal data class CloudBookmark(
    val id: String,
    val url: String,
    val title: String,
    val favicon: String? = null,
    val folderId: String? = null,
    val position: Int = 0,
    val createdAt: Long,
    val iconOnly: Boolean = false,
    val editedAt: Long = 0,
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("url", url).put("title", title).put("favicon", favicon ?: JSONObject.NULL)
        .put("folder_id", folderId ?: JSONObject.NULL).put("position", position).put("created_at", createdAt).put("icon_only", iconOnly).put("edited_at", editedAt)

    companion object {
        fun of(item: JSONObject): CloudBookmark? {
            return CloudBookmark(
                id = item.textOrNull("id") ?: return null,
                url = item.textOrNull("url") ?: return null,
                title = item.textOrNull("title") ?: return null,
                favicon = item.textOrNull("favicon"),
                folderId = item.textOrNull("folder_id"),
                position = item.optInt("position"),
                createdAt = item.optLong("created_at"),
                iconOnly = item.optBoolean("icon_only"),
                editedAt = item.optLong("edited_at"),
            )
        }
    }
}

internal data class CloudFolder(val id: String, val name: String, val parentId: String?, val position: Int, val createdAt: Long, val editedAt: Long) {
    fun json(): JSONObject = JSONObject().put("id", id).put("name", name).put("parent_id", parentId ?: JSONObject.NULL)
        .put("position", position).put("created_at", createdAt).put("edited_at", editedAt)

    companion object {
        fun of(item: JSONObject): CloudFolder? {
            return CloudFolder(
                id = item.textOrNull("id") ?: return null,
                name = item.textOrNull("name") ?: return null,
                parentId = item.textOrNull("parent_id"),
                position = item.optInt("position"),
                createdAt = item.optLong("created_at"),
                editedAt = item.optLong("edited_at"),
            )
        }
    }
}

internal data class BarEntry(val id: String, val folder: Boolean)

internal data class BookmarkBook(
    val bookmarks: List<CloudBookmark> = emptyList(),
    val folders: List<CloudFolder> = emptyList(),
    val deleted: Map<String, Long> = emptyMap(),
    val bar: List<BarEntry> = emptyList(),
    val barAt: Long = 0,
) {
    fun json(): String = JSONObject()
        .put("bookmarks", JSONArray(bookmarks.map { it.json() }))
        .put("folders", JSONArray(folders.map { it.json() }))
        .put("deleted", JSONObject(deleted))
        .put("bar", JSONObject().put("order", JSONArray(bar.map { JSONObject().put("id", it.id).put("folder", it.folder) })).put("at", barAt))
        .toString()

    fun add(id: String, url: String, title: String, favicon: String?, now: Long): BookmarkBook {
        if (bookmarks.any { it.url == url }) return this
        val item = CloudBookmark(
            id = id,
            url = url,
            title = title,
            favicon = favicon?.takeIf(::isWebUrl),
            position = (bookmarks.minOfOrNull { it.position } ?: 0) - 1,
            createdAt = now,
            // Newer than its own deletion, even if that came from a device whose clock runs ahead.
            editedAt = deleted[bookmarkKey(url)]?.plus(1) ?: 0,
        )
        return copy(bookmarks = bookmarks + item)
    }

    fun remove(id: String, now: Long): BookmarkBook {
        val gone = bookmarks.firstOrNull { it.id == id } ?: return this
        val rest = bookmarks - gone
        if (rest.any { it.url == gone.url }) return copy(bookmarks = rest)
        return copy(bookmarks = rest, deleted = deleted + (bookmarkKey(gone.url) to maxOf(now, gone.createdAt, gone.editedAt)))
    }

    fun merge(other: BookmarkBook, now: Long): BookmarkBook {
        val gone = (deleted.keys + other.deleted.keys).associateWith { maxOf(deleted[it] ?: 0, other.deleted[it] ?: 0) }.filterValues { it > now - KEEP_DELETIONS_MS }

        val shelves = folders.toMutableList()
        for (theirs in other.folders) {
            if (theirs.id.isEmpty()) continue
            val at = shelves.indexOfFirst { it.id == theirs.id }
            if (at < 0) shelves += theirs else if (theirs.editedAt > shelves[at].editedAt) shelves[at] = shelves[at].copy(name = theirs.name, editedAt = theirs.editedAt)
        }

        val items = bookmarks.toMutableList()
        val renamed = HashMap<String, String>()
        for (raw in other.bookmarks) {
            if (raw.id.isEmpty() || !isWebUrl(raw.url)) continue
            val theirs = raw.copy(favicon = raw.favicon?.takeIf(::isWebUrl))
            val at = items.indexOfFirst { it.id == theirs.id }.takeIf { it >= 0 } ?: items.indexOfFirst { it.url == theirs.url }
            if (at < 0) {
                items += theirs
                continue
            }
            var mine = items[at]
            if (mine.url != theirs.url) continue
            if (theirs.editedAt > mine.editedAt) mine = mine.copy(title = theirs.title, folderId = theirs.folderId, iconOnly = theirs.iconOnly, editedAt = theirs.editedAt)
            // Neither copy was ever edited, so the one somebody filed in a folder says more.
            else if (theirs.editedAt == mine.editedAt && mine.folderId == null) mine = mine.copy(folderId = theirs.folderId)
            // Bookmarked on two devices apart: both settle on one id, as the bar order needs it.
            val id = minOf(mine.id, theirs.id)
            if (mine.id != theirs.id) renamed[maxOf(mine.id, theirs.id)] = id
            items[at] = mine.copy(id = id, favicon = mine.favicon ?: theirs.favicon)
        }

        fun alive(key: String, created: Long, edited: Long) = gone[key]?.let { maxOf(created, edited) > it } ?: true
        val keptFolders = shelves.filter { alive(it.id, it.createdAt, it.editedAt) }
        val folderIds = keptFolders.mapTo(HashSet()) { it.id }
        val keptItems = items.filter { alive(bookmarkKey(it.url), it.createdAt, it.editedAt) }.map { if (it.folderId in folderIds) it else it.copy(folderId = null) }
        val newer = if (other.barAt > barAt) other else this
        return BookmarkBook(keptItems, keptFolders, gone, newer.bar.map { it.copy(id = renamed[it.id] ?: it.id) }, newer.barAt)
    }

    companion object {
        fun parse(text: String?): BookmarkBook {
            val root = parseObject(text)
            val marks = root.optJSONObject("deleted")
            val bar = root.optJSONObject("bar")
            return BookmarkBook(
                bookmarks = root.optJSONArray("bookmarks").objects().mapNotNull(CloudBookmark::of),
                folders = root.optJSONArray("folders").objects().mapNotNull(CloudFolder::of),
                deleted = marks?.keys()?.asSequence()?.associateWith { marks.optLong(it) }.orEmpty(),
                bar = bar?.optJSONArray("order").objects().mapNotNull { entry -> entry.textOrNull("id")?.let { BarEntry(it, entry.optBoolean("folder")) } },
                barAt = bar?.optLong("at") ?: 0,
            )
        }
    }
}

internal data class CloudVisit(val url: String, val title: String, val visitedAt: Long, val id: Long = 0, val workspaceId: String? = null, val favicon: String? = null) {
    fun json(): JSONObject = JSONObject().put("id", id).put("url", url).put("title", title).put("workspace_id", workspaceId ?: JSONObject.NULL)
        .put("visited_at", visitedAt).put("favicon", favicon ?: JSONObject.NULL)
}

/** From the first moment up to, but not including, the second. It says nothing about which pages were deleted. */
internal data class DeletedSpan(val from: Long, val until: Long)

internal data class HistoryBook(val visits: List<CloudVisit> = emptyList(), val deleted: List<DeletedSpan> = emptyList()) {
    fun json(): String {
        val spans = deleted.map { JSONObject().put("id", 0).put("url", "").put("title", "").put("visited_at", it.from).put("until", it.until) }
        return JSONArray(visits.map { it.json() } + spans).toString()
    }

    fun merge(other: HistoryBook, now: Long): HistoryBook {
        // A clock that runs ahead must not delete what is visited later.
        val gone = joinSpans(deleted + other.deleted.map { it.copy(until = minOf(it.until, now + 1)) })
        val all = visits + other.visits.filter { isWebUrl(it.url) }
        val kept = all.distinctBy { it.url to it.visitedAt }.filter { visit -> gone.none { visit.visitedAt >= it.from && visit.visitedAt < it.until } }
        return HistoryBook(kept.sortedByDescending { it.visitedAt }, gone)
    }

    companion object {
        fun parse(text: String?): HistoryBook {
            val lines = runCatching { JSONArray(text.orEmpty()) }.getOrNull().objects()
            return HistoryBook(
                visits = lines.mapNotNull { line ->
                    val url = line.textOrNull("url")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    if (!line.has("visited_at")) return@mapNotNull null
                    CloudVisit(url, line.textOrNull("title").orEmpty(), line.optLong("visited_at"), line.optLong("id"), line.textOrNull("workspace_id"), line.textOrNull("favicon"))
                },
                deleted = lines.filter { it.has("until") && it.has("visited_at") }.map { DeletedSpan(it.optLong("visited_at"), it.optLong("until")) },
            )
        }
    }
}

internal fun joinSpans(spans: List<DeletedSpan>): List<DeletedSpan> {
    val joined = ArrayList<DeletedSpan>()
    for (span in spans.filter { it.from < it.until }.sortedWith(compareBy({ it.from }, { it.until }))) {
        val last = joined.lastOrNull()
        if (last != null && span.from <= last.until) joined[joined.lastIndex] = last.copy(until = maxOf(last.until, span.until)) else joined += span
    }
    // Lets go of the oldest single visits first. Whole days and "clear all" stay.
    var extra = joined.size - MOST_HISTORY_DELETIONS
    return joined.filterNot { (extra > 0 && it.until - it.from == 1L).also { drop -> if (drop) extra-- } }
}

data class SavedTab(val url: String, val title: String, val favicon: String?, val pinned: Boolean, val lastActiveAt: Long)

data class DeviceTabs(val id: String, val name: String, val platform: String, val updatedAt: Long, val tabs: List<SavedTab>) {
    /** False once a tab was opened, closed, renamed or moved on. When each was last used doesn't count. */
    fun showsSame(other: DeviceTabs): Boolean = outline() == other.outline()

    private fun outline() = name to tabs.map { Triple(it.url, it.title, it.pinned) }.toSet()
}

/** Every device writes only its own entry, so two devices never undo each other's list. */
internal object TabsBook {
    const val MOST_TABS = 200
    private const val LONGEST_TITLE = 200
    private const val LONGEST_URL = 2000
    private const val FORGET_DEVICE_MS = 90L * 24 * 60 * 60 * 1000

    fun parse(text: String?): List<DeviceTabs> {
        val devices = parseObject(text).optJSONObject("devices") ?: return emptyList()
        return devices.keys().asSequence().mapNotNull { id ->
            val device = devices.optJSONObject(id) ?: return@mapNotNull null
            DeviceTabs(
                id = id,
                name = device.textOrNull("name")?.takeIf { it.isNotBlank() } ?: "Another device",
                platform = device.textOrNull("platform").orEmpty(),
                updatedAt = device.optLong("updated_at"),
                tabs = device.optJSONArray("tabs").objects().mapNotNull { tab ->
                    val url = tab.textOrNull("url")?.takeIf(::isWebUrl) ?: return@mapNotNull null
                    SavedTab(url, tab.textOrNull("title").orEmpty(), tab.textOrNull("favicon")?.takeIf(::isWebUrl), tab.optBoolean("pinned"), tab.optLong("last_active_at"))
                },
            )
        }.sortedByDescending { it.updatedAt }.toList()
    }

    /** [mine] is null when this device keeps its tabs to itself. */
    fun with(text: String?, id: String, mine: DeviceTabs?, now: Long): String {
        val root = parseObject(text)
        val devices = root.optJSONObject("devices") ?: JSONObject()
        devices.keys().asSequence().toList().forEach { key ->
            if (key == id || (devices.optJSONObject(key)?.optLong("updated_at") ?: 0) < now - FORGET_DEVICE_MS) devices.remove(key)
        }
        if (mine != null) devices.put(id, entry(mine))
        return root.put("devices", devices).toString()
    }

    private fun entry(device: DeviceTabs): JSONObject = JSONObject().put("name", device.name).put("platform", device.platform).put("updated_at", device.updatedAt)
        .put("tabs", JSONArray(usable(device.tabs).map { tab ->
            JSONObject().put("url", tab.url).put("title", tab.title.take(LONGEST_TITLE)).put("favicon", tab.favicon?.takeIf { isWebUrl(it) && it.length <= LONGEST_URL } ?: JSONObject.NULL)
                .put("pinned", tab.pinned).put("last_active_at", tab.lastActiveAt)
        }))

    fun usable(tabs: List<SavedTab>): List<SavedTab> = tabs.filter { isWebUrl(it.url) && it.url.length <= LONGEST_URL }.sortedByDescending { it.lastActiveAt }.take(MOST_TABS)
}

internal data class SharedSettings(val theme: String?, val engine: String?, val suggestions: Boolean?) {
    fun json(): String = JSONObject().put("theme", theme ?: JSONObject.NULL).put("engine", engine ?: JSONObject.NULL).put("suggestions", suggestions ?: JSONObject.NULL).toString()

    companion object {
        fun saved(text: String?): SharedSettings? = text?.let(::parseObject)?.let { SharedSettings(it.textOrNull("theme"), it.textOrNull("engine"), it.opt("suggestions") as? Boolean) }

        fun cloud(root: JSONObject): SharedSettings {
            val search = root.optJSONObject("search")
            return SharedSettings(root.optJSONObject("appearance")?.textOrNull("theme"), search?.textOrNull("default_engine"), search?.opt("suggestions_enabled") as? Boolean)
        }

        /** What changed here since the last sync goes up. Everything else follows the cloud. */
        fun settle(mine: SharedSettings, cloud: SharedSettings, last: SharedSettings?): SharedSettings {
            fun <T> pick(value: (SharedSettings) -> T?): T? = if (last != null && value(mine) != null && value(mine) != value(last)) value(mine) else value(cloud)
            return SharedSettings(pick { it.theme }, pick { it.engine }, pick { it.suggestions })
        }

        /** Desktop keeps many more settings in the same place: they stay as they are. */
        fun write(root: JSONObject, next: SharedSettings, now: Long): String {
            next.theme?.let { root.optJSONObject("appearance")?.put("theme", it) }
            root.optJSONObject("search")?.let { search ->
                next.engine?.let { search.put("default_engine", it) }
                next.suggestions?.let { search.put("suggestions_enabled", it) }
            }
            return root.put("settings_rev", maxOf(now, root.optLong("settings_rev") + 1)).toString()
        }
    }
}
