package org.stypox.dicio.skills.work_clock

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

private fun cc(id: String, name: String, code: String, level: Int) =
    PaylocityApi.CostCenter(id, name, code, level, false)

// made-up names in the shape Aaron describes: a flex code, a fixed one, a role
private val options = listOf(
    cc("f200", "Flex 200", "200", 1), cc("f600", "Flex 600", "600", 1),
    cc("un", "Unit", "UN", 2),
    cc("drv", "Driver", "D", 3), cc("dfx", "Dispatcher Fixed", "DF", 3),
    cc("dcar", "Dispatcher Car", "DC", 3), cc("una", "Unallocated", "U", 3),
)

class WorkClockChoiceTest : StringSpec({
    "clock in alone is Unallocated and nothing else" {
        val p = WorkClockChoice.pick(options, null)
        p.complete shouldBe true
        p.ids shouldBe listOf("un", "una")
    }

    "everything said" {
        WorkClockChoice.pick(options, "driver 600").ids shouldBe listOf("f600", "un", "drv")
    }

    "only a flex code said keeps Unallocated" {
        WorkClockChoice.pick(options, "200").ids shouldBe listOf("f200", "un", "una")
    }

    "a plural says the name" {
        WorkClockChoice.pick(options, "drivers").ids shouldBe listOf("un", "drv")
    }

    "half a name is unclear" {
        val p = WorkClockChoice.pick(options, "dispatcher")
        p.open shouldBe listOf(3)
        WorkClockChoice.listOptions(options, p.open) shouldBe
            "Driver, Dispatcher Fixed, Dispatcher Car or Unallocated"
    }

    "describe leaves out fixed levels" {
        val p = WorkClockChoice.pick(options, "driver 200")
        WorkClockChoice.describe(p, onlyChoices = options) shouldBe "Flex 200, Driver"
    }

    "cost centers parse from a list or Items" {
        val item = """{"id":"a","name":"Driver","code":"D","level":3,"isDefault":true}"""
        PaylocityApi.parseCostCenters("[$item]")[0] shouldBe PaylocityApi.CostCenter("a", "Driver", "D", 3, true)
        PaylocityApi.parseCostCenters("""{"Items":[$item]}""")[0].id shouldBe "a"
    }
})
