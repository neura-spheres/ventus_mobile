package com.ardia.android.ui

import com.ardia.phone.AppIconChoices
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

class AppIconPaneTest {
    @Test
    fun `launcher aliases point to the matching icon`() {
        val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
        val metadata = manifest.getElementsByTagName("meta-data")
        for (index in 0 until metadata.length) {
            val entry = metadata.item(index) as Element
            if (entry.getAttribute("android:name") != AppIconChoices.META_DATA) continue
            val id = entry.getAttribute("android:value")
            val alias = entry.parentNode as Element
            assertEquals(id, "@mipmap/ic_launcher_$id", alias.getAttribute("android:icon"))
            assertEquals(id, "@mipmap/ic_launcher_$id", alias.getAttribute("android:roundIcon"))
        }
    }

    @Test
    fun `an icon that is no longer offered reads as the first one`() {
        assertEquals("Dark", appIconName("midnight"))
        assertEquals("Light", appIconName("plum-flat"))
    }
}
