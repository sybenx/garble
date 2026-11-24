package org.stypox.dicio.gar.apps

import cc.aaro.gar.router.resolve.NameMatcher
import org.stypox.dicio.gar.call.normalizeAnswer
import org.stypox.dicio.gar.settings.GarAppLink
import org.stypox.dicio.gar.settings.GarSettings

/**
 * A person's id in an app: [app] a [LinkedApps] key, [lookupKey] the contact's `LOOKUP_KEY`
 * ("" for a name typed without a contact), [name] the contact's name as last seen, [id] as
 * [LinkedApp.normalizeId] made it.
 */
data class AppLinkEntry(val app: String, val lookupKey: String, val name: String, val id: String) {
    /** Who this is, whatever the name: the contact, or the name typed. */
    val person: String get() = lookupKey.ifEmpty { "name:" + normalizeAnswer(name) }
}

/**
 * GAR (gar:apps). The "Linked apps" in `GarSettings.app_links`: one id per person and app. A
 * person is a contact by its lookup key, so a renamed contact keeps its links ([renamed]); the
 * name is kept too, for when the key is gone or contacts can't be read. Plain JVM.
 */
object AppLinkStore {
    fun entries(settings: GarSettings): List<AppLinkEntry> = settings.appLinksList.map {
        AppLinkEntry(it.app, it.contactLookupKey, it.contactName, it.id)
    }

    /**
     * [settings] with [entry], in the place of [replacing] (an edit) and of the person's other id
     * in that app, else at the end.
     */
    fun put(settings: GarSettings, entry: AppLinkEntry, replacing: AppLinkEntry? = null): GarSettings {
        val old = entries(settings)
        val kept = old.map { existing ->
            if (existing == replacing || (existing.app == entry.app && existing.person == entry.person)) {
                null
            } else {
                existing
            }
        }
        val at = kept.indexOfFirst { it == null }
        val result = kept.toMutableList()
        if (at < 0) {
            result.add(entry)
        } else {
            result[at] = entry
        }
        return withEntries(settings, result.filterNotNull())
    }

    fun remove(settings: GarSettings, entry: AppLinkEntry): GarSettings =
        withEntries(settings, entries(settings).filter { it != entry })

    /**
     * [settings] with the names of the contacts in [names] (lookup key -> current name) brought
     * up to date. Keys not in [names] keep their stored name.
     */
    fun renamed(settings: GarSettings, names: Map<String, String>): GarSettings {
        val old = entries(settings)
        val new = old.map { entry ->
            val current = names[entry.lookupKey]?.takeIf { entry.lookupKey.isNotEmpty() && it.isNotBlank() }
            if (current != null && current != entry.name) entry.copy(name = current) else entry
        }
        return if (new == old) settings else withEntries(settings, new)
    }

    /**
     * The [entries] of [app] whose person [spoken] names: the exact names when some are, else
     * every name that has each spoken word as a whole word ([wholeName]), best first. One shared
     * word is not enough: "sarah herbert" is not "Alex Herbert".
     */
    fun matching(entries: List<AppLinkEntry>, spoken: String, app: LinkedApp): List<AppLinkEntry> {
        val ofApp = entries.filter { it.app == app.key }
        val said = normalizeAnswer(spoken)
        if (said.isEmpty()) {
            return listOf()
        }
        ofApp.filter { normalizeAnswer(it.name) == said }.takeIf { it.isNotEmpty() }?.let { return it }
        return ofApp.filter { wholeName(spoken, it.name) }
            .sortedByDescending { NameMatcher.similarity(spoken, it.name) }
    }

    /**
     * Whether every word of [spoken] is a word of [name] ([NameMatcher.sharesWord]: the same,
     * close, or its start): "maddy" and "maddy smith" for "Maddy Smith", not "sarah smith".
     */
    fun wholeName(spoken: String, name: String): Boolean {
        val words = normalizeAnswer(spoken).split(" ").filter { it.length > 1 && it !in NAME_FILLERS }
        return words.isNotEmpty() && words.all { NameMatcher.sharesWord(it, name) }
    }

    private val NAME_FILLERS = setOf("the", "my")

    private fun withEntries(settings: GarSettings, entries: List<AppLinkEntry>): GarSettings =
        settings.toBuilder()
            .clearAppLinks()
            .addAllAppLinks(entries.map {
                GarAppLink.newBuilder()
                    .setApp(it.app)
                    .setContactLookupKey(it.lookupKey)
                    .setContactName(it.name)
                    .setId(it.id)
                    .build()
            })
            .build()
}
