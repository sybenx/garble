package org.stypox.dicio.gar.apps

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.stypox.dicio.gar.settings.GarSettings

class AppLinkStoreTest : StringSpec({
    val maddy = MADDY
    val jo = AppLinkEntry("messenger", "", "Jo", "jo.jones")

    "links are added, replaced per person and app, edited and removed" {
        var settings = GarSettings.getDefaultInstance()
        settings = AppLinkStore.put(settings, maddy)
        settings = AppLinkStore.put(settings, jo)
        AppLinkStore.entries(settings) shouldContainExactly listOf(maddy, jo)
        // Maddy again: her new id in place of the old one
        val newId = maddy.copy(id = "100099999999999")
        settings = AppLinkStore.put(settings, newId)
        AppLinkStore.entries(settings) shouldContainExactly listOf(newId, jo)
        // an edit that changes the person keeps the row's place
        val joan = AppLinkEntry("messenger", "lookup-joan", "Joan", "joan.b")
        settings = AppLinkStore.put(settings, joan, replacing = jo)
        AppLinkStore.entries(settings) shouldContainExactly listOf(newId, joan)
        settings = AppLinkStore.remove(settings, newId)
        AppLinkStore.entries(settings) shouldContainExactly listOf(joan)
    }

    "a renamed contact keeps its link, a gone one keeps its name" {
        var settings = AppLinkStore.put(AppLinkStore.put(GarSettings.getDefaultInstance(), maddy), jo)
        settings = AppLinkStore.renamed(settings, mapOf("lookup-maddy" to "Maddy Jones"))
        AppLinkStore.entries(settings).map { it.name } shouldContainExactly listOf("Maddy Jones", "Jo")
        AppLinkStore.renamed(settings, mapOf()) shouldBe settings
    }

    "a name matches its person by whole words, the exact name first" {
        val maddyLee = AppLinkEntry("messenger", "lookup-lee", "Maddy Lee", "maddy.lee")
        val entries = listOf(maddy, maddyLee, jo)
        AppLinkStore.matching(entries, "maddy", LinkedApps.MESSENGER) shouldContainExactly
            listOf(maddy, maddyLee).sortedByDescending { cc.aaro.gar.router.resolve.NameMatcher.similarity("maddy", it.name) }
        AppLinkStore.matching(entries, "maddy lee", LinkedApps.MESSENGER) shouldContainExactly listOf(maddyLee)
        AppLinkStore.matching(entries, "jo", LinkedApps.MESSENGER) shouldContainExactly listOf(jo)
        AppLinkStore.matching(entries, "erin", LinkedApps.MESSENGER).shouldBeEmpty()
        // one shared word is not enough: only the surname
        AppLinkStore.matching(entries, "sarah smith", LinkedApps.MESSENGER).shouldBeEmpty()
        AppLinkStore.matching(entries, "maddy smith", LinkedApps.MESSENGER) shouldContainExactly listOf(maddy)
    }
})
