package com.ardia.browser

/**
 * Follows a new window until it is clear where it leads. An ad often opens blank, or on a harmless address that
 * redirects, so every address is checked until someone touches the page, asks for another one, or the time is up.
 */
internal class PopupWatch(private val openerUrl: String?, private val now: () -> Long) {
    private val until = now() + WATCH_MILLIS

    @Volatile
    private var isOver = false

    @Volatile
    var isBlocked = false
        private set

    fun touched() {
        isOver = true
    }

    /** True once, for the address that gives the window away. */
    @Synchronized
    fun blocks(url: String, isUnwanted: (url: String, openerUrl: String?) -> Boolean): Boolean {
        if (isBlocked || isOver) return false
        if (now() > until) {
            isOver = true
            return false
        }
        if (!isUnwanted(url, openerUrl)) return false
        isBlocked = true
        return true
    }

    companion object {
        const val WATCH_MILLIS = 15_000L
    }
}
