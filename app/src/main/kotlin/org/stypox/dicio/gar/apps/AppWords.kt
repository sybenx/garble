package org.stypox.dicio.gar.apps

import org.stypox.dicio.gar.call.normalizeAnswer

/**
 * A spoken name split from the app said after it: "maddy on messenger" is Maddy on Messenger.
 * [app] is a row of [LinkedApps], or null with [unknownApp] the label of an installed app GAR
 * has no row for ("maddy on whatsapp" -> "WhatsApp"). [rest] is what was said after the app
 * ("maddy on messenger hi there" -> "hi there"), "" for nothing.
 */
data class AppSplit(
    val contact: String,
    val app: LinkedApp?,
    val unknownApp: String? = null,
    val rest: String = "",
) {
    /** [rest] without words that only hurry ("right now", "please"), null when nothing is left. */
    val restText: String? get() = rest.takeUnless { AppWords.onlyFiller(it) }
}

/**
 * GAR (gar:apps). Where a contact's name ends and an app begins ("call maddy on messenger"): the
 * words after the first of on, with, using, via, through or in that start with the name of a
 * [LinkedApps] row (up to three words, "the" and a final "app" aside), or (exactly, not by sound)
 * an installed app's label. Words after the app are kept as [AppSplit.rest] ("call maddy on
 * messenger right now", "text maddy on messenger hi there"). Words that say how to call ("on
 * speaker", "on her cell") are no app. Plain JVM, so tests can call it.
 */
object AppWords {
    /**
     * [who] split from its app, or null when it says none ("mom", "mom on speaker").
     * @param labels the launcher labels of the installed apps, for apps GAR has no row for; one
     * of them only counts with nothing but filler after it ("mom on whatsapp now")
     */
    fun split(who: String, labels: Collection<String> = listOf()): AppSplit? {
        val words = who.trim().split(WHITESPACE).filter { it.isNotEmpty() }
        val normalized = words.map(::normalizeAnswer)
        // the first connector, so a message after the app may say "on" again
        for (i in words.indices) {
            if (i == 0 || i == words.size - 1 || normalized[i] !in CONNECTORS) {
                continue
            }
            val contact = words.take(i).joinToString(" ").trim { it in PUNCTUATION || it.isWhitespace() }
            if (normalizeAnswer(contact).isEmpty()) {
                continue
            }
            val tail = words.drop(i + 1)
            appAt(tail, labels)?.let { (app, label, used) ->
                val rest = tail.drop(used).joinToString(" ").trim { it in PUNCTUATION || it.isWhitespace() }
                if (app == null && !onlyFiller(rest)) {
                    return@let
                }
                return AppSplit(contact, app, label, rest)
            }
        }
        return null
    }

    /**
     * The app [tail] starts with (a row, or else a label) and how many words it takes, longest
     * first: "facebook messenger hi" is Messenger, not Facebook and "messenger hi".
     */
    private fun appAt(tail: List<String>, labels: Collection<String>): Triple<LinkedApp?, String?, Int>? {
        val normalized = tail.map(::normalizeAnswer)
        var skip = 0
        while (skip < normalized.size && normalized[skip] in LEADING) {
            skip++
        }
        for (n in minOf(MAX_APP_WORDS + 1, normalized.size - skip) downTo 1) {
            val said = normalized.subList(skip, skip + n).filter { it.isNotEmpty() }
            val appWords = if (said.size > 1 && said.last() in APP_WORDS) said.dropLast(1) else said
            if (appWords.isEmpty() || appWords.size > MAX_APP_WORDS) {
                continue
            }
            val phrase = appWords.joinToString(" ")
            if (phrase in NOT_APPS || normalized.subList(skip, normalized.size).joinToString(" ") in NOT_APPS) {
                continue
            }
            LinkedApps.byAlias(phrase)?.let { return Triple(it, null, skip + n) }
            labels.firstOrNull { normalizeAnswer(it) == phrase }?.let { return Triple(null, it, skip + n) }
        }
        return null
    }

    /** Whether [text] only hurries ("right now", "real quick", "please") or is empty. */
    fun onlyFiller(text: String): Boolean =
        normalizeAnswer(text).split(" ").filter { it.isNotEmpty() }.all { it in FILLER }

    /** Words that join a name and an app: "maddy on messenger", "maddy using fb". */
    val CONNECTORS = setOf("on", "with", "using", "via", "through", "in")

    private const val MAX_APP_WORDS = 3
    private val LEADING = setOf("the", "my")
    private val APP_WORDS = setOf("app", "application")
    private val FILLER = setOf(
        "right", "now", "please", "real", "quick", "quickly", "asap", "today", "for", "me",
        "thanks", "thank", "you", "again", "instead",
    )
    private val WHITESPACE = Regex("\\s+")
    private const val PUNCTUATION = ",.;:!?"

    /**
     * Words after "on" that say how to call, not where ("call mom on speaker", "on her cell");
     * like the media skill's list of words that are no player.
     */
    private val NOT_APPS = setOf(
        "speaker", "speakerphone", "speaker phone", "loudspeaker", "loud speaker", "the speaker",
        "cell", "mobile", "her cell", "his cell", "their cell", "her mobile", "his mobile",
        "cell phone", "her cell phone", "his cell phone", "work", "her work", "his work",
        "work phone", "home", "home phone", "the phone", "phone", "my phone", "this phone",
        "wifi", "wi fi", "bluetooth", "the car", "car", "headphones", "headset", "video",
        "landline", "the landline", "her phone", "his phone", "their phone", "office",
        "the office", "her office", "his office", "private", "private number", "hold",
    )
}
