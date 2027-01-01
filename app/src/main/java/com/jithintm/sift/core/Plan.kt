package com.jithintm.sift.core

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** A credit card bill from its latest statement. */
data class CardDue(val account: String, val amount: Long, val date: LocalDate, val paid: Boolean) {
    val digits: String get() = account.substringAfterLast(':')
}

/** What is free to spend until the next salary: balances less what is already spoken for. */
data class Free(val amount: Long, val until: LocalDate, val asOf: LocalDate, val bills: Long, val cards: Long, val goals: Long = 0)

/** A month's budget with the fixed costs set aside. */
data class Flex(val budget: Long, val fixedPaid: Long, val fixedDue: Long, val spent: Long) {
    val free: Long get() = budget - fixedPaid - fixedDue - spent
}

object Plan {
    fun cardDues(items: List<Item>, spans: List<Span>): List<CardDue> = spans.filter { it.account.contains(Cards.PREFIX) }
        .groupBy { it.account }.values.mapNotNull { all ->
            val last = all.maxByOrNull { it.to }!!
            val due = last.dueOn ?: return@mapNotNull null
            if (last.due <= 0) return@mapNotNull null
            val paid = items.any {
                it.txn.amount < 0 && !GPay.own(it.txn.account) && Categories.isCardBill(it.txn.narration) &&
                    abs(-it.txn.amount - last.due) <= 100 && it.txn.date.isAfter(last.to) && !it.txn.date.isAfter(last.to.plusDays(40))
            }
            CardDue(last.account, last.due, due, paid)
        }.sortedBy { it.date }

    /** The first payday after [after], going by the latest salary; null when none came lately. */
    fun nextSalary(items: List<Item>, after: LocalDate): LocalDate? {
        val last = items.filter { it.category == "Salary" && it.txn.amount > 0 && !it.txn.date.isAfter(after) }.maxOfOrNull { it.txn.date } ?: return null
        if (ChronoUnit.DAYS.between(last, after) > 40) return null
        return generateSequence(1L) { it + 1 }.map(last::plusMonths).first { it.isAfter(after) }
    }

    private fun fromCard(account: String) = account.contains(Cards.PREFIX) || account.contains("${GPay.CARD}:")

    /** Repeating payments still to leave a bank account after [after] and before [before]. */
    private fun billsBetween(recurring: List<Recurring>, coverage: Coverage, after: LocalDate, before: LocalDate, dues: List<CardDue>): List<Bill> {
        // A card bill the statement states is counted from the statement, not guessed from the past.
        val kept = recurring.filter { !fromCard(it.account) && (dues.isEmpty() || it.payee != CARD_BILL) }
        return generateSequence(YearMonth.from(after)) { it.plusMonths(1) }.takeWhile { !it.atDay(1).isAfter(before) }
            .flatMap { Insights.bills(kept, coverage, it, after.plusDays(1)).asSequence() }
            .filter { it.due == Due.UPCOMING && it.date.isAfter(after) && it.date.isBefore(before) }.toList()
    }

    /**
     * [balances] as of [asOf], the oldest of the dates they are known to. Null when that is over a week
     * old or no salary shows when the next one is due: no figure is better than a wrong one.
     */
    fun free(balances: Long, asOf: LocalDate, today: LocalDate, items: List<Item>, recurring: List<Recurring>, coverage: Coverage, dues: List<CardDue>): Free? {
        if (ChronoUnit.DAYS.between(asOf, today) > 7) return null
        val payday = nextSalary(items, asOf)?.takeIf { it.isAfter(today) } ?: return null
        val bills = billsBetween(recurring, coverage, asOf, payday, dues).sumOf { it.amount }
        val cards = dues.filter { !it.paid && it.date.isAfter(asOf) && it.date.isBefore(payday) }.sumOf { it.amount }
        return Free(balances - bills - cards, payday, asOf, bills, cards)
    }

    /** What the dated savings goals need set aside this month, less what is already saved for them. */
    fun goalsDue(goals: List<Goal>, items: List<Item>, goalOf: Map<String, String>, today: LocalDate): Long {
        val payments = Goals.payments(goals, items, goalOf)
        return goals.sumOf { Goals.needed(it, Goals.saved(it, payments[it.id].orEmpty()), today) ?: 0L }
    }

    /** [free] with the savings [goals] set aside first. Unchanged when there is nothing to set aside. */
    fun setAside(free: Free, goals: Long): Free =
        if (goals <= 0) free else free.copy(amount = free.amount - goals, goals = goals)

    /** Fixed costs are repeating payments and whatever is in a category marked fixed. */
    fun flex(budget: Long, month: YearMonth, items: List<Item>, recurring: List<Recurring>, coverage: Coverage, fixed: Set<String>): Flex {
        val mine = items.filter { it.month == month }
        val repeats = recurring.flatMap { r -> r.dates.map { r.payee to it } }.toSet()
        val (paid, rest) = mine.partition { it.category in fixed || (it.payee to it.txn.date) in repeats }
        val asOf = coverage.end
        val due = if (asOf == null || YearMonth.from(asOf) > month) 0 else
            Insights.bills(recurring.filter { !fromCard(it.account) }, coverage, month, asOf.plusDays(1))
                .filter { it.due == Due.UPCOMING && it.payee != CARD_BILL }.sumOf { it.amount }
        return Flex(budget, paid.sumOf { it.budgeted }, due, rest.sumOf { it.budgeted })
    }

    const val CARD_BILL = "Credit card bill"
}
