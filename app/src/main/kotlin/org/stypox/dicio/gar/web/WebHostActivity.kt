package org.stypox.dicio.gar.web

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import org.stypox.dicio.R

/** Shows Garble's browser ([WebSession]) when the user is learning it a task or helping it out. */
class WebHostActivity : ComponentActivity() {

    enum class Mode { Learn, Help }
    enum class Answer { Done, Cancelled }

    class Request(val mode: Mode, val message: String) {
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
        bar.addView(TextView(this).apply { text = req.message; textSize = 16f })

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
        root.addView(session.view, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (session.view.canGoBack()) session.view.goBack() else answer(Answer.Cancelled)
            }
        })
    }

    private fun answer(a: Answer) {
        request?.answer?.complete(a)
        if (!isFinishing) finish()
    }

    override fun onDestroy() {
        request?.answer?.complete(Answer.Cancelled)
        WebSession.current()?.detach()
        super.onDestroy()
    }

    companion object {
        @Volatile private var current: Request? = null

        /** Shows the browser; the caller awaits [Request.answer] or calls [Request.close]. */
        fun show(context: Context, mode: Mode, message: String): Request {
            val req = Request(mode, message)
            current = req
            context.startActivity(
                Intent(context, WebHostActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
            return req
        }
    }
}
