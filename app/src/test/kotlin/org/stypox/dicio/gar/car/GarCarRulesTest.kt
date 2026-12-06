package org.stypox.dicio.gar.car

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

private fun car(address: String = "CAR", marked: Boolean = false) =
    HandsFreeDevice(address, HandsFreeKind.CAR, marked)

private fun buds(address: String = "BUDS") = HandsFreeDevice(address, HandsFreeKind.HEADSET, false)

private fun facts(
    vararg devices: HandsFreeDevice,
    active: String? = null,
    inCall: Boolean = false,
    standDown: Boolean = false,
) = LinkFacts(devices.toList(), active, inCall, standDown)

class GarCarRulesTest : StringSpec({
    "no hands-free device: the phone's mic, as without Bluetooth" {
        GarCarRules.chooseLink(facts()) shouldBe LinkChoice.Phone("no_device")
    }

    "a call or a ringing phone: never the link" {
        GarCarRules.chooseLink(facts(car(), inCall = true)) shouldBe LinkChoice.Phone("call")
    }

    "the song skill standing down: the phone's mic" {
        GarCarRules.chooseLink(facts(car(), standDown = true)) shouldBe LinkChoice.Phone("stand_down")
    }

    "earbuds and headsets get the link too" {
        GarCarRules.chooseLink(facts(buds())) shouldBe LinkChoice.Link("BUDS")
    }

    "with several devices: the active one, then a marked car, then any car, then the first" {
        GarCarRules.chooseLink(facts(buds(), car(), active = "BUDS")) shouldBe LinkChoice.Link("BUDS")
        GarCarRules.chooseLink(facts(buds(), car("A"), car("B", marked = true))) shouldBe
            LinkChoice.Link("B")
        GarCarRules.chooseLink(facts(buds(), car("A"))) shouldBe LinkChoice.Link("A")
        GarCarRules.chooseLink(facts(buds("X"), buds("Y"))) shouldBe LinkChoice.Link("X")
    }

    "driving mode: a marked device or one that says car, not earbuds" {
        GarCarRules.driving(listOf()) shouldBe false
        GarCarRules.driving(listOf(buds())) shouldBe false
        GarCarRules.driving(listOf(car())) shouldBe true
        GarCarRules.driving(listOf(HandsFreeDevice("X", HandsFreeKind.OTHER, true))) shouldBe true
    }

    "kinds from the Bluetooth class" {
        GarCarRules.kindOfClass(0x0420) shouldBe HandsFreeKind.CAR // car audio
        GarCarRules.kindOfClass(0x0408) shouldBe HandsFreeKind.CAR // hands-free kit
        GarCarRules.kindOfClass(0x0404) shouldBe HandsFreeKind.HEADSET
        GarCarRules.kindOfClass(0x0418) shouldBe HandsFreeKind.HEADSET
        GarCarRules.kindOfClass(null) shouldBe HandsFreeKind.OTHER
        GarCarRules.kindOfClass(0x0414) shouldBe HandsFreeKind.HEADSET
    }

    "unlocked, everything runs" {
        for (action in LockedAction.entries) {
            GarCarRules.lockAllows(action, false, false, false) shouldBe true
        }
    }

    "locked and not in a marked car: exactly as before, nothing" {
        for (action in LockedAction.entries) {
            GarCarRules.lockAllows(action, true, false, true) shouldBe false
        }
    }

    "locked in a marked car: calls and directions; messages only with the setting; nothing else" {
        GarCarRules.lockAllows(LockedAction.CALL, true, true, false) shouldBe true
        GarCarRules.lockAllows(LockedAction.NAVIGATE, true, true, false) shouldBe true
        GarCarRules.lockAllows(LockedAction.MESSAGES, true, true, false) shouldBe false
        GarCarRules.lockAllows(LockedAction.MESSAGES, true, true, true) shouldBe true
        GarCarRules.lockAllows(LockedAction.OTHER, true, true, true) shouldBe false
    }

    "a car that says car but isn't marked doesn't unlock anything" {
        GarCarRules.markedCarConnected(listOf(car())) shouldBe false
        GarCarRules.markedCarConnected(listOf(car(marked = true))) shouldBe true
    }

    "the model's tools map to the lock rule's actions" {
        GarCarRules.actionOfTool("call_contact") shouldBe LockedAction.CALL
        GarCarRules.actionOfTool("navigate") shouldBe LockedAction.NAVIGATE
        GarCarRules.actionOfTool("read_notifications") shouldBe LockedAction.MESSAGES
        GarCarRules.actionOfTool("sms_send") shouldBe LockedAction.MESSAGES
        GarCarRules.actionOfTool("open_app") shouldBe LockedAction.OTHER
        GarCarRules.actionOfTool("calendar_add") shouldBe LockedAction.OTHER
    }

    "the voice button: over Garble's own screen, the screen takes it" {
        GarCarRules.buttonRoute(true, true, false, true, true, false) shouldBe ButtonRoute.FULL_APP
    }

    "the voice button on a locked or dark phone: headless when Garble is the assistant" {
        GarCarRules.buttonRoute(false, true, true, true, true, false) shouldBe ButtonRoute.HEADLESS
        GarCarRules.buttonRoute(false, false, false, true, true, false) shouldBe ButtonRoute.HEADLESS
        GarCarRules.buttonRoute(false, true, false, false, false, false) shouldBe
            ButtonRoute.FULL_APP_WAKE
    }

    "the voice button on an unlocked, awake phone: the sheet, or the full app when wanted" {
        GarCarRules.buttonRoute(false, false, true, true, true, false) shouldBe ButtonRoute.SHEET
        GarCarRules.buttonRoute(false, false, true, true, true, true) shouldBe ButtonRoute.FULL_APP
        GarCarRules.buttonRoute(false, false, true, false, false, false) shouldBe ButtonRoute.FULL_APP
    }

    "choices said aloud, each once, joined with or" {
        GarCarRules.askChoices("Which one?", listOf("Mom", "Dad", "Sam"), ", ", " or ") shouldBe
            "Which one? Mom, Dad or Sam?"
        GarCarRules.askChoices("Which one?", listOf("Mom", "Mom", "Dad"), ", ", " or ") shouldBe
            "Which one? Mom or Dad?"
        GarCarRules.askChoices("Which one?", listOf("Mom"), ", ", " or ") shouldBe "Which one? Mom?"
        GarCarRules.askChoices("Which one?", listOf(), ", ", " or ") shouldBe "Which one?"
    }

    "a question that already names its choices is said as it is" {
        GarCarRules.sayChoices("Which one? Dentist or gym?", listOf("Dentist", "Gym"), ", ", " or ") shouldBe
            "Which one? Dentist or gym?"
        GarCarRules.sayChoices("Which event?", listOf("Dentist", "Gym"), ", ", " or ") shouldBe
            "Which event? Dentist or Gym?"
    }

    "driving mode says the driving text, when there is one" {
        GarCarRules.answerSpeech(false, "I found 2 contacts", "Which one? Mom or Dad?") shouldBe
            "I found 2 contacts"
        GarCarRules.answerSpeech(true, "I found 2 contacts", "Which one? Mom or Dad?") shouldBe
            "Which one? Mom or Dad?"
        GarCarRules.answerSpeech(true, "Calling", null) shouldBe "Calling"
        GarCarRules.answerSpeech(true, "Calling", "") shouldBe "Calling"
    }

    "errors are said while driving, unless the request was typed" {
        GarCarRules.speaksError(driving = true, typed = false) shouldBe true
        GarCarRules.speaksError(driving = true, typed = true) shouldBe false
        GarCarRules.speaksError(driving = false, typed = false) shouldBe false
    }

    "a spoken error uses plain sentences only" {
        val plain = setOf("Another app is using the microphone. Try again in a moment.")
        GarCarRules.errorSpeech(plain.first(), plain, "Sorry") shouldBe plain.first()
        GarCarRules.errorSpeech("Could not open the microphone", plain, "Sorry") shouldBe "Sorry"
        GarCarRules.errorSpeech(null, plain, "Sorry") shouldBe "Sorry"
    }
})
