package org.stypox.dicio.skills.work_clock

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import cc.aaro.gar.router.tools.ToolCatalog
import org.dicio.skill.skill.Specificity
import org.stypox.dicio.MockSkill
import org.stypox.dicio.eval.SkillRanker
import org.stypox.dicio.gar.ENGLISH_PARSER_FORMATTER
import org.stypox.dicio.gar.FakeSkillContext
import org.stypox.dicio.gar.GarMatchCheck
import org.stypox.dicio.gar.allEnglishSkills
import org.stypox.dicio.gar.online.GarOnlineSkills
import org.stypox.dicio.sentences.Sentences.WorkClock
import org.stypox.dicio.settings.datastore.UserSettingsSerializer
import java.io.File

private val ranker = SkillRanker(
    GarOnlineSkills.forRanking(
        allEnglishSkills().filter { it.correspondingSkillInfo.id != "work_clock" } +
            WorkClockInfo.build(FakeSkillContext())!!,
        UserSettingsSerializer.defaultValue.enabledSkillsMap,
    ),
    MockSkill(Specificity.LOW, 0.0f),
)

private val matchCheck = GarMatchCheck.State(
    ToolCatalog.load(
        File("src/main/gar/tools.yml").readText(),
        File("src/main/sentences/skill_definitions.yml").readText(),
    ).tools,
    parserFormatter = ENGLISH_PARSER_FORMATTER,
)

/** [input] wins for work_clock with [expected], against every other English skill. */
private fun check(input: String, expected: WorkClock) = withClue(input) {
    val best = ranker.getBest(FakeSkillContext().forInput(input), input)!!
    best.skill.correspondingSkillInfo.id shouldBe "work_clock"
    // string captures keep the space before them
    val role = { w: Any? -> (w as? WorkClock.ClockInAnywayAs)?.role ?: (w as? WorkClock.ClockInAs)?.role }
    best.inputData!!::class shouldBe expected::class
    role(best.inputData)?.trim() shouldBe role(expected)
    GarMatchCheck.rejects(matchCheck, best, input) shouldBe false
}

class ClockInAnywayTest : StringSpec({
    "the button's words clock in anyway" {
        check(NotAtWorkOutput.command(null), WorkClock.ClockInAnyway)
        check(NotAtWorkOutput.command("driver "), WorkClock.ClockInAnywayAs("driver"))
        check(NotAtWorkOutput.command("dispatcher car"), WorkClock.ClockInAnywayAs("dispatcher car"))
    }

    "said by voice" {
        check("clock me in anyway", WorkClock.ClockInAnyway)
        check("clock me in any way", WorkClock.ClockInAnyway)
        check("clock me in anyway as driver", WorkClock.ClockInAnywayAs("driver"))
    }

    "plain clock in still checks" {
        check("clock me in", WorkClock.ClockIn)
        check("clock in as driver", WorkClock.ClockInAs("driver"))
        check("clock me out", WorkClock.ClockOut)
    }
})
