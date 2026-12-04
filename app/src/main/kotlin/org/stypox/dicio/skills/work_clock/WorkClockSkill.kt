package org.stypox.dicio.skills.work_clock

import androidx.compose.runtime.Composable
import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.AlwaysBestScore
import org.dicio.skill.skill.InteractionPlan
import org.dicio.skill.skill.Score
import org.dicio.skill.skill.Skill
import org.dicio.skill.skill.SkillInfo
import org.dicio.skill.skill.SkillOutput
import org.dicio.skill.skill.Specificity
import org.dicio.skill.standard.StandardRecognizerData
import org.dicio.skill.standard.StandardRecognizerSkill
import org.stypox.dicio.R
import org.stypox.dicio.gar.web.Routine
import org.stypox.dicio.gar.web.RoutineOutput
import org.stypox.dicio.gar.web.RoutineStore
import org.stypox.dicio.sentences.Sentences.UtilYesNo
import org.stypox.dicio.sentences.Sentences.WorkClock
import org.stypox.dicio.util.getString

/**
 * "clock me in", "clock out", "am I clocked in": the preloaded Paylocity website routines
 * (assets/routines/clock_*.json), with more ways to say them than a routine's one phrase.
 * Clocking in and out just happens, with no "are you sure" question.
 */
class WorkClockSkill(
    correspondingSkillInfo: WorkClockInfo,
    data: StandardRecognizerData<WorkClock>,
    private val yesNoData: StandardRecognizerData<UtilYesNo>,
) : StandardRecognizerSkill<WorkClock>(correspondingSkillInfo, data) {

    override suspend fun generateOutput(ctx: SkillContext, inputData: WorkClock): SkillOutput {
        val id = when (inputData) {
            is WorkClock.ClockIn, is WorkClock.ClockInAs ->
                return clockIn(ctx, correspondingSkillInfo, yesNoData, (inputData as? WorkClock.ClockInAs)?.role)
            WorkClock.ClockOut -> "clock_out"
            WorkClock.Status -> "clock_status"
            WorkClock.Options -> "clock_options"
        }
        return start(ctx, correspondingSkillInfo, yesNoData, id) { it }
    }

    companion object {
        private suspend fun start(
            ctx: SkillContext, info: SkillInfo, yesNo: StandardRecognizerData<UtilYesNo>,
            id: String, change: (Routine) -> Routine,
        ): SkillOutput {
            val routine = RoutineStore(ctx.android)[id]
                ?: return RoutineOutput.Said(ctx.getString(R.string.web_failed))
            return RoutineOutput.start(ctx, info, yesNo, id, change(routine).copy(confirm = null))
        }

        /**
         * "Clock in" alone is Unallocated; "as driver, 600" adds those (WorkClockChoice). Garble
         * asks only when what was said fits several options ("dispatcher"), and then the bare
         * answer clocks in.
         */
        suspend fun clockIn(
            ctx: SkillContext, info: SkillInfo, yesNo: StandardRecognizerData<UtilYesNo>, role: String?,
        ): SkillOutput {
            val store = PaylocityStore(ctx.android)
            val asked = System.currentTimeMillis()
            val out = start(ctx, info, yesNo, "clock_in") { r ->
                r.copy(steps = r.steps.map { st ->
                    if (st.action == "native" && role != null) st.copy(args = st.args + ("role" to role))
                    else st
                })
            }
            // the punch step asked what to clock in as: take the next thing said as the answer
            return if (store.askedChoiceAt >= asked && out is RoutineOutput.Said) {
                AskedChoice(out, ChoiceAnswer(info, yesNo))
            } else {
                out
            }
        }
    }

    /** "Clock in as what? Driver or Dispatcher", then listens for the answer. */
    private class AskedChoice(private val said: RoutineOutput.Said, private val answer: ChoiceAnswer) : SkillOutput {
        override fun getSpeechOutput(ctx: SkillContext) = said.getSpeechOutput(ctx)

        @Composable
        override fun GraphicalOutput(ctx: SkillContext) = said.GraphicalOutput(ctx)

        override fun getInteractionPlan(ctx: SkillContext): InteractionPlan =
            InteractionPlan.StartSubInteraction(reopenMicrophone = true, nextSkills = listOf(answer))
    }

    /** Whatever is said next is the role ("driver", "clock me in as driver"), unless it is a no. */
    private class ChoiceAnswer(info: SkillInfo, private val yesNo: StandardRecognizerData<UtilYesNo>) :
        Skill<String?>(info, Specificity.HIGH) {
        override fun score(ctx: SkillContext, input: String): Pair<Score, String?> {
            val no = yesNo.score(ctx, input).let { (score, r) -> r is UtilYesNo.No && score.scoreIn01Range() > 0.5f }
            val text = input.trim().lowercase().replace(PREFIX, "").trim()
            return if (no || text.isEmpty()) Pair(AlwaysBestScore, null) else Pair(AlwaysBestScore, text)
        }

        override suspend fun generateOutput(ctx: SkillContext, inputData: String?): SkillOutput =
            if (inputData == null) RoutineOutput.Said(ctx.getString(R.string.work_clock_cancelled))
            else clockIn(ctx, correspondingSkillInfo, yesNo, inputData)

        companion object {
            private val PREFIX = Regex("^(please )?((clock|punch|sign|check) ?(me )?in )?(at work |for work )?(as |with )?")
        }
    }
}
