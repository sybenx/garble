package org.stypox.dicio.gar.apps

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe

class AppIdsTest : StringSpec({
    "every way to paste a Messenger person normalizes to an id" {
        for ((input, id) in listOf(
            "100012345678901" to "100012345678901",
            "  100012345678901 " to "100012345678901",
            "https://m.me/maddy.smith" to "maddy.smith",
            "https://m.me/zuck" to "zuck",
            "facebook.com/zuck" to "zuck",
            "m.me/Maddy.Smith" to "maddy.smith",
            "https://m.me/100012345678901" to "100012345678901",
            "http://www.m.me/maddy.smith/" to "maddy.smith",
            "https://www.messenger.com/t/100012345678901" to "100012345678901",
            "messenger.com/t/maddy.smith/" to "maddy.smith",
            "https://www.facebook.com/messages/t/100012345678901" to "100012345678901",
            "https://www.facebook.com/profile.php?id=100012345678901" to "100012345678901",
            "https://m.facebook.com/profile.php?id=100012345678901&ref=bookmarks" to "100012345678901",
            "facebook.com/profile.php?ref=share&id=100012345678901#posts" to "100012345678901",
            "https://www.facebook.com/people/Maddy-Smith/100012345678901/" to "100012345678901",
            "https://mobile.facebook.com/maddy.smith?ref=share" to "maddy.smith",
            "fb-messenger://user/100012345678901" to "100012345678901",
            "fb-messenger://user-thread/100012345678901" to "100012345678901",
        )) {
            withClue(input) { MessengerIds.normalize(input) shouldBe id }
        }
    }

    "chats, groups, pages and words are no person" {
        for (input in listOf(
            "", "   ", "m.me", "m.me/", "https://www.messenger.com/e2ee/t/7123456789012345",
            "https://www.facebook.com/groups/123456789012", "facebook.com/events/123456789",
            "https://www.facebook.com/watch/?v=123456789", "facebook.com/profile.php",
            "https://example.com/maddy.smith", "maddy smith", "hello", "1234",
            "fb-messenger://user/maddy", "https://www.facebook.com/share/abc123xyz/",
            "facebook.com/me", "m.me/ab", "https://m.me/12",
        )) {
            withClue(input) { MessengerIds.normalize(input).shouldBeNull() }
        }
    }

    "a user id opens the app's own link first, a username only m.me" {
        MessengerIds.links("100012345678901") shouldBe
            listOf("fb-messenger://user/100012345678901", "https://m.me/100012345678901")
        MessengerIds.links("maddy.smith") shouldBe listOf("https://m.me/maddy.smith")
    }
})
