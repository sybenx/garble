package org.stypox.dicio.skills.app_link

import org.stypox.dicio.gar.apps.AppAction
import org.stypox.dicio.gar.apps.AppWords
import org.stypox.dicio.gar.apps.LinkedApp
import org.stypox.dicio.gar.apps.LinkedApps
import org.stypox.dicio.gar.call.normalizeAnswer

/**
 * "Call maddy on messenger": [action] for [who] in [app] (null for a video call that names no
 * app), with the [message] said after "saying" for [AppAction.MESSAGE].
 */
data class AppLinkRequest(
    val action: AppAction,
    val who: String,
    val app: LinkedApp?,
    val message: String? = null,
) {
    /**
     * The words after the verb as said ("mom i saw it on facebook"), for a text that turns out
     * to be an SMS to a contact whose message ends in an app's name; null when not kept.
     * Not part of equality.
     */
    var said: String? = null
}

/**
 * GAR (gar:apps). Reads "call maddy on messenger", "video call maddy", "text maddy on fb saying
 * I'm on my way" in English. Dicio's matcher takes a sentence with a word left out, so
 * [AppLinkSkill] only keeps what this reads: a verb, a name, and an app of [LinkedApps] after it
 * ([AppWords.split]), or a video call without an app. "Call mom on speaker" and "text mom" are
 * left to the telephone and the sms skills.
 */
object AppLinkWords {
    fun parse(input: String): AppLinkRequest? {
        val said = SAYING.find(input)
        val head = if (said == null) input else input.substring(0, said.range.first)
        val message = said?.let { input.substring(it.range.last + 1) }
            ?.trim { it.isWhitespace() || it in ",:;" }
            ?.takeIf { it.isNotEmpty() }

        var words = normalizeAnswer(head).split(" ").filter { it.isNotEmpty() }
        words = dropLeading(words)
        while (words.isNotEmpty() && words.last() in TRAILING) {
            words = words.dropLast(1)
        }
        val (action, length) = verb(words) ?: return null
        val rest = words.drop(length)
        if (rest.isEmpty()) {
            return null
        }
        val split = AppWords.split(rest.joinToString(" "))
        if (split?.app != null) {
            if (action == AppAction.MESSAGE && holdsMessage(split.contact)) {
                // "text mom I saw it on facebook": a text to Mom, left to the sms skill
                return null
            }
            return AppLinkRequest(
                action, split.contact, split.app,
                // "text maddy on messenger hi there": the words after the app are the message
                (message ?: split.restText).takeIf { action == AppAction.MESSAGE },
            ).also { it.said = rest.joinToString(" ") }
        }
        // a video call names no app ("video call maddy"), and no other app after a connector
        if (action == AppAction.VIDEO && message == null && rest.none { it in AppWords.CONNECTORS }) {
            return AppLinkRequest(action, rest.joinToString(" "), null)
        }
        return null
    }

    /**
     * Whether [contact], the words before "on <app>" of a text, says more than a name: "mom i
     * saw it" in "text mom I saw it on facebook" is Mom and a message. Names don't have "i",
     * "it" or "you" in them, nor more than [MAX_NAME_WORDS] words.
     */
    fun holdsMessage(contact: String): Boolean {
        val words = normalizeAnswer(contact).split(" ").filter { it.isNotEmpty() }
        return words.size > MAX_NAME_WORDS || words.any { it in MESSAGE_WORDS }
    }

    private const val MAX_NAME_WORDS = 4

    /** Words of a message, never of a name. */
    private val MESSAGE_WORDS = setOf(
        "i", "i'm", "im", "i've", "i'll", "i'd", "me", "my", "you", "you're", "your", "ya", "u",
        "we", "we're", "us", "our", "it", "it's", "its", "is", "was", "are", "am", "be", "been",
        "that", "this", "there", "here", "what", "when", "saw", "see", "seen", "posted", "just",
        "got", "have", "has", "had", "did", "do", "don't", "not", "to", "of", "at", "and", "but",
        "if", "can", "can't", "hi", "hey", "hello", "thanks", "lol",
    )

    /** The action of the verb [words] start with, and how many words it takes. */
    private fun verb(words: List<String>): Pair<AppAction, Int>? = VERBS
        .firstOrNull { (phrase, _) -> words.size >= phrase.size && words.subList(0, phrase.size) == phrase }
        ?.let { (phrase, action) -> Pair(action, phrase.size) }

    private fun dropLeading(words: List<String>): List<String> {
        var rest = words
        while (true) {
            val lead = LEADING.firstOrNull { rest.size > it.size && rest.subList(0, it.size) == it } ?: return rest
            rest = rest.drop(lead.size)
        }
    }

    private val SAYING = Regex("(?i)\\b(saying|that says)\\b")

    private fun phrase(text: String) = text.split(" ")

    /** Longest first, so "video call" isn't read as "call". */
    private val VERBS: List<Pair<List<String>, AppAction>> = listOf(
        "start a video call with" to AppAction.VIDEO, "start a video call to" to AppAction.VIDEO,
        "make a video call with" to AppAction.VIDEO, "make a video call to" to AppAction.VIDEO,
        "start a video chat with" to AppAction.VIDEO,
        "video call" to AppAction.VIDEO, "video chat" to AppAction.VIDEO, "videocall" to AppAction.VIDEO,
        "face time" to AppAction.VIDEO, "facetime" to AppAction.VIDEO,
        "voice call" to AppAction.CALL, "audio call" to AppAction.CALL,
        "call" to AppAction.CALL, "ring" to AppAction.CALL, "phone" to AppAction.CALL,
        "dial" to AppAction.CALL,
        "send a message to" to AppAction.MESSAGE, "send a text to" to AppAction.MESSAGE,
        "send an message to" to AppAction.MESSAGE, "send message to" to AppAction.MESSAGE,
        "open my chat with" to AppAction.MESSAGE, "open chat with" to AppAction.MESSAGE,
        "open my conversation with" to AppAction.MESSAGE, "open conversation with" to AppAction.MESSAGE,
        "open my messages with" to AppAction.MESSAGE, "open messages with" to AppAction.MESSAGE,
        "open the chat with" to AppAction.MESSAGE,
        "message" to AppAction.MESSAGE, "text" to AppAction.MESSAGE, "msg" to AppAction.MESSAGE,
        "dm" to AppAction.MESSAGE,
    ).map { (text, action) -> Pair(phrase(text), action) }.sortedByDescending { it.first.size }

    private val LEADING = listOf(
        "hey", "ok", "okay", "please", "can you", "could you", "would you", "will you",
        "i want to", "i wanna", "i'd like to", "go ahead and", "garble", "now",
    ).map(::phrase)

    private val TRAILING = setOf("please", "now")
}
