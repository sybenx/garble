package org.stypox.dicio.gar.web

import android.content.Context
import org.stypox.dicio.R

/** "Learn how to ...": the user does the task once in Garble's browser; the steps become a routine. */
class WebLearner(private val context: Context) {
    /** The saved routine, or null if the user backed out or did nothing. */
    suspend fun learn(phrase: String): Routine? {
        val session = WebSession.get(context)
        val secrets = WebSecrets(context)
        val recorded = mutableListOf<Step>()
        session.recorder = {
            with(RoutineRunner) { recorded.addRecorded(it, secrets) }
        }
        try {
            session.busy = true
            WebHostActivity.closeViewer()
            session.load("about:blank")
            val req = WebHostActivity.show(
                context, WebHostActivity.Mode.Learn, context.getString(R.string.web_learn_message)
            )
            if (req.answer.await() != WebHostActivity.Answer.Done) return null
        } finally {
            session.recorder = null
            session.busy = false
        }
        if (recorded.none { it.action != "open" }) return null
        val routine = Routine(phrase = phrase, steps = recorded.toList())
        RoutineStore(context).save(RoutineStore.idFor(phrase), routine)
        return routine
    }
}
