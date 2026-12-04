package org.stypox.dicio.gar.web

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.stypox.dicio.gar.web.RoutineRunner.Companion.addRecorded
import java.io.File

class RoutineTest : StringSpec({
    fun asset(name: String): File = listOf("src/main/assets/routines", "app/src/main/assets/routines")
        .map { File(it, name) }.first { it.exists() }

    "the preloaded Paylocity routines parse and end in their native step" {
        for (name in listOf("clock_in.json", "clock_out.json", "clock_status.json")) {
            val r = WebSession.JSON.decodeFromString(Routine.serializer(), asset(name).readText())
            r.steps.first().action shouldBe "open"
            r.steps.last().action shouldBe "native"
            NativeStep.ALL.keys.contains(r.steps.last().name) shouldBe true
        }
    }

    "a routine survives a save and load" {
        val r = Routine("check my pay", steps = listOf(
            Step("open", url = "https://example.com"),
            Step("click", target = Target(tag = "button", text = "Pay"), page = "example.com/"),
        ))
        val json = WebSession.JSON.encodeToString(Routine.serializer(), r)
        WebSession.JSON.decodeFromString(Routine.serializer(), json) shouldBe r
    }

    "recorded typing keeps only the last fill of a field, and passwords leave the steps" {
        val steps = mutableListOf<Step>()
        val user = Target(tag = "input", name = "Username")
        steps.addRecorded(Step("fill", target = user, value = "a"), null)
        steps.addRecorded(Step("fill", target = user, value = "aaron"), null)
        steps.addRecorded(Step("fill", target = Target(tag = "input", name = "Password", type = "password"),
            value = "hunter2", secret = "1", page = "access.example.com/"), null)
        steps shouldHaveSize 2
        steps[0].value shouldBe "aaron"
        steps[1].value.shouldBeNull()
        steps[1].secret shouldBe "access.example.com/#Password"
    }

    "phrases match without case, punctuation or please" {
        RoutineStore.normalize("Clock me in, please!") shouldBe "clock me in"
        RoutineStore.idFor("Check my pay stub") shouldBe "check_my_pay_stub"
        WebRoutinesSkill.LEARN.matchEntire("learn how to check my pay stub")!!.groupValues[2] shouldBe "check my pay stub"
    }
})
