package org.stypox.dicio.gar.web

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.AlwaysBestScore
import org.dicio.skill.skill.AlwaysWorstScore
import org.dicio.skill.skill.Score
import org.dicio.skill.skill.Skill
import org.dicio.skill.skill.SkillInfo
import org.dicio.skill.skill.SkillOutput
import org.dicio.skill.skill.Specificity
import org.dicio.skill.standard.StandardRecognizerData
import org.stypox.dicio.R
import org.stypox.dicio.sentences.Sentences.UtilYesNo
import org.stypox.dicio.util.getString

object WebRoutinesInfo : SkillInfo("web_routines") {
    override fun name(context: Context) = context.getString(R.string.skill_name_web_routines)
    override fun sentenceExample(context: Context) =
        context.getString(R.string.skill_sentence_example_web_routines)

    @Composable
    override fun icon() = rememberVectorPainter(Icons.Default.Language)

    override fun build(ctx: SkillContext): Skill<*>? {
        val yesNo = org.stypox.dicio.sentences.Sentences.UtilYesNo[ctx.sentencesLanguage] ?: return null
        return WebRoutinesSkill(this, yesNo)
    }
}

/**
 * "learn how to <phrase>" records a new website routine; saying a saved routine's phrase runs it.
 * Scores worst for anything else.
 */
class WebRoutinesSkill(
    info: SkillInfo,
    private val yesNo: StandardRecognizerData<UtilYesNo>,
) : Skill<WebRoutinesSkill.Input>(info, Specificity.HIGH) {

    sealed interface Input {
        data class Learn(val phrase: String) : Input
        data class Run(val id: String, val routine: Routine) : Input
        data object None : Input
    }

    override fun score(ctx: SkillContext, input: String): Pair<Score, Input> {
        LEARN.matchEntire(RoutineStore.normalize(input))?.let {
            return Pair(AlwaysBestScore, Input.Learn(it.groupValues[2]))
        }
        RoutineStore(ctx.android).byPhrase(input)?.let { (id, routine) ->
            return Pair(AlwaysBestScore, Input.Run(id, routine))
        }
        return Pair(AlwaysWorstScore, Input.None)
    }

    override suspend fun generateOutput(ctx: SkillContext, inputData: Input): SkillOutput =
        when (inputData) {
            is Input.Learn -> {
                val routine = WebLearner(ctx.android).learn(inputData.phrase)
                RoutineOutput.Said(
                    if (routine == null) ctx.getString(R.string.web_learn_nothing)
                    else ctx.android.getString(R.string.web_learned, routine.phrase)
                )
            }
            is Input.Run -> if (inputData.id == "clock_in") {
                // the preloaded "clock me in" routine: only at work, as WorkClockSkill
                org.stypox.dicio.skills.work_clock.AtWorkCheck.refusal(ctx)
                    ?.let { org.stypox.dicio.skills.work_clock.NotAtWorkOutput(it, role = null) }
                    ?: RoutineOutput.start(ctx, correspondingSkillInfo, yesNo, inputData.id, inputData.routine)
            } else RoutineOutput.start(ctx, correspondingSkillInfo, yesNo, inputData.id, inputData.routine)
            Input.None -> RoutineOutput.Said(ctx.getString(R.string.web_failed))
        }

    companion object {
        /** "learn how to check my pay stub", "watch me check my pay stub" */
        val LEARN = Regex("(learn how to|learn to|watch me) (.+)")
    }
}
