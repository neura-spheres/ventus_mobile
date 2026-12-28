package com.ardia.android.system

import com.ardia.android.ai.AiProvider
import java.io.File
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class NetworkSecurityConfigTest {
    private val android = "http://schemas.android.com/apk/res/android"

    private fun xml(path: String): Element =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(File(path)).documentElement

    private fun Element.children(tag: String): List<Element> =
        (0 until childNodes.length).map(childNodes::item).filterIsInstance<Element>().filter { it.tagName == tag }

    private fun Element.trusted(): List<String> =
        children("trust-anchors").single().children("certificates").map { it.getAttribute("src") }.sorted()

    private val policy = xml("src/main/res/xml/network_security_config.xml")
    private val pages = policy.children("base-config").single()
    private val services = policy.children("domain-config").single()

    @Test
    fun everyBuildUsesThePolicy() {
        val application = xml("src/main/AndroidManifest.xml").children("application").single()
        assertEquals("@xml/network_security_config", application.getAttributeNS(android, "networkSecurityConfig"))
        val others = File("src").walkTopDown().filter { it.name == "AndroidManifest.xml" && it.parentFile.name != "main" }.toList()
        assertTrue(others.isNotEmpty())
        for (manifest in others) assertFalse(manifest.path, "networkSecurityConfig" in manifest.readText())
    }

    @Test
    fun pagesKeepHttpAndTrustCertificatesThePersonInstalled() {
        assertEquals("true", pages.getAttribute("cleartextTrafficPermitted"))
        assertEquals(listOf("system", "user"), pages.trusted())
    }

    @Test
    fun ventusServicesNeedHttpsAndSystemCertificates() {
        assertEquals("false", services.getAttribute("cleartextTrafficPermitted"))
        assertEquals(listOf("system"), services.trusted())
        val domains = services.children("domain")
        for (domain in domains) assertEquals(domain.textContent, "true", domain.getAttribute("includeSubdomains"))
        assertEquals(
            listOf("anthropic.com", "chatgpt.com", "cloudinary.com", "github.com", "googleapis.com", "hf.co", "huggingface.co", "openai.com", "openrouter.ai", "release-assets.githubusercontent.com", "ventus.neuraspheres.com"),
            domains.map { it.textContent.trim() }.sorted(),
        )
    }

    @Test
    fun everyServiceAddressInTheClientsIsCovered() {
        val shared = "../../../packages/phone/android/src/main/java/com/ardia"
        val clients = listOf(
            "src/main/kotlin/com/ardia/android/account/VentusCloud.kt",
            "src/main/kotlin/com/ardia/android/reading/BuiltInAi.kt",
            "src/main/kotlin/com/ardia/android/chatgpt/ChatGPTAccount.kt",
            "$shared/chatgpt/ChatGPTAuth.kt",
            "$shared/sync/GoogleDriveClient.kt",
            "$shared/talk/TalkVoicePack.kt",
        )
        val domains = services.children("domain").map { it.textContent.trim() }
        for (host in AiProvider.entries.mapNotNull { URI(it.base).host }) assertTrue(host, domains.any { host == it || host.endsWith(".$it") })
        for (path in clients) {
            val hosts = Regex("""https://([a-z0-9-]+(?:\.[a-z0-9-]+)+)""").findAll(File(path).readText()).map { it.groupValues[1] }.toSet()
            assertTrue(path, hosts.isNotEmpty())
            for (host in hosts) assertTrue("$path calls $host", domains.any { host == it || host.endsWith(".$it") })
        }
    }
}
