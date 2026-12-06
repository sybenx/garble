package org.stypox.dicio.gar.car

/**
 * GAR, gar/DESIGN.md "Driving and Bluetooth hands-free". The decisions of the car features as
 * plain functions of facts, so they are tested without a phone or a truck: which hands-free
 * device a session talks through, whether Garble is in driving mode, what may run on a locked
 * phone in the car, and how the steering-wheel button comes in. The Android side
 * ([GarHandsFree], [GarCarLock], [GarVoiceCommandActivity]) only gathers the facts and acts.
 */

/** What a Bluetooth device says it is (its class of device). */
enum class HandsFreeKind {
    /** Car audio or a hands-free kit. */
    CAR,

    /** Earbuds, headphones, a headset. */
    HEADSET,

    /** Anything else that speaks the hands-free profile (a speaker with a mic, unknown). */
    OTHER,
}

/** A device connected over the hands-free profile right now. */
data class HandsFreeDevice(
    val address: String,
    val kind: HandsFreeKind,
    /** The user marked it as their car in settings. */
    val markedCar: Boolean,
)

/** Everything [GarCarRules.chooseLink] looks at, read when a session starts. */
data class LinkFacts(
    /** Devices connected over the hands-free profile. Empty without the Bluetooth permission. */
    val devices: List<HandsFreeDevice>,
    /** The hands-free device Android routes calls to, if it says. */
    val activeAddress: String?,
    /** A phone call, a ringing phone or another app's voice or video call. */
    val inCall: Boolean,
    /** A skill asked for the phone's own mic and speaker for a moment (the song skill). */
    val standDown: Boolean,
)

/** Where a session listens and speaks. */
sealed interface LinkChoice {
    /** Over the call-style link of the hands-free device at [address]. */
    data class Link(val address: String) : LinkChoice

    /** The phone's own mic, and speech wherever media plays, exactly as without Bluetooth. */
    data class Phone(val reason: String) : LinkChoice
}

/** What may still run on a locked phone ([GarCarRules.lockAllows]). */
enum class LockedAction {
    /** Phone calls: calling a contact, calling back. */
    CALL,

    /** Directions to a place or a contact. */
    NAVIGATE,

    /** Reading messages aloud and replying to them by voice. */
    MESSAGES,

    /** Everything else that waits for an unlock today: apps, email, the calendar, ... */
    OTHER,
}

/** How a press of the car's voice button (Android's `VOICE_COMMAND`) is answered. */
enum class ButtonRoute {
    /** Nothing shown: listen and answer out loud, screen off and lock screen untouched. */
    HEADLESS,

    /** The assistant sheet over whatever app is open (the phone is unlocked and awake). */
    SHEET,

    /** Garble's full screen, as before. */
    FULL_APP,

    /** Garble's full screen over the lock screen, turning the screen on (as the wake word). */
    FULL_APP_WAKE,
}

object GarCarRules {
    /**
     * The hands-free device a session uses, or why it uses the phone. A call always wins: Garble
     * never opens the link during one. With several devices, the one Android routes calls to,
     * then a marked car, then any car, then the first.
     */
    fun chooseLink(facts: LinkFacts): LinkChoice {
        if (facts.standDown) return LinkChoice.Phone("stand_down")
        if (facts.devices.isEmpty()) return LinkChoice.Phone("no_device")
        if (facts.inCall) return LinkChoice.Phone("call")
        val device = facts.devices.firstOrNull { it.address == facts.activeAddress }
            ?: facts.devices.firstOrNull { it.markedCar }
            ?: facts.devices.firstOrNull { it.kind == HandsFreeKind.CAR }
            ?: facts.devices.first()
        return LinkChoice.Link(device.address)
    }

    /**
     * Driving mode: on while a car is connected, one the user marked or one that says it is car
     * audio. Earbuds and headsets use the link but don't turn driving mode on.
     */
    fun driving(devices: List<HandsFreeDevice>): Boolean =
        devices.any { it.markedCar || it.kind == HandsFreeKind.CAR }

    /** Whether a car the user marked is connected: the lock rule of [lockAllows] needs one. */
    fun markedCarConnected(devices: List<HandsFreeDevice>): Boolean = devices.any { it.markedCar }

    /**
     * Whether [action] may run now. Unlocked, everything may. Locked, only while connected to a
     * car the user marked: calls and directions, and messages when [messagesWhenLocked] is on.
     * Everything else waits for the unlock, as it does without a car.
     */
    fun lockAllows(
        action: LockedAction,
        locked: Boolean,
        markedCarConnected: Boolean,
        messagesWhenLocked: Boolean,
    ): Boolean = when {
        !locked -> true
        !markedCarConnected -> false
        else -> when (action) {
            LockedAction.CALL, LockedAction.NAVIGATE -> true
            LockedAction.MESSAGES -> messagesWhenLocked
            LockedAction.OTHER -> false
        }
    }

    /** The [LockedAction] of one of the model's tools (tools.yml), by name. */
    fun actionOfTool(tool: String): LockedAction = when (tool) {
        "call_contact" -> LockedAction.CALL
        "navigate" -> LockedAction.NAVIGATE
        "read_notifications", "sms_send" -> LockedAction.MESSAGES
        else -> LockedAction.OTHER
    }

    /**
     * How the voice button comes in. Over Garble's own screen the screen takes it. On a locked
     * or dark phone nothing is shown when Garble is the assistant (it may use the mic in the
     * background then); otherwise the full screen turns the screen on, as the wake word does,
     * because Android lets only a visible app use the mic. On an unlocked, awake phone the
     * sheet shows over the open app (navigation stays visible behind it).
     */
    fun buttonRoute(
        garOnScreen: Boolean,
        locked: Boolean,
        screenOn: Boolean,
        activeAssistant: Boolean,
        sheetReady: Boolean,
        fullAppWanted: Boolean,
    ): ButtonRoute = when {
        garOnScreen -> ButtonRoute.FULL_APP
        locked || !screenOn -> if (activeAssistant) ButtonRoute.HEADLESS else ButtonRoute.FULL_APP_WAKE
        sheetReady && !fullAppWanted -> ButtonRoute.SHEET
        else -> ButtonRoute.FULL_APP
    }

    /**
     * What a device is, from its Bluetooth class of device (`BluetoothClass.getDeviceClass`):
     * car audio and hands-free kits are cars; wearable headsets, headphones and portable audio
     * are headsets.
     */
    fun kindOfClass(deviceClass: Int?): HandsFreeKind = when (deviceClass) {
        CLASS_CAR_AUDIO, CLASS_HANDSFREE -> HandsFreeKind.CAR
        CLASS_WEARABLE_HEADSET, CLASS_HEADPHONES, CLASS_PORTABLE_AUDIO -> HandsFreeKind.HEADSET
        else -> HandsFreeKind.OTHER
    }

    // BluetoothClass.Device values, written out so these rules stay plain Kotlin
    const val CLASS_WEARABLE_HEADSET = 0x0404
    const val CLASS_HANDSFREE = 0x0408
    const val CLASS_PORTABLE_AUDIO = 0x0414
    const val CLASS_HEADPHONES = 0x0418
    const val CLASS_CAR_AUDIO = 0x0420

    /**
     * A question that must name its choices when nobody looks at the card: [question] as it is
     * when it already names one of them, else with all of them ([askChoices]).
     */
    fun sayChoices(question: String, choices: List<String>, separator: String, or: String): String {
        val lower = question.lowercase()
        if (choices.any { it.isNotBlank() && lower.contains(it.trim().lowercase()) }) return question
        return askChoices(question, choices, separator, or)
    }

    /**
     * What is said for an answer: in driving mode the output's driving text when it has one
     * (what its card would show, or a shorter confirmation), else its usual speech.
     */
    fun answerSpeech(driving: Boolean, normal: String, drivingText: String?): String =
        if (driving && !drivingText.isNullOrBlank()) drivingText else normal

    /**
     * Whether an error is said out loud: in driving mode, for anything but a typed request (a
     * failed capture has no request at all, and is said).
     */
    fun speaksError(driving: Boolean, typed: Boolean): Boolean = driving && !typed

    /**
     * The words for a spoken error: [message] when it is one of the plain sentences written for
     * people ([plainMessages], e.g. "Another app is using the microphone."), else [generic].
     */
    fun errorSpeech(message: String?, plainMessages: Set<String>, generic: String): String =
        message?.takeIf { it in plainMessages } ?: generic

    /**
     * A question with its choices said out loud: "Which one? Mom, Dad or Sam?" Choices said
     * twice (a contact with two numbers) are said once.
     */
    fun askChoices(question: String, choices: List<String>, separator: String, or: String): String {
        val distinct = choices.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (distinct.isEmpty()) return question
        val list = if (distinct.size == 1) {
            distinct[0]
        } else {
            distinct.dropLast(1).joinToString(separator) + or + distinct.last()
        }
        return "$question $list?"
    }
}
