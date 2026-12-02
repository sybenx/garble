package org.stypox.dicio.skills.work_clock

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.stypox.dicio.gar.web.NativeStep
import org.stypox.dicio.gar.web.WebSession
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * Paylocity's punch as native routine steps: once go.paylocity.com has signed itself in, its own
 * API requests carry the bearer token and the company and employee ids, and the punch is the
 * request the clock button sends (worked out in ~/punch).
 */
object PaylocitySteps {
    private const val TAG = "PaylocitySteps"
    private val IDS = Regex("/companies/([^/?]+)/employees/([^/?]+)")
    private val HTTP = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()

    sealed interface Outcome {
        data class Status(val last: PaylocityApi.Punch?) : Outcome
        data class Punched(val clockIn: Boolean, val time: ZonedDateTime?) : Outcome
        data class Already(val clockIn: Boolean, val since: ZonedDateTime?) : Outcome
        data class NotOffered(val clockIn: Boolean) : Outcome
        data object NotShowing : Outcome
        data class Failed(val error: Throwable?) : Outcome
    }

    /** Learns the token and ids from the page's requests since the routine started. */
    private fun learn(store: PaylocityStore, session: WebSession, since: Int): Boolean {
        var fresh = false
        for ((url, headers) in session.requestsSince(since)) {
            if (!url.startsWith(PaylocityApi.BASE)) continue
            IDS.find(url)?.let { store.companyId = it.groupValues[1]; store.employeeId = it.groupValues[2] }
            val auth = headers.entries.firstOrNull { it.key.equals("Authorization", true) }?.value
            if (auth != null && auth.startsWith("Bearer ", true)) {
                store.token = auth.substring(7).trim(); fresh = true
            }
        }
        return fresh
    }

    private fun api(context: Context, session: WebSession, since: Int): PaylocityApi? {
        val store = PaylocityStore(context)
        learn(store, session, since)
        val token = store.token ?: return null
        return PaylocityApi(HTTP, token, store.companyId ?: return null, store.employeeId ?: return null)
    }

    private fun speak(context: Context, outcome: Outcome) =
        WorkClockOutput.speech(outcome) { id, arg ->
            if (arg == null) context.getString(id) else context.getString(id, arg)
        }

    private abstract class Base : NativeStep {
        override suspend fun ready(context: Context, session: WebSession, since: Int) =
            api(context, session, since) != null

        override suspend fun run(
            context: Context, session: WebSession, since: Int, args: Map<String, String>,
        ): String {
            val api = api(context, session, since) ?: return speak(context, Outcome.Failed(null))
            val outcome = try {
                withContext(Dispatchers.IO) { go(api, args) }
            } catch (e: PaylocityApi.Unauthorized) {
                PaylocityStore(context).token = null
                Outcome.Failed(e)
            } catch (e: Exception) {
                Log.w(TAG, "paylocity step failed", e)
                Outcome.Failed(e)
            }
            return speak(context, outcome)
        }

        abstract suspend fun go(api: PaylocityApi, args: Map<String, String>): Outcome
    }

    val Status: NativeStep = object : Base() {
        override suspend fun go(api: PaylocityApi, args: Map<String, String>) = Outcome.Status(api.lastPunch())
    }

    val Punch: NativeStep = object : Base() {
        override suspend fun go(api: PaylocityApi, args: Map<String, String>): Outcome {
            val clockIn = args["punch"] == "in"
            val before = api.lastPunch()
            if ((before?.onClock == true) == clockIn) return Outcome.Already(clockIn, before?.time)
            val actions = api.actions()
            Log.d(TAG, "offered: ${actions.map { "${it.type}${if (it.blocked) "(blocked)" else ""} ${it.costCenters}" }}")
            val wanted = if (clockIn) PaylocityApi.CLOCK_IN else listOf("clockOut")
            val action = wanted.firstNotNullOfOrNull { t -> actions.firstOrNull { it.type == t && !it.blocked } }
                ?: return Outcome.NotOffered(clockIn)
            if (args["dry_run"] == "true") {
                Log.d(TAG, "dry run: would send ${action.type} ${action.costCenters}")
                return Outcome.Status(before)
            }
            // sent once, never resent
            api.punch(action.type, action.costCenters)
            repeat(6) {
                delay(1000)
                val after = api.lastPunch()
                if (after != null && after.id != before?.id && after.type == action.type)
                    return Outcome.Punched(clockIn, after.time)
            }
            return Outcome.NotShowing
        }
    }
}
