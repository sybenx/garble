package org.stypox.dicio.gar.apps

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe

class LinkedAppsTest : StringSpec({
    "facebook, fb and messenger are all Messenger" {
        for (said in listOf(
            "messenger", "Messenger", "facebook messenger", "facebook", "fb", "f b", "face book",
            "the messenger app", "my facebook", "messenger app",
        )) {
            withClue(said) { LinkedApps.byAlias(said) shouldBe LinkedApps.MESSENGER }
        }
        for (said in listOf("whatsapp", "speaker", "", "the app", "signal")) {
            withClue(said) { LinkedApps.byAlias(said).shouldBeNull() }
        }
        LinkedApps.byKey("messenger") shouldBe LinkedApps.MESSENGER
    }

    "one key and its own aliases per row, and a hint for every action" {
        val keys = LinkedApps.ALL.map { it.key }
        keys.toSet().size shouldBe keys.size
        val aliases = LinkedApps.ALL.flatMap { it.aliases }
        aliases.toSet().size shouldBe aliases.size
        for (app in LinkedApps.ALL) {
            withClue(app.key) {
                app.actions.filter { it !in app.hints }.shouldBeEmpty()
                app.packages.isNotEmpty() shouldBe true
            }
        }
    }

    "no link rings: never tel, never Messenger's locked call links" {
        for (app in LinkedApps.ALL) {
            for (id in listOf("100012345678901", "maddy.smith")) {
                for (link in app.links(id)) {
                    withClue(link) {
                        link.startsWith("tel:") shouldBe false
                        link.contains("rtccall") shouldBe false
                    }
                }
            }
        }
    }
})
