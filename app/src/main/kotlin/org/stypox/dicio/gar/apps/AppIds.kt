package org.stypox.dicio.gar.apps

/**
 * GAR (gar:apps). A person's Messenger id as GAR stores it, from what the user pastes: a numeric
 * Facebook user id, or a username. Plain JVM, so tests can call it.
 */
object MessengerIds {
    /**
     * [input] as a stored id, or null when it names no person:
     * - digits ("100012345678901"), stored as they are;
     * - `m.me/<username or digits>`;
     * - `messenger.com/t/<x>` and `facebook.com/messages/t/<x>`;
     * - `facebook.com/profile.php?id=<digits>` and `facebook.com/people/<name>/<digits>`;
     * - `fb-messenger://user/<digits>` (and `user-thread`);
     * - `facebook.com/<username>`.
     *
     * With or without `http(s)://`, `www.`, `m.`, `mobile.` or `web.`, a query and a final `/`.
     * An end-to-end encrypted thread (`messenger.com/e2ee/t/...`) is a chat, not a person, and
     * groups, pages, events and the like are no person either.
     */
    fun normalize(input: String): String? {
        val text = input.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) {
            return null
        }
        if (DIGITS.matches(text)) {
            return text
        }
        APP_LINK.matchEntire(text)?.let { return it.groupValues[1].takeIf(DIGITS::matches) }

        val noScheme = text.replaceFirst(SCHEME, "")
        val noFragment = noScheme.substringBefore('#')
        val query = noFragment.substringAfter('?', "")
        val hostAndPath = noFragment.substringBefore('?').trimEnd('/')
        val rawHost = hostAndPath.substringBefore('/').lowercase().removePrefix("www.")
        // "m.me" is a host of its own, not facebook's "m." for phones
        val host = if (rawHost == "m.me") rawHost else rawHost.replaceFirst(HOST_PREFIX, "")
        val path = hostAndPath.substringAfter('/', "").split('/').filter { it.isNotEmpty() }

        return when (host) {
            "m.me" -> path.singleOrNull()?.let(::person)
            "messenger.com" ->
                if (path.size == 2 && path[0] == "t") person(path[1]) else null
            "facebook.com", "fb.com" -> facebook(path, query)
            else -> null
        }
    }

    /** The URIs that open the chat with [id], in order: the app's own link, then m.me. */
    fun links(id: String): List<String> = if (DIGITS.matches(id)) {
        listOf("fb-messenger://user/$id", "https://m.me/$id")
    } else {
        listOf("https://m.me/$id")
    }

    private fun facebook(path: List<String>, query: String): String? {
        if (path.size == 1 && path[0] == "profile.php") {
            return query.split('&').map { it.split('=', limit = 2) }
                .firstOrNull { it.size == 2 && it[0] == "id" }
                ?.get(1)?.takeIf(DIGITS::matches)
        }
        if (path.size == 3 && path[0] == "messages" && path[1] == "t") {
            return person(path[2])
        }
        if (path.size == 3 && path[0] == "people") {
            return path[2].takeIf(DIGITS::matches)
        }
        if (path.size == 1 && path[0].lowercase() !in NOT_PEOPLE) {
            return username(path[0])
        }
        return null
    }

    /** A user id or username from a link's path. */
    private fun person(part: String): String? =
        if (DIGITS.matches(part)) part else username(part)

    private fun username(part: String): String? =
        part.lowercase().takeIf { USERNAME.matches(it) && it.any(Char::isLetter) }

    private val DIGITS = Regex("\\d{5,20}")
    // new usernames take 5 or more, but early ones are shorter ("m.me/zuck")
    private val USERNAME = Regex("[a-z0-9.]{3,50}")
    private val SCHEME = Regex("^(?i)https?://")
    private val HOST_PREFIX = Regex("^(m|mobile|web)\\.")
    private val APP_LINK = Regex("(?i)fb-messenger://user(?:-thread)?/([^/?#]+)/?")

    /** Facebook pages that are no person ("facebook.com/groups"). */
    private val NOT_PEOPLE = setOf(
        "groups", "pages", "events", "watch", "share", "marketplace", "gaming", "messages",
        "profile.php", "home.php", "login", "login.php", "story.php", "photo.php", "photo",
        "photos", "permalink.php", "reel", "reels", "stories", "hashtag", "help", "settings",
        "notifications", "friends", "search", "people", "e2ee", "t", "me", "sharer", "sharer.php",
        "dialog", "plugins", "business", "ads", "policies", "privacy", "about", "places",
        "fundraisers", "live", "videos", "video.php", "bookmarks", "saved", "memories",
    )
}
