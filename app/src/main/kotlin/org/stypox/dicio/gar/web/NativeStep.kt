package org.stypox.dicio.gar.web

import android.content.Context

/**
 * A step written in Kotlin, for what clicking would do less reliably (e.g. sending the request a
 * site's button sends, with the browser's signed-in session).
 */
interface NativeStep {
    /** True once the page gave what [run] needs (a token from the site's own requests). */
    suspend fun ready(context: Context, session: WebSession, since: Int): Boolean

    /** Does the step; returns what Garble says, or null. */
    suspend fun run(context: Context, session: WebSession, since: Int, args: Map<String, String>): String?

    companion object {
        val ALL: Map<String, NativeStep> by lazy {
            mapOf(
                "paylocity.punch" to org.stypox.dicio.skills.work_clock.PaylocitySteps.Punch,
                "paylocity.status" to org.stypox.dicio.skills.work_clock.PaylocitySteps.Status,
                "paylocity.options" to org.stypox.dicio.skills.work_clock.PaylocitySteps.Options,
            )
        }
    }
}
