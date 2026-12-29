package org.stypox.dicio.gar.screenshots

/** An app coming to the front, from Android's usage history. */
data class GarFrontEvent(val atMillis: Long, val packageName: String)

/** Finds which app a screenshot shows. */
object GarFrontApp {
    /** Drawn over the app in a screenshot, never the app itself. */
    private val OVERLAYS = setOf("com.android.systemui", "android")

    /**
     * The last app that came to the front at or before [takenMillis], or null when the history
     * doesn't reach back that far. An app stays in front until another one comes, however long.
     */
    fun at(events: List<GarFrontEvent>, takenMillis: Long): String? = events
        .filter { it.atMillis <= takenMillis && it.packageName !in OVERLAYS }
        .maxByOrNull { it.atMillis }
        ?.packageName
}
