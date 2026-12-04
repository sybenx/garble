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
    "everything said" {
        val p = WorkClockChoice.pick(options, "driver 600", emptyList())
        p.complete shouldBe true
        p.ids shouldBe listOf("f600", "un", "drv")
    }

    "a level not said comes from last time" {
        WorkClockChoice.pick(options, "dispatcher car", listOf("f200", "un", "drv")).ids shouldBe
            listOf("f200", "un", "dcar")
    }

    "nothing said uses last time" {
        val p = WorkClockChoice.pick(options, null, listOf("f600", "un", "dfx"))
        p.ids shouldBe listOf("f600", "un", "dfx")
        WorkClockChoice.describe(p) shouldBe "Flex 600, Unit, Dispatcher Fixed"
    }

    "nothing said or remembered leaves levels open" {
        val p = WorkClockChoice.pick(options, null, emptyList())
        p.complete shouldBe false
        p.open shouldBe listOf(1, 3)
    }

    "half a name is unclear, even with a last time" {
        val p = WorkClockChoice.pick(options, "dispatcher", listOf("f200", "un", "drv"))
        p.open shouldBe listOf(3)
        WorkClockChoice.listOptions(options, p.open) shouldBe
            "Driver, Dispatcher Fixed, Dispatcher Car or Unallocated"
    }

    "cost centers parse from a list or Items" {
        val item = """{"id":"a","name":"Driver","code":"D","level":3,"isDefault":true}"""
        PaylocityApi.parseCostCenters("[$item]")[0] shouldBe PaylocityApi.CostCenter("a", "Driver", "D", 3, true)
        PaylocityApi.parseCostCenters("""{"Items":[$item]}""")[0].id shouldBe "a"
    }
})
