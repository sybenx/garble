package org.stypox.dicio.skills.work_clock

import org.stypox.dicio.R
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What Garble says after a Paylocity step. */
object WorkClockOutput {

    private val TIME = DateTimeFormatter.ofPattern("h:mm", Locale.US)

    /** "8:02"; a punch from before today says its weekday too. */
    fun time(t: ZonedDateTime, now: ZonedDateTime = ZonedDateTime.now(t.zone)): String =
        if (t.toLocalDate() == now.toLocalDate()) TIME.format(t)
        else DateTimeFormatter.ofPattern("EEEE h:mm", Locale.US).format(t)

    fun speech(outcome: PaylocitySteps.Outcome, str: (Int, String?) -> String): String = when (outcome) {
        is PaylocitySteps.Outcome.Punched -> when {
            outcome.time == null -> str(if (outcome.clockIn) R.string.work_clock_in else R.string.work_clock_out, null)
            else -> str(if (outcome.clockIn) R.string.work_clock_in_at else R.string.work_clock_out_at, time(outcome.time))
        } + (outcome.described?.takeIf { outcome.clockIn && it.isNotBlank() }?.let { ", as $it" } ?: "")
        is PaylocitySteps.Outcome.Already ->
            if (outcome.clockIn) str(R.string.work_clock_already_in, outcome.since?.let(::time) ?: "earlier")
            else str(R.string.work_clock_already_out, null)
        is PaylocitySteps.Outcome.Status -> {
            val last = outcome.last
            when {
                last?.time == null -> str(R.string.work_clock_status_none, null)
                last.onClock -> str(R.string.work_clock_status_in, time(last.time))
                else -> str(R.string.work_clock_status_out, time(last.time))
            }
        }
        is PaylocitySteps.Outcome.NotOffered ->
            str(if (outcome.clockIn) R.string.work_clock_not_offered_in else R.string.work_clock_not_offered_out, null)
        PaylocitySteps.Outcome.NotShowing -> str(R.string.work_clock_not_showing, null)
        is PaylocitySteps.Outcome.Failed -> str(R.string.work_clock_failed, null)
        is PaylocitySteps.Outcome.Options -> str(R.string.work_clock_options, outcome.text)
        is PaylocitySteps.Outcome.NoChoice -> str(R.string.work_clock_ask_as, outcome.options)
    }
}
