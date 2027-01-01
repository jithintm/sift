package com.jithintm.sift.core

/** Categories can sit under a group, and that group under another. */
object Groups {
    /** [category] itself and everything above it. Stops if the chain loops. */
    fun chain(category: String, parents: Map<String, String>): List<String> {
        val seen = mutableListOf(category)
        while (true) {
            val up = parents[seen.last()].orEmpty()
            if (up.isEmpty() || up in seen) return seen
            seen.add(up)
        }
    }

    /** The outermost group of [category], or itself when it has none. */
    fun top(category: String, parents: Map<String, String>) = chain(category, parents).last()
}

/** The cards on Home below the balance, in the order they come until changed. */
object HomeCards {
    val all = listOf(
        "accounts" to "Accounts", "month" to "This month", "free" to "Free until salary", "goals" to "Savings goals",
        "worth" to "Net worth", "dues" to "Card bills due", "notices" to "Reminders and review", "latest" to "Latest payments",
    )

    /** Shown only once someone changes Home; until then the balance, this month, reminders and latest show. */
    val hiddenByDefault = setOf("accounts", "free", "goals", "worth", "dues")

    fun order(saved: List<String>) = arrange(saved, all.map { it.first })
}

/** [all] in the [saved] order. Anything not mentioned follows, so a new one is not lost. */
fun arrange(saved: List<String>, all: List<String>): List<String> {
    val kept = saved.filter { it in all }.distinct()
    return kept + all.filterNot { it in kept }
}
