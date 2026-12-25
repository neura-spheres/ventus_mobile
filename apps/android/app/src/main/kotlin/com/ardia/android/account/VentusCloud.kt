package com.ardia.android.account

import com.ardia.android.BuildConfig
import com.ardia.android.chatgpt.ChatGPTHttp
import com.ardia.chatgpt.ChatGPTFailure
import java.net.URLEncoder
import java.time.Instant
import java.util.Locale
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** [message] is written for the person using the app. */
internal class CloudProblem(override val message: String, val signInAgain: Boolean = false) : Exception(message)

data class VentusProfile(
    val email: String = "",
    val username: String = "",
    val fullName: String = "",
    val birthdate: String = "",
    val bio: String = "",
    val photoUrl: String = "",
    val country: String = "",
) {
    val name: String get() = fullName.ifBlank { username }.ifBlank { email.substringBefore('@') }

    internal fun values(): Map<String, String> = mapOf(
        "email" to email, "username" to username, "full_name" to fullName, "birthdate" to birthdate, "bio" to bio, "photo_url" to photoUrl, "country" to country,
    )

    companion object {
        internal fun of(value: (String) -> String) =
            VentusProfile(value("email"), value("username"), value("full_name"), value("birthdate"), value("bio"), value("photo_url"), value("country"))
    }
}

internal data class CloudSession(val uid: String, val email: String, val idToken: String, val refreshToken: String, val expiresAt: Long)

/** [version] is when it was last saved, in nanoseconds. It is null when nothing is saved yet. */
internal data class CloudDocument(val data: String?, val version: Long?)

internal data class CloudKeys(val apiKey: String, val project: String, val authDomain: String, val appId: String, val photoCloud: String, val photoPreset: String) {
    val ready: Boolean get() = apiKey.isNotEmpty() && project.isNotEmpty()
    val takesPhotos: Boolean get() = photoCloud.isNotEmpty() && photoPreset.isNotEmpty()

    companion object {
        val built = if (BuildConfig.VENTUS_STAND_IN.isNotEmpty()) CloudKeys("demo", "demo-ventus", "", "", "", "") else CloudKeys(BuildConfig.VENTUS_API_KEY, BuildConfig.VENTUS_PROJECT_ID, BuildConfig.VENTUS_AUTH_DOMAIN, BuildConfig.VENTUS_APP_ID, BuildConfig.VENTUS_PHOTO_CLOUD, BuildConfig.VENTUS_PHOTO_PRESET)
    }
}

/** The account and database that Ventus for desktop uses (its src/cloud folder). */
internal class VentusCloud(
    private val keys: CloudKeys = CloudKeys.built,
    private val accounts: String = "https://identitytoolkit.googleapis.com/v1/accounts",
    private val tokens: String = "https://securetoken.googleapis.com/v1/token",
    private val database: String = "https://firestore.googleapis.com/v1",
    private val photos: String = "https://api.cloudinary.com/v1_1",
    private val now: () -> Long = System::currentTimeMillis,
) {
    suspend fun signIn(email: String, password: String): CloudSession = enter("signInWithPassword", email, password)

    suspend fun signUp(email: String, password: String): CloudSession = enter("signUp", email, password)

    suspend fun changePassword(session: CloudSession, password: String): CloudSession {
        val reply = account("update", JSONObject().put("idToken", session.idToken).put("password", password).put("returnSecureToken", true))
        return if (reply.optString("idToken").isEmpty()) session else sessionOf(reply, session.email)
    }

    suspend fun sendPasswordReset(email: String) {
        account("sendOobCode", JSONObject().put("requestType", "PASSWORD_RESET").put("email", email))
    }

    suspend fun refresh(uid: String, email: String, refreshToken: String): CloudSession {
        val form = "grant_type=refresh_token&refresh_token=${encoded(refreshToken)}".toRequestBody(FORM)
        val (body, status) = send(Request.Builder().url("$tokens?key=${encoded(keys.apiKey)}").post(form).build())
        if (status != 200) throw accountProblem(body, refreshing = true)
        val reply = parseObject(body)
        val token = reply.optString("id_token").ifEmpty { throw CloudProblem(UNEXPECTED) }
        if (reply.optString("user_id") != uid) throw CloudProblem(SIGN_IN_AGAIN, signInAgain = true)
        return CloudSession(uid, email, token, reply.optString("refresh_token").ifEmpty { refreshToken }, expiry(reply.optString("expires_in")))
    }

    suspend fun profile(session: CloudSession): VentusProfile? {
        val (body, status) = send(authorized(session, userUrl(session)).build())
        if (status == 404) return null
        if (status != 200) throw databaseProblem(status, "Your profile couldn’t be loaded. Please try again.")
        val fields = parseObject(body).optJSONObject("fields") ?: JSONObject()
        return VentusProfile.of { fields.optJSONObject(it)?.opt("stringValue") as? String ?: "" }
    }

    suspend fun saveProfile(session: CloudSession, profile: VentusProfile) {
        val fields = JSONObject()
        profile.values().forEach { (name, value) -> fields.put(name, text(value)) }
        fields.put("updated_at", number(now()))
        val only = fields.keys().asSequence().joinToString("&") { "updateMask.fieldPaths=$it" }
        val (_, status) = send(authorized(session, "${userUrl(session)}?$only").patch(JSONObject().put("fields", fields).toString().toRequestBody(JSON)).build())
        if (status != 200) throw databaseProblem(status, "Your profile couldn’t be saved. Please try again.")
    }

    suspend fun read(session: CloudSession, name: String): CloudDocument {
        val (body, status) = send(authorized(session, "${userUrl(session)}/sync/$name").build())
        if (status == 404) return CloudDocument(null, null)
        if (status != 200) throw databaseProblem(status, NOT_SYNCED)
        val reply = parseObject(body)
        return CloudDocument(reply.optJSONObject("fields")?.optJSONObject("data")?.opt("stringValue") as? String, versionOf(reply.optString("updateTime")))
    }

    private fun versionOf(time: String?): Long = runCatching { Instant.parse(time).let { it.epochSecond * NANOS + it.nano } }.getOrElse { throw CloudProblem(NOT_SYNCED) }

    /** What is saved now. Null when another device saved in between: read again, then try again. */
    suspend fun write(session: CloudSession, name: String, data: String, over: CloudDocument): CloudDocument? {
        // In the body: the local stand-in ignores a version given in the address.
        val condition = JSONObject().apply { over.version?.let { put("updateTime", Instant.ofEpochSecond(0, it).toString()) } ?: put("exists", false) }
        val fields = JSONObject().put("data", text(data)).put("updated_at", number(now()))
        val update = JSONObject().put("name", "${userUrl(session).substringAfter("/v1/")}/sync/$name").put("fields", fields)
        val writes = JSONArray().put(JSONObject().put("update", update).put("currentDocument", condition))
        val request = authorized(session, "${userUrl(session).substringBefore("/users/")}:commit").post(JSONObject().put("writes", writes).toString().toRequestBody(JSON)).build()
        val (body, status) = send(request)
        if (status == 200) return CloudDocument(data, versionOf(parseObject(body).optJSONArray("writeResults")?.optJSONObject(0)?.optString("updateTime")))
        val reason = parseObject(body).optJSONObject("error")?.optString("status")
        if (status == 409 || reason == "FAILED_PRECONDITION" || reason == "NOT_FOUND") return null
        throw databaseProblem(status, NOT_SYNCED)
    }

    suspend fun uploadPhoto(jpeg: ByteArray): String {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("upload_preset", keys.photoPreset)
            .addFormDataPart("file", "avatar.jpg", jpeg.toRequestBody("image/jpeg".toMediaType()))
            .build()
        val (body, status) = send(Request.Builder().url("$photos/${keys.photoCloud}/image/upload").post(form).build())
        return parseObject(body).optString("secure_url").takeIf { status == 200 && it.startsWith("https://") } ?: throw CloudProblem("Your photo couldn’t be uploaded. Please try again.")
    }

    private suspend fun enter(action: String, email: String, password: String): CloudSession =
        sessionOf(account(action, JSONObject().put("email", email).put("password", password).put("returnSecureToken", true)), email)

    private fun sessionOf(reply: JSONObject, email: String): CloudSession {
        val session = CloudSession(reply.optString("localId"), reply.optString("email").ifEmpty { email }, reply.optString("idToken"), reply.optString("refreshToken"), expiry(reply.optString("expiresIn")))
        if (session.uid.isEmpty() || session.idToken.isEmpty() || session.refreshToken.isEmpty()) throw CloudProblem(UNEXPECTED)
        return session
    }

    private suspend fun account(action: String, body: JSONObject): JSONObject {
        val request = Request.Builder().url("$accounts:$action?key=${encoded(keys.apiKey)}").post(body.toString().toRequestBody(JSON)).build()
        val (reply, status) = send(request)
        if (status != 200) throw accountProblem(reply, refreshing = false)
        return parseObject(reply)
    }

    private fun accountProblem(body: String, refreshing: Boolean): CloudProblem {
        val code = parseObject(body).optJSONObject("error")?.optString("message").orEmpty().substringBefore(" :").trim()
        return when (code) {
            "EMAIL_EXISTS" -> CloudProblem("That email is already registered.")
            "EMAIL_NOT_FOUND" -> CloudProblem("No account found for that email.")
            "INVALID_PASSWORD", "INVALID_LOGIN_CREDENTIALS" -> CloudProblem("Incorrect email or password.")
            "INVALID_EMAIL" -> CloudProblem("That email address looks invalid.")
            "USER_DISABLED" -> CloudProblem("This account has been disabled.", signInAgain = refreshing)
            "TOO_MANY_ATTEMPTS_TRY_LATER" -> CloudProblem("Too many attempts. Please try again later.")
            "MISSING_PASSWORD" -> CloudProblem("Enter your password.")
            "MISSING_EMAIL" -> CloudProblem("Enter your email address.")
            "WEAK_PASSWORD" -> CloudProblem("Password should be at least 6 characters.")
            "CREDENTIAL_TOO_OLD_LOGIN_AGAIN" -> CloudProblem("Please sign in again to make this change.")
            "TOKEN_EXPIRED", "USER_NOT_FOUND", "INVALID_REFRESH_TOKEN", "INVALID_ID_TOKEN" -> CloudProblem(SIGN_IN_AGAIN, signInAgain = true)
            else -> CloudProblem(UNEXPECTED)
        }
    }

    private fun databaseProblem(status: Int, otherwise: String) = when (status) {
        429 -> CloudProblem("Ventus is busy right now. Please try again in a few minutes.")
        else -> CloudProblem(otherwise)
    }

    private suspend fun send(request: Request): Pair<String, Int> = try {
        ChatGPTHttp.exchange(request, TIMEOUT_SECONDS) { (ChatGPTHttp.bounded(it, LARGEST_REPLY) ?: throw ChatGPTFailure.Network) to it.code }
    } catch (error: ChatGPTFailure) {
        throw CloudProblem("Can’t connect right now. Check your internet connection.")
    }

    private fun userUrl(session: CloudSession) = "$database/projects/${keys.project}/databases/(default)/documents/users/${encoded(session.uid)}"

    private fun authorized(session: CloudSession, url: String) = Request.Builder().url(url).header("Authorization", "Bearer ${session.idToken}")

    private fun expiry(seconds: String): Long = now() + (seconds.toLongOrNull() ?: 3600L) * 1000

    private fun text(value: String) = JSONObject().put("stringValue", value)

    private fun number(value: Long) = JSONObject().put("integerValue", value.toString())

    private fun encoded(value: String): String = URLEncoder.encode(value, "UTF-8")

    companion object {
        private const val NANOS = 1_000_000_000L
        private const val TIMEOUT_SECONDS = 30L
        private const val LARGEST_REPLY = 8L * 1024 * 1024
        private const val UNEXPECTED = "Something went wrong. Please try again."
        private const val NOT_SYNCED = "Your data couldn’t be synced. Ventus will try again."
        const val SIGN_IN_AGAIN = "Please sign in again to keep syncing."
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val FORM: okhttp3.MediaType = "application/x-www-form-urlencoded".toMediaType()

        fun built(keys: CloudKeys): VentusCloud {
            val host = BuildConfig.VENTUS_STAND_IN.ifEmpty { return VentusCloud(keys) }
            return VentusCloud(keys, "http://$host:9399/identitytoolkit.googleapis.com/v1/accounts", "http://$host:9399/securetoken.googleapis.com/v1/token", "http://$host:8380/v1")
        }

        fun usernameFor(email: String, fullName: String, now: Long): String {
            val base = fullName.ifBlank { email.substringBefore('@') }.lowercase(Locale.ROOT).filter { it in 'a'..'z' || it in '0'..'9' }
            return base.ifEmpty { "user" }.take(18) + "%04d".format(Locale.ROOT, now.mod(10_000L))
        }
    }
}
