package org.stypox.dicio.gar.web

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.stypox.dicio.R

/**
 * Plays a [Routine] in the hidden browser. When a step can't be found, a sign-in shows up, or a
 * native step does not get what it needs, the page is shown: the user signs in (Garble carries on
 * as soon as it can, and keeps the sign-in as optional steps), or shows how to do the step, which
 * replaces it ("show me" repair). Changes are saved.
 */
class RoutineRunner(private val context: Context) {

    /** The page as a routine left it, and its address, to open it from the picture. */
    class PagePicture(val image: android.graphics.Bitmap, val url: String?)

    sealed interface Result {
        /** What to say: the native step's answer, the last read step, or "Done". */
        data class Done(val speech: String, val page: PagePicture? = null) : Result
        data object Stopped : Result
        data class Failed(val error: Throwable?) : Result
    }

    /** [extra] goes to the native steps for this run only and is never saved with the routine. */
    suspend fun run(id: String, routine: Routine, extra: Map<String, String> = emptyMap()): Result {
        val session = WebSession.get(context)
        val secrets = WebSecrets(context)
        val since = session.requestCount()
        val steps = routine.steps.toMutableList()
        var changed = false
        var speech: String? = null
        var i = 0
        try {
            session.busy = true
            WebHostActivity.closeViewer()
            while (i < steps.size) {
                val step = steps[i]
                Log.d(TAG, "step $i ${step.action} ${step.target?.describe() ?: step.url ?: step.name}")
                when (step.action) {
                    "open" -> {
                        session.load(step.url ?: error("open without url"))
                        session.settle()
                        i++
                    }

                    "native" -> {
                        val native = NativeStep.ALL[step.name] ?: error("unknown step ${step.name}")
                        // a page asking for a new password is shown even if the step could already
                        // run, or the user would never hear of it
                        val isReady: suspend () -> Boolean = {
                            native.ready(context, session, since) && !session.page().passwordChange
                        }
                        // the site often gets its pass by itself in a while; but once it shows its
                        // sign-in, show it to the user at once rather than at the end of the wait
                        var ready = waitUntilReadyOrSignIn(session, ready = isReady)
                        if (!ready) {
                            // a sign-in learned before (the optional steps just before this one)
                            // that came up after they were passed: fill it in, then wait again
                            val learnedSignIn = steps.subList(0, i).takeLastWhile { it.optional }
                                .filter { onPage(session, it) }
                            if (learnedSignIn.isNotEmpty()) {
                                Log.d(TAG, "replaying ${learnedSignIn.size} sign-in steps")
                                learnedSignIn.forEach { perform(session, it, secrets, 4_000) }
                                ready = waitUntilReadyOrSignIn(session, ready = isReady)
                            }
                        }
                        if (!ready) {
                            val learned = help(session, signInMessage(session), null, secrets, isReady)
                                ?: return Result.Stopped
                            steps.addAll(i, learned); i += learned.size; changed = changed || learned.isNotEmpty()
                        }
                        speech = native.run(context, session, since, step.args + extra) ?: speech
                        // reload, so the picture shows what the step changed
                        session.currentUrl?.let { session.load(it) }
                        session.settle(quietMs = 2000, maxMs = 15_000)
                        i++
                    }

                    else -> {
                        if (step.optional) {
                            if (onPage(session, step)) perform(session, step, secrets, 4_000)
                            i++
                            continue
                        }
                        val done = perform(session, step, secrets, 15_000)
                        if (done != null) {
                            if (done.startsWith("text:")) speech = done.removePrefix("text:")
                            i++
                            continue
                        }
                        if (session.page().signIn) {
                            // a sign-in in the way: once the user is through, retry the same step
                            val learned = help(session, signInMessage(session), null, secrets) {
                                find(session, step)
                            } ?: return Result.Stopped
                            steps.addAll(i, learned); i += learned.size; changed = changed || learned.isNotEmpty()
                        } else {
                            val shown = help(session, R.string.web_show_me_message, step.target?.describe(), secrets, null)
                                ?: return Result.Stopped
                            steps.removeAt(i)
                            steps.addAll(i, shown.map { it.copy(optional = false) })
                            i += shown.size
                            changed = true
                        }
                    }
                }
            }
            session.settle(quietMs = 800, maxMs = 5_000)
            var top = 0
            routine.show?.let { text ->
                session.setHeight(PICTURE_LAYOUT_HEIGHT)
                delay(1500)
                var found: String? = null
                waitFor(6_000) {
                    found = session.js("window.__gar.show(${kotlinx.serialization.json.JsonPrimitive(text)})")
                    found?.startsWith("ok") == true
                }
                Log.d(TAG, "show '$text': $found")
                top = (found?.split(':')?.getOrNull(1)?.toIntOrNull() ?: 0)
                    .coerceAtMost(PICTURE_LAYOUT_HEIGHT - 2000)
            }
            val picture = session.snapshot(top)?.let { PagePicture(it, session.address()) }
            session.setHeight(2200)
            return Result.Done(speech ?: context.getString(R.string.web_done_speech), picture)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "routine $id failed", e)
            return Result.Failed(e)
        } finally {
            session.busy = false
            if (changed) RoutineStore(context).save(id, routine.copy(steps = steps))
        }
    }

    private fun onPage(session: WebSession, step: Step): Boolean {
        val url = session.currentUrl ?: return false
        val here = android.net.Uri.parse(url).let { "${it.host}${it.path}" }
        return step.page == null || here.trimEnd('/') == step.page.trimEnd('/')
    }

    private suspend fun signInMessage(session: WebSession): Int =
        if (session.page().passwordChange) R.string.web_password_change_message
        else R.string.web_sign_in_message

    private suspend fun find(session: WebSession, step: Step): Boolean =
        session.js("window.__gar.find(${WebSession.JSON.encodeToString(Target.serializer(), step.target ?: Target())})?'1':''") == "1"

    /**
     * Runs a page step, waiting up to [waitMs] for its element; null if it never showed up, or if
     * it is a learned sign-in step and the page asks for a new password instead ("change").
     */
    private suspend fun perform(session: WebSession, step: Step, secrets: WebSecrets, waitMs: Long): String? {
        val value = step.secret?.let { secrets[it] } ?: step.value
        val json = WebSession.JSON.encodeToString(Step.serializer(), step.copy(value = value, secret = null))
        var result: String? = null
        waitFor(waitMs) {
            result = session.js("window.__gar.run($json)")
            result != null && result != "missing"
        }
        if (result == null || result == "missing" || result == "change") return null
        if (step.action == "click" || step.action == "submit") {
            delay(600)
            session.settle(quietMs = 1200, maxMs = 15_000)
        }
        return result
    }

    /**
     * Shows the page with [message]; records what the user does. Ends when [until] holds (it
     * then hides the page) or the user taps Done. Null if the user backed out.
     */
    private suspend fun help(
        session: WebSession,
        message: Int,
        arg: String?,
        secrets: WebSecrets,
        until: (suspend () -> Boolean)?,
    ): List<Step>? {
        val recorded = mutableListOf<Step>()
        session.recorder = { recorded.addRecorded(it, secrets) }
        val text = if (arg == null) context.getString(message) else context.getString(message, arg)
        val req = WebHostActivity.show(context, WebHostActivity.Mode.Help, text)
        try {
            while (true) {
                if (req.answer.isCompleted) {
                    return if (req.answer.await() == WebHostActivity.Answer.Done) recorded.toList() else null
                }
                if (until != null && until()) {
                    req.close?.invoke()
                    return recorded.toList()
                }
                delay(500)
            }
        } finally {
            session.recorder = null
            req.close?.invoke()
        }
    }

    companion object {
        private const val TAG = "RoutineRunner"

        /** How tall the hidden page is laid out for the picture, so the part it shows is drawn. */
        private const val PICTURE_LAYOUT_HEIGHT = 12_000

        /** A sign-in's address, for a form that asks for the username before any password. */
        private val LOGIN_URL = Regex("(?i)(log-?in|sign-?in|sign_in|/auth|//access\\.|/sso)")

        /**
         * Waits up to [maxMs] for [ready]. Returns false early, so the page is shown, once the page
         * is a sign-in: a password field for [passwordMs], or a sign-in address for [addressMs]
         * (the redirects of a sign-in that goes through by itself pass such addresses quickly).
         */
        suspend fun waitUntilReadyOrSignIn(
            session: WebSession,
            maxMs: Long = 40_000,
            passwordMs: Long = 1_000,
            addressMs: Long = 3_000,
            ready: suspend () -> Boolean,
        ): Boolean {
            var since: Long? = null
            var isReady = false
            waitFor(maxMs) {
                if (ready()) {
                    isReady = true
                    return@waitFor true
                }
                val page = session.page()
                val password = page.signIn
                if (!password && !LOGIN_URL.containsMatchIn(page.url)) {
                    since = null
                    return@waitFor false
                }
                val now = android.os.SystemClock.elapsedRealtime()
                val start = since ?: now.also { since = it }
                (now - start >= if (password) passwordMs else addressMs).also {
                    if (it) Log.d(TAG, "sign-in shown after ${now - start} ms on it")
                }
            }
            return isReady
        }

        suspend fun waitFor(ms: Long, check: suspend () -> Boolean): Boolean =
            withTimeoutOrNull(ms) {
                while (!check()) delay(300)
                true
            } ?: false

        /**
         * Adds a recorded step: a fill replaces the fill of the same field just before it, and
         * a password goes to [WebSecrets] (the step keeps only its key).
         */
        fun MutableList<Step>.addRecorded(step: Step, secrets: WebSecrets?) {
            var s = step
            if (s.action == "fill" && s.secret != null) {
                val key = "${s.page.orEmpty()}#${s.target?.name?.ifBlank { null } ?: s.target?.id ?: "password"}"
                secrets?.set(key, s.value.orEmpty())
                s = s.copy(secret = key, value = null)
            }
            val last = lastOrNull()
            if (s.action == "fill" && last?.action == "fill" && last.target == s.target) removeAt(size - 1)
            add(s)
        }
    }
}
