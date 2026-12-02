package org.stypox.dicio.skills.work_clock

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.stypox.dicio.gar.web.WebStepRunner
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** Clocks in and out on Paylocity from the phone: [PaylocityRecipe] signs in, [PaylocityApi] punches. */
class WorkClock(private val context: Context) {
    private val store = PaylocityStore(context)
    private val recipe = PaylocityRecipe(store)

    sealed interface Outcome {
        data class Status(val last: PaylocityApi.Punch?) : Outcome
        data class Punched(val clockIn: Boolean, val time: ZonedDateTime?) : Outcome
        data class Already(val clockIn: Boolean, val since: ZonedDateTime?) : Outcome
        /** Paylocity is not offering that punch, or is blocking it. */
        data class NotOffered(val clockIn: Boolean) : Outcome
        /** Accepted, but the timecard does not show it yet. */
        data object NotShowing : Outcome
        data object SignInCancelled : Outcome
        data class Failed(val error: Throwable?) : Outcome
    }

    private suspend fun api(fresh: Boolean): PaylocityApi? {
        if (fresh) store.token = null
        var token = store.token
        if (token == null || store.companyId == null || store.employeeId == null) {
            val result = WebStepRunner.run(context, recipe)
            Log.d(TAG, "web step: $result")
            if (result != WebStepRunner.Result.Done) return null
            token = store.token ?: return null
        }
        return PaylocityApi(HTTP, token, store.companyId!!, store.employeeId!!)
    }

    /** Runs [block], signing in again once if Paylocity turned the token down before any punch. */
    private suspend fun <T> withApi(block: suspend (PaylocityApi) -> T): T? {
        for (fresh in listOf(false, true)) {
            val api = api(fresh) ?: return null
            try {
                return withContext(Dispatchers.IO) { block(api) }
            } catch (e: PaylocityApi.Unauthorized) {
                Log.d(TAG, "token turned down, signing in again")
            }
        }
        return null
    }

    suspend fun status(): Outcome = guard {
        withApi { Outcome.Status(it.lastPunch()) } ?: Outcome.SignInCancelled
    }

    suspend fun punch(clockIn: Boolean): Outcome = guard {
        // everything before the punch is a read, safe to redo after a new sign-in
        val plan = withApi { api ->
            val before = api.lastPunch()
            if ((before?.onClock == true) == clockIn) return@withApi Outcome.Already(clockIn, before?.time)
            val actions = api.actions()
            Log.d(TAG, "offered: ${actions.map { "${it.type}${if (it.blocked) "(blocked)" else ""}" }}")
            val wanted = if (clockIn) PaylocityApi.CLOCK_IN else listOf("clockOut")
            val action = wanted.firstNotNullOfOrNull { t -> actions.firstOrNull { it.type == t && !it.blocked } }
                ?: return@withApi Outcome.NotOffered(clockIn)
            Plan(api, before, action)
        } ?: return@guard Outcome.SignInCancelled
        if (plan is Outcome) return@guard plan
        val (api, before, action) = plan as Plan

        // the punch itself is sent once and never resent
        withContext(Dispatchers.IO) { api.punch(action.type, action.costCenters) }
        repeat(6) {
            delay(1000)
            val after = withContext(Dispatchers.IO) { api.lastPunch() }
            if (after != null && after.id != before?.id && after.type == action.type)
                return@guard Outcome.Punched(clockIn, after.time)
        }
        Outcome.NotShowing
    }

    private data class Plan(
        val api: PaylocityApi,
        val before: PaylocityApi.Punch?,
        val action: PaylocityApi.Action,
    )

    private inline fun guard(block: () -> Outcome): Outcome = try {
        block()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "work clock failed", e)
        Outcome.Failed(e)
    }

    companion object {
        private const val TAG = "WorkClock"
        private val HTTP = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()
    }
}
