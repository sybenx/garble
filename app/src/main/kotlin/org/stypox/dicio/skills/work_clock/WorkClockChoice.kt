package org.stypox.dicio.skills.work_clock

/**
 * Which cost centers a clock-in goes to. Paylocity's clock-in form has one pick per cost center
 * level (e.g. a flex code and a role); this picks them from what the user said, falling back to
 * their last clock-in for a level they did not mention. A level with one option needs no pick.
 */
object WorkClockChoice {

    data class Pick(
        /** level to the chosen option, for every level that could be decided */
        val chosen: Map<Int, PaylocityApi.CostCenter>,
        /** levels with several options where nothing was said or remembered, or it was unclear */
        val open: List<Int>,
    ) {
        val complete get() = open.isEmpty()
        /** The ids to send, in level order. */
        val ids get() = chosen.toSortedMap().values.map { it.id }
    }

    private fun words(s: String) =
        s.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }.toSet()

    fun levels(options: List<PaylocityApi.CostCenter>) =
        options.groupBy { it.level }.toSortedMap()

    /**
     * [spoken] is what came after "clock me in as" (null when nothing was said); [last] are the
     * ids of the last clock-in.
     */
    fun pick(options: List<PaylocityApi.CostCenter>, spoken: String?, last: List<String>): Pick {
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
                else -> opts.firstOrNull { it.id in last }?.let { chosen[level] = it } ?: run { open += level }
            }
        }
        return Pick(chosen, open)
    }

    fun label(o: PaylocityApi.CostCenter) = o.name.ifBlank { o.code }

    /** "Driver, 200" */
    fun describe(pick: Pick) =
        pick.chosen.toSortedMap().values.joinToString(", ") { label(it) }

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
