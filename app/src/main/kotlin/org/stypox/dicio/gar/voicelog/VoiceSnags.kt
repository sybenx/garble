package org.stypox.dicio.gar.voicelog

/**
 * Groups suspect turns that come one after another into one snag, so that a string of tries at the
 * same thing ("clock in", "clock in as drivers", "clockin", ...) is reviewed as one problem rather
 * than as unrelated turns. A suspect turn joins the open snag when it starts within [windowMillis]
 * of the last suspect turn's end; a good turn in between does not close it, since the user may
 * have tried something else meanwhile. Pure apart from its state, for tests.
 */
class VoiceSnags(private val windowMillis: Long = WINDOW_MILLIS) {
    private var id: String? = null
    private var count = 0
    private var lastEnd = Long.MIN_VALUE

    data class Place(val snag: String, val turn: Int)

    /** The snag of a suspect turn [turnId] that ran from [startMono] to [endMono]. */
    @Synchronized
    fun place(turnId: String, startMono: Long, endMono: Long): Place {
        val open = id
        if (open == null || startMono - lastEnd > windowMillis) {
            id = turnId
            count = 1
        } else {
            count += 1
        }
        lastEnd = maxOf(lastEnd, endMono)
        return Place(id!!, count)
    }

    @Synchronized
    fun reset() {
        id = null
        count = 0
        lastEnd = Long.MIN_VALUE
    }

    companion object {
        /** Three minutes: long enough for a few retries and a look at the screen. */
        const val WINDOW_MILLIS = 180_000L
    }
}
