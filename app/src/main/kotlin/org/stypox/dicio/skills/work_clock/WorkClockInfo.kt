package org.stypox.dicio.skills.work_clock

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Work
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.Skill
import org.dicio.skill.skill.SkillInfo
import org.stypox.dicio.R
import org.stypox.dicio.sentences.Sentences

object WorkClockInfo : SkillInfo("work_clock") {
    override fun name(context: Context) = context.getString(R.string.skill_name_work_clock)

    override fun sentenceExample(context: Context) =
        context.getString(R.string.skill_sentence_example_work_clock)

    @Composable
    override fun icon() = rememberVectorPainter(Icons.Default.Work)

    override fun build(ctx: SkillContext): Skill<*>? {
        val data = Sentences.WorkClock[ctx.sentencesLanguage] ?: return null
        val yesNo = Sentences.UtilYesNo[ctx.sentencesLanguage] ?: return null
        return WorkClockSkill(WorkClockInfo, data, yesNo)
    }
}
