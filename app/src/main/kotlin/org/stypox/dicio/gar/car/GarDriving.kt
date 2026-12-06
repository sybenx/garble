package org.stypox.dicio.gar.car

import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.SkillOutput
import org.stypox.dicio.R
import org.stypox.dicio.io.graphical.MissingPermissionsSkillOutput
import org.stypox.dicio.util.getString

/**
 * GAR. An answer that says something different in driving mode (gar/DESIGN.md, "Driving
 * mode"): what its card would show (the choices of a "which one?"), or a shorter confirmation.
 * Null keeps the usual speech.
 */
interface GarDrivingSpeech {
    fun drivingSpeech(ctx: SkillContext): String?
}

/**
 * GAR. Driving mode: on while a car is connected over Bluetooth hands-free
 * ([GarCarRules.driving]). Everything is said, choices are asked aloud and answered by voice,
 * errors are said too. Off, nothing changes.
 */
object GarDriving {
    fun active(): Boolean = GarHandsFree.driving()

    /** What the evaluator says for [output], whose usual speech is [normal]. */
    fun speech(output: SkillOutput, ctx: SkillContext, normal: String): String {
        if (!active()) return normal
        val driving = when (output) {
            is GarDrivingSpeech -> output.drivingSpeech(ctx)
            is MissingPermissionsSkillOutput -> output.permissionsText(ctx)?.let {
                ctx.getString(R.string.gar_driving_needs_permission, it)
            }
            else -> null
        }
        return GarCarRules.answerSpeech(true, normal, driving)
    }

    /** "Which one? Mom, Dad or Sam?" in the user's language. */
    fun sayChoices(ctx: SkillContext, question: String, choices: List<String>): String =
        GarCarRules.sayChoices(
            question, choices,
            ctx.getString(R.string.gar_driving_choices_separator),
            ctx.getString(R.string.gar_driving_choices_or),
        )

    /** The words for an error said in driving mode. */
    fun errorSpeech(ctx: SkillContext, throwable: Throwable): String {
        val plain = setOf(
            ctx.getString(R.string.gar_stt_error_microphone),
            ctx.getString(R.string.gar_stt_error_microphone_busy),
            ctx.getString(R.string.gar_stt_error_transcribing),
        )
        return GarCarRules.errorSpeech(
            throwable.message, plain, ctx.getString(R.string.gar_driving_error)
        )
    }
}
