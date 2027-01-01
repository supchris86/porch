package com.williamsfyi.porch

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/** Who Porch is signed in as: a Post (Mailflare) address and a device key of Porch's own (revocable in Post). */
data class Account(val host: String, val email: String, val key: String) {
    val origin get() = "https://$host"
}

class SignInException(message: String, val needsCode: Boolean = false) : Exception(message)

/**
 * Signing in to Post, three ways:
 * - Continue with Post: one tap, when Post for Android is installed and signed in (it hands Porch a one-time code).
 * - Sign in with Mailflare: Mailflare's approval page in the browser (works with passkeys), back to com.post.porch:/sso.
 * - Email and password (and the 2-step code), the way Porch on Pebble does.
 * Each ends with a device key of Porch's own; the password is never kept.
 */
object Accounts {
    const val DEFAULT_HOST = "mail.williamsfyi.com"
    private const val CLIENT_ID = "post-porch"
    private const val REDIRECT = "com.post.porch:/sso"
    private val POST: Uri = Uri.parse("content://com.post.email.sso")
    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
    val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    private lateinit var app: Context
    private val _account = MutableStateFlow<Account?>(null)
    val account: StateFlow<Account?> = _account
    /** A browser sign-in's answer, handed over by [SsoReturnActivity]. */
    val incoming = MutableStateFlow<Uri?>(null)

    private fun prefs() = app.getSharedPreferences("account", Context.MODE_PRIVATE)

    fun init(context: Context) {
        app = context.applicationContext
        val p = prefs()
        val key = p.getString("key", null)
        if (key != null) _account.value = Account(p.getString("host", DEFAULT_HOST)!!, p.getString("email", "")!!, key)
    }

    private fun save(a: Account) {
        prefs().edit().putString("host", a.host).putString("email", a.email).putString("key", a.key).apply()
        _account.value = a
    }

    private fun deviceName() = "Porch on ${Build.MODEL}".take(100)

    // ----- Continue with Post -----

    /** Whether Post for Android is installed and signed in with Mailflare. */
    suspend fun postSignedIn(): Boolean = withContext(Dispatchers.IO) {
        runCatching { app.contentResolver.call(POST, "status", null, null)?.getBoolean("signedIn") == true }.getOrDefault(false)
    }

    suspend fun viaPost(): Account = withContext(Dispatchers.IO) {
        val v = verifier()
        val extras = Bundle().apply { putString("codeChallenge", challenge(v)); putString("deviceName", deviceName()) }
        val r = runCatching { app.contentResolver.call(POST, "grant", null, extras) }.getOrNull()
            ?: throw SignInException("Post couldn't sign Porch in. Update Post, open it, make sure it's signed in, and try again.")
        val host = Uri.parse(r.getString("origin").orEmpty()).host ?: throw SignInException("Post didn't say which Mailflare to use.")
        exchange(host, r.getString("code").orEmpty(), v)
    }

    // ----- Sign in with Mailflare (browser) -----

    fun beginBrowser(context: Context, host: String) {
        val v = verifier()
        val state = verifier().take(24)
        prefs().edit().putString("pending_verifier", v).putString("pending_state", state).putString("pending_host", host).apply()
        val url = Uri.Builder().scheme("https").authority(host).path("/api/auth/sso/approve")
            .appendQueryParameter("client_id", CLIENT_ID).appendQueryParameter("redirect_uri", REDIRECT)
            .appendQueryParameter("state", state).appendQueryParameter("code_challenge", challenge(v))
            .appendQueryParameter("code_challenge_method", "S256").appendQueryParameter("device_name", deviceName())
            .build()
        context.startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    suspend fun finishBrowser(uri: Uri): Account = withContext(Dispatchers.IO) {
        val p = prefs()
        val v = p.getString("pending_verifier", null)
        val state = p.getString("pending_state", null)
        val host = p.getString("pending_host", null)
        p.edit().remove("pending_verifier").remove("pending_state").remove("pending_host").apply()
        if (uri.getQueryParameter("error") != null) throw SignInException("Sign-in was cancelled.")
        if (v == null || host == null || state == null || uri.getQueryParameter("state") != state) throw SignInException("That sign-in had expired. Try again.")
        exchange(host, uri.getQueryParameter("code").orEmpty(), v)
    }

    private fun exchange(host: String, code: String, verifier: String): Account {
        val body = JSONObject().put("code", code).put("codeVerifier", verifier).put("clientId", CLIENT_ID).put("redirectUri", REDIRECT)
        val (status, json) = post("https://$host/api/auth/sso/token", body, host)
        if (status == 404) throw SignInException("This Mailflare doesn't have Sign in with Mailflare yet. Use your email and password instead.")
        val key = json.optString("key")
        if (status == 400 && json.optString("error").contains("Unknown app", true))
            throw SignInException("Your Mailflare doesn't know Porch yet (its server needs updating). Use your email and password instead.")
        if (status != 200 || key.isEmpty()) throw SignInException(json.optString("error").ifEmpty { "Mailflare turned down the sign-in ($status)." })
        return Account(host, json.optString("email").lowercase(), key).also { save(it) }
    }

    // ----- Email and password -----

    private var challengeToken: String? = null

    /** Email and password; throws with needsCode when the 2-step code is wanted next (then call [withCode]). */
    suspend fun withPassword(host: String, email: String, password: String): Account = withContext(Dispatchers.IO) {
        val (status, json) = post("https://$host/api/auth/device", JSONObject().put("email", email.trim().lowercase()).put("password", password).put("deviceName", deviceName()), host)
        handleDevice(host, email, status, json)
    }

    suspend fun withCode(host: String, email: String, code: String): Account = withContext(Dispatchers.IO) {
        val token = challengeToken ?: throw SignInException("Start again with your password.")
        val (status, json) = post("https://$host/api/auth/device", JSONObject().put("challengeToken", token).put("code", code.filter { it.isDigit() }).put("deviceName", deviceName()), host)
        handleDevice(host, email, status, json)
    }

    private fun handleDevice(host: String, email: String, status: Int, json: JSONObject): Account {
        if (status == 200 && json.optBoolean("mfaRequired") && json.optString("challengeToken").isNotEmpty()) {
            challengeToken = json.optString("challengeToken")
            throw SignInException("Enter the 6-digit code from your authenticator.", needsCode = true)
        }
        val key = json.optString("key")
        if (status in 200..299 && key.isNotEmpty()) {
            challengeToken = null
            return Account(host, json.optString("email").ifEmpty { email }.lowercase(), key).also { save(it) }
        }
        throw SignInException(json.optString("error").ifEmpty { if (status == 401) "Wrong email or password." else "Post said no ($status)." })
    }

    private fun post(url: String, body: JSONObject, host: String): Pair<Int, JSONObject> = try {
        http.newCall(Request.Builder().url(url).header("Accept", "application/json").post(body.toString().toRequestBody(JSON_TYPE)).build()).execute()
            .use { r -> r.code to runCatching { JSONObject(r.body?.string().orEmpty()) }.getOrDefault(JSONObject()) }
    } catch (e: Exception) {
        throw SignInException("Couldn't reach Post at $host. Check your connection.")
    }

    /** Signs out, and removes Porch's device key from Post too. */
    suspend fun signOut() = withContext(Dispatchers.IO) {
        val a = _account.value ?: return@withContext
        runCatching {
            http.newCall(Request.Builder().url("${a.origin}/api/auth/device").header("Authorization", "Bearer ${a.key}").delete().build()).execute().close()
        }
        prefs().edit().clear().apply()
        _account.value = null
        Packages.clear()
    }

    private fun verifier(): String {
        val b = ByteArray(48).also { SecureRandom().nextBytes(it) }
        return Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun challenge(v: String): String =
        Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(v.toByteArray()), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
}

/** Receives com.post.porch:/sso from the browser. */
class SsoReturnActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data
        if (uri != null && uri.scheme == "com.post.porch" && uri.path == "/sso") {
            Accounts.incoming.value = uri
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        finish()
    }
}
