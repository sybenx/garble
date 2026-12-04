package org.stypox.dicio.skills.work_clock

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import java.time.ZoneId
import java.time.ZonedDateTime

class PaylocityApiTest : StringSpec({
    val zone = ZoneId.of("America/Chicago")

    "punches parse, with UTC and local times" {
        val p = PaylocityApi.parsePunches(
            """[{"id":"a","type":"clockInTransfer","punchTime":"2026-12-02T14:02:00Z"},
                {"id":"b","type":"clockOut","punchTime":"2026-12-01T17:00:00"}]""",
            zone,
        )
        p[0].onClock shouldBe true
        p[0].time shouldBe ZonedDateTime.of(2026, 12, 2, 8, 2, 0, 0, zone)
        p[1].onClock shouldBe false
        p[1].time shouldBe ZonedDateTime.of(2026, 12, 1, 17, 0, 0, 0, zone)
    }

    "actions keep their cost centers and see restrictions" {
        val a = PaylocityApi.parseActions(
            """[{"punchType":"clockInTransfer","costCenters":["x","y"],"restrictions":[]},
                {"punchType":"clockOut","restrictions":[{"${'$'}type":"geo"}]}]"""
        )
        a[0].costCenters.size shouldBe 2
        a[0].blocked shouldBe false
        a[1].blocked shouldBe true
    }

    "times are said as h:mm today, with the weekday before" {
        val now = ZonedDateTime.of(2026, 12, 2, 9, 0, 0, 0, zone)
        WorkClockOutput.time(ZonedDateTime.of(2026, 12, 2, 8, 2, 0, 0, zone), now) shouldBe "8:02"
        WorkClockOutput.time(ZonedDateTime.of(2026, 12, 1, 17, 0, 0, 0, zone), now) shouldBe "Tuesday 5:00"
    }
})
