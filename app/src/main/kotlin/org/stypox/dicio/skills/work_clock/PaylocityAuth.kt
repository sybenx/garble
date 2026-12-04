package org.stypox.dicio.skills.work_clock

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.util.Base64
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Gets a Paylocity token the way its site does (the sign-in link with a PKCE check, worked out in
 * ~/punch): a throwaway off-screen WebView opens the link with the cookies the user's sign-in
 * left, the site answers with a code right away, and the code is traded for a token. Null while
 * the site still wants the user to sign in.
 */
object PaylocityAuth {
    private const val TAG = "PaylocityAuth"
    private const val LOGIN_URL = "https://access.paylocity.com/"
    private const val REDIRECT_URI = "https://go.paylocity.com/login"
    private const val TOKEN_URL = "https://go.paylocity.com/api-gw-ext/public/security/v1/token"
    private const val CLIENT_ID = "5a2a0e3a5f06450a99971a403cf6e894"

    private fun b64(raw: ByteArray) =
        Base64.encodeToString(raw, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun token(context: Context, http: OkHttpClient): String? {
        val verifier = b64(ByteArray(48).also { SecureRandom().nextBytes(it) })
        val challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val state = b64(ByteArray(16).also { SecureRandom().nextBytes(it) })
        val url = Uri.parse(LOGIN_URL).buildUpon()
            .appendQueryParameter("client_id", CLIENT_ID)
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", "openid profile")
            .appendQueryParameter("state", state)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("response_mode", "query")
            .build().toString()

        val code = CompletableDeferred<String?>()
        val view = withContext(Dispatchers.Main) {
            WebView(context.applicationContext).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                        val u = r.url
                        if (!u.toString().startsWith(REDIRECT_URI)) return false
                        if (u.getQueryParameter("state") == state) code.complete(u.getQueryParameter("code"))
                        else code.complete(null)
                        return true // the code is ours; the site's page must not use it
                    }

                    override fun onPageFinished(v: WebView, u: String) {
                        Log.d(TAG, "auth page ${u.substringBefore('?')}")
                    }
                }
                loadUrl(url)
            }
        }
        val got = try {
            withTimeoutOrNull(15_000) { code.await() }
        } finally {
            withContext(Dispatchers.Main) { view.stopLoading(); view.destroy() }
        }
        if (got == null) {
            Log.d(TAG, "no code: the site wants a sign-in")
            return null
        }
        return withContext(Dispatchers.IO) {
            val body = FormBody.Builder()
                .add("grant_type", "authorization_code").add("code", got)
                .add("redirect_uri", REDIRECT_URI).add("code_verifier", verifier)
                .add("client_id", CLIENT_ID).build()
            http.newCall(Request.Builder().url(TOKEN_URL).post(body).header("Accept", "application/json").build())
                .execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    if (resp.code != 200) {
                        Log.w(TAG, "token exchange answered ${resp.code}: ${text.take(200)}")
                        return@withContext null
                    }
                    JSONObject(text).optString("access_token").ifEmpty { null }.also {
                        if (it != null) Log.d(TAG, "token claims: ${claims(it)}")
                    }
                }
        }
    }

    /** The JWT's claim names, with values only where they look like ids (for the log). */
    fun claims(token: String): String = try {
        val o = JSONObject(String(Base64.decode(token.split('.')[1], Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)))
        o.keys().asSequence().joinToString { k ->
            val v = o.opt(k).toString()
            if (Regex("(?i)company|employee|emp|client").containsMatchIn(k)) "$k=$v" else k
        }
    } catch (e: Exception) {
        "not a JWT"
    }

    /** Company and employee ids from the token's claims, when it has them. */
    fun idsFromToken(token: String): Pair<String, String>? = try {
        val o = JSONObject(String(Base64.decode(token.split('.')[1], Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)))
        fun find(re: Regex) = o.keys().asSequence().firstOrNull { re.containsMatchIn(it) }?.let { o.optString(it) }
            ?.takeIf { it.isNotBlank() }
        val company = find(Regex("(?i)company.?id|^cid$"))
        val employee = find(Regex("(?i)employee.?id|^eid$|emp.?id"))
        if (company != null && employee != null) company to employee else null
    } catch (e: Exception) {
        null
    }
}
