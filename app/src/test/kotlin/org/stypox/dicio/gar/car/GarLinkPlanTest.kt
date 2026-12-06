package org.stypox.dicio.gar.car

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class GarLinkPlanTest : StringSpec({
    fun plan() = GarLinkPlan(lingerMillis = 1500, waitMillis = 2000)

    "the first holder opens the link, later ones don't" {
        val plan = plan()
        plan.hold(LinkHolder.BUTTON, 0) shouldBe listOf(LinkStep.Open)
        plan.state shouldBe LinkState.OPENING
        plan.hold(LinkHolder.CAPTURE, 10) shouldBe listOf()
    }

    "the link closes only after the last holder left and the linger passed" {
        val plan = plan()
        plan.hold(LinkHolder.CAPTURE, 0)
        plan.linkUp()
        plan.hold(LinkHolder.STT, 0)
        plan.drop(LinkHolder.CAPTURE, 100) shouldBe listOf()
        plan.drop(LinkHolder.STT, 200) shouldBe listOf(LinkStep.ScheduleClose(1700))
        plan.closeDue(1000) shouldBe listOf()
        plan.closeDue(1700) shouldBe listOf(LinkStep.Close)
        plan.state shouldBe LinkState.CLOSED
    }

    "a hold within the linger keeps the link (a question listening again)" {
        val plan = plan()
        plan.hold(LinkHolder.SPEECH, 0)
        plan.linkUp()
        plan.drop(LinkHolder.SPEECH, 100)
        plan.hold(LinkHolder.STT, 300) shouldBe listOf(LinkStep.CancelClose)
        plan.closeDue(1600) shouldBe listOf()
        plan.state shouldBe LinkState.UP
    }

    "dropping a holder that wasn't held does nothing" {
        val plan = plan()
        plan.drop(LinkHolder.SPEECH, 0) shouldBe listOf()
        plan.state shouldBe LinkState.CLOSED
    }

    "a capture waits for the link at most the wait time from when it was asked for" {
        val plan = plan()
        plan.hold(LinkHolder.BUTTON, 1000)
        plan.waitLeft(1500) shouldBe 1500
        plan.waitLeft(3500) shouldBe 0
        plan.waitExpired(3000)
        plan.state shouldBe LinkState.FAILED
        plan.waitLeft(3000) shouldBe 0
    }

    "no wait once it is up or refused" {
        val up = plan()
        up.hold(LinkHolder.CAPTURE, 0)
        up.linkUp()
        up.waitLeft(10) shouldBe 0
        val refused = plan()
        refused.hold(LinkHolder.CAPTURE, 0)
        refused.refused()
        refused.state shouldBe LinkState.FAILED
        refused.waitLeft(10) shouldBe 0
    }

    "a link that comes up late is still used" {
        val plan = plan()
        plan.hold(LinkHolder.CAPTURE, 0)
        plan.waitExpired(2000)
        plan.linkUp()
        plan.state shouldBe LinkState.UP
    }

    "Bluetooth dropping mid-session stops the session" {
        val plan = plan()
        plan.hold(LinkHolder.SPEECH, 0)
        plan.linkUp()
        plan.linkLost() shouldBe listOf(LinkStep.Close, LinkStep.StopSession)
        plan.state shouldBe LinkState.CLOSED
        plan.held shouldBe false
    }

    "dropping during the linger only closes" {
        val plan = plan()
        plan.hold(LinkHolder.SPEECH, 0)
        plan.linkUp()
        plan.drop(LinkHolder.SPEECH, 0)
        plan.linkLost() shouldBe listOf(LinkStep.Close)
    }

    "a link that never came up and then fails: the session carries on with the phone's mic" {
        val plan = plan()
        plan.hold(LinkHolder.CAPTURE, 0)
        plan.linkLost() shouldBe listOf()
        plan.state shouldBe LinkState.FAILED
    }

    "a call takes the audio at once and stops a session" {
        val plan = plan()
        plan.hold(LinkHolder.STT, 0)
        plan.callStarted() shouldBe listOf(LinkStep.Close, LinkStep.StopSession)
        plan.state shouldBe LinkState.CLOSED
        plan.callStarted() shouldBe listOf()
    }

    "after a close the next session opens again" {
        val plan = plan()
        plan.hold(LinkHolder.STT, 0)
        plan.drop(LinkHolder.STT, 0)
        plan.closeDue(1500)
        plan.hold(LinkHolder.BUTTON, 5000) shouldBe listOf(LinkStep.Open)
    }
})
