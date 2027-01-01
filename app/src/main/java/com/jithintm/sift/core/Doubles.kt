package com.jithintm.sift.core

import java.time.LocalDate
import kotlin.math.abs

/** Two payments that look like one charged twice. */
data class Double2(val first: Item, val second: Item) {
    val key = listOf(first.id, second.id).sorted().joinToString("+")
}

object Doubles {
    /** Below this, two identical payments are ordinary: fares, tea, parking. */
    private const val LEAST = 50_00L
    /** Banks that give a time show a double charge within minutes; later is a second purchase. */
    private const val MINUTES = 15
    private val topUp = Regex("add ?money|wallet|top ?-?up|recharge|upi ?lite", RegexOption.IGNORE_CASE)
    private val meant = setOf(Categories.SELF, Categories.INVEST, Categories.LENT, Categories.REPAID, "Cash")

    /**
     * Same account, place and amount on the same day. Payments on two accounts are left alone: that is
     * also how one payment looks when two statements both list it.
     */
    fun find(items: List<Item>, recurring: List<Recurring>, dismissed: Set<String>, since: LocalDate): List<Double2> {
        val regular = recurring.map { it.payee }.toSet()
        val out = items.asSequence()
            .filter { it.txn.amount <= -LEAST && !it.txn.date.isBefore(since) && it.refunded == 0L && !it.outside }
            .filter { it.category !in meant && !topUp.containsMatchIn(it.payee + " " + it.txn.narration) }
            .groupBy { listOf(it.profile, it.txn.account, it.payee.lowercase(), it.txn.amount, it.txn.date) }
            .values.filter { it.size > 1 }
            .mapNotNull { same ->
                val sorted = same.sortedBy { it.txn.time }
                sorted.zipWithNext().firstOrNull { (a, b) -> a.txn.time < 0 || b.txn.time < 0 || abs(a.txn.time - b.txn.time) <= MINUTES }
            }
            .map { Double2(it.first, it.second) }.toList()
        // A bill that arrives in pairs month after month is how that bill works; one doubled month is not.
        val usual = out.filter { it.first.payee in regular }.groupBy { it.first.payee to it.first.txn.amount }
            .filterValues { pairs -> pairs.map { it.first.month }.distinct().size > 1 }.keys
        // Money already sent back by the same place settles it.
        return out.filter { d ->
            d.key !in dismissed && (d.first.payee to d.first.txn.amount) !in usual && items.none { c ->
                c.txn.amount == -d.first.txn.amount && c.profile == d.first.profile && c.payee.equals(d.first.payee, true) &&
                    !c.txn.date.isBefore(d.first.txn.date) && c.txn.date.isBefore(d.first.txn.date.plusDays(30))
            }
        }.sortedByDescending { it.first.txn.date }
    }
}
