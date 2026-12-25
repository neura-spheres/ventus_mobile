package com.ardia.android.account

import android.content.Context
import com.ardia.android.chatgpt.ChatGPTSecrets
import com.ardia.android.core.CoreStore
import com.ardia.android.sync.DurableFile
import com.ardia.logins.LoginOrigin
import com.ardia.sync.LoginSyncLink
import com.ardia.sync.SyncController
import com.ardia.sync.SyncedLogin
import com.ardia.sync.SyncedLoginOwner
import com.ardia.sync.SyncedProfile
import com.ardia.sync.TabProfile
import com.ardia.sync.core.SyncKeys
import java.io.File
import java.util.UUID
import org.json.JSONObject

enum class PasswordSync { Off, Locked, On }

data class LoginName(val site: String, val user: String)

/** What the Passwords page shows. The passwords themselves stay out of it. [kept] counts those that wait for password sync to be on again. */
data class SavedPasswords(val sync: PasswordSync = PasswordSync.Off, val logins: List<LoginName> = emptyList(), val kept: Int = 0)

/** This phone's copy of the account's passwords, and what fills them in on pages. */
internal class AccountPasswords(
    private val context: Context,
    private val store: CoreStore,
    private val secrets: ChatGPTSecrets,
    private val folder: () -> File,
    private val changed: () -> Unit,
) : LoginSyncLink {
    private val lock = Any()
    private var vault: PasswordVault? = null
    private var list = PasswordList()
    private var controller: SyncController? = null

    /** From a vault that the account no longer has. Some may be nowhere else, so they join the next one. */
    private var kept = PasswordList()

    private fun fileOf(vault: PasswordVault) = File(folder(), "$FILE${UUID.nameUUIDFromBytes(vault.id.toByteArray())}.json")

    private fun files() = folder().listFiles { file -> file.name.startsWith(FILE) }.orEmpty()

    /** True when leaving would delete something that may be nowhere else. */
    val waits: Boolean get() = synchronized(lock) { kept.items.isNotEmpty() }
    val holds: Boolean get() = synchronized(lock) { list.items.isNotEmpty() || list.deleted.isNotEmpty() || waits }

    val isOn: Boolean get() = synchronized(lock) { vault != null }

    /** Nothing of another account stays behind. What can't be read right now stays, and is tried again later. */
    fun load(uid: String): Unit = synchronized(lock) {
        vault?.let { return if (it.uid == uid) Unit else leave() }
        kept = PasswordList()
        val saved = secrets.load(KEY)?.let { String(it) } ?: return
        val held = PasswordVault.parse(saved) ?: return
        if (held.uid != uid) return leave()
        val logins = DurableFile.read(fileOf(held), LARGEST_FILE).bytes?.let { held.open(String(it)) } ?: return
        if (parseObject(saved).optBoolean(GONE)) {
            kept = logins
            return
        }
        vault = held
        list = logins
        connect()
    }

    /** False when this phone couldn't save it. Then everything is as it was. */
    fun begin(next: PasswordVault, passwords: PasswordList): Boolean = synchronized(lock) {
        val all = passwords.merge(kept)
        // The new file first: until the key is saved, the old key still opens the old file.
        if (!DurableFile.write(fileOf(next), next.seal(all).toByteArray())) return false
        if (!secrets.save(next.json().toByteArray(), KEY)) return false
        vault = next
        list = all
        kept = PasswordList()
        files().filter { it != fileOf(next) }.forEach(DurableFile::remove)
        connect()
        true
    }

    fun leave(): Unit = synchronized(lock) {
        close()
        kept = PasswordList()
        secrets.delete(KEY)
        files().forEach(DurableFile::remove)
    }

    private fun close() {
        vault = null
        list = PasswordList()
        controller = null
        SyncController.disconnected(context)
    }

    /** The account locked its passwords anew or has none now. This phone may hold some that never got there. */
    private fun setAside(held: PasswordVault) {
        val logins = list
        if (logins.items.isEmpty()) return leave()
        // Not saved: the next start finds out again that the vault is gone.
        secrets.save(JSONObject(held.json()).put(GONE, true).toString().toByteArray(), KEY)
        close()
        kept = logins
    }

    fun shown(cloud: String?): SavedPasswords = synchronized(lock) {
        when {
            vault != null -> SavedPasswords(PasswordSync.On, list.items.map { LoginName(it.site, it.user) })
            PasswordVault.idIn(cloud) != null -> SavedPasswords(PasswordSync.Locked, kept = kept.items.size)
            else -> SavedPasswords(kept = kept.items.size)
        }
    }

    /** Takes in what the account has. Returns what to save there, or null. */
    fun settle(cloud: String?): String? = synchronized(lock) {
        val held = vault ?: return null
        when (held.look(cloud)) {
            PasswordVault.Cloud.Free -> held.seal(list.fitting())
            PasswordVault.Cloud.Gone -> {
                setAside(held)
                null
            }
            PasswordVault.Cloud.Mine -> {
                // A list that can't be read is never replaced.
                val theirs = held.open(cloud.orEmpty())?.merge(PasswordList()) ?: throw CloudProblem(UNREADABLE)
                val merged = list.merge(theirs)
                if (merged != list && !keep(merged)) throw CloudProblem("Your passwords couldn’t be saved on this phone.")
                merged.fitting().let { if (it == theirs) null else held.seal(it) }
            }
        }
    }

    fun password(login: LoginName): String? = synchronized(lock) { list.items.firstOrNull { it.site == login.site && it.user == login.user }?.pass }

    fun delete(login: LoginName) {
        synchronized(lock) { keep(list.delete(login.site, login.user, System.currentTimeMillis())) }
        changed()
    }

    private fun keep(passwords: PasswordList): Boolean {
        val held = vault ?: return false
        if (!DurableFile.write(fileOf(held), held.seal(passwords).toByteArray())) return false
        list = passwords
        show()
        return true
    }

    // Filling in and saving on pages

    private fun connect() {
        controller = SyncController.connected(context, "ventus-${vault?.id}", this)
        show()
    }

    private fun show() {
        val keys = keys() ?: return
        // Pages without a secure connection never get a password filled in here.
        val rows = list.items.filter { LoginOrigin.parse(it.site) != null }.map { SyncedLogin(it.site, it.user, keys.sealPassword(it.pass, it.site, it.user)) }
        controller?.viewed(listOf(SyncedLoginOwner(OWNER, rows)), truncated = false, listOf(SyncedProfile(OWNER, "Ventus", isDefault = true, loginsOwner = OWNER)), fresh = true)
    }

    override fun keys(): SyncKeys? = synchronized(lock) { vault?.let { SyncKeys("ventus-fill/".toByteArray() + it.key) } }

    override fun tabProfile(tabId: String): TabProfile? = store.currentTabsSnapshot().open.firstOrNull { it.id == tabId }?.takeIf { !it.isPrivate }?.let { TabProfile(null) }

    override suspend fun saveLogin(owner: String, origin: String, username: String, sealed: String, profileSyncId: String): Boolean {
        val saved = synchronized(lock) {
            val pass = runCatching { keys()?.openPassword(sealed, origin, username) }.getOrNull()
            pass != null && keep(list.save(origin, username, pass, System.currentTimeMillis()))
        }
        if (saved) changed()
        return saved
    }

    override suspend fun cycle() = Unit

    companion object {
        const val UNREADABLE = "The passwords in your account couldn’t be read. Nothing was changed."
        private const val KEY = "passwords"
        private const val FILE = "passwords-"
        private const val GONE = "gone"
        private const val OWNER = "ventus"
        private const val LARGEST_FILE = 16 * 1024 * 1024
    }
}
