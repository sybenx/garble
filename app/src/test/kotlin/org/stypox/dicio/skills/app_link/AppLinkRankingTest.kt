package org.stypox.dicio.skills.app_link

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.dicio.skill.skill.Specificity
import org.stypox.dicio.MockSkill
import org.stypox.dicio.eval.SkillRanker
import org.stypox.dicio.gar.FakeSkillContext
import org.stypox.dicio.gar.allEnglishSkills
import org.stypox.dicio.gar.online.GarOnlineSkills
import org.stypox.dicio.settings.datastore.UserSettingsSerializer

private val ranker = SkillRanker(
    GarOnlineSkills.forRanking(allEnglishSkills(), UserSettingsSerializer.defaultValue.enabledSkillsMap),
    MockSkill(Specificity.LOW, 0.0f),
)

private fun winner(input: String): String? =
    ranker.getBest(FakeSkillContext().forInput(input), input)?.skill?.correspondingSkillInfo?.id

class AppLinkRankingTest : StringSpec({
    "calls, video calls and messages on an app go to app_link" {
        for (input in listOf(
            "call maddy on messenger", "call maddy on facebook", "video call maddy",
            "message maddy on messenger saying hi", "call maddy using facebook messenger",
            "video call maddy on messenger", "text maddy on messenger",
            "send a message to maddy on messenger saying I'm late",
            "call maddy on messenger right now", "text maddy on messenger hi there",
        )) {
            withClue(input) { winner(input) shouldBe AppLinkInfo.id }
        }
    }

    "phone calls, texts and opening an app keep their skills" {
        for ((input, skill) in listOf(
            "call mom" to "telephone", "call mom on speaker" to "telephone",
            "call mom back" to "call_log", "text mom saying hi" to "sms", "open messenger" to "open",
            "text mom I saw it on facebook" to "sms", "text dad I'm on fb" to "sms",
            "message jon I posted it on facebook" to "sms",
        )) {
            withClue(input) { winner(input) shouldBe skill }
        }
        for (input in listOf("play jazz on spotify", "what time is it")) {
            withClue(input) { winner(input) shouldNotBe AppLinkInfo.id }
        }
    }
})
