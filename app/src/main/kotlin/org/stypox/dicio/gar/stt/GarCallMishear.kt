package org.stypox.dicio.gar.stt

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.util.Log
import androidx.core.content.ContextCompat
import cc.aaro.gar.router.SpokenText
import org.stypox.dicio.gar.apps.AppWords
import org.stypox.dicio.gar.call.normalizeAnswer
import org.stypox.dicio.io.input.InputEvent

/**
 * GAR. Whisper's "call" before a name heard as another word: on Aaron's phone base.en wrote
 * "Carl Dexter." and "Kaur Dexter." for "call Dexter" (gar/DESIGN.md, "Call misheard"). Such a
 * transcript is no command, so it ended in "I did not understand". This puts "call" back when
 * the first word sounds like it and the rest names someone:
 *
 * - a contact, every word of it a word of one contact's name ("dexter", "dexter smith"), maybe
 *   with how to call after it ("dexter's cell", "dexter on speaker", "dexter now");
 * - or anyone on an app GAR opens ("maddy on messenger"), since that needs no contact; then only
 *   after a strong sound-alike ("carl", not "cool") and with nothing after the app.
 *
 * Never when the words, the first one included, are a contact's own name ("carl dexter" with a
 * contact Carl Dexter), and never for one word alone ("carl"). "call carl" is already right.
 * Plain JVM over the contact names, so tests can call it; the contacts are read only when the
 * first word is one of [MISHEARS].
 *
 * Only for a new spoken command to GAR ([forCommand], from `SkillEvaluator`): never in the
 * Whisper device, whose text also goes to other apps as dictation (SttService, the popup), and
 * never for an answer to a pending question ("What should it say?"), where "Cool, Mom." is the
 * message.
 */
object GarCallMishear {
    /**
     * What base.en writes for "call" before a name, in spoken form: "carl" and "kaur" on the
     * phone, "carl", "cole" and "cool" in the Mac eval (gar/stt/eval: "carl dad", "cole aaron
     * diaz", "cool priya"), the rest sound the same. Kept tight: "paul" was seen too but is a
     * name, and "cold" was never seen.
     */
    val MISHEARS: Set<String> = setOf(
        "carl", "karl", "kaur", "cal", "kall", "caul", "col", "cole", "kohl", "coal", "cool",
        "calls", "call's",
    )

    /**
     * The [MISHEARS] that are no common word, so that they can stand for "call" before a name
     * that is no contact ("carl dexter on messenger"). "cool", "cole", "coal" and the rest need a
     * contact after them.
     */
    private val STRONG_MISHEARS: Set<String> = setOf("carl", "karl", "kaur", "kall", "caul")

    /** What the voice log's turn says for a fix ("fix=call"). */
    const val FIX_CALL = "call"

    /**
     * [spoken] (GAR's spoken form) with its first word made "call", or null when it stays.
     * @param contacts the phone's contact names, as saved ("Dexter Smith"); read only when the
     * first word is one of [MISHEARS]
     */
    fun fix(spoken: String, contacts: () -> Collection<String>): String? {
        val words = normalizeAnswer(spoken).split(" ").filter { it.isNotEmpty() }
        if (words.size < 2 || words[0] !in MISHEARS) {
            return null
        }
        val rest = words.drop(1)
        val split = AppWords.split(rest.joinToString(" "))
        val names = contacts().map { name -> normalizeAnswer(name).split(" ").filter { it.isNotEmpty() } }
            .filter { it.isNotEmpty() }
        val who = if (split?.app != null) split.contact.split(" ") else withoutHow(rest)
        if (who.isEmpty() || who.size > MAX_NAME_WORDS) {
            return null
        }
        // "carl dexter" with a contact Carl Dexter: a name, not a mishear
        if (names.any { name -> name.containsAll(listOf(words[0]) + who.map(::withoutPossessive)) }) {
            return null
        }
        val contact = names.any { name -> name.containsAll(who.map(::withoutPossessive)) }
        val named = if (split?.app != null) {
            // "maddy on messenger" needs no contact, but then only a strong sound-alike, and
            // nothing after the app: "cool video on facebook" is no call
            split.restText == null && (contact || words[0] in STRONG_MISHEARS)
        } else {
            contact
        }
        return if (named) (listOf("call") + rest).joinToString(" ") else null
    }

    /** [heard] with its fix, and the fix's name for the voice log ([FIX_CALL]) or null. */
    fun apply(heard: SpokenText, contacts: () -> Collection<String>): Pair<SpokenText, String?> {
        val fixed = fix(heard.spoken, contacts) ?: return Pair(heard, null)
        // "Carl Dexter." -> "Call Dexter.": Whisper's own text with the first word swapped
        val written = FIRST_WORD.find(heard.written)
            ?.takeIf { normalizeAnswer(it.value) in MISHEARS }
            ?.let { word ->
                val call = if (word.value.first().isUpperCase()) "Call" else "call"
                heard.written.replaceRange(word.range, call)
            }
            ?: fixed
        return Pair(SpokenText(fixed, written), FIX_CALL)
    }

    /**
     * [event] with the fix on its best alternative (and Whisper's written text), and the fix's
     * name for the voice log; [event] itself and null when nothing changes. Only for spoken
     * input; the caller makes sure it is a new command and not an answer.
     */
    fun forCommand(
        event: InputEvent.Final,
        contacts: () -> Collection<String>,
    ): Pair<InputEvent.Final, String?> {
        val (best, score) = event.utterances.firstOrNull() ?: return Pair(event, null)
        if (!event.spoken) {
            return Pair(event, null)
        }
        val (fixed, fix) = apply(SpokenText(best, event.written ?: best), contacts)
        if (fix == null) {
            return Pair(event, null)
        }
        return Pair(
            event.copy(
                utterances = listOf(fixed.spoken to score) + event.utterances.drop(1),
                written = event.written?.let { fixed.written },
            ),
            fix,
        )
    }

    /** The words before how to call ("dexter's cell", "dexter on speaker", "dexter now"). */
    private fun withoutHow(words: List<String>): List<String> {
        val kept = words.toMutableList()
        while (kept.size > 1 && kept.last() in HOW) {
            kept.removeAt(kept.size - 1)
        }
        return kept
    }

    private fun withoutPossessive(word: String): String =
        if (word.endsWith("'s") && word.length > 2) word.dropLast(2) else word

    /** A full name has at most this many words (`ContactPromptNames.MAX_FULL_NAME_WORDS`). */
    private const val MAX_NAME_WORDS = 3

    /** Words after a name that say how or when to call, not who. */
    private val HOW = setOf(
        "on", "at", "her", "his", "their", "the", "cell", "mobile", "phone", "work", "home",
        "office", "speaker", "speakerphone", "number", "landline", "now", "right", "please",
    )

    private val FIRST_WORD = Regex("[\\p{L}']+")

    /** The phone's contact names; none without `READ_CONTACTS`. */
    fun contactNames(context: Context): List<String> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return listOf()
        }
        return try {
            context.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(ContactsContract.Contacts.DISPLAY_NAME),
                null, null, null,
            )?.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        cursor.getString(0)?.takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }
            } ?: listOf()
        } catch (e: RuntimeException) {
            Log.w("GarStt", "Can't read the contacts", e)
            listOf()
        }
    }
}
