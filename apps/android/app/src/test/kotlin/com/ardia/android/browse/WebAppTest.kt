package com.ardia.android.browse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebAppTest {
    private val page = "https://shop.example/items/1"
    private val address = "https://cdn.example/app/manifest.json"

    private fun manifest(
        display: String = "standalone",
        start: String = "https://shop.example/?from=app",
        name: String = "Shop",
        icons: String = """{"src":"big.png","sizes":"512x512"},{"src":"fit.png","sizes":"192x192","type":"image/png"}""",
        more: String = "",
    ) = """{"name":"The Shop","short_name":"$name","start_url":"$start","display":"$display","icons":[$icons]$more}"""

    private fun read(manifest: String) = WebApp.parse(manifest, address, page)

    @Test
    fun `a site made to be an app can be installed`() =
        assertEquals(WebApp("Shop", "https://shop.example/?from=app", "https://cdn.example/app/fit.png", false), read(manifest()))

    @Test
    fun `the start is read from where the manifest is, and is the page without one`() {
        assertEquals("https://shop.example/home", WebApp.parse(manifest(start = "/home"), "https://shop.example/a/b.json", page)?.startUrl)
        assertEquals(page, read(manifest(start = ""))?.startUrl)
        assertEquals("The Shop", read(manifest(name = ""))?.name)
    }

    @Test
    fun `an icon that fills its shape is taken first`() {
        val icons = """{"src":"a.png","sizes":"192x192"},{"src":"m.png","sizes":"48x48 512x512","purpose":"maskable"}"""
        assertEquals(WebApp("Shop", "https://shop.example/?from=app", "https://cdn.example/app/m.png", true), read(manifest(icons = icons)))
    }

    @Test
    fun `other sites are left alone`() {
        assertNull("it wants a tab", read(manifest(display = "browser")))
        assertEquals("Shop", read(manifest(display = "browser", more = ""","display_override":["minimal-ui"]"""))?.name)
        assertNull("it speaks for another site", read(manifest(start = "https://bank.example/")))
        assertNull("its connection isn't private", read(manifest(start = "http://shop.example/")))
        assertNull("not an address of the web", read(manifest(start = "javascript:alert(1)")))
        assertNull("no name", read("""{"start_url":"/","display":"standalone"}"""))
        for (icon in listOf("", """{"src":"a.png","sizes":"48x48"}""", """{"src":"a.svg","sizes":"any"}""", """{"src":"a.png","sizes":"192x192","purpose":"monochrome"}""", """{"src":"http://x.example/a.png","sizes":"192x192"}""")) {
            assertNull(icon, read(manifest(icons = icon)))
        }
        assertNull("not a manifest", read("<html>"))
    }
}
