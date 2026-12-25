package com.ardia.android.account

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordVaultTest {
    private val phrase = "correct horse battery"
    private val list = PasswordList().save("https://bank.test", "ann", "s3cret-pass", 10)

    @Test
    fun opensAVaultMadeByTheDesktopApp() {
        val cloud = javaClass.getResource("/password_vault_desktop.json")!!.readText().trim()
        // The same letters typed in two parts, and with spaces around them.
        val vault = PasswordVault.unlock("me", " pa\u0308ssword for tests ", cloud)!!
        val list = vault.open(cloud)!!
        assertEquals(SavedLogin("https://a.test", "ann@example.com", "pass \"wörd\" \\ 1", 5), list.items.single())
        assertEquals(DeletedLogin("https://old.test", "", 6), list.deleted.single())
    }

    @Test
    fun theDatabaseCannotReadThePasswords() {
        val vault = PasswordVault.create("me", phrase, null)
        val cloud = vault.seal(list)
        for (secret in listOf("bank.test", "s3cret-pass", phrase)) assertFalse(secret, cloud.contains(secret))
        assertEquals(list, PasswordVault.unlock("me", phrase, cloud)!!.open(cloud))
        assertNull(PasswordVault.unlock("me", "wrong passphrase", cloud))
        assertNull(PasswordVault.unlock("someone else", phrase, cloud))
        assertNull(PasswordVault.unlock("me", phrase, JSONObject(cloud).put("rounds", 1000).toString()))
        assertEquals(vault.json(), PasswordVault.parse(vault.json())!!.json())
        assertFalse(longEnough("  short     "))
    }

    @Test
    fun onlyTheVaultItKnowsIsReplaced() {
        val old = PasswordVault.create("me", phrase, null)
        val cloud = old.seal(list)
        assertEquals(PasswordVault.Cloud.Gone, PasswordVault.create("me", phrase, null).look(cloud))
        val next = PasswordVault.create("me", "another passphrase", PasswordVault.idIn(cloud))
        assertEquals(PasswordVault.Cloud.Free, next.look(cloud))
        assertEquals(PasswordVault.Cloud.Gone, old.look(next.seal(list)))
        assertEquals(PasswordVault.Cloud.Gone, old.look(JSONObject(cloud).put("v", 2).toString()))
        val removed = PasswordVault.off(old.id)
        assertNull(PasswordVault.idIn(removed))
        assertEquals(PasswordVault.Cloud.Gone, old.look(removed))
        assertEquals(PasswordVault.Cloud.Free, PasswordVault.create("me", phrase, null).look(removed))
    }

    @Test
    fun theNewestChangeWinsWhereverItWasMade() {
        val phone = list.save("https://bank.test", "ann", "newer", 5)
        val desktop = list.delete("https://bank.test", "ann", 5).save("https://a.test", "bo", "x", 1)
        assertEquals("a slow clock still counts as later", 11, phone.items.single().at)
        assertEquals(phone.merge(desktop), desktop.merge(phone))
        assertEquals("the same time keeps the password", listOf("x", "newer"), phone.merge(desktop).items.map { it.pass })
        val gone = phone.merge(desktop).delete("https://bank.test", "ann", 0)
        assertEquals(listOf("bo"), gone.merge(phone).items.map { it.user })
        assertEquals("again", gone.save("https://bank.test", "ann", "again", 0).items.last().pass)
    }

    @Test
    fun aVeryLongListKeepsItsNewestPasswords() {
        val list = PasswordList((0 until 9000).map { SavedLogin("https://site$it.test", "é@example.com", "a-password-of-twenty", it.toLong()) }).fitting()
        assertEquals("the same ones every time", list, list.fitting())
        val json = list.json()
        assertTrue("${json.size}", json.size <= 504_096 && json.size % 4096 == 0)
        val kept = PasswordList.parse(json)
        assertTrue(kept.items.size > 3000 && kept.items.any { it.at == 8999L })
    }

    @Test
    fun suggestionsAreLongAndDiffer() {
        val one = suggestPassphrase()
        assertTrue(one, Regex("([a-z2-9]{4}-){3}[a-z2-9]{4}").matches(one) && one != suggestPassphrase())
    }

    /** Prints the vault that the desktop app's tests open (src/storage/fixtures). */
    @Test
    fun makesAVaultForTheDesktopApp() {
        val file = System.getenv("VENTUS_MAKE_VAULT") ?: return
        val made = PasswordList(listOf(SavedLogin("https://a.test", "ann@example.com", "pass \"wörd\" \\ 1", 5)), listOf(DeletedLogin("https://old.test", "", 6)))
        java.io.File(file).writeText(PasswordVault.create("me", "pässword for tests", null).seal(made) + "\n")
    }
}
