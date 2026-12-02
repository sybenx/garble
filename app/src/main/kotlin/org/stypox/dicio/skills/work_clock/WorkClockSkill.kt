package org.stypox.dicio.skills.work_clock

import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.SkillOutput
import org.dicio.skill.standard.StandardRecognizerData
import org.dicio.skill.standard.StandardRecognizerSkill
import org.stypox.dicio.R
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
            WorkClock.ClockIn -> "clock_in"
            WorkClock.ClockOut -> "clock_out"
            WorkClock.Status -> "clock_status"
        }
        val routine = RoutineStore(ctx.android)[id]
            ?: return RoutineOutput.Said(ctx.getString(R.string.web_failed))
        return RoutineOutput.start(ctx, correspondingSkillInfo, yesNoData, id, routine)
    }
}
