package com.jithintm.sift.core

import java.time.LocalDate
import java.time.YearMonth

/** Something to save for. Payments to [payees] after [since] count towards it without being marked. */
data class Goal(val id: String, val name: String, val target: Long, val by: LocalDate?, val monthly: Long, val start: Long,
                val payees: List<String>, val since: LocalDate) {
    fun body(): Map<String, Any> = mapOf("name" to name, "target" to target, "by" to (by?.toEpochDay() ?: 0L), "monthly" to monthly,
        "start" to start, "payees" to payees, "since" to since.toEpochDay())

    companion object {
        fun of(r: Record) = Goal(r.id, r.str("name"), r.long("target"), r.long("by").takeIf { it != 0L }?.let(LocalDate::ofEpochDay), r.long("monthly"),
            r.long("start"), r.list("payees"), LocalDate.ofEpochDay(r.long("since")))
    }
}

/** What one asset or loan was worth on one day, as typed. */
data class Worth(val name: String, val day: LocalDate, val value: Long, val loan: Boolean)

data class NetPoint(val month: YearMonth, val bank: Long, val assets: Long, val loans: Long) {
    val net: Long get() = bank + assets - loans
}

object Goals {
    /**
     * The payments that make up each goal. A payment counts towards one goal only; [marked] says which,
     * or "" for none, and beats the automatic link.
     */
    fun payments(goals: List<Goal>, items: List<Item>, marked: Map<String, String>): Map<String, List<Item>> {
        val ordered = goals.sortedBy { it.id }
        return items.filter { it.txn.amount < 0 }.mapNotNull { item ->
            val goal = marked[item.id] ?: ordered.firstOrNull { item.payee in it.payees && !item.txn.date.isBefore(it.since) }?.id
            goal?.takeIf { id -> goals.any { it.id == id } }?.let { it to item }
        }.groupBy({ it.first }, { it.second })
    }

    fun saved(goal: Goal, payments: List<Item>): Long = goal.start + payments.sumOf { -it.txn.amount - it.refunded }

    /** What has to go in each month from [today] to get there by the date, or null without one. */
    fun needed(goal: Goal, saved: Long, today: LocalDate): Long? {
        val by = goal.by ?: return null
        val months = java.time.temporal.ChronoUnit.MONTHS.between(YearMonth.from(today), YearMonth.from(by)) + 1
        return (goal.target - saved).coerceAtLeast(0) / months.coerceAtLeast(1)
    }
}

object NetWorth {
    /** The latest value of each thing on or before [day]. */
    fun on(values: List<Worth>, day: LocalDate): List<Worth> = values.filter { !it.day.isAfter(day) }
        .groupBy { it.name.lowercase() }.values.map { all -> all.maxByOrNull { it.day }!! }

    /**
     * Month-end net worth for the months up to [last]: each bank account's last balance by then, and
     * the latest typed values. Months before anything is known are left out.
     */
    fun history(txns: List<Txn>, values: List<Worth>, last: YearMonth, months: Int): List<NetPoint> {
        val accounts = Ledger.ordered(txns).groupBy { it.account }.values
        return (months - 1 downTo 0).mapNotNull { back ->
            val month = last.minusMonths(back.toLong())
            val end = month.atEndOfMonth()
            val balances = accounts.mapNotNull { list -> list.lastOrNull { !it.date.isAfter(end) }?.balance }
            val typed = on(values, end)
            if (balances.isEmpty() && typed.isEmpty()) null
            else NetPoint(month, balances.sum(), typed.filter { !it.loan }.sumOf { it.value }, typed.filter { it.loan }.sumOf { it.value })
        }
    }
}

/** Money in by source and out by use, with both sides adding to the same total. */
data class Flow(val from: List<Pair<String, Long>>, val to: List<Pair<String, Long>>) {
    val total: Long get() = from.sumOf { it.second }

    companion object {
        private fun top(list: List<Pair<String, Long>>, keep: Int) =
            if (list.size <= keep + 1) list else list.take(keep) + ("Everything else" to list.drop(keep).sumOf { it.second })

        fun of(items: List<Item>): Flow {
            val sources = items.filter { it.income > 0 }.groupBy { it.payee }.map { (p, l) -> p to l.sumOf { it.income } }.sortedByDescending { it.second }
            val uses = top(Insights.byCategory(items), 6).toMutableList()
            val invested = items.sumOf { it.invested }
            if (invested > 0) uses.add("Invested" to invested)
            val left = sources.sumOf { it.second } - items.sumOf { it.spend } - invested
            val from = top(sources, 4).toMutableList()
            if (left > 0) uses.add("Saved" to left) else if (left < 0) from.add("From savings" to -left)
            return Flow(from, uses)
        }
    }
}

object History {
    /** Days between an account's first and last payment that none of its statements cover. */
    fun gaps(txns: List<Txn>, covered: (String, LocalDate) -> Boolean): Set<LocalDate> =
        txns.groupBy { it.account }.flatMap { (account, list) ->
            val last = list.maxOf { it.date }
            generateSequence(list.minOf { it.date }) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.filterNot { covered(account, it) }.toList()
        }.toSet()

    /**
     * The total balance at the end of every day from the first payment to the last. An account that
     * starts later counts with its opening balance before then, so adding one is not a jump.
     */
    fun daily(txns: List<Txn>): List<Pair<LocalDate, Long>> {
        val ordered = Ledger.ordered(txns)
        if (ordered.isEmpty()) return emptyList()
        val last = mutableMapOf<String, Long>()
        ordered.forEach { if (it.account !in last) last[it.account] = it.balance - it.amount }
        val byDay = ordered.groupBy { it.date }
        return generateSequence(ordered.first().date) { it.plusDays(1) }.takeWhile { !it.isAfter(ordered.last().date) }
            .map { day -> byDay[day].orEmpty().forEach { last[it.account] = it.balance }; day to last.values.sum() }.toList()
    }
}
