package org.stypox.dicio.gar.apps

import java.util.Locale

/** What the phone gives the "on <app>" commands: the links, the apps, the contacts. */
interface AppLinkAccess {
    /** The "Linked apps", names brought up to date where contacts can be read. */
    suspend fun entries(): List<AppLinkEntry>

    /** The first installed package of [app], or null. */
    fun installedPackage(app: LinkedApp): String?

    /** Opens the first of [uris] that [pkg] takes; false when none does. */
    fun open(uris: List<String>, pkg: String): Boolean

    /** Opens [pkg] at its main screen, as the launcher does; false when it can't. */
    fun launch(pkg: String): Boolean

    /** The contact [spoken] names, as the contacts have it, or null (none, or no access). */
    fun contactName(spoken: String): String?

    /** Puts [text] on the clipboard; false when it can't. */
    fun copy(text: String): Boolean

    /** The launcher labels of the installed apps ("WhatsApp"), for apps GAR has no row for. */
    fun launcherLabels(): List<String>

    /** Whether the phone is locked (with a PIN, pattern, ...): no names or clipboard then. */
    fun isLocked(): Boolean = false

    /**
     * Shows [hint] over the app just opened when GAR's own card can't be seen there (the sheet
     * went away to open it).
     */
    fun opened(hint: AppLinkResult.Opened) {}
}

/** What came of an "on <app>" command. None of them places a phone call. */
sealed interface AppLinkResult {
    /**
     * [app] is open: at the chat with [name] when [inChat] (a saved link), else at its main
     * screen, where the user finds [name]. [copied] when the message is on the clipboard.
     */
    data class Opened(
        val app: LinkedApp,
        val name: String,
        val action: AppAction,
        val copied: Boolean,
        val inChat: Boolean = true,
    ) : AppLinkResult

    /** [app] took none of the links to [name]'s chat. */
    data class OpenFailed(val app: LinkedApp, val name: String) : AppLinkResult

    /** [app] didn't open at all (no saved link, so its main screen). */
    data class LaunchFailed(val app: LinkedApp) : AppLinkResult

    data class NotInstalled(val app: LinkedApp) : AppLinkResult

    /** [app] can't do [action] for a person ("I can't video call on ..."). */
    data class Unsupported(val app: LinkedApp, val action: AppAction) : AppLinkResult

    /** An installed app GAR has no row for, by its [label]. */
    data class UnknownApp(val label: String) : AppLinkResult

    /** Several linked people [name] matches: GAR asks which one. */
    data class Choose(
        val app: LinkedApp,
        val action: AppAction,
        val entries: List<AppLinkEntry>,
        val message: String?,
    ) : AppLinkResult

    /** "Video call Maddy" with no app said and none linked for Maddy: GAR says how to ask. */
    data class NeedsApp(val action: AppAction, val name: String, val app: LinkedApp) : AppLinkResult
}

/**
 * GAR (gar:apps). "Call Maddy on Messenger": GAR opens Maddy's chat in the app when Maddy has a
 * saved link (Settings, Linked apps), else the app itself, where the user finds Maddy; the user
 * makes the final tap. Never a phone call: an app that can't and an app that isn't installed are
 * said so. Plain JVM over [AppLinkAccess], so tests can call it.
 */
object AppLinkFlow {
    suspend fun run(
        access: AppLinkAccess,
        action: AppAction,
        spoken: String,
        app: LinkedApp,
        message: String? = null,
    ): AppLinkResult {
        if (action !in app.actions) {
            return AppLinkResult.Unsupported(app, action)
        }
        val pkg = access.installedPackage(app) ?: return AppLinkResult.NotInstalled(app)
        val found = AppLinkStore.matching(access.entries(), spoken, app)
        return when (found.size) {
            0 -> launch(access, app, access.contactName(spoken) ?: displayName(spoken), action, message, pkg)
            1 -> open(access, found[0], action, app, message, pkg)
            else -> AppLinkResult.Choose(app, action, found, message)
        }
    }

    /** [action] without an app said ("video call maddy"): the only app [spoken] is linked in. */
    suspend fun withoutApp(
        access: AppLinkAccess,
        action: AppAction,
        spoken: String,
        message: String? = null,
    ): AppLinkResult {
        val entries = access.entries()
        val able = LinkedApps.ALL.filter { action in it.actions }
        val linked = able.filter { AppLinkStore.matching(entries, spoken, it).isNotEmpty() }
        if (linked.size == 1) {
            return run(access, action, spoken, linked[0], message)
        }
        if (linked.isEmpty() && able.size == 1) {
            // the one app there is: open it, the user finds the person there
            return run(access, action, spoken, able[0], message)
        }
        return AppLinkResult.NeedsApp(
            action, access.contactName(spoken) ?: displayName(spoken), linked.firstOrNull() ?: able.first(),
        )
    }

    /**
     * Whether [spoken], the words before "on <app>" of a text, is a person and a message rather
     * than a person: "mom i saw it" when Mom is a contact or linked and "mom i saw it" is no one.
     * Such a text is an SMS whose message ends in an app's name ("text mom I saw it on facebook").
     */
    suspend fun holdsMessage(access: AppLinkAccess, spoken: String, app: LinkedApp): Boolean {
        val words = spoken.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size < 2) {
            return false
        }
        val entries = access.entries()
        fun names(said: String): Boolean = AppLinkStore.matching(entries, said, app).isNotEmpty() ||
            access.contactName(said)?.let { AppLinkStore.wholeName(said, it) } == true
        if (names(spoken)) {
            return false
        }
        return (words.size - 1 downTo 1).any { names(words.take(it).joinToString(" ")) }
    }

    /** Opens [entry]'s chat; for a message with text, the text goes on the clipboard first. */
    fun open(
        access: AppLinkAccess,
        entry: AppLinkEntry,
        action: AppAction,
        app: LinkedApp,
        message: String?,
        pkg: String? = access.installedPackage(app),
    ): AppLinkResult {
        if (pkg == null) {
            return AppLinkResult.NotInstalled(app)
        }
        // Messenger takes no text in its links: the user pastes it
        val copied = action == AppAction.MESSAGE && !message.isNullOrBlank() && access.copy(message)
        if (!access.open(app.links(entry.id), pkg)) {
            return AppLinkResult.OpenFailed(app, entry.name)
        }
        return AppLinkResult.Opened(app, entry.name, action, copied).also { access.opened(it) }
    }

    /**
     * No saved link for [name]: opens [app] at its main screen (Messenger has no search link),
     * and the user finds [name] there. A message's text goes on the clipboard first.
     */
    private fun launch(
        access: AppLinkAccess,
        app: LinkedApp,
        name: String,
        action: AppAction,
        message: String?,
        pkg: String,
    ): AppLinkResult {
        val copied = action == AppAction.MESSAGE && !message.isNullOrBlank() && access.copy(message)
        if (!access.launch(pkg)) {
            return AppLinkResult.LaunchFailed(app)
        }
        return AppLinkResult.Opened(app, name, action, copied, inChat = false).also { access.opened(it) }
    }

    /** "mary ann" -> "Mary Ann", for a name no contact has. */
    fun displayName(spoken: String): String = spoken.trim().split(Regex("\\s+"))
        .joinToString(" ") { word -> word.replaceFirstChar { it.titlecase(Locale.ROOT) } }
}
