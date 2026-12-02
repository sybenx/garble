package org.stypox.dicio.gar.web

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.util.Log
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Runs a [WebRecipe]: first off screen, then, if the site wants the user, on screen. */
object WebStepRunner {
    private const val TAG = "WebStep"

    sealed interface Result {
        data object Done : Result
        /** The site wants the user but [run] was told not to show it. */
        data object NeedsUser : Result
        /** The user closed the page before the step finished. */
        data object Cancelled : Result
        data object TimedOut : Result
    }

    /**
     * @param showIfNeeded open the page for the user when the site asks for them
     */
    suspend fun run(
        context: Context,
        recipe: WebRecipe,
        showIfNeeded: Boolean = true,
        quietTimeoutMs: Long = 45_000,
        userTimeoutMs: Long = 10 * 60_000,
    ): Result {
        recipe.reset()
        if (recipe.isDone()) return Result.Done
        val quiet = runOffScreen(context.applicationContext, recipe, quietTimeoutMs)
        if (quiet != Result.NeedsUser || !showIfNeeded) return quiet
        return runOnScreen(context, recipe, userTimeoutMs)
    }

    private suspend fun runOffScreen(context: Context, recipe: WebRecipe, timeoutMs: Long): Result {
        val outcome = CompletableDeferred<Result>()
        val view = withContext(Dispatchers.Main) {
            WebView(context).also { view ->
                // a laid out page, as some sites only run their scripts on a visible size
                view.layout(0, 0, 1080, 2200)
                setUp(view, recipe, interactive = false) {}
                view.loadUrl(recipe.startUrl)
            }
        }
        try {
            return withTimeoutOrNull(timeoutMs) {
                // requests can finish the step without a page load (a token in a header)
                while (!outcome.isCompleted) {
                    if (recipe.isDone()) outcome.complete(Result.Done)
                    else if (recipe.needsUser()) outcome.complete(Result.NeedsUser)
                    delay(250)
                }
                outcome.await()
            } ?: Result.TimedOut
        } finally {
            withContext(Dispatchers.Main) {
                CookieManager.getInstance().flush()
                view.stopLoading()
                view.destroy()
            }
        }
    }

    private suspend fun runOnScreen(context: Context, recipe: WebRecipe, timeoutMs: Long): Result {
        recipe.reset()
        val pending = WebStepActivity.Pending(recipe)
        WebStepActivity.pending = pending
        context.startActivity(
            Intent(context, WebStepActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return try {
            withTimeoutOrNull(timeoutMs) { pending.result.await() } ?: Result.TimedOut
        } finally {
            if (WebStepActivity.pending === pending) WebStepActivity.pending = null
            pending.close?.invoke()
        }
    }

    /** Wires the recipe into a WebView; [onPage] runs after each page load, on the main thread. */
    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    internal fun setUp(
        view: WebView,
        recipe: WebRecipe,
        interactive: Boolean,
        onPage: (String) -> Unit,
    ) {
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.settings.setGeolocationEnabled(false)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        view.addJavascriptInterface(object {
            @JavascriptInterface
            fun post(key: String, value: String) = recipe.onMessage(key, value)
        }, "GarWeb")
        view.webChromeClient = object : WebChromeClient() {
            // the page never gets the location, or the camera and microphone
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
                if (request != null) {
                    try {
                        recipe.onRequest(request.url.toString(), request.requestHeaders.orEmpty())
                    } catch (e: Exception) {
                        Log.w(TAG, "onRequest failed", e)
                    }
                }
                return null
            }

            override fun onPageFinished(view: WebView, url: String) {
                Log.d(TAG, "page ${url.substringBefore('?')} interactive=$interactive")
                recipe.scriptFor(url, interactive)?.let { view.evaluateJavascript(it, null) }
                onPage(url)
            }
        }
    }
}
