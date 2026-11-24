package org.stypox.dicio.gar.apps

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe

/** Every path ends in an [AppLinkResult], none of which is a phone call. */
class AppLinkFlowTest : StringSpec({
    val messenger = LinkedApps.MESSENGER

    "a linked person's chat opens, with the app's own link first" {
        val phone = FakeAppLinks(entries = listOf(MADDY))
        AppLinkFlow.run(phone, AppAction.CALL, "maddy", messenger) shouldBe
            AppLinkResult.Opened(messenger, "Maddy Smith", AppAction.CALL, copied = false)
        phone.opened shouldContainExactly listOf(
            Pair(listOf("fb-messenger://user/100012345678901", "https://m.me/100012345678901"), "com.facebook.orca")
        )
        phone.hinted shouldContainExactly listOf(
            AppLinkResult.Opened(messenger, "Maddy Smith", AppAction.CALL, copied = false)
        )
        AppLinkFlow.run(phone, AppAction.VIDEO, "maddy smith", messenger) shouldBe
            AppLinkResult.Opened(messenger, "Maddy Smith", AppAction.VIDEO, copied = false)
    }

    "a person without an id: the app opens at its main screen, by the contact's name" {
        val phone = FakeAppLinks(contacts = listOf("Maddy Smith"))
        val opened = AppLinkResult.Opened(messenger, "Maddy Smith", AppAction.CALL, copied = false, inChat = false)
        AppLinkFlow.run(phone, AppAction.CALL, "maddy", messenger) shouldBe opened
        phone.launched shouldContainExactly listOf("com.facebook.orca")
        phone.hinted shouldContainExactly listOf(opened)
        phone.opened.shouldBeEmpty()
        // no such contact either: the spoken name, capitalized
        FakeAppLinks().let {
            AppLinkFlow.run(it, AppAction.CALL, "dexter", messenger) shouldBe
                AppLinkResult.Opened(messenger, "Dexter", AppAction.CALL, copied = false, inChat = false)
            AppLinkFlow.run(it, AppAction.VIDEO, "mary ann", messenger) shouldBe
                AppLinkResult.Opened(messenger, "Mary Ann", AppAction.VIDEO, copied = false, inChat = false)
            it.opened.shouldBeEmpty()
        }
    }

    "a message to a person without an id: the app opens, the text is copied" {
        val phone = FakeAppLinks()
        AppLinkFlow.run(phone, AppAction.MESSAGE, "dexter", messenger, "running late") shouldBe
            AppLinkResult.Opened(messenger, "Dexter", AppAction.MESSAGE, copied = true, inChat = false)
        phone.copied shouldContainExactly listOf("running late")
        AppLinkFlow.run(phone, AppAction.MESSAGE, "dexter", messenger) shouldBe
            AppLinkResult.Opened(messenger, "Dexter", AppAction.MESSAGE, copied = false, inChat = false)
        phone.copied shouldContainExactly listOf("running late")
    }

    "an app that doesn't open is said so, no phone call instead" {
        val phone = FakeAppLinks(launches = false)
        AppLinkFlow.run(phone, AppAction.CALL, "dexter", messenger) shouldBe AppLinkResult.LaunchFailed(messenger)
        phone.hinted.shouldBeEmpty()
    }

    "an app that isn't installed is said so" {
        val phone = FakeAppLinks(entries = listOf(MADDY), installed = setOf())
        AppLinkFlow.run(phone, AppAction.CALL, "maddy", messenger) shouldBe AppLinkResult.NotInstalled(messenger)
        AppLinkFlow.run(phone, AppAction.CALL, "dexter", messenger) shouldBe AppLinkResult.NotInstalled(messenger)
        phone.opened.shouldBeEmpty()
        phone.launched.shouldBeEmpty()
    }

    "an action the app can't do is said so" {
        val noCalls = LinkedApp(
            key = "chat", name = messenger.name, aliases = listOf("chat"), packages = messenger.packages,
            actions = setOf(AppAction.MESSAGE), normalizeId = { it }, links = { listOf("chat://$it") },
            hints = mapOf(AppAction.MESSAGE to messenger.hints.getValue(AppAction.MESSAGE)),
            appHints = mapOf(AppAction.MESSAGE to messenger.appHints.getValue(AppAction.MESSAGE)),
            idHelp = messenger.idHelp, idError = messenger.idError,
        )
        val phone = FakeAppLinks(entries = listOf(MADDY.copy(app = "chat")))
        AppLinkFlow.run(phone, AppAction.CALL, "maddy", noCalls) shouldBe
            AppLinkResult.Unsupported(noCalls, AppAction.CALL)
        phone.opened.shouldBeEmpty()
    }

    "several linked people by that name: GAR asks which" {
        val maddyLee = AppLinkEntry("messenger", "lookup-lee", "Maddy Lee", "maddy.lee")
        val phone = FakeAppLinks(entries = listOf(MADDY, maddyLee))
        val choose = AppLinkFlow.run(phone, AppAction.CALL, "maddy", messenger) as AppLinkResult.Choose
        choose.entries.toSet() shouldBe setOf(MADDY, maddyLee)
        phone.opened.shouldBeEmpty()
        AppLinkFlow.open(phone, maddyLee, AppAction.CALL, messenger, null) shouldBe
            AppLinkResult.Opened(messenger, "Maddy Lee", AppAction.CALL, copied = false)
        phone.opened.single().first shouldContainExactly listOf("https://m.me/maddy.lee")
    }

    "a message's text goes on the clipboard, since Messenger takes none" {
        val phone = FakeAppLinks(entries = listOf(MADDY))
        AppLinkFlow.run(phone, AppAction.MESSAGE, "maddy", messenger, "I'm on my way") shouldBe
            AppLinkResult.Opened(messenger, "Maddy Smith", AppAction.MESSAGE, copied = true)
        phone.copied shouldContainExactly listOf("I'm on my way")
        AppLinkFlow.run(phone, AppAction.MESSAGE, "maddy", messenger) shouldBe
            AppLinkResult.Opened(messenger, "Maddy Smith", AppAction.MESSAGE, copied = false)
    }

    "a chat the app doesn't open is said so, no phone call instead" {
        val phone = FakeAppLinks(entries = listOf(MADDY), opens = false)
        AppLinkFlow.run(phone, AppAction.CALL, "maddy", messenger) shouldBe
            AppLinkResult.OpenFailed(messenger, "Maddy Smith")
        phone.hinted.shouldBeEmpty()
    }

    "a video call without an app uses the person's only app, else the one app there is" {
        val phone = FakeAppLinks(entries = listOf(MADDY))
        AppLinkFlow.withoutApp(phone, AppAction.VIDEO, "maddy") shouldBe
            AppLinkResult.Opened(messenger, "Maddy Smith", AppAction.VIDEO, copied = false)
        // nobody linked: Messenger opens, not "say it again on Messenger"
        val unlinked = FakeAppLinks(contacts = listOf("Jo Jones"))
        AppLinkFlow.withoutApp(unlinked, AppAction.VIDEO, "jo") shouldBe
            AppLinkResult.Opened(messenger, "Jo Jones", AppAction.VIDEO, copied = false, inChat = false)
        unlinked.opened.shouldBeEmpty()
        AppLinkFlow.withoutApp(FakeAppLinks(installed = setOf()), AppAction.VIDEO, "jo") shouldBe
            AppLinkResult.NotInstalled(messenger)
    }

    "a name shared in one word is not the linked person" {
        val alex = AppLinkEntry("messenger", "lookup-alex", "Alex Herbert", "100011111111111")
        val phone = FakeAppLinks(entries = listOf(alex))
        AppLinkFlow.run(phone, AppAction.CALL, "sarah herbert", messenger) shouldBe
            AppLinkResult.Opened(messenger, "Sarah Herbert", AppAction.CALL, copied = false, inChat = false)
        AppLinkFlow.withoutApp(phone, AppAction.VIDEO, "sarah herbert") shouldBe
            AppLinkResult.Opened(messenger, "Sarah Herbert", AppAction.VIDEO, copied = false, inChat = false)
        phone.opened.shouldBeEmpty()
        AppLinkFlow.run(phone, AppAction.CALL, "alex", messenger) shouldBe
            AppLinkResult.Opened(messenger, "Alex Herbert", AppAction.CALL, copied = false)
    }

    "a text's words before the app may be a contact and a message" {
        val phone = FakeAppLinks(entries = listOf(MADDY), contacts = listOf("Mom"))
        AppLinkFlow.holdsMessage(phone, "mom bring snacks", messenger) shouldBe true
        AppLinkFlow.holdsMessage(phone, "mom", messenger) shouldBe false
        AppLinkFlow.holdsMessage(phone, "maddy smith", messenger) shouldBe false
        // nobody at all: still the app's answer (the app opens), never an SMS to a guess
        AppLinkFlow.holdsMessage(phone, "erin jo", messenger) shouldBe false
    }
})
