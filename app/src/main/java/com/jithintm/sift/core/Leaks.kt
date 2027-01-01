package com.jithintm.sift.core

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Money that may be slipping away, worked out from what the statements already show. */
object Leaks {
    data class Fee(val payee: String, val total: Long, val times: Int)
    data class Autopay(val payee: String, val amount: Long, val every: Every, val yearly: Long)
    data class Creep(val payee: String, val before: Long, val now: Long, val yearly: Long?)

    private val mandate = Regex("\\bACH\\b|\\bNACH\\b|AUTO ?PAY|E-?MANDATE|\\bMANDATE\\b", RegexOption.IGNORE_CASE)

    /** Bank charges of the twelve months up to [end], dearest first. */
    fun fees(items: List<Item>, end: LocalDate): List<Fee> = items
        .filter { it.category == "Charges" && it.txn.amount < 0 && it.txn.date.isAfter(end.minusYears(1)) }
        .groupBy { it.payee }.map { (payee, list) -> Fee(payee, list.sumOf { -it.txn.amount - it.refunded }, list.size) }
        .filter { it.total > 0 }.sortedByDescending { it.total }

    /** Paying a card off is not a subscription: what it bought is counted already. */
    private fun cardBill(item: Item) = item.payee == Plan.CARD_BILL || Categories.isCardBill(item.txn.narration)

    private fun running(r: Recurring, end: LocalDate) = !r.expected(2).isBefore(end)

    /**
     * Mandate debits that the recurring check cannot place, often because the price just changed. Two are
     * enough: the bank has already said that they repeat.
     */
    private fun loose(recurring: List<Recurring>, items: List<Item>, end: LocalDate): List<Pair<List<Item>, Every>> {
        val known = recurring.map { it.payee }.toSet()
        return items.filter { it.txn.amount < 0 && !cardBill(it) && it.payee !in known && mandate.containsMatchIn(it.txn.narration) }
            .groupBy { it.payee }.values.mapNotNull { all ->
                val list = all.sortedBy { it.txn.date }
                if (list.size < 2) return@mapNotNull null
                val gaps = list.zipWithNext().map { (a, b) -> ChronoUnit.DAYS.between(a.txn.date, b.txn.date) }.sorted()
                val every = Every.entries.minBy { abs(it.days - gaps[gaps.size / 2]) }
                if (every.step(list.last().txn.date, 2).isBefore(end)) null else list to every
            }
    }

    private fun autopay(payee: String, amount: Long, every: Every) = Autopay(payee, amount, every, (amount * 365.25 / every.days).toLong())

    /** Debits taken by mandate that are still running. Only what statements show: not a bank's list of mandates. */
    fun autopays(recurring: List<Recurring>, items: List<Item>, end: LocalDate): List<Autopay> {
        val taken = items.filter { it.txn.amount < 0 && mandate.containsMatchIn(it.txn.narration) }.mapTo(mutableSetOf()) { it.payee }
        val cards = items.filter(::cardBill).mapTo(mutableSetOf(Plan.CARD_BILL)) { it.payee }
        val placed = recurring.filter { (it.emi || it.payee in taken) && it.payee !in cards && running(it, end) }.map { autopay(it.payee, it.amount, it.every) }
        return (placed + loose(recurring, items, end).map { (list, every) -> autopay(list.last().payee, -list.last().txn.amount, every) })
            .sortedByDescending { it.yearly }
    }

    /**
     * Bills that rose, and places where a usual visit now costs more: the middle payment of the last three
     * months against the three before, with at least three visits in each and a rise of 15% or more.
     */
    fun creep(recurring: List<Recurring>, items: List<Item>, end: LocalDate): List<Creep> {
        // Money put aside going up is not a price going up.
        val not = items.filter { cardBill(it) || it.category == Categories.INVEST }.mapTo(mutableSetOf(Plan.CARD_BILL)) { it.payee }
        val bills = recurring.filter { it.dearer && it.payee !in not && running(it, end) }
            .map { Creep(it.payee, it.usual, it.amount, ((it.amount - it.usual) * 365.25 / it.every.days).toLong()) }
        val changed = loose(recurring, items, end).filter { (list, _) -> list.last().payee !in not }.mapNotNull { (list, every) ->
            val now = -list.last().txn.amount
            val before = list.dropLast(1).map { -it.txn.amount }.sorted().let { it[it.size / 2] }
            // A bill that was never the same amount twice has not risen.
            val steady = list.dropLast(1).map { -it.txn.amount }.let { it.max() * 100 <= it.min() * 105 }
            if (steady && now * 100 > before * 105) Creep(list.last().payee, before, now, ((now - before) * 365.25 / every.days).toLong()) else null
        }
        val billed = recurring.map { it.payee }.toSet() + items.filter { mandate.containsMatchIn(it.txn.narration) }.map { it.payee }
        val last = YearMonth.from(end)
        fun middle(list: List<Item>) = list.map { -it.txn.amount }.sorted()[list.size / 2]
        val places = items.filter { it.spend > 0 && it.payee !in billed && it.payee !in not && it.category != Categories.TRANSFERS && it.category != "Cash" }
            .groupBy { it.payee }.mapNotNull { (payee, list) ->
                val now = list.filter { it.month > last.minusMonths(3) && it.month <= last }
                val before = list.filter { it.month > last.minusMonths(6) && it.month <= last.minusMonths(3) }
                if (now.size < 3 || before.size < 3) return@mapNotNull null
                val a = middle(before)
                val b = middle(now)
                if (b * 100 >= a * 115) Creep(payee, a, b, null) else null
            }
        return bills + changed + places.sortedByDescending { it.now - it.before }
    }

    /** Money that came in later and may be the refund: from the same place, or the same amount. */
    fun candidates(paid: Item, items: List<Item>) = items.filter {
        it.profile == paid.profile && it.txn.amount > 0 && it.refundOf == null && !it.txn.date.isBefore(paid.txn.date) &&
            it.category != Categories.SELF && it.category != "Salary" &&
            (it.txn.amount == -paid.txn.amount || it.payee.equals(paid.payee, true) && it.txn.amount <= -paid.txn.amount)
    }.sortedBy { it.txn.date }.take(3)

    /** Payments still waiting for money back, oldest first. */
    fun waiting(items: List<Item>) = items.filter { it.awaiting && it.refunded == 0L }.sortedBy { it.txn.date }
}
