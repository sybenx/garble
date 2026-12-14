package org.stypox.dicio.skills.places

import android.content.Context
import android.content.pm.ShortcutManager
import android.util.Log
import org.stypox.dicio.R
import org.stypox.dicio.skills.work_clock.WorkClockShortcuts

/**
 * The "Take me to work" launcher shortcut (long-press Garble's icon, or drag it to the home
 * screen): directions to work from wherever the phone is, the same as saying it. It never turns
 * into "take me home": Aaron wants that rarely, and says it then.
 */
object WorkDirectionsShortcut {
    private const val ID = "work_directions"
    const val COMMAND = "take me to work"

    fun add(context: Context) {
        try {
            val manager = context.getSystemService(ShortcutManager::class.java) ?: return
            // adds it, or updates the one that is there
            manager.addDynamicShortcuts(listOf(WorkClockShortcuts.shortcut(
                context, ID, R.string.places_shortcut_work, R.drawable.ic_shortcut_to_work, COMMAND,
                rank = 2, longLabel = R.string.places_shortcut_work_long,
            )))
        } catch (e: Exception) {
            Log.w("WorkDirectionsShortcut", "could not add the shortcut", e)
        }
    }
}
