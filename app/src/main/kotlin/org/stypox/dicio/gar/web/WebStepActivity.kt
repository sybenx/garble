package org.stypox.dicio.gar.web

import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import kotlinx.coroutines.CompletableDeferred

/**
 * Shows a [WebRecipe]'s page to the user, for the times a site wants them (signing in, a
 * security question). Closes itself as soon as the step is done.
 */
class WebStepActivity : ComponentActivity() {

    class Pending(val recipe: WebRecipe) {
        val result = CompletableDeferred<WebStepRunner.Result>()
        @Volatile var close: (() -> Unit)? = null
    }

    private var webView: WebView? = null
    private var pending: Pending? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = pending ?: Companion.pending
        if (p == null || p.result.isCompleted) {
            finish()
            return
        }
        pending = p
        p.close = { runOnUiThread { finish() } }

        val view = WebView(this)
        webView = view
        setContentView(view)
        WebStepRunner.setUp(view, p.recipe, interactive = true) {
            if (p.recipe.isDone()) done(WebStepRunner.Result.Done)
        }
        // a token may arrive in a request header between page loads
        val poll = object : Runnable {
            override fun run() {
                if (p.recipe.isDone()) done(WebStepRunner.Result.Done)
                else view.postDelayed(this, 300)
            }
        }
        view.postDelayed(poll, 300)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (view.canGoBack()) view.goBack() else done(WebStepRunner.Result.Cancelled)
            }
        })
        view.loadUrl(p.recipe.startUrl)
    }

    private fun done(result: WebStepRunner.Result) {
        pending?.result?.complete(result)
        if (!isFinishing) finish()
    }

    override fun onDestroy() {
        CookieManager.getInstance().flush()
        pending?.result?.complete(WebStepRunner.Result.Cancelled)
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    companion object {
        @Volatile internal var pending: Pending? = null
    }
}
