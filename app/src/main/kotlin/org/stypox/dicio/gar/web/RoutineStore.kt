package org.stypox.dicio.gar.web

import android.content.Context
import android.util.Log
import java.io.File

/**
 * Routines by file name: the user's (filesDir/routines) over the preloaded ones (assets/routines).
 * A repaired preloaded routine is saved to the user's folder under the same name.
 */
class RoutineStore(private val context: Context) {
    private val dir = File(context.filesDir, "routines")

    fun all(): Map<String, Routine> {
        val out = linkedMapOf<String, Routine>()
        context.assets.list(ASSETS).orEmpty().filter { it.endsWith(".json") }.forEach { name ->
            parse(name) { context.assets.open("$ASSETS/$name").bufferedReader().readText() }
                ?.let { out[name.removeSuffix(".json")] = it }
        }
        dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().forEach { f ->
            parse(f.name) { f.readText() }?.let { saved ->
                val id = f.name.removeSuffix(".json")
                // a repaired preloaded routine keeps its learned steps; the rest stays as shipped
                out[id] = out[id]?.copy(steps = saved.steps) ?: saved
            }
        }
        return out
    }

    operator fun get(id: String): Routine? = all()[id]

    fun save(id: String, routine: Routine) {
        dir.mkdirs()
        File(dir, "$id.json").writeText(WebSession.JSON.encodeToString(Routine.serializer(), routine))
    }

    /** The routine whose phrase is what the user said, ignoring case and punctuation. */
    fun byPhrase(input: String): Pair<String, Routine>? {
        val said = normalize(input)
        return all().entries.firstOrNull { normalize(it.value.phrase) == said }?.toPair()
    }

    private inline fun parse(name: String, read: () -> String): Routine? = try {
        WebSession.JSON.decodeFromString(Routine.serializer(), read())
    } catch (e: Exception) {
        Log.w("RoutineStore", "bad routine $name", e); null
    }

    companion object {
        const val ASSETS = "routines"
        fun normalize(s: String) = s.lowercase().replace(Regex("[^a-z0-9' ]"), " ")
            .replace(Regex("\\b(please|garble)\\b"), " ").replace(Regex("\\s+"), " ").trim()
        fun idFor(phrase: String) = normalize(phrase).replace(' ', '_').ifEmpty { "routine" }
    }
}
