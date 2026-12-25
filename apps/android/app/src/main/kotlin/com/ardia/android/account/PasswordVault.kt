package com.ardia.android.account

import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

// The same format and rules as Ventus for desktop (src/storage/password_vault.rs, docs/SYNC.md).
// A random key locks the list of passwords, and a passphrase that never leaves the device locks
// that key, so the account's database can't read any of it. Change both together.

private const val VERSION = 1
private const val ROUNDS = 600_000

/** Nobody can make this phone try fewer rounds, or keep it busy for minutes. */
private val USABLE_ROUNDS = ROUNDS..5_000_000
internal const val SHORTEST_PASSPHRASE = 12

/** A record holds at most 1 MiB, and encoding makes the list a third longer. */
private const val LARGEST_LIST = 500_000

/** About what JSON adds to each login. */
private const val ROW = 64

/** Hides how long the list is. */
private const val BLOCK = 4096
private const val MOST_DELETIONS = 2000
private const val NONCE_BYTES = 12

private val random = SecureRandom()

private fun randomBytes(count: Int) = ByteArray(count).also(random::nextBytes)

private fun ByteArray.encoded(): String = Base64.getEncoder().encodeToString(this)

private fun String.decoded(): ByteArray = Base64.getDecoder().decode(this)

private fun seal(key: ByteArray, data: ByteArray, label: String): String {
    val nonce = randomBytes(NONCE_BYTES)
    return (nonce + cipher(Cipher.ENCRYPT_MODE, key, nonce, label).doFinal(data)).encoded()
}

private fun unseal(key: ByteArray, sealed: String, label: String): ByteArray {
    val bytes = sealed.decoded()
    if (bytes.size <= NONCE_BYTES) throw GeneralSecurityException("bad encrypted value")
    return cipher(Cipher.DECRYPT_MODE, key, bytes.copyOf(NONCE_BYTES), label).doFinal(bytes, NONCE_BYTES, bytes.size - NONCE_BYTES)
}

private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray, label: String): Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
    init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
    updateAAD(label.toByteArray())
}

/** The same letters give the same key, however the keyboard put them together. */
private fun plain(passphrase: String): String = Normalizer.normalize(passphrase, Normalizer.Form.NFKC).trim()

internal fun longEnough(passphrase: String): Boolean = plain(passphrase).let { it.codePointCount(0, it.length) } >= SHORTEST_PASSPHRASE

private fun keyFrom(passphrase: String, salt: ByteArray, rounds: Int): ByteArray {
    if (rounds !in USABLE_ROUNDS) throw GeneralSecurityException("unusable vault")
    val spec = PBEKeySpec(plain(passphrase).toCharArray(), salt, rounds, 256)
    return try {
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    } finally {
        spec.clearPassword()
    }
}

/** 16 of 32 letters and digits: 80 random bits, and easy to type on a phone. */
internal fun suggestPassphrase(): String {
    val letters = "abcdefghijkmnpqrstuvwxyz23456789"
    return (0 until 16).map { letters[random.nextInt(letters.length)] }.chunked(4).joinToString("-") { it.joinToString("") }
}

internal data class SavedLogin(val site: String, val user: String, val pass: String, val at: Long)

internal data class DeletedLogin(val site: String, val user: String, val at: Long)

internal data class PasswordList(val items: List<SavedLogin> = emptyList(), val deleted: List<DeletedLogin> = emptyList()) {
    /** Later than any change another device made, even if that device's clock runs ahead. */
    private fun next(site: String, user: String, now: Long): Long {
        val last = items.filter { it.site == site && it.user == user }.map { it.at } + deleted.filter { it.site == site && it.user == user }.map { it.at }
        return maxOf(now, (last.maxOrNull() ?: 0) + 1)
    }

    fun save(site: String, user: String, pass: String, now: Long): PasswordList = merge(PasswordList(listOf(SavedLogin(site, user, pass, next(site, user, now)))))

    fun delete(site: String, user: String, now: Long): PasswordList = merge(PasswordList(deleted = listOf(DeletedLogin(site, user, next(site, user, now)))))

    /** The newest change of each login wins, a deletion included. */
    fun merge(other: PasswordList): PasswordList {
        val newest = HashMap<Pair<String, String>, Pair<Long, String?>>()
        val changes = (items + other.items).map { (it.site to it.user) to (it.at to it.pass) } + (deleted + other.deleted).map { (it.site to it.user) to (it.at to null) }
        for ((login, change) in changes) {
            val held = newest[login]
            if (held == null || later(change, held)) newest[login] = change
        }
        val sorted = newest.entries.sortedWith(compareBy({ it.key.first }, { it.key.second }))
        return PasswordList(
            sorted.mapNotNull { (login, change) -> change.second?.let { SavedLogin(login.first, login.second, it, change.first) } },
            sorted.filter { it.value.second == null }.map { DeletedLogin(it.key.first, it.key.second, it.value.first) }
                .sortedByDescending { it.at }.take(MOST_DELETIONS).sortedWith(compareBy({ it.site }, { it.user })),
        )
    }

    /** Equal times: every device has to choose the same one. */
    private fun later(change: Pair<Long, String?>, held: Pair<Long, String?>): Boolean {
        fun order(text: String?) = text?.toByteArray()?.joinToString("") { "%02x".format(it) } ?: "-"
        return change.first > held.first || change.first == held.first && order(change.second) > order(held.second)
    }

    /**
     * Without the oldest logins of a list too long for the account. Every device has to leave out the same ones,
     * so it goes by the text itself and not by how JSON writes it.
     */
    fun fitting(): PasswordList {
        fun size(vararg parts: String) = parts.sumOf { it.toByteArray().size } + ROW
        val deletions = deleted.sumOf { size(it.site, it.user) }
        var newest = items.sortedByDescending { it.at }
        while (deletions + newest.sumOf { size(it.site, it.user, it.pass) } > LARGEST_LIST && newest.isNotEmpty()) newest = newest.take(newest.size * 9 / 10)
        return copy(items = newest).merge(PasswordList())
    }

    /** Padded with spaces, which JSON allows. */
    fun json(): ByteArray {
        val json = JSONObject()
            .put("items", JSONArray(items.map { JSONObject().put("site", it.site).put("user", it.user).put("pass", it.pass).put("at", it.at) }))
            .put("deleted", JSONArray(deleted.map { JSONObject().put("site", it.site).put("user", it.user).put("at", it.at) }))
            .toString().toByteArray()
        return json.copyOf((json.size + BLOCK - 1) / BLOCK * BLOCK).also { it.fill(' '.code.toByte(), json.size) }
    }

    companion object {
        @Throws(JSONException::class)
        fun parse(json: ByteArray): PasswordList {
            val root = JSONObject(String(json))
            fun rows(name: String) = root.optJSONArray(name)?.let { list -> (0 until list.length()).map { list.getJSONObject(it) } }.orEmpty()
            return PasswordList(
                rows("items").map { SavedLogin(it.getString("site"), it.getString("user"), it.getString("pass"), it.getLong("at")) },
                rows("deleted").map { DeletedLogin(it.getString("site"), it.getString("user"), it.getLong("at")) },
            )
        }
    }
}

/** The opened vault, as this phone keeps it. */
internal class PasswordVault private constructor(
    val uid: String,
    val id: String,
    private val salt: String,
    private val rounds: Int,
    private val wrapped: String,
    val key: ByteArray,
    /** The vault that this one was made to replace, because its passphrase was forgotten. */
    private val over: String?,
) {
    /** How the account's vault relates to this phone's. */
    enum class Cloud {
        /** Nothing is there, or only what this vault replaces. */
        Free,
        Mine,

        /** Another device removed the passwords, or locked them with another passphrase. */
        Gone,
    }

    fun look(cloud: String?): Cloud {
        if (cloud.isNullOrEmpty()) return Cloud.Free
        val sealed = parseObject(cloud)
        val theirs = sealed.optString("id")
        val off = sealed.optBoolean("off")
        return when {
            theirs == id -> if (!off && sealed.optInt("v") == VERSION) Cloud.Mine else Cloud.Gone
            off && theirs.isNotEmpty() || over != null && theirs == over -> Cloud.Free
            else -> Cloud.Gone
        }
    }

    /** Null when it can't be read. */
    fun open(sealed: String): PasswordList? = runCatching { PasswordList.parse(unseal(key, parseObject(sealed).optString("list"), label(uid, id, "list"))) }.getOrNull()

    fun seal(list: PasswordList): String = JSONObject().put("v", VERSION).put("id", id).put("salt", salt).put("rounds", rounds).put("key", wrapped)
        .put("list", seal(key, list.json(), label(uid, id, "list"))).toString()

    fun json(): String = JSONObject().put("uid", uid).put("id", id).put("salt", salt).put("rounds", rounds).put("wrapped", wrapped).put("key", key.encoded()).put("over", over).toString()

    companion object {
        private fun label(uid: String, id: String, part: String) = "ventus-passwords/$VERSION/$uid/$id/$part"

        fun create(uid: String, passphrase: String, over: String?): PasswordVault {
            require(longEnough(passphrase))
            val salt = randomBytes(16)
            val key = randomBytes(32)
            val id = UUID.randomUUID().toString()
            val wrapped = seal(keyFrom(passphrase, salt, ROUNDS), key, label(uid, id, "key"))
            return PasswordVault(uid, id, salt.encoded(), ROUNDS, wrapped, key, over)
        }

        /** Null when the passphrase is wrong, or the vault can't be used. */
        fun unlock(uid: String, passphrase: String, cloud: String): PasswordVault? {
            val sealed = parseObject(cloud)
            val id = idIn(cloud) ?: return null
            val salt = sealed.optString("salt")
            val rounds = sealed.optInt("rounds")
            val wrapped = sealed.optString("key")
            val key = runCatching { unseal(keyFrom(passphrase, salt.decoded(), rounds), wrapped, label(uid, id, "key")) }.getOrNull()
            return if (key?.size == 32) PasswordVault(uid, id, salt, rounds, wrapped, key, null) else null
        }

        fun parse(json: String): PasswordVault? = runCatching {
            JSONObject(json).run {
                PasswordVault(getString("uid"), getString("id"), getString("salt"), getInt("rounds"), getString("wrapped"), getString("key").decoded(), optString("over").ifEmpty { null })
            }
        }.getOrNull()

        /** The id of the vault in the account, if there is one that this version can read. */
        fun idIn(cloud: String?): String? = parseObject(cloud).takeIf { it.optInt("v") == VERSION && !it.optBoolean("off") }?.optString("id")?.ifEmpty { null }

        /** What replaces the vault once its passwords are removed from the account. */
        fun off(id: String): String = JSONObject().put("v", VERSION).put("id", id).put("off", true).toString()
    }
}
