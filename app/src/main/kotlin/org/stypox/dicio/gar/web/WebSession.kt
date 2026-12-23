package org.stypox.dicio.gar.web

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.util.Log
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlin.coroutines.resume

/**
 * Garble's one browser: a WebView that runs off screen and is moved into [WebHostActivity] when
 * the user should see it, keeping the same page. Cookies stay between runs. The page never gets
 * the location, camera or microphone.
 */
class WebSession private constructor(app: Context) {
    val context = MutableContextWrapper(app)
    private val appContext = app
    var view: WebView
        private set

    /** Requests the pages made, newest last, with their headers (to learn tokens and ids). */
    private val requests = ArrayDeque<Pair<String, Map<String, String>>>()

    /** Gets the steps the user takes on the page, while set. */
    @Volatile var recorder: ((Step) -> Unit)? = null

    /** A routine is running or being learned: the page is not free to look at. */
    @Volatile var busy = false

    /** The page's address, readable from any thread. */
    @Volatile var currentUrl: String? = null
        private set

    @Volatile var lastLoadAt = 0L
        private set
    @Volatile var loading = false
        private set

    /** The last page could not be opened (no connection, no such site); main thread only. */
    var failed = false
        private set

    /** Told when a page has opened (false) or could not be opened (true), while set. */
    var onOpened: ((failed: Boolean) -> Unit)? = null

    init {
        // an off-screen page only redraws what it scrolls to when it draws the whole document
        WebView.enableSlowWholeDocumentDraw()
        view = WebView(context)
        view.layout(0, 0, 1080, 2200)
        setUp()
    }

    fun requestsSince(index: Int): List<Pair<String, Map<String, String>>> =
        synchronized(requests) { requests.drop((index - dropped).coerceAtLeast(0)) }

    fun requestCount() = synchronized(requests) { requests.size + dropped }
    private var dropped = 0

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun setUp() {
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.settings.setGeolocationEnabled(false)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        view.addJavascriptInterface(object {
            @JavascriptInterface
            fun post(key: String, value: String) {
                if (key != "rec") return
                val step = try {
                    JSON.decodeFromString(Step.serializer(), value)
                } catch (e: Exception) {
                    Log.w(TAG, "bad recorded step", e); return
                }
                view.post { recorder?.invoke(step) }
            }
        }, "GarWeb")
        view.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(
                origin: String?, callback: GeolocationPermissions.Callback?,
            ) {
                callback?.invoke(origin, false, false)
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                request?.deny()
            }
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?, request: WebResourceRequest?,
            ): WebResourceResponse? {
                if (request != null) synchronized(requests) {
                    requests.addLast(request.url.toString() to request.requestHeaders.orEmpty())
                    if (requests.size > 500) { requests.removeFirst(); dropped++ }
                }
                return null
            }

            /**
             * Android kills the page's renderer when the phone is short on memory; the WebView
             * then stays blank (seen on the phone). A new one takes its place, on the same page,
             * where the old one was shown.
             */
            override fun onRenderProcessGone(
                gone: WebView?, detail: android.webkit.RenderProcessGoneDetail?,
            ): Boolean {
                Log.w(TAG, "page renderer gone (crash=${detail?.didCrash()}), starting a new one")
                val old = this@WebSession.view
                val url = currentUrl
                val parent = old.parent as? android.view.ViewGroup
                val index = parent?.indexOfChild(old) ?: -1
                val params = old.layoutParams
                parent?.removeView(old)
                old.destroy()
                this@WebSession.view = WebView(context)
                this@WebSession.view.layout(0, 0, 1080, 2200)
                setUp()
                if (parent != null) parent.addView(this@WebSession.view, index, params)
                if (url != null && url != "about:blank") this@WebSession.view.loadUrl(url)
                return true
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                loading = true
                failed = false
                currentUrl = url
                lastLoadAt = System.currentTimeMillis()
            }

            override fun onReceivedError(
                view: WebView, request: WebResourceRequest, error: WebResourceError,
            ) {
                if (!request.isForMainFrame) return
                Log.w(TAG, "page not opened: ${error.errorCode} ${error.description}")
                failed = true
                onOpened?.invoke(true)
            }

            override fun onPageFinished(view: WebView, url: String) {
                loading = false
                currentUrl = url
                lastLoadAt = System.currentTimeMillis()
                Log.d(TAG, "page ${url.substringBefore('?')}")
                view.evaluateJavascript(WebScript.SOURCE, null)
                if (!failed) onOpened?.invoke(false)
            }
        }
    }

    /** Runs [code] after making sure the page script is there; returns its value, unquoted. */
    suspend fun js(code: String): String? = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            view.evaluateJavascript("${WebScript.SOURCE}\n$code") { raw ->
                val value = try {
                    (Json.parseToJsonElement(raw ?: "null") as? JsonPrimitive)
                        ?.takeIf { it.isString }?.jsonPrimitive?.content
                } catch (e: Exception) {
                    null
                }
                if (cont.isActive) cont.resume(value)
            }
        }
    }

    suspend fun load(url: String) = withContext(Dispatchers.Main) {
        lastLoadAt = System.currentTimeMillis()
        loading = true
        view.loadUrl(url)
    }

    /** The address as the page itself last set it (single-page sites change it without loading). */
    suspend fun address(): String? = withContext(Dispatchers.Main) { view.url ?: currentUrl }

    /** Waits until no page has loaded for [quietMs] (redirects and single-page apps settle). */
    suspend fun settle(quietMs: Long = 1500, maxMs: Long = 20_000) {
        withTimeoutOrNull(maxMs) {
            while (loading || System.currentTimeMillis() - lastLoadAt < quietMs) delay(200)
        }
    }

    /**
     * [signIn]: the page has a password field. [passwordChange]: it has several, so it asks for a
     * new password; that is the user's to answer, so nothing on it is recorded or replayed.
     */
    data class PageInfo(val url: String, val signIn: Boolean, val passwordChange: Boolean = false)

    suspend fun page(): PageInfo {
        val raw = js("window.__gar.page()") ?: return PageInfo("", false)
        return try {
            val o = Json.parseToJsonElement(raw) as kotlinx.serialization.json.JsonObject
            PageInfo(
                o["url"]?.jsonPrimitive?.content.orEmpty(),
                o["signIn"]?.jsonPrimitive?.content == "true",
                o["passwordChange"]?.jsonPrimitive?.content == "true",
            )
        } catch (e: Exception) {
            PageInfo("", false)
        }
    }

    suspend fun setReadMode() = js("window.__gar.readMode=true")

    /**
     * A picture of the page as it is now, half size, kept only in memory: shown with the answer
     * so the user sees what the site really says.
     */
    suspend fun snapshot(top: Int = 0): android.graphics.Bitmap? = withContext(Dispatchers.Main) {
        try {
            val w = view.width.takeIf { it > 0 } ?: 1080
            val h = 2000
            val full = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(full)
            canvas.translate(0f, -(top - 200).coerceAtLeast(0).toFloat())
            view.draw(canvas)
            android.graphics.Bitmap.createScaledBitmap(full, w / 2, h / 2, true).also { full.recycle() }
        } catch (e: Exception) {
            Log.w(TAG, "snapshot failed", e); null
        }
    }

    /** Lays the hidden page out [height] pixels tall (everything at once, for a picture). */
    suspend fun setHeight(height: Int) = withContext(Dispatchers.Main) {
        if (view.parent == null) view.layout(0, 0, 1080, height)
    }

    /** Puts the browser back off screen. */
    fun detach() {
        (view.parent as? android.view.ViewGroup)?.removeView(view)
        context.baseContext = appContext
        onOpened = null
        CookieManager.getInstance().flush()
    }

    companion object {
        private const val TAG = "WebSession"
        val JSON = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = false }

        @Volatile private var instance: WebSession? = null

        suspend fun get(context: Context): WebSession = instance ?: withContext(Dispatchers.Main) {
            instance ?: WebSession(context.applicationContext).also { instance = it }
        }

        /** The session, if one exists already (for the activity). */
        fun current(): WebSession? = instance
    }
}
