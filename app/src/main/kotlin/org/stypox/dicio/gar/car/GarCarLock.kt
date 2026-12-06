package org.stypox.dicio.gar.car

import android.app.KeyguardManager
import android.content.Context
import org.stypox.dicio.gar.perf.GarStartupCache
import org.stypox.dicio.gar.settings.GarSettings

/**
 * GAR. The car part of the lock rule ([GarCarRules.lockAllows]) for the places that check the
 * lock: while the phone is connected to a car the user marked, calls and directions run on a
 * locked phone, and messages too with "Messages while locked" on. Not connected to a marked car,
 * every check answers exactly as before.
 */
object GarCarLock {
    @Volatile
    private var settings: GarSettings? = null

    /** The settings changed; called by the evaluator's settings collector. */
    fun update(settings: GarSettings) {
        this.settings = settings
    }

    private fun current(): GarSettings? = settings ?: GarStartupCache.garSettings

    /** The addresses of the devices marked as the user's car. */
    val markedCars: Set<String>
        get() = current()?.carDevicesList?.mapTo(HashSet()) { it.address } ?: setOf()

    val messagesWhenLocked: Boolean
        get() = current()?.carMessagesWhenLocked ?: false

    /** Whether the phone is locked for [action]: locked, and the car rule doesn't allow it. */
    fun lockedFor(context: Context, action: LockedAction): Boolean =
        isDeviceLocked(context) && !carAllows(action)

    /**
     * Whether the car rule lets [action] run on a locked phone right now. Only asks Bluetooth
     * when a car is marked at all.
     */
    fun carAllows(action: LockedAction): Boolean {
        if (action == LockedAction.OTHER || markedCars.isEmpty()) return false
        return GarCarRules.lockAllows(
            action = action,
            locked = true,
            markedCarConnected = GarHandsFree.markedCarConnected(),
            messagesWhenLocked = messagesWhenLocked,
        )
    }

    private fun isDeviceLocked(context: Context): Boolean =
        context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true
}
