package org.stypox.dicio.skills.work_clock

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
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
import org.dicio.skill.skill.SkillOutput
import org.stypox.dicio.R
import org.stypox.dicio.gar.GarEntryPoint
import org.stypox.dicio.gar.ui.garble.GarblePrimaryButton
import org.stypox.dicio.io.graphical.Headline
import org.stypox.dicio.io.input.InputEvent

/**
 * Why Garble did not clock in ([AtWorkCheck]), with a "Clock in anyway" button. The button says
 * the same words as the user would ("clock in anyway as driver"), so it works however old the
 * card is, and voice and button can't drift apart.
 */
class NotAtWorkOutput(private val text: String, private val role: String?) : SkillOutput {
    private var tapped by mutableStateOf(false)

    override fun getSpeechOutput(ctx: SkillContext) = text

    @Composable
    override fun GraphicalOutput(ctx: SkillContext) {
        val context = LocalContext.current
        val evaluator = remember {
            EntryPointAccessors.fromApplication(context.applicationContext, GarEntryPoint::class.java)
                .skillEvaluator()
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Headline(text = text)
            Spacer(modifier = Modifier.height(8.dp))
            GarblePrimaryButton(
                onClick = {
                    tapped = true
                    evaluator.processInputEvent(InputEvent.Final(listOf(Pair(command(role), 1.0f))))
                },
                enabled = !tapped,
            ) { Text(text = stringResource(R.string.work_clock_anyway)) }
        }
    }

    companion object {
        /** What the button says for the user; understood by the work_clock sentences. */
        fun command(role: String?): String =
            if (role.isNullOrBlank()) "clock in anyway" else "clock in anyway as ${role.trim()}"
    }
}
