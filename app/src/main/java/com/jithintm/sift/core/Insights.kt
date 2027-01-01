package com.jithintm.sift.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt

enum class Every(val label: String, val days: Double, val slack: Double) {
    // The slack covers weekends and bank holidays pushing a debit back a few days.
    WEEK("week", 7.0, 3.0), FORTNIGHT("2 weeks", 14.0, 3.0), FOUR_WEEKS("28 days", 28.0, 1.2), MONTH("month", 30.44, 5.0), QUARTER("quarter", 91.3, 8.0), YEAR("year", 365.25, 15.0);

    /** How many turns a year has, in whole numbers, so that twelve monthly payments add up exactly. */
    val perYear: Int get() = when (this) { WEEK -> 52; FORTNIGHT -> 26; FOUR_WEEKS -> 13; MONTH -> 12; QUARTER -> 4; YEAR -> 1 }

    fun step(from: LocalDate, n: Long): LocalDate = when (this) {
        WEEK -> from.plusWeeks(n)
        FORTNIGHT -> from.plusWeeks(2 * n)
        FOUR_WEEKS -> from.plusWeeks(4 * n)
        MONTH -> from.plusMonths(n)
        QUARTER -> from.plusMonths(3 * n)
        YEAR -> from.plusYears(n)
    }
}

data class Recurring(
    val payee: String, val account: String, val amount: Long, val usual: Long, val every: Every,
    val last: LocalDate, val dates: List<LocalDate>, val emi: Boolean,
    /** A date on the usual day, to count the next turns from, so that one late payment doesn't move them all. */
    val anchor: LocalDate = last,
) {
    fun expected(n: Long): LocalDate {
        val date = every.step(anchor, n)
        // Automatic debits wait for a working day. Holidays aren't known, so the slack has to cover those.
        return if (!emi) date else when (date.dayOfWeek) {
            DayOfWeek.SATURDAY -> date.plusDays(2)
            DayOfWeek.SUNDAY -> date.plusDays(1)
            else -> date
        }
    }

    /** True when the latest charge is noticeably above the earlier ones. */
    val dearer: Boolean get() = amount * 100 > usual * 105
}

enum class Due { PAID, UPCOMING, OVERDUE, UNKNOWN }
data class Bill(val payee: String, val date: LocalDate, val amount: Long, val due: Due)

data class Totals(val spent: Long, val income: Long, val invested: Long, val budgeted: Long, val cover: Cover)
data class Debt(val person: String, val owed: Long, val shares: List<Pair<Item, Share>>)
data class Outlook(val asOf: LocalDate, val stale: Boolean, val forecast: Long, val safePerDay: Long?, val billsLeft: Long)
data class Repayment(val credit: Item, val person: String, val amount: Long)

object Insights {
    fun totals(items: List<Item>, coverage: Coverage, m: YearMonth): Totals {
        val list = items.filter { it.month == m }
        return Totals(list.sumOf { it.spend }, list.sumOf { it.income }, list.sumOf { it.invested }, list.sumOf { it.budgeted }, coverage.month(m))
    }

    fun byCategory(items: List<Item>): List<Pair<String, Long>> =
        items.filter { it.spend > 0 }.groupBy { it.category }.map { (c, l) -> c to l.sumOf { it.spend } }.sortedByDescending { it.second }

    fun byPayee(items: List<Item>): List<Triple<String, Long, Int>> =
        items.filter { it.spend > 0 }.groupBy { it.payee }.map { (p, l) -> Triple(p, l.sumOf { it.spend }, l.size) }.sortedByDescending { it.second }

    /** A category's spend counted against budgets, including the subcategories under it. */
    fun used(items: List<Item>, category: String, parents: Map<String, String>): Long =
        items.filter { category in Groups.chain(it.category, parents) }.sumOf { it.budgeted }

    private fun median(v: List<Long>) = v.sorted()[v.size / 2]

    /**
     * Payments to the same place at a steady interval. A hole in the uploaded statements is not
     * counted against the pattern: turns that fall where there is no data are allowed to be missing.
     */
    fun recurring(items: List<Item>, coverage: Coverage, ignore: Set<String> = emptySet()): List<Recurring> {
        val end = coverage.end ?: return emptyList()
        return items.filter { it.txn.amount < 0 && it.category !in Categories.ignored && it.category != "Cash" }
            .groupBy { it.payee }.filterKeys { it !in ignore }.flatMap { (payee, all) ->
                // Two fixed sums to one company, such as two investments on the same day, are two schedules.
                schedule(payee, all, coverage, end)?.let(::listOf) ?: byAmount(all).mapNotNull { schedule(payee, it, coverage, end) }
            }.sortedWith(compareBy({ it.payee }, { it.amount }))
    }

    /** Splits payments into runs of similar amounts. */
    private fun byAmount(items: List<Item>): List<List<Item>> {
        val out = mutableListOf<MutableList<Item>>()
        for (item in items.sortedBy { -it.txn.amount }) {
            val run = out.lastOrNull()
            if (run != null && -item.txn.amount * 100 <= -run.first().txn.amount * 115) run.add(item) else out.add(mutableListOf(item))
        }
        return out
    }

    /** The latest day of the month on or before [date], or that month's end when it is shorter. */
    private fun lastTurn(date: LocalDate, day: Int): LocalDate {
        fun on(m: YearMonth) = m.atDay(minOf(day, m.lengthOfMonth()))
        val same = on(YearMonth.from(date))
        return if (!same.isAfter(date)) same else on(YearMonth.from(date).minusMonths(1))
    }

    private fun usualDate(dates: List<LocalDate>): LocalDate {
        // A month end may only ever be seen pushed into the next month, so those days are tried too.
        val day = (dates.map { it.dayOfMonth } + (28..31)).distinct().sorted()
            .minBy { d -> dates.sumOf { ChronoUnit.DAYS.between(lastTurn(it, d), it) } }
        // Counting starts from the latest month that has the whole day number, so that 31 stays 31.
        return dates.map { lastTurn(it, day) }.let { turns -> turns.lastOrNull { it.dayOfMonth == day } ?: turns.last() }
    }

    private fun schedule(payee: String, all: List<Item>, coverage: Coverage, end: LocalDate): Recurring? {
        val list = all.sortedBy { it.txn.date }
        val latest = list.last()
        val up = latest.txn.narration.uppercase()
        val emi = latest.category == "EMI & loans" || up.startsWith("ACH") || " EMI" in up
        if (list.size < if (emi) 2 else 3) return null
        val account = latest.accountKey
        // A few short months look like every 28 days, so that one also needs the average to agree.
        val mean = ChronoUnit.DAYS.between(list.first().txn.date, latest.txn.date) /
            list.zipWithNext().sumOf { (a, b) -> (ChronoUnit.DAYS.between(a.txn.date, b.txn.date) / 30.44).roundToInt().coerceAtLeast(1) }.coerceAtLeast(1).toDouble()
        val every = Every.entries.filter { it != Every.FOUR_WEEKS || mean < 28.5 }.firstOrNull { e ->
            val fits = list.zipWithNext().count { (a, b) ->
                val days = ChronoUnit.DAYS.between(a.txn.date, b.txn.date)
                val turns = (days / e.days).roundToInt()
                turns >= 1 && abs(days - turns * e.days) <= e.slack &&
                    (1 until turns).none { coverage.covered(account, e.step(a.txn.date, it.toLong())) }
            }
            fits * 4 >= (list.size - 1) * 3
        } ?: return null
        val amounts = list.map { -it.txn.amount }
        val earlier = amounts.dropLast(1)
        val usual = median(earlier)
        if (earlier.count { abs(it - usual) * 100 <= usual * 15 } * 4 < earlier.size * 3) return null
        if (abs(amounts.last() - usual) * 2 > usual) return null
        // It has stopped once two turns pass in covered time without a payment.
        val missed = (1L..60L).map { every.step(latest.txn.date, it) }
            .takeWhile { !it.plusDays(every.slack.toLong()).isAfter(end) }
            .count { coverage.covered(account, it) }
        if (missed >= 2) return null
        // For monthly and longer, the usual day of the month; ties go to the earlier one, as delays only push later.
        val dates = list.map { it.txn.date }
        val anchor = when {
            every.days < 28.5 -> latest.txn.date
            emi -> usualDate(dates.takeLast(6))
            else -> {
                val day = dates.takeLast(6).groupingBy { it.dayOfMonth }.eachCount().entries
                    .maxWith(compareBy<Map.Entry<Int, Int>> { it.value }.thenByDescending { it.key })
                if (day.value < 2) latest.txn.date else dates.last { it.dayOfMonth == day.key }
            }
        }
        // Investing more is not a price rise.
        val before = if (latest.category == Categories.INVEST) amounts.last() else usual
        return Recurring(payee, account, amounts.last(), before, every, latest.txn.date, dates, emi, anchor)
    }

    /** Expected and made payments in a month. A missed one is only "overdue" if a statement shows it. */
    fun bills(recurring: List<Recurring>, coverage: Coverage, m: YearMonth, today: LocalDate): List<Bill> =
        recurring.flatMap { r ->
            val slack = r.every.slack.toLong()
            val paid = r.dates.filter { YearMonth.from(it) == m }.map { Bill(r.payee, it, r.amount, Due.PAID) }
            val expected = (-60L..60L).map { r.expected(it) }
                .filter { d -> YearMonth.from(d) == m && d.isAfter(r.last) }
                .filter { d -> r.dates.none { abs(ChronoUnit.DAYS.between(it, d)) <= slack } }
                .map { d ->
                    val due = when {
                        !d.isBefore(today) -> Due.UPCOMING
                        coverage.covered(r.account, d.plusDays(slack)) -> Due.OVERDUE
                        else -> Due.UNKNOWN
                    }
                    Bill(r.payee, d, r.amount, due)
                }
            paid + expected
        }.sortedBy { it.date }

    /** Month-end forecast and what is left to spend each day, for the month the data reaches. */
    fun outlook(items: List<Item>, coverage: Coverage, recurring: List<Recurring>, budget: Long?, today: LocalDate): Outlook? {
        val asOf = coverage.end ?: return null
        val month = YearMonth.from(asOf)
        val spent = items.filter { it.month == month }.sumOf { it.budgeted }
        val billPayees = recurring.map { it.payee }.toSet()
        val billsLeft = bills(recurring, coverage, month, asOf.plusDays(1)).filter { it.due == Due.UPCOMING }.sumOf { it.amount }
        val full = (1L..6L).map { month.minusMonths(it) }.filter { coverage.month(it) == Cover.FULL }.take(3)
        val usual = if (full.isNotEmpty())
            items.filter { it.month in full && it.payee !in billPayees }.sumOf { it.budgeted } / full.sumOf { it.lengthOfMonth() }
        else items.filter { it.month == month && it.payee !in billPayees }.sumOf { it.budgeted } / asOf.dayOfMonth
        val daysAfter = month.lengthOfMonth() - asOf.dayOfMonth
        val stale = YearMonth.from(today) != month || ChronoUnit.DAYS.between(asOf, today) > 7
        val daysLeft = month.lengthOfMonth() - today.dayOfMonth + 1
        val safe = if (budget != null && !stale) (budget - spent - billsLeft).coerceAtLeast(0) / daysLeft else null
        return Outlook(asOf, stale, spent + usual * daysAfter + billsLeft, safe, billsLeft)
    }

    /** Payments far above the usual size. */
    fun unusual(items: List<Item>): List<Item> {
        val spends = items.filter { it.spend > 0 }
        if (spends.size < 8) return emptyList()
        val usual = median(spends.map { it.spend })
        return spends.filter { it.spend > maxOf(usual * 5, 2000_00L) && it.category !in setOf("Rent", "EMI & loans") }.sortedByDescending { it.spend }
    }

    /** Who still owes the user, most first. Names match regardless of case. */
    fun debts(items: List<Item>): List<Debt> =
        items.flatMap { item -> item.shares.map { item to it } }
            .groupBy { it.second.person.trim().lowercase() }
            .map { (_, l) -> Debt(l.first().second.person.trim(), l.filter { !it.second.paid }.sumOf { it.second.amount }, l.sortedBy { it.first.txn.date }) }
            .sortedByDescending { it.owed }

    /** Money received that looks like someone paying their share back. */
    fun repayments(items: List<Item>): List<Repayment> {
        val debts = debts(items).filter { it.owed > 0 }
        return items.filter { it.txn.amount > 0 && !it.reviewed && !it.chosen && it.refundOf == null }.mapNotNull { credit ->
            val words = credit.payee.lowercase().split(" ")
            val debt = debts.firstOrNull { d ->
                val name = d.person.lowercase().split(" ").first()
                val after = d.shares.any { !it.second.paid && !credit.txn.date.isBefore(it.first.txn.date) }
                after && name.length >= 3 && words.any { it == name } && credit.txn.amount <= d.owed
            } ?: return@mapNotNull null
            Repayment(credit, debt.person, credit.txn.amount)
        }
    }

    /**
     * Applies money paid back to the oldest unpaid shares, splitting the last one if the payment only
     * covers part of it. Returns the shares to save; [newId] names the split-off part.
     */
    fun repay(debt: Debt, amount: Long, newId: () -> String): List<Share> {
        var left = amount
        val out = mutableListOf<Share>()
        for ((_, share) in debt.shares.filter { !it.second.paid }) {
            if (left <= 0) break
            if (left >= share.amount) out.add(share.copy(paid = true))
            else {
                out.add(share.copy(amount = share.amount - left))
                out.add(share.copy(id = newId(), amount = left, paid = true))
            }
            left -= share.amount
        }
        return out
    }

    /** Payments that could be what a refund is for. */
    fun refundCandidates(credit: Item, items: List<Item>): List<Item> =
        items.filter { d ->
            d.txn.amount < 0 && d.profile == credit.profile && !d.txn.date.isAfter(credit.txn.date) && -d.txn.amount >= credit.txn.amount &&
                ChronoUnit.DAYS.between(d.txn.date, credit.txn.date) <= 120
        }.sortedWith(compareByDescending<Item> { it.payee == credit.payee }.thenByDescending { -it.txn.amount == credit.txn.amount }.thenByDescending { it.txn.date }).take(30)

    /** Payments made in a trip's dates that are not on a trip yet. */
    fun tripSuggestions(trip: Trip, items: List<Item>): List<Item> =
        if (trip.from == null || trip.to == null) emptyList()
        else items.filter { it.trip == null && it.spend > 0 && !it.txn.date.isBefore(trip.from) && !it.txn.date.isAfter(trip.to) }

    fun needsReview(items: List<Item>): List<Item> =
        items.filter { !it.reviewed && !it.chosen && it.txn.amount < 0 && (it.category == Categories.OTHER || it.category == Categories.TRANSFERS) }

    fun csv(items: List<Item>, accounts: Map<String, AccountInfo>): String {
        fun q(s: String): String {
            // A leading =, +, - or @ would run as a formula in a spreadsheet.
            val safe = if (s.isNotEmpty() && s[0] in "=+-@\t\r") "'$s" else s
            return "\"" + safe.replace("\"", "\"\"") + "\""
        }
        fun money(p: Long) = (if (p < 0) "-" else "") + "${abs(p) / 100}.${(abs(p) % 100).toString().padStart(2, '0')}"
        return buildString {
            appendLine("Date,Account,Payee,Category,Amount,Your spend,Balance,Tags,Note,Outside budget,Trip,Narration")
            items.forEach { i ->
                appendLine(listOf(i.txn.date.toString(), q(accounts[i.txn.account]?.label ?: i.txn.account), q(i.payee), q(i.category),
                    money(i.txn.amount), money(i.spend), money(i.txn.balance), q(i.tags.joinToString(" ")), q(i.note),
                    if (i.outside) "yes" else "", q(i.trip?.name.orEmpty()), q(i.txn.narration)).joinToString(","))
            }
        }
    }
}
