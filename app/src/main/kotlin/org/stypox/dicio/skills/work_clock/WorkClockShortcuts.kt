package org.stypox.dicio.skills.work_clock

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.util.Log
import org.stypox.dicio.MainActivity
import org.stypox.dicio.R

/**
 * The work clock's launcher shortcuts (long-press Garble's icon, or drag one to the home screen).
 * One button follows the clock: "Clock in" while off it, "Clock out" while on it, under one id so a
 * button pinned to the home screen flips too. Tapping it opens Garble with the command already
 * running, so the timecard picture is there to check.
 */
object WorkClockShortcuts {
    private const val TAG = "WorkClockShortcuts"
    private const val ID_CLOCK = "work_clock"
    private const val ID_STATUS = "work_clock_status"

    /** Sets the shortcuts for [onClock] (null: as last known, or off the clock if never known). */
    fun update(context: Context, onClock: Boolean? = null) {
        val store = PaylocityStore(context)
        if (onClock != null) store.onClock = onClock
        val on = store.onClock
        try {
            val manager = context.getSystemService(ShortcutManager::class.java) ?: return
            val clock = shortcut(
                context, ID_CLOCK,
                if (on) R.string.work_clock_shortcut_out else R.string.work_clock_shortcut_in,
                if (on) R.drawable.ic_shortcut_clock_out else R.drawable.ic_shortcut_clock_in,
                if (on) "clock me out" else "clock me in",
                rank = 0,
            )
            val status = shortcut(
                context, ID_STATUS, R.string.work_clock_shortcut_status,
                R.drawable.ic_shortcut_clock_in, "am i clocked in", rank = 1,
            )
            // only these two: other shortcuts Garble has stay as they are (never setDynamicShortcuts)
            val mine = setOf(ID_CLOCK, ID_STATUS)
            if (manager.dynamicShortcuts.count { it.id in mine } < mine.size) {
                manager.addDynamicShortcuts(listOf(clock, status))
            }
            // the menu's copy and any copy pinned to the home screen take the new label and command
            manager.updateShortcuts(listOf(clock, status))
        } catch (e: Exception) {
            Log.w(TAG, "could not set the shortcuts", e)
        }
    }

    /** A shortcut that opens Garble with [command] already running, as if it was said. */
    internal fun shortcut(
        context: Context, id: String, label: Int, icon: Int, command: String, rank: Int,
        longLabel: Int = label,
    ): ShortcutInfo = ShortcutInfo.Builder(context, id)
        .setShortLabel(context.getString(label))
        .setLongLabel(context.getString(longLabel))
        .setIcon(Icon.createWithResource(context, icon))
        .setRank(rank)
        .setIntent(
            Intent(MainActivity.ACTION_RUN_COMMAND)
                .setComponent(ComponentName(context, MainActivity::class.java))
                .putExtra(MainActivity.EXTRA_COMMAND, command)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        )
        .build()
}
