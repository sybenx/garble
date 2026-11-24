package org.stypox.dicio.skills.app_link

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cc.aaro.gar.router.resolve.NameMatcher
import cc.aaro.gar.router.resolve.Resolution
import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.AlwaysBestScore
import org.dicio.skill.skill.AlwaysWorstScore
import org.dicio.skill.skill.InteractionPlan
import org.dicio.skill.skill.Score
import org.dicio.skill.skill.Skill
import org.dicio.skill.skill.SkillOutput
import org.dicio.skill.skill.Specificity
import org.stypox.dicio.R
import org.stypox.dicio.gar.apps.AppAction
import org.stypox.dicio.gar.apps.AppLinkAccess
import org.stypox.dicio.gar.apps.AppLinkEntry
import org.stypox.dicio.gar.apps.AppLinkFlow
import org.stypox.dicio.gar.apps.AppLinkResult
import org.stypox.dicio.gar.apps.AppWords
import org.stypox.dicio.gar.apps.LinkedApp
import org.stypox.dicio.gar.apps.LinkedApps
import org.stypox.dicio.gar.call.GarFollowUpOutput
import org.stypox.dicio.gar.call.isCancelPhrase
import org.stypox.dicio.gar.call.normalizeAnswer
import org.stypox.dicio.gar.call.parseOptionIndex
import org.stypox.dicio.io.graphical.Body
import org.stypox.dicio.io.graphical.Headline
import org.stypox.dicio.util.getString

/**
 * A text of the "on <app>" answers as a string resource and its arguments, so that tests can
 * check it; a [ResArg] argument is a string resource of its own (an app's name, an action).
 */
data class AppText(@StringRes val id: Int, val args: List<Any> = listOf()) {
    fun resolve(ctx: SkillContext): String =
        ctx.getString(id, *args.map { if (it is ResArg) ctx.getString(it.id) else it }.toTypedArray())

    fun resolve(context: Context): String =
        context.getString(id, *args.map { if (it is ResArg) context.getString(it.id) else it }.toTypedArray())
}

/** A string resource as an argument of an [AppText]. */
data class ResArg(@StringRes val id: Int)

object AppLinkTexts {
    /** What GAR says for [result] (not for [AppLinkResult.Choose], which asks). */
    fun of(result: AppLinkResult): AppText = when (result) {
        is AppLinkResult.Opened -> when {
            !result.inChat -> AppText(
                if (result.copied) R.string.gar_apps_launched_copied else result.app.appHints.getValue(result.action),
                listOf(result.name, ResArg(result.app.name)),
            )
            result.copied -> AppText(R.string.gar_apps_opened_copied, listOf(result.name))
            else -> AppText(result.app.hints.getValue(result.action), listOf(result.name))
        }
        is AppLinkResult.OpenFailed -> AppText(R.string.gar_apps_open_failed, listOf(result.name))
        is AppLinkResult.LaunchFailed -> AppText(R.string.gar_apps_launch_failed, listOf(ResArg(result.app.name)))
        is AppLinkResult.NotInstalled ->
            AppText(R.string.gar_apps_not_installed, listOf(ResArg(result.app.name)))
        is AppLinkResult.Unsupported -> AppText(
            R.string.gar_apps_unsupported,
            listOf(ResArg(actionWord(result.action)), ResArg(result.app.name)),
        )
        is AppLinkResult.UnknownApp -> AppText(R.string.gar_apps_unknown_app, listOf(result.label))
        is AppLinkResult.NeedsApp ->
            AppText(R.string.gar_apps_video_which_app, listOf(result.name, ResArg(result.app.name)))
        is AppLinkResult.Choose -> AppText(R.string.skill_sms_which_contact_title)
    }

    @StringRes
    fun actionWord(action: AppAction): Int = when (action) {
        AppAction.CALL -> R.string.gar_apps_action_call
        AppAction.VIDEO -> R.string.gar_apps_action_video
        AppAction.MESSAGE -> R.string.gar_apps_action_message
    }

    /** The app a card is titled with, null for an app GAR has no row for. */
    fun appOf(result: AppLinkResult): LinkedApp? = when (result) {
        is AppLinkResult.Opened -> result.app
        is AppLinkResult.OpenFailed -> result.app
        is AppLinkResult.LaunchFailed -> result.app
        is AppLinkResult.NotInstalled -> result.app
        is AppLinkResult.Unsupported -> result.app
        is AppLinkResult.NeedsApp -> result.app
        is AppLinkResult.Choose -> result.app
        is AppLinkResult.UnknownApp -> null
    }
}

/**
 * The answer to an "on <app>" command: the app's name on top ("Messenger"), then what GAR did
 * and what to tap next.
 */
class AppLinkOutput(val result: AppLinkResult) : SkillOutput {
    override fun getSpeechOutput(ctx: SkillContext): String = AppLinkTexts.of(result).resolve(ctx)

    @Composable
    override fun GraphicalOutput(ctx: SkillContext) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            AppLinkTexts.appOf(result)?.let { app ->
                AppTitle(stringResource(app.name))
                Spacer(modifier = Modifier.height(4.dp))
            }
            Headline(text = getSpeechOutput(ctx))
        }
    }
}

/** The card's small title: the app's name, in the quiet text color. */
@Composable
private fun AppTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Activity extra: open this settings screen ([SCREEN_LINKED_APPS]); `Navigation` reads it. */
const val EXTRA_SCREEN = "cc.aaro.gar.extra.SCREEN"
const val SCREEN_LINKED_APPS = "linked_apps"

/** "Which one?" among several linked people the name matches. */
class AppLinkChooseOutput(
    val choice: AppLinkResult.Choose,
    private val accessFor: (SkillContext) -> AppLinkAccess,
) : SkillOutput {
    override fun getSpeechOutput(ctx: SkillContext): String = ctx.getString(
        R.string.skill_sms_which_contact,
        choice.entries.joinToString(ctx.getString(R.string.skill_sms_contacts_separator)) { it.name },
    )

    override fun getInteractionPlan(ctx: SkillContext): InteractionPlan =
        InteractionPlan.StartSubInteraction(
            reopenMicrophone = true,
            nextSkills = listOf(AppLinkChooserSkill(choice, accessFor)),
        )

    @Composable
    override fun GraphicalOutput(ctx: SkillContext) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            AppTitle(stringResource(choice.app.name))
            Spacer(modifier = Modifier.height(4.dp))
            Headline(text = ctx.getString(R.string.skill_sms_which_contact_title))
            Spacer(modifier = Modifier.height(4.dp))
            Body(text = choice.entries.withIndex().joinToString("\n") { (i, entry) -> "${i + 1}. ${entry.name}" })
        }
    }
}

/** An answer to [AppLinkChooseOutput]: a name or a position. */
class AppLinkChooserSkill(
    private val choice: AppLinkResult.Choose,
    private val accessFor: (SkillContext) -> AppLinkAccess,
) : Skill<AppLinkEntry?>(AppLinkInfo, Specificity.HIGH) {

    override fun score(ctx: SkillContext, input: String): Pair<Score, AppLinkEntry?> {
        val entry = pick(input, choice.entries)
        return Pair(if (entry == null) AlwaysWorstScore else AlwaysBestScore, entry)
    }

    override suspend fun generateOutput(ctx: SkillContext, inputData: AppLinkEntry?): SkillOutput {
        val result = AppLinkFlow.open(accessFor(ctx), inputData!!, choice.action, choice.app, choice.message)
        return GarFollowUpOutput(AppLinkOutput(result))
    }

    companion object {
        /** The entry [input] names ("maddy smith", "the second one"), or null. */
        fun pick(input: String, entries: List<AppLinkEntry>): AppLinkEntry? {
            if (isCancelPhrase(input) || normalizeAnswer(input).isEmpty()) {
                return null
            }
            entries.firstOrNull { normalizeAnswer(it.name) == normalizeAnswer(input) }?.let { return it }
            parseOptionIndex(input, entries.size)?.let { return entries[it] }
            return when (val match = NameMatcher.match(input, entries, { it.name })) {
                is Resolution.Resolved -> match.value
                else -> null
            }
        }
    }
}

/**
 * GAR (gar:apps). "On facebook", "no, on messenger", "use messenger instead" in reply to "Should
 * I call Maddy?": the call goes to that app's chat instead of the phone. Never a phone call.
 *
 * @param name the contact the call was for
 */
class AppSwitchSkill(
    private val name: String,
    private val accessFor: (SkillContext) -> AppLinkAccess = { org.stypox.dicio.gar.apps.AndroidAppLinks.of(it) },
) : Skill<LinkedApp?>(AppLinkInfo, Specificity.HIGH) {

    override fun score(ctx: SkillContext, input: String): Pair<Score, LinkedApp?> {
        val app = appOf(input, name)
        return Pair(if (app == null) AlwaysWorstScore else AlwaysBestScore, app)
    }

    override suspend fun generateOutput(ctx: SkillContext, inputData: LinkedApp?): SkillOutput {
        val access = accessFor(ctx)
        val output = AppLinkAnswers.guarded(access, AppAction.CALL, accessFor) {
            AppLinkFlow.run(access, AppAction.CALL, name, inputData!!)
        }
        return GarFollowUpOutput(output)
    }

    companion object {
        /**
         * The app [input] switches to, or null when it names none ("yes", "no") or turns it
         * down ("no, not on facebook", "don't use messenger"). "Yes, on messenger" switches.
         */
        fun appOf(input: String, name: String): LinkedApp? {
            val nameWords = normalizeAnswer(name).split(" ").toSet()
            val said = normalizeAnswer(input).split(" ").filter { it.isNotEmpty() }
            if (said.any { it in NEGATIONS }) {
                return null
            }
            val rest = said.filter { it !in FILLERS && it !in nameWords && it !in AppWords.CONNECTORS }
            if (rest.isEmpty()) {
                return null
            }
            return LinkedApps.byAlias(rest.joinToString(" "))
        }

        private val NEGATIONS = setOf("not", "don't", "dont", "never", "without")

        private val FILLERS = setOf(
            "no", "nope", "nah", "actually", "instead", "please", "call", "ring", "her", "him",
            "them", "use", "try", "i", "mean", "meant", "want", "it", "do", "make", "a", "oh",
            "wait", "sorry", "rather", "then", "ok", "okay", "the", "phone", "just",
            "let's", "lets", "can", "you", "could", "go", "over", "yes", "yeah", "yep", "yup",
            "sure", "ahead", "that", "but",
        )
    }
}
