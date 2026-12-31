package com.ardia.android.filtering

import com.ardia.blocking.NetworkAction
import com.ardia.blocking.NetworkCompiler
import com.ardia.blocking.NetworkDecider
import com.ardia.blocking.RequestType
import com.ardia.mobile.BraveNetwork
import com.ardia.mobile.braveNetworkRules
import java.io.File

internal class BraveCompiler(private val directory: File) : NetworkCompiler {
    override fun prepare(text: String): String = braveNetworkRules(text)

    override fun compile(ads: String, trackers: String, cookies: String, personal: String): NetworkDecider {
        val network = BraveNetwork(ads, trackers, cookies, personal, directory.absolutePath)
        return object : NetworkDecider {
            override fun decide(url: String, page: String, type: RequestType, method: String, categories: Int): NetworkAction =
                NetworkAction.entries.getOrNull(network.decide(url, page, type.braveType(), method, categories)) ?: NetworkAction.ALLOW

            override fun close() = network.close()
        }
    }

    private fun RequestType.braveType(): String = when (this) {
        RequestType.DOCUMENT -> "document"
        RequestType.SUBDOCUMENT -> "subdocument"
        RequestType.SCRIPT -> "script"
        RequestType.IMAGE -> "image"
        RequestType.STYLESHEET -> "stylesheet"
        RequestType.FONT -> "font"
        RequestType.MEDIA -> "media"
        RequestType.XHR -> "xhr"
        RequestType.WEBSOCKET -> "websocket"
        RequestType.PING -> "ping"
        RequestType.POPUP -> "popup"
        RequestType.OTHER, RequestType.UNKNOWN -> "other"
    }
}
