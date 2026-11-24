package org.stypox.dicio.gar.apps

import androidx.annotation.StringRes
import org.stypox.dicio.R
import org.stypox.dicio.gar.call.normalizeAnswer

/** What a command asks of a person in an app: "call", "video call", "message". */
enum class AppAction { CALL, VIDEO, MESSAGE }

/**
 * GAR (gar:apps). An app GAR opens at a person's chat, so the user makes the final tap ("call
 * Maddy on Messenger" opens the chat; the user taps the phone). One row of [LinkedApps.ALL].
 *
 * @param key stored in `GarAppLink.app`; never change it
 * @param name the app's name on cards and in the settings
 * @param aliases what people call it, lowercase as [normalizeAnswer] has them
 * @param packages the app's packages, the first installed one is opened
 * @param actions what GAR can open in it for a person
 * @param normalizeId a pasted link or id as GAR stores it, null for one that isn't
 * @param links the URIs that open a person's chat, from a stored id, tried in order (each an
 * ACTION_VIEW limited to the package)
 * @param hints the line after opening a chat, per action: what the user taps next
 * @param appHints the line after opening the app without a saved link, per action: find the
 * person, then what to tap
 * @param idHelp how to find the id, in the settings
 * @param idError what the settings say for a link [normalizeId] doesn't take
 */
class LinkedApp(
    val key: String,
    @StringRes val name: Int,
    val aliases: List<String>,
    val packages: List<String>,
    val actions: Set<AppAction>,
    val normalizeId: (String) -> String?,
    val links: (String) -> List<String>,
    val hints: Map<AppAction, Int>,
    val appHints: Map<AppAction, Int>,
    @StringRes val idHelp: Int,
    @StringRes val idError: Int,
)

/**
 * The apps GAR opens chats in. A later app (Discord, email drafts, in-app search) is a new row
 * here, with a new [AppAction] only for a new verb; the skill, the settings and the store take
 * every row.
 */
object LinkedApps {
    /**
     * Facebook Messenger. GAR can't ring a call: `fb-messenger-secure://rtccall` needs Facebook's
     * signature permission (`com.facebook.permission.prod.FB_APP_COMMUNICATION`) and
     * `fb-messenger-sametask://rtccall` is limited to apps signed with Facebook's key. So a call
     * and a video call open the chat, and the user taps the phone or the camera.
     */
    val MESSENGER = LinkedApp(
        key = "messenger",
        name = R.string.gar_apps_messenger,
        aliases = listOf(
            "messenger", "facebook messenger", "facebook", "fb", "f b", "face book",
            "face book messenger", "fb messenger",
        ),
        packages = listOf("com.facebook.orca"),
        actions = setOf(AppAction.CALL, AppAction.VIDEO, AppAction.MESSAGE),
        normalizeId = MessengerIds::normalize,
        links = MessengerIds::links,
        hints = mapOf(
            AppAction.CALL to R.string.gar_apps_opened_call,
            AppAction.VIDEO to R.string.gar_apps_opened_video,
            AppAction.MESSAGE to R.string.gar_apps_opened_message,
        ),
        // no search link in Messenger: its main screen, and the user finds the person
        appHints = mapOf(
            AppAction.CALL to R.string.gar_apps_launched_call,
            AppAction.VIDEO to R.string.gar_apps_launched_video,
            AppAction.MESSAGE to R.string.gar_apps_launched_message,
        ),
        idHelp = R.string.gar_apps_messenger_help,
        idError = R.string.gar_apps_messenger_error,
    )

    val ALL: List<LinkedApp> = listOf(MESSENGER)

    /** The app [said] names ("facebook messenger", "the messenger app"), or null. */
    fun byAlias(said: String): LinkedApp? {
        val phrase = aliasWords(said).joinToString(" ")
        if (phrase.isEmpty()) {
            return null
        }
        return ALL.firstOrNull { app -> phrase in app.aliases }
    }

    fun byKey(key: String): LinkedApp? = ALL.firstOrNull { it.key == key }

    /** The words of an app's name as said, without "the", "my" and a final "app". */
    fun aliasWords(said: String): List<String> {
        val words = normalizeAnswer(said).split(" ").filter { it.isNotEmpty() }
            .dropWhile { it == "the" || it == "my" }
        return if (words.size > 1 && words.last() in APP_WORDS) words.dropLast(1) else words
    }

    private val APP_WORDS = setOf("app", "application")
}
