package org.stypox.dicio.gar.car

/** Who needs the hands-free link open right now. */
enum class LinkHolder {
    /** The car's voice button was pressed: the car waits for Garble to accept within 5 s. */
    BUTTON,

    /** The mic is recording. */
    CAPTURE,

    /** Speech recognition is busy: listening, transcribing, loading. */
    STT,

    /** A request is being answered (matching, the model, the skill). */
    TURN,

    /** Garble is speaking or has speech queued. */
    SPEECH,

    /** A start or end sound is playing. */
    EARCON,
}

enum class LinkState {
    /** No link; music and radio play as usual. */
    CLOSED,

    /** Asked for; the session waits up to [GarLinkPlan.waitMillis] for it. */
    OPENING,

    /** The car's mic and speakers are Garble's. */
    UP,

    /** It didn't come up in time, or there is nothing to open: the phone's mic for now. */
    FAILED,
}

sealed interface LinkStep {
    /** Open the link (or find out there is nothing to open, then [GarLinkPlan.refused]). */
    data object Open : LinkStep

    /** Close it at [atMillis] unless someone holds it again before. */
    data class ScheduleClose(val atMillis: Long) : LinkStep

    data object CancelClose : LinkStep

    /** Close it now and give the audio back. */
    data object Close : LinkStep

    /** The link went away mid-session: stop listening and speaking. */
    data object StopSession : LinkStep
}

/**
 * GAR. When the hands-free link opens and closes, as a plain state machine over [LinkHolder]s
 * and a clock (gar/DESIGN.md, "Driving and Bluetooth hands-free"). It opens when the first holder
 * comes and closes [lingerMillis] after the last one left, so the short gaps of one session
 * (between the question and listening again, between the capture and the answer) don't bring the
 * music back for a second. Not thread safe: [GarHandsFree] calls it under its lock.
 */
class GarLinkPlan(
    val lingerMillis: Long = LINGER_MILLIS,
    val waitMillis: Long = WAIT_MILLIS,
) {
    var state = LinkState.CLOSED
        private set
    private val holders = mutableSetOf<LinkHolder>()
    private var openedAt = 0L
    private var closeAt: Long? = null

    val held: Boolean get() = holders.isNotEmpty()

    fun hold(holder: LinkHolder, now: Long): List<LinkStep> {
        holders += holder
        if (state == LinkState.CLOSED) {
            state = LinkState.OPENING
            openedAt = now
            closeAt = null
            return listOf(LinkStep.Open)
        }
        if (closeAt != null) {
            closeAt = null
            return listOf(LinkStep.CancelClose)
        }
        return listOf()
    }

    fun drop(holder: LinkHolder, now: Long): List<LinkStep> {
        if (!holders.remove(holder) || holders.isNotEmpty() || state == LinkState.CLOSED) {
            return listOf()
        }
        val at = now + lingerMillis
        closeAt = at
        return listOf(LinkStep.ScheduleClose(at))
    }

    /** The scheduled close is due: closes if nobody held the link again meanwhile. */
    fun closeDue(now: Long): List<LinkStep> {
        val at = closeAt ?: return listOf()
        if (holders.isNotEmpty() || now < at) return listOf()
        closeAt = null
        state = LinkState.CLOSED
        return listOf(LinkStep.Close)
    }

    /** The car's audio connected: from now on the session listens and speaks there. */
    fun linkUp() {
        if (state == LinkState.OPENING || state == LinkState.FAILED) {
            state = LinkState.UP
        }
    }

    /** There was nothing to open (no device, a call, no permission) or opening failed. */
    fun refused() {
        if (state == LinkState.OPENING) state = LinkState.FAILED
    }

    /** The wait is over: if the link isn't up yet, the session goes on with the phone's mic. */
    fun waitExpired(now: Long) {
        if (state == LinkState.OPENING && now >= openedAt + waitMillis) {
            state = LinkState.FAILED
        }
    }

    /** How long a capture starting [now] should still wait for the link, 0 for not at all. */
    fun waitLeft(now: Long): Long =
        if (state == LinkState.OPENING) (openedAt + waitMillis - now).coerceAtLeast(0) else 0

    /**
     * The car's audio went away (Bluetooth dropped, the car turned off) or a phone call came in.
     * Mid-session, the session stops: half a question on the phone's speaker helps nobody.
     */
    fun linkLost(): List<LinkStep> {
        if (state == LinkState.CLOSED) return listOf()
        val wasUp = state == LinkState.UP
        val midSession = holders.isNotEmpty()
        if (!wasUp && state == LinkState.OPENING) {
            // it never came up: carry on with the phone's mic
            state = LinkState.FAILED
            return listOf()
        }
        state = LinkState.CLOSED
        holders.clear()
        closeAt = null
        return if (wasUp && midSession) {
            listOf(LinkStep.Close, LinkStep.StopSession)
        } else {
            listOf(LinkStep.Close)
        }
    }

    /** A call started: give the audio to it at once, whatever the session was doing. */
    fun callStarted(): List<LinkStep> {
        if (state == LinkState.CLOSED) return listOf()
        val midSession = holders.isNotEmpty()
        state = LinkState.CLOSED
        holders.clear()
        closeAt = null
        return if (midSession) listOf(LinkStep.Close, LinkStep.StopSession) else listOf(LinkStep.Close)
    }

    companion object {
        /** Music comes back this long after Garble's last word or listen. */
        const val LINGER_MILLIS = 1_500L

        /** How long a session waits for the car's mic before it listens on the phone's. */
        const val WAIT_MILLIS = 2_000L
    }
}
