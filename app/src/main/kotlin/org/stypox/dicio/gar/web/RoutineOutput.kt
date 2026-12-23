package org.stypox.dicio.gar.web

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dagger.hilt.android.EntryPointAccessors
import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.AlwaysBestScore
import org.dicio.skill.skill.InteractionPlan
import org.dicio.skill.skill.Score
import org.dicio.skill.skill.SkillInfo
import org.dicio.skill.skill.SkillOutput
import org.dicio.skill.standard.StandardRecognizerData
import org.stypox.dicio.R
import org.stypox.dicio.gar.GarEntryPoint
import org.stypox.dicio.gar.ui.garble.GarblePrimaryButton
import org.stypox.dicio.gar.ui.garble.GarbleSecondaryButton
import org.stypox.dicio.io.graphical.Headline
import org.stypox.dicio.io.input.InputEvent
import org.stypox.dicio.sentences.Sentences.UtilYesNo
import org.stypox.dicio.util.RecognizeYesNoSkill
import org.stypox.dicio.util.getString

/** Voice outputs for website routines. */
object RoutineOutput {

    /** Runs the routine, first asking its confirm question when it has one. */
    suspend fun start(
        ctx: SkillContext, info: SkillInfo, yesNo: StandardRecognizerData<UtilYesNo>,
        id: String, routine: Routine,
    ): SkillOutput {
        val question = routine.confirm ?: return run(ctx, id, routine)
        return Ask(question, Confirm(info, yesNo, id, routine))
    }

    suspend fun run(
        ctx: SkillContext, id: String, routine: Routine, extra: Map<String, String> = emptyMap(),
    ): SkillOutput =
        when (val r = RoutineRunner(ctx.android).run(id, routine, extra)) {
            is RoutineRunner.Result.Done -> Said(r.speech, r.page)
            RoutineRunner.Result.Stopped -> Said(ctx.getString(R.string.web_stopped))
            is RoutineRunner.Result.Failed -> Said(ctx.getString(R.string.web_failed))
        }

    /** The answer, with a picture of the page as the routine left it (not stored anywhere). */
    class Said(val text: String, private val page: RoutineRunner.PagePicture? = null) : SkillOutput {
        override fun getSpeechOutput(ctx: SkillContext) = text

        @Composable
        override fun GraphicalOutput(ctx: SkillContext) {
            Column {
                Headline(text = text)
                if (page != null) {
                    val context = LocalContext.current
                    Spacer(modifier = Modifier.height(8.dp))
                    androidx.compose.foundation.Image(
                        bitmap = page.image.asImageBitmap(),
                        contentDescription = stringResource(R.string.web_open_page),
                        modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)
                            .clip(RoundedCornerShape(12.dp))
                            // a long press does nothing: without onLongClick it would count as a tap
                            .combinedClickable(
                                enabled = page.url != null, role = Role.Button,
                                onLongClick = {}, hapticFeedbackEnabled = false,
                            ) {
                                page.url?.let { WebHostActivity.view(context, it) }
                            },
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                    )
                }
            }
        }
    }

    class Confirm(
        info: SkillInfo, data: StandardRecognizerData<UtilYesNo>,
        private val id: String, private val routine: Routine,
    ) : RecognizeYesNoSkill(info, data) {
        var yesLabel = ""
        var noLabel = ""

        override fun score(ctx: SkillContext, input: String): Pair<Score, Boolean> =
            when (input.trim().lowercase()) {
                yesLabel.lowercase() -> Pair(AlwaysBestScore, true)
                noLabel.lowercase() -> Pair(AlwaysBestScore, false)
                else -> super.score(ctx, input)
            }

        override suspend fun generateOutput(ctx: SkillContext, inputData: Boolean): SkillOutput =
            if (inputData) run(ctx, id, routine) else Said(ctx.getString(R.string.web_stopped))
    }

    /** "Clock in now?", answered by voice or with the buttons. */
    class Ask(private val question: String, private val confirm: Confirm) : SkillOutput {
        private var answered by mutableStateOf(false)

        override fun getSpeechOutput(ctx: SkillContext) = question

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
                Headline(text = question)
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
}
