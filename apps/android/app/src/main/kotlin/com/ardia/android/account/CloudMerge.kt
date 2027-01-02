package com.ardia.android.account

import java.security.MessageDigest
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

// The same rules and the same JSON as Ventus for desktop (src/storage/cloud_merge.rs): the newest
// edit wins, and a deletion leaves a marker so an old copy elsewhere can't bring the item back.
// Change both together.

private const val KEEP_DELETIONS_MS = 365L * 24 * 60 * 60 * 1000

/** About 70 bytes each, so they fit in the record beside the visits. */
private const val MOST_HISTORY_DELETIONS = 4000
private const val MOST_HISTORY = 1000

/** A record in the cloud holds 1 MiB at most, so long addresses count too. */
private const val MOST_HISTORY_BYTES = 600_000

/** Ventus for desktop up to 1.0.47 shortens the synced history to this many visits. */
private const val SHORT_HISTORY = 150

/** Visits that travel with the open tabs until this many are waiting. Then the whole history goes up. */
internal const val LIVE_VISITS = 40
private const val LONGEST_TITLE = 200
private const val LONGEST_URL = 2000
private const val LONGEST_DEVICE_ID = 64

internal fun isWebUrl(url: String?): Boolean = url?.toHttpUrlOrNull() != null

private val BARE_ADDRESS = Regex("(?:[A-Za-z0-9-]+\\.)+[A-Za-z]{2,}(?:[/?#].*)?")

/** A bookmark saved without `https://` on a computer opens nowhere else, so it gets one. */
internal fun webAddress(url: String): String = url.trim().let { if (!isWebUrl(it) && BARE_ADDRESS.matches(it)) "https://$it" else it }

internal fun bookmarkKey(url: String): String =
    MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }

private fun JSONObject.textOrNull(name: String): String? = opt(name) as? String

private fun JSONArray?.objects(): List<JSONObject> = this?.let { list -> (0 until list.length()).mapNotNull { list.optJSONObject(it) } }.orEmpty()

private fun deviceOf(id: String?): String = id?.takeIf { it.length <= LONGEST_DEVICE_ID }.orEmpty()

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
                url = webAddress(item.textOrNull("url") ?: return null),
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

    private fun of(url: String) = bookmarks.filter { it.url.trimEnd('/') == url.trimEnd('/') }

    fun holds(url: String): Boolean = of(url).isNotEmpty()

    /** Every copy of the page goes, or it would still count as bookmarked. */
    fun removePage(url: String, now: Long): BookmarkBook = of(url).fold(this) { book, item -> book.remove(item.id, now) }

    fun add(id: String, url: String, title: String, favicon: String?, now: Long): BookmarkBook {
        if (holds(url)) return this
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

        // Positions only mean something together, so the newest order wins as a whole.
        val reordered = other.barAt > barAt

        val shelves = folders.toMutableList()
        for (theirs in other.folders) {
            if (theirs.id.isEmpty()) continue
            val at = shelves.indexOfFirst { it.id == theirs.id }
            if (at < 0) {
                shelves += theirs
                continue
            }
            if (reordered) shelves[at] = shelves[at].copy(position = theirs.position)
            // Added again after a deletion, or on two devices apart: all settle on one time.
            shelves[at] = shelves[at].copy(createdAt = maxOf(shelves[at].createdAt, theirs.createdAt))
            if (theirs.editedAt > shelves[at].editedAt) shelves[at] = shelves[at].copy(name = theirs.name, editedAt = theirs.editedAt)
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
            if (reordered) mine = mine.copy(position = theirs.position)
            mine = mine.copy(createdAt = maxOf(mine.createdAt, theirs.createdAt))
            if (theirs.editedAt > mine.editedAt) mine = mine.copy(title = theirs.title, folderId = theirs.folderId, iconOnly = theirs.iconOnly, editedAt = theirs.editedAt)
            // Neither copy is newer. Every device has to choose the same folder, and a copy in a folder says more than one in none.
            else if (theirs.editedAt == mine.editedAt) mine = mine.copy(folderId = listOfNotNull(mine.folderId, theirs.folderId).maxOrNull())
            // Bookmarked on two devices apart: both settle on one id, as the bar order needs it.
            val id = minOf(mine.id, theirs.id)
            if (mine.id != theirs.id) renamed[maxOf(mine.id, theirs.id)] = id
            items[at] = mine.copy(id = id, favicon = mine.favicon ?: theirs.favicon)
        }

        fun alive(key: String, created: Long, edited: Long) = gone[key]?.let { maxOf(created, edited) > it } ?: true
        val keptFolders = shelves.filter { alive(it.id, it.createdAt, it.editedAt) }
        val folderIds = keptFolders.mapTo(HashSet()) { it.id }
        val keptItems = items.filter { alive(bookmarkKey(it.url), it.createdAt, it.editedAt) }.map { if (it.folderId in folderIds) it else it.copy(folderId = null) }
        val newer = if (reordered) other else this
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

/** [device] is the id of the device it was visited on, empty when that is not known. */
data class CloudVisit(
    val url: String,
    val title: String,
    val visitedAt: Long,
    val id: Long = 0,
    val workspaceId: String? = null,
    val favicon: String? = null,
    val device: String = "",
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("url", url).put("title", title).put("workspace_id", workspaceId ?: JSONObject.NULL)
        .put("visited_at", visitedAt).put("favicon", favicon ?: JSONObject.NULL).putOpt("device", device.ifEmpty { null })
}

/** Half-open range. A targeted deletion must never become a time-only marker on older clients. */
internal data class DeletedSpan(val from: Long, val until: Long, val pageKey: String? = null) {
    fun json(): JSONObject = if (pageKey == null) {
        JSONObject().put("id", 0).put("url", "").put("title", "").put("visited_at", from).put("until", until)
    } else {
        JSONObject().put("page_key", pageKey).put("from_ms", from).put("to_ms", until)
    }

    companion object {
        fun page(url: String, from: Long, until: Long) = DeletedSpan(from, until, historyKey(url))

        fun parse(line: JSONObject): DeletedSpan? {
            if (line.has("page_key")) {
                val key = line.optString("page_key")
                if (key.length != 32 || key.any { it !in "0123456789abcdef" } || !line.has("from_ms") || !line.has("to_ms")) return null
                return DeletedSpan(line.optLong("from_ms"), line.optLong("to_ms"), key)
            }
            if (!line.has("until") || !line.has("visited_at")) return null
            return DeletedSpan(line.optLong("visited_at"), line.optLong("until"))
        }
    }
}

private fun historyKey(url: String): String =
    MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).toHexString(0, 16)

internal class HistoryDeletions(spans: List<DeletedSpan>) {
    private val ranges = spans.filter { it.pageKey == null }
    private val pages = spans.filter { it.pageKey != null }.groupBy { it.pageKey }

    fun matches(visit: CloudVisit): Boolean {
        fun covers(span: DeletedSpan) = visit.visitedAt >= span.from && visit.visitedAt < span.until
        return ranges.any(::covers) || (pages.isNotEmpty() && pages[historyKey(visit.url)]?.any(::covers) == true)
    }
}

internal data class HistoryBook(val visits: List<CloudVisit> = emptyList(), val deleted: List<DeletedSpan> = emptyList(), val names: Map<String, String> = emptyMap(), val platforms: Map<String, String> = emptyMap()) {
    // Tab packets imply the sender is the author. Only send locally recorded visits.
    fun localNews(id: String, cloud: HistoryBook, elsewhere: List<CloudVisit>) =
        news(cloud, elsewhere).filter { it.device == id && id.isNotEmpty() }
    fun json(): String {
        val spans = deleted.map { it.json() }
        var room = minOf(MOST_HISTORY_BYTES, 980_000 - spans.sumOf { it.toString().length + 1 })
        val labeled = HashSet<String>()
        // Counted without the names, as desktop does. Both have to stop at the same visit.
        val lines = visits.take(MOST_HISTORY).map { it to it.json() }.takeWhile { (_, line) ->
            room -= line.toString().toByteArray().size
            room > 0
        }.map { (visit, line) ->
            if (labeled.size < 64 && visit.device.isNotEmpty() && labeled.add(visit.device)) {
                names[visit.device]?.let { line.put("device_name", it.take(80)).putOpt("platform", platforms[visit.device]) }
            }
            line
        }
        return JSONArray(lines + spans).toString()
    }

    fun merge(other: HistoryBook, now: Long): HistoryBook {
        // A clock that runs ahead must not delete what is visited later.
        val gone = joinSpans(deleted + other.deleted.map { it.copy(until = minOf(it.until, now + 1)) })
        val all = LinkedHashMap<Pair<String, Long>, CloudVisit>()
        for (visit in visits + other.visits.filter { isWebUrl(it.url) }) {
            // An older Ventus saves the history without the devices.
            all.merge(visit.url to visit.visitedAt, visit) { mine, theirs -> if (mine.device.isEmpty()) mine.copy(device = theirs.device) else mine }
        }
        val kept = all.values.filterNot(HistoryDeletions(gone)::matches)
        return HistoryBook(kept.sortedByDescending { it.visitedAt }, gone, other.names + names, other.platforms + platforms)
    }

    /** The visits only this device knows. [elsewhere] are those other devices still show with their tabs. */
    fun news(cloud: HistoryBook, elsewhere: List<CloudVisit>): List<CloudVisit> {
        val known = (cloud.visits + elsewhere).mapTo(HashSet()) { it.url to it.visitedAt }
        // Whatever is older was left out on purpose.
        val since = if (cloud.visits.size >= SHORT_HISTORY) cloud.visits.minOf { it.visitedAt } else 0
        return visits.filter { it.visitedAt > since && (it.url to it.visitedAt) !in known }
    }

    companion object {
        fun parse(text: String?): HistoryBook {
            val lines = runCatching { JSONArray(text.orEmpty()) }.getOrNull().objects()
            fun byDevice(field: String, longest: Int) = lines.mapNotNull { line ->
                val id = deviceOf(line.textOrNull("device"))
                val text = line.textOrNull(field)?.trim()?.take(longest)
                if (id.isEmpty() || text.isNullOrBlank()) null else id to text
            }.take(64).toMap()
            return HistoryBook(
                names = byDevice("device_name", 80),
                platforms = byDevice("platform", 16),
                visits = lines.mapNotNull { line ->
                    val url = line.textOrNull("url")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    if (!line.has("visited_at")) return@mapNotNull null
                    CloudVisit(url, line.textOrNull("title").orEmpty(), line.optLong("visited_at"), line.optLong("id"), line.textOrNull("workspace_id"), line.textOrNull("favicon"), deviceOf(line.textOrNull("device")))
                },
                deleted = lines.mapNotNull { DeletedSpan.parse(it) },
            )
        }
    }
}

/**
 * Deletions and names belong to one account. Without this, signing in to another one would delete its data too.
 * The first account gets the history that is here. A later one gets only what comes after [here], the visits on this phone.
 */
internal fun JSONObject.changeAccount(uid: String, here: List<CloudVisit>, now: Long) {
    val before = optString("account")
    if (before == uid) return
    listOf("spans", "settings", "devices", "synced", "historyLabels").forEach(::remove)
    if (before.isNotEmpty()) {
        put("historyAfter", here.maxOfOrNull { it.id } ?: 0)
        put("historySince", maxOf(now, here.maxOfOrNull { it.visitedAt } ?: 0))
    }
    put("account", uid)
}

/**
 * False for a visit from before another account took over. It never leaves this phone, and that account can't delete it.
 * An ID can come back after the history was cleared, so the time counts too.
 */
internal fun JSONObject.ownsVisit(visit: CloudVisit) = !has("historySince") || visit.id > optLong("historyAfter") || visit.visitedAt > optLong("historySince")

/** Reads the visits here, newest first, until [most] of the account's own are there or all since [until]. */
internal suspend fun readVisits(until: Long, most: Int, owns: (CloudVisit) -> Boolean, page: suspend (before: CloudVisit?) -> List<CloudVisit>): List<CloudVisit> {
    val visits = ArrayList<CloudVisit>()
    do {
        val next = page(visits.lastOrNull())
        visits += next
    } while (next.size == most && next.last().visitedAt >= until && visits.count(owns) < most)
    return visits
}

/** Apply a newly received deletion beyond the upload window without holding the entire database. */
internal suspend fun applyHistoryDeletions(
    spans: List<DeletedSpan>,
    owns: (CloudVisit) -> Boolean,
    pageSize: Int,
    page: suspend (CloudVisit?) -> List<CloudVisit>,
    remove: suspend (List<Long>) -> Unit,
) {
    val earliest = spans.minOfOrNull { it.from } ?: return
    val deleted = HistoryDeletions(spans)
    var cursor: CloudVisit? = null
    do {
        val batch = page(cursor)
        val ids = batch.filter { owns(it) && deleted.matches(it) }.map { it.id }
        if (ids.isNotEmpty()) remove(ids)
        cursor = batch.lastOrNull() ?: break
    } while (batch.size == pageSize && cursor.visitedAt >= earliest)
}

/** The names of devices, by id. A [live] one comes from the device itself, and replaces what is known. */
internal fun joinLabels(known: Map<String, String>, incoming: Map<String, String>, live: Boolean): Map<String, String> {
    val valid = incoming.filter { (id, name) -> id.length in 1..LONGEST_DEVICE_ID && name.isNotBlank() }.mapValues { it.value.take(80) }
    if (valid.all { (id, name) -> if (live) known[id] == name else id in known }) return known
    return (if (live) known + valid else valid + known).entries.toList().takeLast(256).associate { it.toPair() }
}

internal fun joinSpans(spans: List<DeletedSpan>): List<DeletedSpan> {
    val joined = ArrayList<DeletedSpan>()
    for (span in spans.filter { it.from < it.until }.sortedWith(compareBy({ it.pageKey }, { it.from }, { it.until }))) {
        val last = joined.lastOrNull()
        if (last != null && span.pageKey == last.pageKey && span.from <= last.until) joined[joined.lastIndex] = last.copy(until = maxOf(last.until, span.until)) else joined += span
    }
    if (joined.size <= MOST_HISTORY_DELETIONS) return joined
    // Retain broad clears first, then the most recent individual deletions.
    val keep = joined.sortedWith(compareByDescending<DeletedSpan> { it.until - it.from > 1 }
        .thenByDescending { it.until }).take(MOST_HISTORY_DELETIONS).toHashSet()
    return joined.filter { it in keep }
}

data class SavedTab(val url: String, val title: String, val favicon: String?, val pinned: Boolean, val lastActiveAt: Long)

data class DeviceTabs(val id: String, val name: String, val platform: String, val updatedAt: Long, val tabs: List<SavedTab>, val visits: List<CloudVisit> = emptyList()) {
    /** False once a tab was opened, closed or moved on, or a page visited. A title that blinks isn't worth an upload. */
    fun showsSame(next: DeviceTabs): Boolean = outline() == next.outline() && next.visits.map { it.url to it.visitedAt }.all(visits.mapTo(HashSet()) { it.url to it.visitedAt }::contains)

    private fun outline() = name to tabs.groupingBy { Triple(it.url, it.title.isEmpty(), it.pinned) }.eachCount()
}

/** Every device writes only its own entry, so two devices never undo each other's list. */
internal object TabsBook {
    const val MOST_TABS = 200
    private const val MOST_TAB_BYTES = 120_000
    private const val FORGET_DEVICE_MS = 90L * 24 * 60 * 60 * 1000

    fun parse(text: String?): List<DeviceTabs> {
        val devices = parseObject(text).optJSONObject("devices") ?: return emptyList()
        return devices.keys().asSequence().mapNotNull { id ->
            val device = devices.optJSONObject(id) ?: return@mapNotNull null
            DeviceTabs(
                id = id,
                // An absent name must not overwrite a cached history label with UI copy.
                name = device.textOrNull("name").orEmpty(),
                platform = device.textOrNull("platform").orEmpty(),
                updatedAt = device.optLong("updated_at"),
                tabs = device.optJSONArray("tabs").objects().mapNotNull { tab ->
                    val url = tab.textOrNull("url")?.takeIf(::isWebUrl) ?: return@mapNotNull null
                    SavedTab(url, tab.textOrNull("title").orEmpty(), tab.textOrNull("favicon")?.takeIf(::isWebUrl), tab.optBoolean("pinned"), tab.optLong("last_active_at"))
                },
                visits = device.optJSONArray("visits").objects().mapNotNull { visit ->
                    val url = visit.textOrNull("url")?.takeIf(::isWebUrl) ?: return@mapNotNull null
                    CloudVisit(url, visit.textOrNull("title").orEmpty(), visit.optLong("visited_at"), device = deviceOf(id))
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
        .put("visits", JSONArray(device.visits.filter { isWebUrl(it.url) && it.url.length <= LONGEST_URL }.map { JSONObject().put("url", it.url).put("title", it.title.take(LONGEST_TITLE)).put("visited_at", it.visitedAt) }))

    fun usable(tabs: List<SavedTab>): List<SavedTab> {
        var room = MOST_TAB_BYTES
        return tabs.filter { isWebUrl(it.url) && it.url.length <= LONGEST_URL }.sortedByDescending { it.lastActiveAt }.take(MOST_TABS).filter {
            val size = it.url.length + it.title.length.coerceAtMost(LONGEST_TITLE) + (it.favicon?.length ?: 0).coerceAtMost(LONGEST_URL) + 100
            (size <= room).also { fits -> if (fits) room -= size }
        }
    }

    /**
     * Tabs change all day long. The more often this device saved them in the last hour, the longer the
     * next save waits. With no other device to see them, it waits longer still.
     */
    fun spacing(savesLastHour: Int, alone: Boolean): Long = when {
        alone -> 600_000
        savesLastHour < 20 -> 3_000
        savesLastHour < 50 -> 60_000
        else -> 180_000
    }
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

        /** What to remember as synced. A change that has not reached the cloud yet stays news. */
        fun agreed(mine: SharedSettings, cloud: SharedSettings, last: SharedSettings?): SharedSettings {
            if (last == null) return cloud
            fun <T> pick(value: (SharedSettings) -> T?): T? = if (value(mine) == value(cloud)) value(mine) else value(last)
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
