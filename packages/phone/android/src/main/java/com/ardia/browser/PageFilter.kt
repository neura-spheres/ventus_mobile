package com.ardia.browser

import com.ardia.blocking.NetworkAction

interface PageFilter {
    val isReady: Boolean get() = true
    val waitForLocalRules: Boolean get() = false

    suspend fun awaitReady(timeoutMs: Long = DEFAULT_READY_TIMEOUT_MS): Boolean = true

    fun blocks(requestUrl: String, pageUrl: String?, isMainFrame: Boolean, accept: String? = null): Boolean
    fun decide(requestUrl: String, pageUrl: String?, isMainFrame: Boolean, accept: String?, method: String): NetworkAction =
        if (blocks(requestUrl, pageUrl, isMainFrame, accept)) NetworkAction.BLOCK else NetworkAction.ALLOW

    fun blocksPopup(popupUrl: String, openerUrl: String?): Boolean = false

    fun scriptsAtDocumentStart(pageUrl: String): List<String>
    fun scriptsAtDocumentEnd(pageUrl: String): List<String>

    fun scriptletsAtDocumentStart(pageUrl: String): String? = null

    fun hasScriptlets(pageUrl: String): Boolean = false

    companion object {
        const val DEFAULT_READY_TIMEOUT_MS = 1_000L
    }
}
