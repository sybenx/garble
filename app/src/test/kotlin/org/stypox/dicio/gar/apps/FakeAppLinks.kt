package org.stypox.dicio.gar.apps

/**
 * The phone's side of the "on <app>" commands in memory: [entries] linked, [installed] packages,
 * [contacts] by name, [locked]. Records what was opened, launched, copied and hinted. It can't place a phone
 * call at all: the tests check the outputs' types for that (no `ConfirmCallOutput`).
 */
class FakeAppLinks(
    var entries: List<AppLinkEntry> = listOf(),
    var installed: Set<String> = setOf("com.facebook.orca"),
    var contacts: List<String> = listOf(),
    var opens: Boolean = true,
    var labels: List<String> = listOf(),
    var locked: Boolean = false,
    var launches: Boolean = true,
) : AppLinkAccess {
    val opened = mutableListOf<Pair<List<String>, String>>()
    val launched = mutableListOf<String>()
    val hinted = mutableListOf<AppLinkResult.Opened>()
    val copied = mutableListOf<String>()

    override suspend fun entries(): List<AppLinkEntry> = entries

    override fun installedPackage(app: LinkedApp): String? = app.packages.firstOrNull { it in installed }

    override fun open(uris: List<String>, pkg: String): Boolean {
        opened.add(Pair(uris, pkg))
        return opens
    }

    override fun launch(pkg: String): Boolean {
        launched.add(pkg)
        return launches
    }

    override fun contactName(spoken: String): String? =
        contacts.firstOrNull { it.lowercase().split(" ").contains(spoken.lowercase().split(" ").first()) }

    override fun copy(text: String): Boolean {
        copied.add(text)
        return true
    }

    override fun launcherLabels(): List<String> = labels

    override fun isLocked(): Boolean = locked

    override fun opened(hint: AppLinkResult.Opened) {
        hinted.add(hint)
    }
}

val MADDY = AppLinkEntry("messenger", "lookup-maddy", "Maddy Smith", "100012345678901")
