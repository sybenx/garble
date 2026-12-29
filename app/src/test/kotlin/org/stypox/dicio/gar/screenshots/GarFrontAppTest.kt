package org.stypox.dicio.gar.screenshots

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class GarFrontAppTest : StringSpec({
    val events = listOf(
        GarFrontEvent(100, "launcher"),
        GarFrontEvent(200, "cc.aaro.dms"),
        GarFrontEvent(300, "com.android.systemui"),
        GarFrontEvent(400, "cc.aaro.cosign"),
    )

    "the app that last came to the front is the one shown, however long ago" {
        GarFrontApp.at(events, 250) shouldBe "cc.aaro.dms"
        GarFrontApp.at(events, 9_999) shouldBe "cc.aaro.cosign"
    }
    "an app opened after the screenshot doesn't count" {
        GarFrontApp.at(events, 399) shouldBe "cc.aaro.dms"
    }
    "the system's own overlays don't count" {
        GarFrontApp.at(events, 300) shouldBe "cc.aaro.dms"
    }
    "the order of the events doesn't matter" {
        GarFrontApp.at(events.reversed(), 250) shouldBe "cc.aaro.dms"
    }
    "no history gives no app" {
        GarFrontApp.at(events, 50) shouldBe null
        GarFrontApp.at(emptyList(), 50) shouldBe null
    }
})
