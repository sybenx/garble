package org.stypox.dicio.skills.work_clock

import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.AlwaysBestScore
import org.dicio.skill.skill.Score
import org.dicio.skill.skill.SkillOutput
import org.dicio.skill.standard.StandardRecognizerData
import org.dicio.skill.standard.StandardRecognizerSkill
import org.stypox.dicio.sentences.Sentences.UtilYesNo
import org.stypox.dicio.sentences.Sentences.WorkClock
import org.stypox.dicio.util.RecognizeYesNoSkill

/** "clock me in", "clock out", "am I clocked in": asks before any punch. */
class WorkClockSkill(
    correspondingSkillInfo: WorkClockInfo,
    data: StandardRecognizerData<WorkClock>,
    private val yesNoData: StandardRecognizerData<UtilYesNo>,
) : StandardRecognizerSkill<WorkClock>(correspondingSkillInfo, data) {

    override suspend fun generateOutput(ctx: SkillContext, inputData: WorkClock): SkillOutput =
        when (inputData) {
            WorkClock.ClockIn -> WorkClockOutput.Ask(true, confirmSkill(true))
            WorkClock.ClockOut -> WorkClockOutput.Ask(false, confirmSkill(false))
            WorkClock.Status -> WorkClockOutput.Result(WorkClock(ctx.android).status())
        }

    private fun confirmSkill(clockIn: Boolean) = Confirm(clockIn)

    inner class Confirm(private val clockIn: Boolean) :
        RecognizeYesNoSkill(correspondingSkillInfo, yesNoData) {
        var yesLabel = ""
        var noLabel = ""

        override fun score(ctx: SkillContext, input: String): Pair<Score, Boolean> {
            val t = input.trim().lowercase()
            return when (t) {
                yesLabel.lowercase() -> Pair(AlwaysBestScore, true)
                noLabel.lowercase() -> Pair(AlwaysBestScore, false)
                else -> super.score(ctx, input)
            }
        }

        override suspend fun generateOutput(ctx: SkillContext, inputData: Boolean): SkillOutput =
            if (inputData) {
                WorkClockOutput.Result(WorkClock(ctx.android).punch(clockIn))
            } else {
                WorkClockOutput.Cancelled
            }
    }
}
