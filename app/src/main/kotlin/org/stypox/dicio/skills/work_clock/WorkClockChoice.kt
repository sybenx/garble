package org.stypox.dicio.skills.work_clock

/**
 * Which cost centers a clock-in goes to. Aaron's rule: "clock in" alone is Unallocated for the
 * role and Flex for the code, and nothing else; he does not know the codes, so he is never asked
 * for one. Only what he says on top ("as driver") replaces those. No remembering past clock-ins.
 * A level with one option is always sent; a level with neither Unallocated nor Flex, and nothing
 * said for it, is left out.
 */
object WorkClockChoice {

    data class Pick(
        /** level to the chosen option, for every level that gets sent */
        val chosen: Map<Int, PaylocityApi.CostCenter>,
        /** levels where what was said fits several options equally ("dispatcher") */
        val open: List<Int>,
        /** words said that are in no option's name or code ("trucker"), fillers left out */
        val unused: Set<String> = emptySet(),
        /** whether any word said matched an option */
        val heard: Boolean = false,
    ) {
        val complete get() = open.isEmpty()
        /** The ids to send, in level order. */
        val ids get() = chosen.toSortedMap().values.map { it.id }
    }

    /** Lowercase words, with a plural "s" dropped so "drivers" says "Driver". */
    private fun words(s: String) =
        s.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
            .map { if (it.length > 3 && it.endsWith("s") && !it.endsWith("ss")) it.dropLast(1) else it }
            .toSet()

    fun levels(options: List<PaylocityApi.CostCenter>) =
        options.groupBy { it.level }.toSortedMap()

    private fun has(o: PaylocityApi.CostCenter, word: String) =
        word in o.name.lowercase() || word in o.code.lowercase()

    /** What a level gets when nothing was said for it: Unallocated, else Flex, else nothing. */
    fun fallback(opts: List<PaylocityApi.CostCenter>): PaylocityApi.CostCenter? {
        for (word in listOf("unallocated", "flex")) {
            val hits = opts.filter { has(it, word) }
            if (hits.isEmpty()) continue
            return hits.firstOrNull { words(it.name) == setOf(word) || words(it.code) == setOf(word) }
                ?: hits.firstOrNull { it.isDefault } ?: hits.first()
        }
        return null
    }

    /** [spoken] is what came after "clock me in as" (null when nothing was said). */
    fun pick(options: List<PaylocityApi.CostCenter>, spoken: String?): Pick {
        val said = spoken?.let(::words).orEmpty()
        val chosen = mutableMapOf<Int, PaylocityApi.CostCenter>()
        val open = mutableListOf<Int>()
        for ((level, opts) in levels(options)) {
            if (opts.size == 1) { chosen[level] = opts[0]; continue }
            // how many of an option's words were said; its whole name or code said scores highest
            val scored = opts.map { o ->
                val w = words(o.name) + words(o.code)
                val hits = w.count { it in said }
                val whole = words(o.name).isNotEmpty() && said.containsAll(words(o.name)) ||
                    o.code.isNotBlank() && said.containsAll(words(o.code))
                o to (if (whole) 100 + hits else hits)
            }.filter { it.second > 0 }
            val best = scored.maxOfOrNull { it.second }
            val top = scored.filter { it.second == best }.map { it.first }
            when {
                top.size == 1 -> chosen[level] = top[0]
                top.size > 1 -> open += level // "dispatcher" said, but which one
                else -> fallback(opts)?.let { chosen[level] = it }
            }
        }
        val known = options.flatMap { words(it.name) + words(it.code) }.toSet()
        val unused = said - known - FILLERS
        return Pick(chosen, open, unused, heard = said.any { it in known })
    }

    /** Words around a role that name nothing ("clock me in as a driver please"). */
    private val FILLERS = setOf(
        "a", "an", "the", "as", "in", "me", "my", "for", "at", "and", "with", "on", "please",
        "today", "work", "clock", "punch", "sign", "check", "role", "code", "flex",
    ).let { set -> set.map { if (it.length > 3 && it.endsWith("s") && !it.endsWith("ss")) it.dropLast(1) else it }.toSet() }

    /** Every option of the levels that have a choice, for the model to pick from. */
    fun choiceLabels(options: List<PaylocityApi.CostCenter>): List<String> =
        levels(options).values.filter { it.size > 1 }.flatten().map(::label).distinct()

    fun label(o: PaylocityApi.CostCenter) = o.name.ifBlank { o.code }

    /** "Driver, 200"; with [onlyChoices], leaves out levels that have a single option. */
    fun describe(pick: Pick, onlyChoices: List<PaylocityApi.CostCenter>? = null): String {
        val levels = onlyChoices?.let(::levels)
        return pick.chosen.toSortedMap().filterKeys { levels == null || (levels[it]?.size ?: 0) > 1 }
            .values.joinToString(", ") { label(it) }
    }

    /** The choices of the given levels (all levels with a choice by default), as spoken text. */
    fun listOptions(options: List<PaylocityApi.CostCenter>, only: List<Int>? = null): String =
        levels(options).filter { (level, opts) -> opts.size > 1 && (only == null || level in only) }
            .values.joinToString("; ") { opts ->
                val names = opts.map(::label)
                if (names.size <= 2) names.joinToString(" or ")
                else names.dropLast(1).joinToString(", ") + " or " + names.last()
            }

    /** Every level, including fixed ones, for checking the list against Paylocity's form. */
    fun listAll(options: List<PaylocityApi.CostCenter>): String =
        levels(options).values.joinToString("; ") { opts ->
            opts.joinToString(", ") { o -> if (o.code.isNotBlank() && o.code != o.name) "${o.name} (${o.code})" else label(o) } +
                if (opts.size == 1) " (always)" else ""
        }
}
