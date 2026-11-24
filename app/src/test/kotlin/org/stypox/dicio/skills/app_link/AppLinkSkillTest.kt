package org.stypox.dicio.skills.app_link

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.dicio.skill.skill.InteractionPlan
import org.dicio.skill.skill.Skill
import org.dicio.skill.skill.SkillOutput
import org.stypox.dicio.R
import org.stypox.dicio.gar.FakeSkillContext
import org.stypox.dicio.gar.apps.AppAction
import org.stypox.dicio.gar.apps.AppLinkEntry
import org.stypox.dicio.gar.apps.AppLinkResult
import org.stypox.dicio.gar.apps.FakeAppLinks
import org.stypox.dicio.gar.apps.LinkedApps
import org.stypox.dicio.gar.apps.MADDY
import org.stypox.dicio.gar.call.GarFollowUpOutput
import org.stypox.dicio.gar.call.GarLockedOutput
import org.stypox.dicio.sentences.Sentences
import org.stypox.dicio.skills.sms.SmsFlow
import org.stypox.dicio.skills.telephone.ConfirmCallOutput
import org.stypox.dicio.skills.telephone.TelephoneInfo
import org.stypox.dicio.skills.telephone.TelephoneSkill

private val YES_NO = Sentences.UtilYesNo["en"]!!

private fun SkillOutput.nextSkills(): List<Skill<*>> =
    when (val plan = getInteractionPlan(FakeSkillContext())) {
        is InteractionPlan.StartSubInteraction -> plan.nextSkills
        is InteractionPlan.ReplaceSubInteraction -> plan.nextSkills
        else -> throw AssertionError("Unexpected plan $plan")
    }

private class Reached : RuntimeException()

/** The "on <app>" answers, and the telephone and sms skills' way to them: never a phone call. */
class AppLinkSkillTest : StringSpec({
    val messenger = LinkedApps.MESSENGER

    "the telephone skill opens Messenger for maddy on messenger, it doesn't call Maddy" {
        val phone = FakeAppLinks(entries = listOf(MADDY))
        val telephone = TelephoneSkill(TelephoneInfo, Sentences.Telephone["en"]!!, YES_NO) { phone }
        val output = telephone.generateOutput(FakeSkillContext(), Sentences.Telephone.Dial("maddy on messenger"))
        output.shouldBeInstanceOf<AppLinkOutput>().result shouldBe
            AppLinkResult.Opened(messenger, "Maddy Smith", AppAction.CALL, copied = false)

        // words after the app don't send it back to the contacts ("Should I call Maddy?")
        TelephoneSkill(TelephoneInfo, Sentences.Telephone["en"]!!, YES_NO) { phone }
            .generateOutput(FakeSkillContext(), Sentences.Telephone.Dial("maddy on messenger right now"))
            .shouldBeInstanceOf<AppLinkOutput>().result.shouldBeInstanceOf<AppLinkResult.Opened>()

        // nothing linked, not installed, unknown app: said so, never the call's yes/no
        val notInstalled = FakeAppLinks(entries = listOf(MADDY), installed = setOf())
        TelephoneSkill(TelephoneInfo, Sentences.Telephone["en"]!!, YES_NO) { notInstalled }
            .generateOutput(FakeSkillContext(), Sentences.Telephone.Dial("maddy on messenger"))
            .shouldBeInstanceOf<AppLinkOutput>().result shouldBe AppLinkResult.NotInstalled(messenger)

        // without an id: Messenger opens at its main screen, no call either
        val unlinked = FakeAppLinks(contacts = listOf("Maddy Smith"))
        TelephoneSkill(TelephoneInfo, Sentences.Telephone["en"]!!, YES_NO) { unlinked }
            .generateOutput(FakeSkillContext(), Sentences.Telephone.Dial("maddy on facebook"))
            .shouldBeInstanceOf<AppLinkOutput>().result shouldBe
            AppLinkResult.Opened(messenger, "Maddy Smith", AppAction.CALL, copied = false, inChat = false)
        unlinked.launched shouldBe listOf("com.facebook.orca")

        // nobody named Dexter anywhere: still Messenger, by the spoken name
        val nobody = FakeAppLinks()
        TelephoneSkill(TelephoneInfo, Sentences.Telephone["en"]!!, YES_NO) { nobody }
            .generateOutput(FakeSkillContext(), Sentences.Telephone.Dial("dexter on messenger"))
            .shouldBeInstanceOf<AppLinkOutput>().result shouldBe
            AppLinkResult.Opened(messenger, "Dexter", AppAction.CALL, copied = false, inChat = false)

        // an installed app GAR has no row for
        val whatsapp = FakeAppLinks(labels = listOf("WhatsApp"))
        TelephoneSkill(TelephoneInfo, Sentences.Telephone["en"]!!, YES_NO) { whatsapp }
            .generateOutput(FakeSkillContext(), Sentences.Telephone.Dial("mom on whatsapp"))
            .shouldBeInstanceOf<AppLinkOutput>().result shouldBe AppLinkResult.UnknownApp("WhatsApp")
    }

    "the sms skill opens the chat for text maddy on messenger, it sends nothing" {
        val phone = FakeAppLinks(entries = listOf(MADDY))
        val flow = SmsFlow(
            findRecipient = { _, _, _ -> throw AssertionError("no contact lookup") },
            senderFor = { throw AssertionError("no text sent") },
            isDeviceLocked = { false },
            appLinks = { phone },
        )
        flow.start(FakeSkillContext(), "maddy on messenger", "on my way")
            .shouldBeInstanceOf<AppLinkOutput>().result shouldBe
            AppLinkResult.Opened(messenger, "Maddy Smith", AppAction.MESSAGE, copied = true)
        phone.copied shouldBe listOf("on my way")

        // "text maddy on messenger hi there": the words after the app are the message
        flow.start(FakeSkillContext(), "maddy on messenger hi there", null)
            .shouldBeInstanceOf<AppLinkOutput>().result shouldBe
            AppLinkResult.Opened(messenger, "Maddy Smith", AppAction.MESSAGE, copied = true)
        phone.copied shouldBe listOf("on my way", "hi there")
    }

    "a text whose message ends in an app's name stays a text, with its message" {
        val phone = FakeAppLinks(entries = listOf(MADDY), contacts = listOf("Mom"))
        val asked = mutableListOf<String>()
        val flow = SmsFlow(
            findRecipient = { _, spoken, _ -> asked.add(spoken); throw Reached() },
            senderFor = { throw AssertionError("no text sent here") },
            isDeviceLocked = { false },
            appLinks = { phone },
        )
        for (who in listOf("mom i saw it on facebook", "mom bring snacks on facebook")) {
            shouldThrow<Reached> { flow.start(FakeSkillContext(), who, null) }
        }
        asked shouldBe listOf("mom i saw it on facebook", "mom bring snacks on facebook")
        phone.opened.shouldBeEmpty()

        // and app_link, should it win, hands it to the sms flow with the words as said
        val skill = AppLinkSkill(AppLinkInfo, Sentences.AppLink["en"]!!, { flow }) { phone }
        val request = AppLinkWords.parse("text mom bring snacks on facebook")!!
        shouldThrow<Reached> { skill.generateOutput(FakeSkillContext(), request) }
        asked.last() shouldBe "mom bring snacks on facebook"
        phone.opened.shouldBeEmpty()
    }

    "on a locked phone: no message on the clipboard, no names to choose from" {
        val maddyLee = AppLinkEntry("messenger", "lookup-lee", "Maddy Lee", "maddy.lee")
        val phone = FakeAppLinks(entries = listOf(MADDY, maddyLee), locked = true)
        val skill = AppLinkSkill(AppLinkInfo, Sentences.AppLink["en"]!!) { phone }
        skill.generateOutput(FakeSkillContext(), AppLinkRequest(AppAction.MESSAGE, "maddy smith", messenger, "hi"))
            .shouldBeInstanceOf<GarLockedOutput>()
        skill.generateOutput(FakeSkillContext(), AppLinkRequest(AppAction.CALL, "maddy", messenger))
            .shouldBeInstanceOf<GarLockedOutput>()
        phone.copied.shouldBeEmpty()
        phone.opened.shouldBeEmpty()
        // one person to call: the chat opens, the phone asks to unlock
        skill.generateOutput(FakeSkillContext(), AppLinkRequest(AppAction.CALL, "maddy smith", messenger))
            .shouldBeInstanceOf<AppLinkOutput>().result.shouldBeInstanceOf<AppLinkResult.Opened>()
    }

    "should I call Maddy takes on facebook, and yes stays a yes" {
        val confirm = ConfirmCallOutput("Maddy Smith", "+1 555 0100", YES_NO)
        val switch = confirm.nextSkills().filterIsInstance<AppSwitchSkill>().single()
        for (input in listOf(
            "on facebook", "no, on messenger", "use messenger instead", "call her on facebook",
            "messenger", "no call maddy on messenger please", "yes, on messenger", "yeah use facebook",
            "yes on facebook", "sure, go ahead on messenger",
        )) {
            AppSwitchSkill.appOf(input, "Maddy Smith") shouldBe messenger
        }
        for (input in listOf(
            "yes", "no", "yes please", "call her", "on speaker", "cancel", "no, not on facebook",
            "not facebook, the phone", "don't use messenger",
        )) {
            AppSwitchSkill.appOf(input, "Maddy Smith").shouldBeNull()
        }
        switch.score(FakeSkillContext().forInput("yes"), "yes").second.shouldBeNull()

        // a number spelled out has no person to look up in an app
        ConfirmCallOutput("5550100", "5550100", YES_NO).nextSkills()
            .filterIsInstance<AppSwitchSkill>().shouldBeEmpty()

        val phone = FakeAppLinks(entries = listOf(MADDY))
        AppSwitchSkill("Maddy Smith") { phone }
            .generateOutput(FakeSkillContext(), messenger)
            .shouldBeInstanceOf<GarFollowUpOutput>().output
            .shouldBeInstanceOf<AppLinkOutput>().result shouldBe
            AppLinkResult.Opened(messenger, "Maddy Smith", AppAction.CALL, copied = false)

        // not linked: Messenger opens at its main screen, still no call
        AppSwitchSkill("Jo Jones") { phone }
            .generateOutput(FakeSkillContext(), messenger)
            .shouldBeInstanceOf<GarFollowUpOutput>().output
            .shouldBeInstanceOf<AppLinkOutput>().result shouldBe
            AppLinkResult.Opened(messenger, "Jo Jones", AppAction.CALL, copied = false, inChat = false)
    }

    "which one among several linked people: by name or position" {
        val maddyLee = AppLinkEntry("messenger", "lookup-lee", "Maddy Lee", "maddy.lee")
        val phone = FakeAppLinks(entries = listOf(MADDY, maddyLee))
        val skill = AppLinkSkill(AppLinkInfo, Sentences.AppLink["en"]!!) { phone }
        val choose = skill.generateOutput(
            FakeSkillContext(), AppLinkRequest(AppAction.CALL, "maddy", messenger)
        ).shouldBeInstanceOf<AppLinkChooseOutput>()
        val chooser = choose.nextSkills().single().shouldBeInstanceOf<AppLinkChooserSkill>()
        AppLinkChooserSkill.pick("maddy lee", choose.choice.entries) shouldBe maddyLee
        AppLinkChooserSkill.pick("the second one", choose.choice.entries) shouldBe choose.choice.entries[1]
        AppLinkChooserSkill.pick("cancel", choose.choice.entries).shouldBeNull()
        chooser.generateOutput(FakeSkillContext(), maddyLee)
            .shouldBeInstanceOf<GarFollowUpOutput>().output
            .shouldBeInstanceOf<AppLinkOutput>().result shouldBe
            AppLinkResult.Opened(messenger, "Maddy Lee", AppAction.CALL, copied = false)
    }

    "every answer has its line" {
        AppLinkTexts.of(AppLinkResult.Opened(messenger, "Maddy", AppAction.CALL, false)).id shouldBe
            R.string.gar_apps_opened_call
        AppLinkTexts.of(AppLinkResult.Opened(messenger, "Maddy", AppAction.VIDEO, false)).id shouldBe
            R.string.gar_apps_opened_video
        AppLinkTexts.of(AppLinkResult.Opened(messenger, "Maddy", AppAction.MESSAGE, true)).id shouldBe
            R.string.gar_apps_opened_copied
        AppLinkTexts.of(AppLinkResult.Opened(messenger, "Dexter", AppAction.CALL, false, inChat = false)) shouldBe
            AppText(R.string.gar_apps_launched_call, listOf("Dexter", ResArg(R.string.gar_apps_messenger)))
        AppLinkTexts.of(AppLinkResult.Opened(messenger, "Dexter", AppAction.VIDEO, false, inChat = false)).id shouldBe
            R.string.gar_apps_launched_video
        AppLinkTexts.of(AppLinkResult.Opened(messenger, "Dexter", AppAction.MESSAGE, false, inChat = false)).id shouldBe
            R.string.gar_apps_launched_message
        AppLinkTexts.of(AppLinkResult.Opened(messenger, "Dexter", AppAction.MESSAGE, true, inChat = false)).id shouldBe
            R.string.gar_apps_launched_copied
        AppLinkTexts.of(AppLinkResult.LaunchFailed(messenger)).id shouldBe R.string.gar_apps_launch_failed
        AppLinkTexts.of(AppLinkResult.Unsupported(messenger, AppAction.VIDEO)).args shouldContain
            ResArg(R.string.gar_apps_action_video)
    }
})
