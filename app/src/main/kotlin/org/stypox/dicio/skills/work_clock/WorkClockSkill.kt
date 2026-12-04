package org.stypox.dicio.skills.work_clock

import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.SkillOutput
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
 */
class WorkClockSkill(
    correspondingSkillInfo: WorkClockInfo,
    data: StandardRecognizerData<WorkClock>,
    private val yesNoData: StandardRecognizerData<UtilYesNo>,
) : StandardRecognizerSkill<WorkClock>(correspondingSkillInfo, data) {

    override suspend fun generateOutput(ctx: SkillContext, inputData: WorkClock): SkillOutput {
        val id = when (inputData) {
            is WorkClock.ClockIn, is WorkClock.ClockInAs -> return clockIn(ctx, (inputData as? WorkClock.ClockInAs)?.role)
            WorkClock.ClockOut -> "clock_out"
            WorkClock.Status -> "clock_status"
            WorkClock.Options -> "clock_options"
        }
        return start(ctx, id) { it }
    }

    private suspend fun start(ctx: SkillContext, id: String, change: (Routine) -> Routine): SkillOutput {
        val routine = RoutineStore(ctx.android)[id]
            ?: return RoutineOutput.Said(ctx.getString(R.string.web_failed))
        return RoutineOutput.start(ctx, correspondingSkillInfo, yesNoData, id, change(routine))
    }

    /**
     * Paylocity's clock-in form wants a pick per cost center level (flex code, role): from what
     * was said, else the last clock-in; when that leaves one open, Garble lists the choices and
     * sends nothing. The confirm question names exactly what will be sent.
     */
    private suspend fun clockIn(ctx: SkillContext, role: String?): SkillOutput {
        val store = PaylocityStore(ctx.android)
        // first time: read the choices from Paylocity and list them
        val options = store.costCenters ?: return start(ctx, "clock_options") { it }
        val pick = WorkClockChoice.pick(options, role?.takeIf { it.isNotBlank() }, store.lastClockIn)
        if (!pick.complete) {
            return RoutineOutput.Said(
                ctx.getString(R.string.work_clock_ask_as, WorkClockChoice.listOptions(options, pick.open))
            )
        }
        val question = ctx.getString(R.string.work_clock_ask_in_as, WorkClockChoice.describe(pick))
        return start(ctx, "clock_in") { r ->
            r.copy(
                confirm = question,
                steps = r.steps.map { st ->
                    if (st.action == "native") st.copy(args = st.args + ("cost_centers" to pick.ids.joinToString(",")))
                    else st
                },
            )
        }
    }
}
