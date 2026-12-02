package org.stypox.dicio.skills.work_clock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dagger.hilt.android.EntryPointAccessors
import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.InteractionPlan
import org.dicio.skill.skill.SkillOutput
import org.stypox.dicio.R
import org.stypox.dicio.gar.GarEntryPoint
import org.stypox.dicio.gar.ui.garble.GarblePrimaryButton
import org.stypox.dicio.gar.ui.garble.GarbleSecondaryButton
import org.stypox.dicio.io.graphical.Headline
import org.stypox.dicio.io.graphical.HeadlineSpeechSkillOutput
import org.stypox.dicio.io.input.InputEvent
import org.stypox.dicio.util.getString
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

sealed interface WorkClockOutput : SkillOutput {

    /** "Clock in now?", answered by voice or with the buttons. */
    class Ask(private val clockIn: Boolean, private val confirm: WorkClockSkill.Confirm) : WorkClockOutput {
        private var answered by mutableStateOf(false)

        override fun getSpeechOutput(ctx: SkillContext) = ctx.getString(
            if (clockIn) R.string.work_clock_ask_in else R.string.work_clock_ask_out
        )

        override fun getInteractionPlan(ctx: SkillContext): InteractionPlan {
            confirm.yesLabel = ctx.getString(R.string.gar_yes)
            confirm.noLabel = ctx.getString(R.string.gar_no)
            return InteractionPlan.StartSubInteraction(reopenMicrophone = true, nextSkills = listOf(confirm))
        }

        @Composable
        override fun GraphicalOutput(ctx: SkillContext) {
            val context = LocalContext.current
            val evaluator = remember {
                EntryPointAccessors.fromApplication(context.applicationContext, GarEntryPoint::class.java)
                    .skillEvaluator()
            }
            val yes = stringResource(R.string.gar_yes)
            val no = stringResource(R.string.gar_no)
            val send = { label: String ->
                answered = true
                evaluator.processInputEvent(InputEvent.Final(listOf(Pair(label, 1.0f))))
            }
            Column {
                Headline(text = getSpeechOutput(ctx))
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    GarbleSecondaryButton(onClick = { send(no) }, enabled = !answered) { Text(text = no) }
                    GarblePrimaryButton(onClick = { send(yes) }, enabled = !answered) { Text(text = yes) }
                }
            }
        }
    }

    data class Result(val outcome: WorkClock.Outcome) : WorkClockOutput, HeadlineSpeechSkillOutput {
        override fun getSpeechOutput(ctx: SkillContext): String = speech(outcome) { id, arg ->
            if (arg == null) ctx.getString(id) else ctx.android.getString(id, arg)
        }
    }

    data object Cancelled : WorkClockOutput, HeadlineSpeechSkillOutput {
        override fun getSpeechOutput(ctx: SkillContext) = ctx.getString(R.string.work_clock_cancelled)
    }

    companion object {
        private val TIME = DateTimeFormatter.ofPattern("h:mm", Locale.US)

        /** "8:02"; a punch from before today says its weekday too. */
        fun time(t: ZonedDateTime, now: ZonedDateTime = ZonedDateTime.now(t.zone)): String =
            if (t.toLocalDate() == now.toLocalDate()) TIME.format(t)
            else DateTimeFormatter.ofPattern("EEEE h:mm", Locale.US).format(t)

        fun speech(outcome: WorkClock.Outcome, str: (Int, String?) -> String): String = when (outcome) {
            is WorkClock.Outcome.Punched -> when {
                outcome.time == null -> str(if (outcome.clockIn) R.string.work_clock_in else R.string.work_clock_out, null)
                else -> str(if (outcome.clockIn) R.string.work_clock_in_at else R.string.work_clock_out_at, time(outcome.time))
            }
            is WorkClock.Outcome.Already ->
                if (outcome.clockIn) str(R.string.work_clock_already_in, outcome.since?.let(::time) ?: "earlier")
                else str(R.string.work_clock_already_out, null)
            is WorkClock.Outcome.Status -> {
                val last = outcome.last
                when {
                    last?.time == null -> str(R.string.work_clock_status_none, null)
                    last.onClock -> str(R.string.work_clock_status_in, time(last.time))
                    else -> str(R.string.work_clock_status_out, time(last.time))
                }
            }
            is WorkClock.Outcome.NotOffered ->
                str(if (outcome.clockIn) R.string.work_clock_not_offered_in else R.string.work_clock_not_offered_out, null)
            WorkClock.Outcome.NotShowing -> str(R.string.work_clock_not_showing, null)
            WorkClock.Outcome.SignInCancelled -> str(R.string.work_clock_sign_in, null)
            is WorkClock.Outcome.Failed -> str(R.string.work_clock_failed, null)
        }
    }
}
