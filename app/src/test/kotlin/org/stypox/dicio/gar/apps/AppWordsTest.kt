package org.stypox.dicio.gar.apps

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe

class AppWordsTest : StringSpec({
    "the app after the name is split off, never part of the name" {
        for ((who, contact) in listOf(
            "maddy on messenger" to "maddy",
            "maddy on facebook messenger" to "maddy",
            "maddy via fb" to "maddy",
            "Maddy on Facebook" to "Maddy",
            "mary ann on the messenger app" to "mary ann",
            "maddy using messenger" to "maddy",
            "jon on messenger" to "jon",
            "mom in messenger" to "mom",
        )) {
            withClue(who) { AppWords.split(who) shouldBe AppSplit(contact, LinkedApps.MESSENGER) }
        }
    }

    "words after the app are kept apart, never part of the name" {
        AppWords.split("maddy on messenger right now") shouldBe
            AppSplit("maddy", LinkedApps.MESSENGER, rest = "right now")
        AppWords.split("maddy on messenger right now")!!.restText shouldBe null
        AppWords.split("maddy on facebook messenger hi there") shouldBe
            AppSplit("maddy", LinkedApps.MESSENGER, rest = "hi there")
        AppWords.split("maddy on messenger hi there")!!.restText shouldBe "hi there"
        // the first app said: the message may say "on" again
        AppWords.split("maddy on messenger see you on facebook") shouldBe
            AppSplit("maddy", LinkedApps.MESSENGER, rest = "see you on facebook")
        AppWords.split("mom in law on messenger") shouldBe AppSplit("mom in law", LinkedApps.MESSENGER)
        // a label needs nothing but filler after it
        AppWords.split("mom on whatsapp now", listOf("WhatsApp")) shouldBe
            AppSplit("mom", null, "WhatsApp", "now")
        AppWords.split("mom on signal strength", listOf("Signal")).shouldBeNull()
    }

    "how to call is no app" {
        for (who in listOf(
            "mom on speaker", "mom on her cell", "jon on", "maddy", "mom on speakerphone",
            "dad on his work phone", "mom on my phone", "on messenger", "mom on whatsapp",
        )) {
            withClue(who) { AppWords.split(who).shouldBeNull() }
        }
    }

    "an installed app GAR has no row for, by its exact label" {
        AppWords.split("mom on whatsapp", listOf("WhatsApp", "Signal")) shouldBe
            AppSplit("mom", null, "WhatsApp")
        // exact only: "cell" is no "Cell Broadcast"
        AppWords.split("mom on cell broadcast", listOf("Cell Broadcast")) shouldBe
            AppSplit("mom", null, "Cell Broadcast")
        AppWords.split("mom on her cell", listOf("Cell Broadcast")).shouldBeNull()
    }
})
