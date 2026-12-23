package org.stypox.dicio.gar.web

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.stypox.dicio.R

/**
 * Shows Garble's browser ([WebSession]) when the user is learning it a task, helping it out, or
 * opened the page from the picture under an answer.
 */
class WebHostActivity : ComponentActivity() {

    enum class Mode { Learn, Help, View }
    enum class Answer { Done, Cancelled }

    class Request(val mode: Mode, val message: String, val url: String? = null) {
        val answer = CompletableDeferred<Answer>()
        @Volatile var close: (() -> Unit)? = null
    }

    private var request: Request? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val req = current
        val session = WebSession.current()
        if (req == null || session == null || req.answer.isCompleted) {
            finish(); return
        }
        request = req
        req.close = { runOnUiThread { if (!isFinishing) finish() } }

        val pad = (12 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad / 2)
        }
        if (req.message.isNotEmpty()) {
            bar.addView(TextView(this).apply { text = req.message; textSize = 16f })
        }

        if (req.mode == Mode.Learn) {
            val address = EditText(this).apply {
                hint = getString(R.string.web_address_hint)
                setSingleLine()
                imeOptions = EditorInfo.IME_ACTION_GO
                inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI
            }
            val go = {
                val raw = address.text.toString().trim()
                if (raw.isNotEmpty()) {
                    val url = if ("://" in raw) raw else "https://$raw"
                    session.recorder?.invoke(Step(action = "open", url = url))
                    session.view.loadUrl(url)
                }
            }
            address.setOnEditorActionListener { _, id, ev ->
                if (id == EditorInfo.IME_ACTION_GO || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { go(); true } else false
            }
            bar.addView(address, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }

        val buttons = LinearLayout(this).apply { gravity = Gravity.END }
        if (req.mode == Mode.Learn) {
            buttons.addView(Button(this).apply {
                text = getString(R.string.web_read_this)
                setOnClickListener { lifecycleScope.launch { session.setReadMode() } }
            })
        }
        buttons.addView(Button(this).apply {
            text = getString(if (req.mode == Mode.Learn) R.string.web_thats_it else R.string.web_done)
            setOnClickListener { answer(Answer.Done) }
        })
        bar.addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        session.detach()
        session.context.baseContext = this
        val page = FrameLayout(this)
        page.addView(session.view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(page, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)

        // keep the bar and the page clear of the status bar, the navigation bar and the keyboard
        WindowCompat.getInsetsController(window, root).isAppearanceLightStatusBars = true
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val i = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            v.setPadding(i.left, i.top, i.right, i.bottom)
            WindowInsetsCompat.CONSUMED
        }

        // when viewing, back goes through what the user opened, not through what the routine did
        var firstPage = 0
        if (req.mode == Mode.View) {
            viewer = this
            showWhenNotOpened(session, page)
            firstPage = session.view.copyBackForwardList().currentIndex
            val old = System.currentTimeMillis() - session.lastLoadAt > STALE_MS
            if (req.url != null && (old || session.failed || session.view.url != req.url)) {
                if (session.view.url != req.url) firstPage++
                session.view.loadUrl(req.url)
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val back = session.view.canGoBack() &&
                    (req.mode != Mode.View || session.view.copyBackForwardList().currentIndex > firstPage)
                if (back) session.view.goBack() else answer(Answer.Cancelled)
            }
        })
    }

    /** Covers Android's own error page, full of codes, when the page can't be opened. */
    private fun showWhenNotOpened(session: WebSession, page: FrameLayout) {
        val pad = (24 * resources.displayMetrics.density).toInt()
        val retry = Button(this).apply {
            text = getString(R.string.web_try_again)
            setOnClickListener {
                isEnabled = false
                session.view.reload()
            }
        }
        val cover = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad)
            background = window.decorView.background?.constantState?.newDrawable()
            isClickable = true // touches don't reach the page behind it
            visibility = View.GONE
            addView(TextView(context).apply {
                text = getString(R.string.web_not_opened); textSize = 18f; gravity = Gravity.CENTER
            })
            addView(retry, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = pad / 2 })
        }
        page.addView(cover, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        session.onOpened = { failed ->
            cover.visibility = if (failed) View.VISIBLE else View.GONE
            retry.isEnabled = true
        }
    }

    private fun answer(a: Answer) {
        request?.answer?.complete(a)
        if (!isFinishing) finish()
    }

    override fun onDestroy() {
        request?.answer?.complete(Answer.Cancelled)
        if (viewer === this) viewer = null
        // not when the page has already moved on to another screen
        WebSession.current()?.let { if (it.context.baseContext === this) it.detach() }
        super.onDestroy()
    }

    companion object {
        /** After this long the page is loaded again when opened, so it isn't out of date. */
        private const val STALE_MS = 5 * 60_000L

        @Volatile private var current: Request? = null

        /** The activity showing the page in [Mode.View]; main thread only. */
        private var viewer: WebHostActivity? = null

        /** Opens the page at [url], signed in as the routine was. Not while a routine uses it. */
        fun view(context: Context, url: String) {
            if (WebSession.current()?.busy != false) return
            show(context, Mode.View, "", url)
        }

        /** Takes the page back from [view], for a routine to use. */
        suspend fun closeViewer() = withContext(Dispatchers.Main) {
            viewer?.let {
                viewer = null
                WebSession.current()?.detach()
                it.finish()
            }
        }

        /** Shows the browser; the caller awaits [Request.answer] or calls [Request.close]. */
        fun show(context: Context, mode: Mode, message: String, url: String? = null): Request {
            val req = Request(mode, message, url)
            current = req
            context.startActivity(
                Intent(context, WebHostActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
            return req
        }
    }
}
