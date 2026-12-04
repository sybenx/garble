package org.stypox.dicio.skills.work_clock

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

private fun cc(id: String, name: String, code: String, level: Int) =
    PaylocityApi.CostCenter(id, name, code, level, false)

// made-up names in the shape Aaron describes: a flex code, a fixed one, a role
private val options = listOf(
    cc("c200", "Code 200", "200", 1), cc("c600", "Code 600", "600", 1), cc("flx", "Flex", "FLX", 1),
    cc("un", "Unit", "UN", 2),
    cc("drv", "Driver", "D", 3), cc("dfx", "Dispatcher Fixed", "DF", 3),
    cc("dcar", "Dispatcher Car", "DC", 3), cc("una", "Unallocated", "U", 3),
)

class WorkClockChoiceTest : StringSpec({
    "clock in alone is Flex and Unallocated" {
        val p = WorkClockChoice.pick(options, null)
        p.complete shouldBe true
        p.ids shouldBe listOf("flx", "un", "una")
    }

    "a level without Unallocated or Flex is left out" {
        WorkClockChoice.pick(options.filter { it.id != "flx" }, null).ids shouldBe listOf("un", "una")
    }

    "everything said" {
        WorkClockChoice.pick(options, "driver 600").ids shouldBe listOf("c600", "un", "drv")
    }

    "only a code said keeps Unallocated" {
        WorkClockChoice.pick(options, "200").ids shouldBe listOf("c200", "un", "una")
    }

    "a plural says the name" {
        WorkClockChoice.pick(options, "drivers").ids shouldBe listOf("flx", "un", "drv")
    }

    "half a name is unclear" {
        val p = WorkClockChoice.pick(options, "dispatcher")
        p.open shouldBe listOf(3)
        WorkClockChoice.listOptions(options, p.open) shouldBe
            "Driver, Dispatcher Fixed, Dispatcher Car or Unallocated"
    }

    "describe leaves out fixed levels" {
        val p = WorkClockChoice.pick(options, "driver")
        WorkClockChoice.describe(p, onlyChoices = options) shouldBe "Flex, Driver"
    }

    "words that fit no option are left over, fillers are not" {
        val p = WorkClockChoice.pick(options, "a trucker please")
        p.unused shouldBe setOf("trucker")
        p.heard shouldBe false
        WorkClockChoice.pick(options, "the drivers please").unused shouldBe emptySet()
        WorkClockChoice.pick(options, "the drivers please").heard shouldBe true
    }

    "the model picks from the levels with a choice" {
        WorkClockChoice.choiceLabels(options) shouldBe
            listOf("Code 200", "Code 600", "Flex", "Driver", "Dispatcher Fixed", "Dispatcher Car", "Unallocated")
    }

    "cost centers parse from a list or Items" {
        val item = """{"id":"a","name":"Driver","code":"D","level":3,"isDefault":true}"""
        PaylocityApi.parseCostCenters("[$item]")[0] shouldBe PaylocityApi.CostCenter("a", "Driver", "D", 3, true)
        PaylocityApi.parseCostCenters("""{"Items":[$item]}""")[0].id shouldBe "a"
    }
})
