package org.stypox.dicio.gar.stt

import cc.aaro.gar.router.SpokenText
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.stypox.dicio.io.input.InputEvent

class GarCallMishearTest : StringSpec({
    val contacts = listOf("Dexter Smith", "Maddy", "Mom", "Carl Dexter")

    fun fix(spoken: String, names: List<String> = contacts) = GarCallMishear.fix(spoken) { names }

    "call heard as carl or kaur before a contact is a call" {
        fix("carl dexter", listOf("Dexter")) shouldBe "call dexter"
        fix("kaur dexter", listOf("Dexter")) shouldBe "call dexter"
        fix("karl dexter smith") shouldBe "call dexter smith"
        fix("cool mom") shouldBe "call mom"
    }

    "with how to call after the name" {
        fix("carl dexter's cell", listOf("Dexter")) shouldBe "call dexter's cell"
        fix("kaur mom on speaker") shouldBe "call mom on speaker"
        fix("carl maddy right now") shouldBe "call maddy right now"
    }

    "on an app, the name needs no contact" {
        fix("karl maddy on messenger") shouldBe "call maddy on messenger"
        fix("carl dexter on messenger", listOf()) shouldBe "call dexter on messenger"
        fix("cool maddy on messenger") shouldBe "call maddy on messenger"
    }

    "on an app, a common word or words after the app is no call" {
        fix("cool video on facebook", listOf()).shouldBeNull()
        fix("cool pics in messenger", listOf()).shouldBeNull()
        fix("cole dexter on messenger", listOf()).shouldBeNull()
        fix("kaur dexter on facebook hi there", listOf()).shouldBeNull()
    }

    "a call already heard right stays" {
        fix("call carl").shouldBeNull()
        fix("call dexter").shouldBeNull()
    }

    "a contact's own name stays" {
        fix("carl dexter").shouldBeNull()
        fix("carl dexter on messenger").shouldBeNull()
    }

    "one word, no contact, other sentences stay" {
        fix("carl").shouldBeNull()
        fix("carl dexter", listOf()).shouldBeNull()
        fix("carl sagan", listOf("Dexter")).shouldBeNull()
        fix("cold outside").shouldBeNull()
        fix("cool outside").shouldBeNull()
        fix("cool thanks mom").shouldBeNull()
        fix("paul dexter", listOf("Dexter")).shouldBeNull()
    }

    "the contacts are read only after a word like carl" {
        var reads = 0
        GarCallMishear.fix("what time is it") { reads++; contacts }.shouldBeNull()
        GarCallMishear.fix("call mom") { reads++; contacts }.shouldBeNull()
        reads shouldBe 0
        GarCallMishear.fix("carl mom") { reads++; contacts } shouldBe "call mom"
        reads shouldBe 1
    }

    "a new spoken command gets the fix, typed input and dictation-like text don't" {
        val names = { listOf("Dexter", "Mom") }
        val heard = InputEvent.Final(listOf("carl dexter" to 0.8f, "carl dunkin" to 0.2f), "Carl Dexter.", spoken = true)
        GarCallMishear.forCommand(heard, names) shouldBe Pair(
            InputEvent.Final(listOf("call dexter" to 0.8f, "carl dunkin" to 0.2f), "Call Dexter.", spoken = true),
            GarCallMishear.FIX_CALL,
        )
        val typed = InputEvent.Final(listOf("carl dexter" to 1.0f))
        GarCallMishear.forCommand(typed, names) shouldBe Pair(typed, null)
        val vosk = InputEvent.Final(listOf("kaur mom" to 1.0f), spoken = true)
        GarCallMishear.forCommand(vosk, names) shouldBe
            Pair(InputEvent.Final(listOf("call mom" to 1.0f), spoken = true), GarCallMishear.FIX_CALL)
        val other = InputEvent.Final(listOf("cool outside" to 0.9f), "Cool outside.", spoken = true)
        GarCallMishear.forCommand(other, names) shouldBe Pair(other, null)
    }

    "Whisper's written text gets the same fix, and the voice log its name" {
        GarCallMishear.apply(SpokenText("carl dexter", "Carl Dexter.")) { listOf("Dexter") } shouldBe
            Pair(SpokenText("call dexter", "Call Dexter."), GarCallMishear.FIX_CALL)
        GarCallMishear.apply(SpokenText("kaur maddy on messenger", "kaur Maddy on Messenger")) { listOf() } shouldBe
            Pair(SpokenText("call maddy on messenger", "call Maddy on Messenger"), GarCallMishear.FIX_CALL)
        val kept = SpokenText("call carl", "Call Carl.")
        GarCallMishear.apply(kept) { contacts } shouldBe Pair(kept, null)
    }
})
