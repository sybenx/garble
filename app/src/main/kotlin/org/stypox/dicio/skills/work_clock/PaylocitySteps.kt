package org.stypox.dicio.skills.work_clock

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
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
    private val COOKIES = { android.webkit.CookieManager.getInstance().getCookie("https://go.paylocity.com/") }
    private val HTTP = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()

    sealed interface Outcome {
        data class Status(val last: PaylocityApi.Punch?) : Outcome
        /** [described] is what it clocked in as, e.g. "Driver, Flex 200". */
        data class Punched(val clockIn: Boolean, val time: ZonedDateTime?, val described: String? = null) : Outcome
        data class Already(val clockIn: Boolean, val since: ZonedDateTime?) : Outcome
        data class NotOffered(val clockIn: Boolean) : Outcome
        data object NotShowing : Outcome
        data class Failed(val error: Throwable?) : Outcome
        /** The clock-in form's choices, for "what can I clock in as". */
        data class Options(val text: String) : Outcome
        /** A clock-in without a full, current pick of cost centers: nothing was sent. */
        data class NoChoice(val options: String) : Outcome
    }

    /** Learns the token and ids from the page's requests since the routine started. */
    private fun learn(store: PaylocityStore, session: WebSession, since: Int): Boolean {
        var fresh = false
        for ((url, headers) in session.requestsSince(since)) {
            if (!url.contains("paylocity.com")) continue
            IDS.find(url)?.let {
                if (store.companyId != it.groupValues[1] || store.employeeId != it.groupValues[2])
                    Log.d(TAG, "ids ${it.groupValues[1]}/${it.groupValues[2]} from ${url.substringBefore('?')}")
                store.companyId = it.groupValues[1]; store.employeeId = it.groupValues[2]
            }
            val auth = headers.entries.firstOrNull { it.key.equals("Authorization", true) }?.value
            if (auth != null && auth.startsWith("Bearer ", true) && url.startsWith(PaylocityApi.BASE + "/time/")) {
                // only the time API's requests: other parts of the site (userinfo) use other tokens
                if (!fresh) Log.d(TAG, "page token from ${url.substringBefore('?')}")
                store.token = auth.substring(7).trim(); fresh = true
            }
        }
        return fresh
    }

    @Volatile private var lastAuthTry = 0L

    /**
     * The API once there is a token and the ids: from the store, from the page's own requests, or
     * by asking the site for a token with the browser's cookies (tried at most every 8 seconds,
     * as this is polled while the user signs in).
     */
    private suspend fun api(context: Context, session: WebSession, since: Int): PaylocityApi? {
        val store = PaylocityStore(context)
        learn(store, session, since)
        // not while the user is on the sign-in pages: a second visit there could spoil their form
        val onSignIn = session.currentUrl?.contains("access.paylocity.com") == true
        if (store.token == null && !onSignIn && System.currentTimeMillis() - lastAuthTry > 8_000) {
            lastAuthTry = System.currentTimeMillis()
            PaylocityAuth.token(context, HTTP)?.let { t ->
                store.token = t
                PaylocityAuth.idsFromToken(t)?.let { (c, e) ->
                    if (store.companyId == null) store.companyId = c
                    if (store.employeeId == null) store.employeeId = e
                }
            }
        }
        val token = store.token ?: return null
        val company = store.companyId
        val employee = store.employeeId
        if (company == null || employee == null) {
            Log.w(TAG, "token but no ids yet; claims: ${PaylocityAuth.claims(token)}")
            return null
        }
        return PaylocityApi(HTTP, token, company, employee, COOKIES)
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
            val api = api(context, session, since) ?: run {
                Log.w(TAG, "no token or ids after the sign-in")
                return speak(context, Outcome.Failed(null))
            }
            val outcome = try {
                withContext(Dispatchers.IO) { go(api, args, PaylocityStore(context)) }
            } catch (e: PaylocityApi.Unauthorized) {
                Log.w(TAG, "Paylocity turned the token down: ${e.message}")
                val store = PaylocityStore(context)
                val failed = store.token
                store.token = null
                // wait for the page's own time requests to show the token they use
                var fresh: String? = null
                repeat(50) {
                    if (fresh == null) {
                        learn(store, session, since)
                        fresh = store.token?.takeIf { it != failed }
                        if (fresh == null) delay(300)
                    }
                }
                val token = fresh
                if (token == null) Outcome.Failed(e) else try {
                    withContext(Dispatchers.IO) {
                        go(PaylocityApi(HTTP, token, store.companyId!!, store.employeeId!!, COOKIES), args, store)
                    }
                } catch (e2: Exception) {
                    Log.w(TAG, "page token failed too", e2)
                    store.token = null
                    Outcome.Failed(e2)
                }
            } catch (e: Exception) {
                Log.w(TAG, "paylocity step failed", e)
                Outcome.Failed(e)
            }
            return speak(context, outcome)
        }

        abstract suspend fun go(api: PaylocityApi, args: Map<String, String>, store: PaylocityStore): Outcome
    }

    val Status: NativeStep = object : Base() {
        override suspend fun go(api: PaylocityApi, args: Map<String, String>, store: PaylocityStore): Outcome {
            val last = api.lastPunch()
            refreshChoices(api, store)
            return Outcome.Status(last)
        }
    }

    /** Keeps the clock-in form's choices current, so "clock me in" can ask with them. */
    private fun refreshChoices(api: PaylocityApi, store: PaylocityStore): List<PaylocityApi.CostCenter>? =
        try {
            val body = api.costCentersJson()
            val list = PaylocityApi.parseCostCenters(body)
            Log.d(TAG, "clock-in choices: ${list.map { "L${it.level} ${it.name} (${it.code}) ${it.id}${if (it.isDefault) " default" else ""}" }}")
            if (list.isNotEmpty()) store.costCentersJson = body
            list
        } catch (e: PaylocityApi.Unauthorized) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "could not read the clock-in choices", e)
            null
        }

    val Options: NativeStep = object : Base() {
        override suspend fun go(api: PaylocityApi, args: Map<String, String>, store: PaylocityStore): Outcome {
            val list = refreshChoices(api, store) ?: return Outcome.Failed(null)
            return Outcome.Options(WorkClockChoice.listAll(list))
        }
    }

    val Punch: NativeStep = object : Base() {
        override suspend fun go(api: PaylocityApi, args: Map<String, String>, store: PaylocityStore): Outcome {
            val clockIn = args["punch"] == "in"
            val before = api.lastPunch()
            if ((before?.onClock == true) == clockIn) return Outcome.Already(clockIn, before?.time)
            val actions = api.actions()
            Log.d(TAG, "offered: ${actions.map { "${it.type}${if (it.blocked) "(blocked)" else ""} ${it.costCenters}" }}")
            val wanted = if (clockIn) PaylocityApi.CLOCK_IN else listOf("clockOut")
            val action = wanted.firstNotNullOfOrNull { t -> actions.firstOrNull { it.type == t && !it.blocked } }
                ?: return Outcome.NotOffered(clockIn)
            // clock-in: Unallocated and Flex, plus only what was said (WorkClockChoice)
            var described: String? = null
            val costCenters = if (!clockIn) action.costCenters else {
                val choices = refreshChoices(api, store) ?: return Outcome.Failed(null)
                val pick = WorkClockChoice.pick(choices, args["role"]?.takeIf { it.isNotBlank() })
                Log.d(TAG, "clock-in pick ${pick.ids} open ${pick.open} (said '${args["role"]}')")
                if (!pick.complete) {
                    store.askedChoiceAt = System.currentTimeMillis()
                    return Outcome.NoChoice(WorkClockChoice.listOptions(choices, pick.open))
                }
                described = WorkClockChoice.describe(pick, onlyChoices = choices)
                JsonArray(pick.ids.map(::JsonPrimitive))
            }
            if (args["dry_run"] == "true") {
                Log.d(TAG, "dry run: would send ${action.type} $costCenters")
                return Outcome.Status(before)
            }
            // sent once, never resent
            api.punch(action.type, costCenters)
            repeat(6) {
                delay(1000)
                val after = api.lastPunch()
                if (after != null && after.id != before?.id && after.type == action.type)
                    return Outcome.Punched(clockIn, after.time, described)
            }
            return Outcome.NotShowing
        }
    }
}
