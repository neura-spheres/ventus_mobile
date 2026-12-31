package com.ardia.blocking

/** The Android app supplies Brave. Shared code and the startup seed work without a loaded native library. */
interface NetworkCompiler {
    fun prepare(text: String): String
    fun compile(ads: String, trackers: String, cookies: String, personal: String): NetworkDecider
}

fun interface NetworkDecider : AutoCloseable {
    override fun close() = Unit
    fun decide(url: String, page: String, type: RequestType, method: String, categories: Int): NetworkAction
}

// Keep in sync with brave.rs. No remote content or arbitrary MIME types cross this interface.
enum class NetworkAction { ALLOW, BLOCK, SCRIPT, CSS, EMPTY, GIF }

/** Cache only small static GET decisions. Never store bodies, headers or query strings. */
internal class RecentDecisions {
    private data class Key(val url: String, val origin: String, val type: RequestType, val mask: Int)
    private val entries = object : LinkedHashMap<Key, NetworkAction>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, NetworkAction>?) = size > 128
    }

    fun decide(matcher: NetworkDecider, url: String, page: String, type: RequestType, mask: Int): NetworkAction {
        fun evaluate() = matcher.decide(url, page, type, "GET", mask)
        when (type) {
            RequestType.SCRIPT, RequestType.IMAGE, RequestType.STYLESHEET, RequestType.FONT -> Unit
            else -> return evaluate()
        }
        if (url.length > 512 || '?' in url || '#' in url || '@' in url) return evaluate()
        // Brave uses the source hostname and registrable domain, never the page path.
        val start = when {
            page.startsWith("https://") -> 8
            page.startsWith("http://") -> 7
            else -> return evaluate()
        }
        val end = page.indexOf('/', start)
        if (end <= start || end > 256) return evaluate()
        val origin = page.substring(0, end)
        if ('@' in origin || '?' in origin || '#' in origin || '\\' in origin) return evaluate()
        val key = Key(url, origin, type, mask)
        synchronized(entries) { entries[key]?.let { return it } }
        val action = evaluate()
        synchronized(entries) { entries[key] = action }
        return action
    }
}
