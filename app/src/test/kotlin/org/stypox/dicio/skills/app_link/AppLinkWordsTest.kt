package org.stypox.dicio.skills.app_link

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.stypox.dicio.gar.apps.AppAction
import org.stypox.dicio.gar.apps.LinkedApps

class AppLinkWordsTest : StringSpec({
    val messenger = LinkedApps.MESSENGER

    "the verbs say call, video call or message, and the app is split from the name" {
        for ((input, request) in listOf(
            "call maddy on messenger" to AppLinkRequest(AppAction.CALL, "maddy", messenger),
            "call maddy on facebook" to AppLinkRequest(AppAction.CALL, "maddy", messenger),
            "Call Maddy with Facebook Messenger." to AppLinkRequest(AppAction.CALL, "maddy", messenger),
            "ring mary ann using fb" to AppLinkRequest(AppAction.CALL, "mary ann", messenger),
            "please call maddy through the messenger app" to AppLinkRequest(AppAction.CALL, "maddy", messenger),
            "voice call maddy on messenger" to AppLinkRequest(AppAction.CALL, "maddy", messenger),
            "video call maddy on messenger" to AppLinkRequest(AppAction.VIDEO, "maddy", messenger),
            "facetime maddy on facebook" to AppLinkRequest(AppAction.VIDEO, "maddy", messenger),
            "start a video call with maddy on messenger" to AppLinkRequest(AppAction.VIDEO, "maddy", messenger),
            "message maddy on messenger" to AppLinkRequest(AppAction.MESSAGE, "maddy", messenger),
            "text maddy via fb" to AppLinkRequest(AppAction.MESSAGE, "maddy", messenger),
            "send a message to maddy on messenger" to AppLinkRequest(AppAction.MESSAGE, "maddy", messenger),
            "open my chat with maddy on messenger" to AppLinkRequest(AppAction.MESSAGE, "maddy", messenger),
        )) {
            withClue(input) { AppLinkWords.parse(input) shouldBe request }
        }
    }

    "saying keeps the message, even with on in it" {
        AppLinkWords.parse("text maddy on messenger saying I'm on my way") shouldBe
            AppLinkRequest(AppAction.MESSAGE, "maddy", messenger, "I'm on my way")
        AppLinkWords.parse("send a message to maddy on facebook that says see you on Monday") shouldBe
            AppLinkRequest(AppAction.MESSAGE, "maddy", messenger, "see you on Monday")
    }

    "words after the app don't break the split" {
        AppLinkWords.parse("call maddy on messenger right now") shouldBe
            AppLinkRequest(AppAction.CALL, "maddy", messenger)
        AppLinkWords.parse("text maddy on messenger hi there") shouldBe
            AppLinkRequest(AppAction.MESSAGE, "maddy", messenger, "hi there")
        AppLinkWords.parse("text maddy on messenger hi there")!!.said shouldBe "maddy on messenger hi there"
    }

    "a text whose message ends in an app's name is a text" {
        for (input in listOf(
            "text mom I saw it on facebook", "text dad I'm on fb", "message jon I posted it on facebook",
        )) {
            withClue(input) { AppLinkWords.parse(input).shouldBeNull() }
        }
    }

    "a video call may name no app" {
        AppLinkWords.parse("video call maddy") shouldBe AppLinkRequest(AppAction.VIDEO, "maddy", null)
        AppLinkWords.parse("facetime mom") shouldBe AppLinkRequest(AppAction.VIDEO, "mom", null)
    }

    "phone calls, texts and other apps are left to their skills" {
        for (input in listOf(
            "call mom", "call mom on speaker", "call mom back", "text mom saying hi", "open messenger",
            "call mom on her cell", "message mom", "video call mom on whatsapp", "call", "call on messenger",
            "play jazz on spotify", "what's on facebook",
        )) {
            withClue(input) { AppLinkWords.parse(input).shouldBeNull() }
        }
    }
})
