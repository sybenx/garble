package org.stypox.dicio.skills.app_link

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forum
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.AlwaysWorstScore
import org.dicio.skill.skill.Score
import org.dicio.skill.skill.Skill
import org.dicio.skill.skill.SkillInfo
import org.dicio.skill.skill.SkillOutput
import org.dicio.skill.standard.StandardRecognizerData
import org.stypox.dicio.R
import org.stypox.dicio.gar.apps.AndroidAppLinks
import org.stypox.dicio.gar.apps.AppAction
import org.stypox.dicio.gar.apps.AppLinkAccess
import org.stypox.dicio.gar.apps.AppLinkFlow
import org.stypox.dicio.gar.apps.AppLinkResult
import org.stypox.dicio.gar.apps.AppWords
import org.stypox.dicio.gar.call.GarLockedOutput
import org.stypox.dicio.gar.call.normalizeAnswer
import org.stypox.dicio.sentences.Sentences
import org.stypox.dicio.sentences.Sentences.AppLink
import org.stypox.dicio.skills.sms.SmsFlow

object AppLinkInfo : SkillInfo("app_link") {
    override fun name(context: Context) =
        context.getString(R.string.skill_name_app_link)

    override fun sentenceExample(context: Context) =
        context.getString(R.string.skill_sentence_example_app_link)

    @Composable
    override fun icon() =
        rememberVectorPainter(Icons.Default.Forum)

    // no permissions: the links are GAR's own settings, and contacts only give names when allowed

    override fun build(ctx: SkillContext): Skill<*>? {
        val data = Sentences.AppLink[ctx.sentencesLanguage] ?: return null
        return AppLinkSkill(AppLinkInfo, data)
    }
}

/**
 * GAR (gar:apps). "Call Maddy on Messenger", "video call Maddy", "text Maddy on Messenger saying
 * I'm on my way": opens the chat with that person in the app, and the user makes the final tap
 * ([AppLinkFlow]). English only, like the media skill: Dicio's matcher takes a sentence with a
 * word left out, so a match only counts when [AppLinkWords] reads it.
 *
 * @param sms the sms flow, for a text that turns out to be an SMS ("text mom bring snacks on facebook")
 * @param accessFor the links, apps and contacts of the phone
 */
class AppLinkSkill(
    correspondingSkillInfo: SkillInfo,
    private val data: StandardRecognizerData<AppLink>,
    private val sms: () -> SmsFlow = { SmsFlow() },
    private val accessFor: (SkillContext) -> AppLinkAccess = { AndroidAppLinks.of(it) },
) : Skill<AppLinkRequest?>(correspondingSkillInfo, data.specificity) {

    override fun score(ctx: SkillContext, input: String): Pair<Score, AppLinkRequest?> {
        val request = AppLinkWords.parse(input) ?: return Pair(AlwaysWorstScore, null)
        val (score, _) = data.score(ctx, input)
        return Pair(score, request)
    }

    override suspend fun generateOutput(ctx: SkillContext, inputData: AppLinkRequest?): SkillOutput {
        // a match without a request scores AlwaysWorstScore and never gets here
        val request = inputData!!
        val said = request.said
        if (request.action == AppAction.MESSAGE && request.app != null && said != null &&
            AppLinkFlow.holdsMessage(accessFor(ctx), request.who, request.app)
        ) {
            // "text mom bring snacks on facebook": Mom is a contact, and the rest is the text's
            return sms().start(ctx, said, request.message)
        }
        return AppLinkAnswers.answer(ctx, request, accessFor)
    }
}

/** The answers of the "on <app>" commands, from the skill and from the telephone and sms skills. */
object AppLinkAnswers {
    suspend fun answer(
        ctx: SkillContext,
        request: AppLinkRequest,
        accessFor: (SkillContext) -> AppLinkAccess,
    ): SkillOutput {
        val access = accessFor(ctx)
        return guarded(access, request.action, accessFor) {
            if (request.app == null) {
                AppLinkFlow.withoutApp(access, request.action, request.who, request.message)
            } else {
                AppLinkFlow.run(access, request.action, request.who, request.app, request.message)
            }
        }
    }

    /**
     * The output of [run], or "Unlock your phone first." on a locked phone for a message (no
     * clipboard while locked) and for a choice among linked people (no names on the lock screen),
     * like the sms and messages skills and the Linked apps setting. A call opens over the lock
     * screen and asks to unlock.
     */
    suspend fun guarded(
        access: AppLinkAccess,
        action: AppAction,
        accessFor: (SkillContext) -> AppLinkAccess,
        run: suspend () -> AppLinkResult,
    ): SkillOutput {
        if (action == AppAction.MESSAGE && access.isLocked()) {
            return GarLockedOutput()
        }
        val result = run()
        if (result is AppLinkResult.Choose && access.isLocked()) {
            return GarLockedOutput()
        }
        return output(result, accessFor)
    }

    fun output(
        result: AppLinkResult,
        accessFor: (SkillContext) -> AppLinkAccess,
    ): SkillOutput = when (result) {
        is AppLinkResult.Choose -> AppLinkChooseOutput(result, accessFor)
        else -> AppLinkOutput(result)
    }
}

/**
 * GAR (gar:apps). The telephone and sms skills' way here: a name said with an app after it ("call
 * maddy on messenger" as Dicio's `call .who.`, or the model's `call_contact` with who "maddy on
 * messenger") is that app's answer, never a phone call or a text. A call also says so for an
 * installed app GAR has no row for ("call mom on whatsapp"). English only.
 */
object AppLinkRoutes {
    suspend fun forContact(
        ctx: SkillContext,
        who: String,
        action: AppAction,
        message: String?,
        accessFor: (SkillContext) -> AppLinkAccess,
    ): SkillOutput? {
        if (ctx.sentencesLanguage != ENGLISH ||
            who.split(Regex("\\s+")).none { normalizeAnswer(it) in AppWords.CONNECTORS }
        ) {
            return null
        }
        val tableSplit = AppWords.split(who)
        if (tableSplit == null && action != AppAction.CALL) {
            // a text's recipient may still hold the message ("mom i'm on my way home"), which
            // no app label should take: only the apps GAR has a row for
            return null
        }
        if (action == AppAction.MESSAGE && tableSplit != null && AppLinkWords.holdsMessage(tableSplit.contact)) {
            return null // "mom i saw it on facebook": a text to Mom
        }
        val access = accessFor(ctx)
        val split = tableSplit ?: AppWords.split(who, access.launcherLabels()) ?: return null
        val app = split.app ?: return AppLinkAnswers.output(
            AppLinkResult.UnknownApp(split.unknownApp ?: return null), accessFor,
        )
        if (action == AppAction.MESSAGE && AppLinkFlow.holdsMessage(access, split.contact, app)) {
            return null // "mom bring snacks on facebook", Mom a contact: the text's message
        }
        // "maddy on messenger hi there": the words after the app are the message
        val text = if (action == AppAction.MESSAGE) message ?: split.restText else null
        return AppLinkAnswers.guarded(access, action, accessFor) {
            AppLinkFlow.run(access, action, split.contact, app, text)
        }
    }

    private const val ENGLISH = "en"
}
