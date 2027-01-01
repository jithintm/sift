package com.jithintm.sift.core

import java.time.LocalDate
import java.time.YearMonth

enum class Cover { FULL, PARTIAL, NONE }

/** Which dates the uploaded statements cover, per account. */
class Coverage(spans: List<Span>) {
    private val byAccount: Map<String, List<Pair<LocalDate, LocalDate>>> = spans.groupBy { it.account }.mapValues { (_, list) ->
        val merged = mutableListOf<Pair<LocalDate, LocalDate>>()
        for (s in list.sortedBy { it.from }) {
            val last = merged.lastOrNull()
            if (last != null && !s.from.isAfter(last.second.plusDays(1))) merged[merged.lastIndex] = last.first to maxOf(last.second, s.to)
            else merged.add(s.from to s.to)
        }
        merged
    }

    val start: LocalDate? = spans.minOfOrNull { it.from }
    val end: LocalDate? = spans.maxOfOrNull { it.to }

    fun covered(account: String, day: LocalDate) = byAccount[account].orEmpty().any { !day.isBefore(it.first) && !day.isAfter(it.second) }

    /** Full only when every account in view has the whole month. */
    fun month(m: YearMonth): Cover {
        val first = m.atDay(1)
        val last = m.atEndOfMonth()
        var any = false
        var all = byAccount.isNotEmpty()
        for (ranges in byAccount.filterKeys { !it.contains("${GPay.WALLET}:") && !it.contains("/${Cards.PREFIX}") }.values.also { all = all && it.isNotEmpty() }) {
            if (ranges.any { !it.first.isAfter(last) && !it.second.isBefore(first) }) any = true
            if (ranges.none { !it.first.isAfter(first) && !it.second.isBefore(last) }) all = false
        }
        return if (all) Cover.FULL else if (any) Cover.PARTIAL else Cover.NONE
    }

    /** As [month] being full, with every credit card covered too: anything carried forward needs that. */
    fun whole(m: YearMonth): Boolean = month(m) == Cover.FULL && byAccount.filterKeys { it.contains("/${Cards.PREFIX}") }.values
        .all { ranges -> ranges.any { !it.first.isAfter(m.atDay(1)) && !it.second.isBefore(m.atEndOfMonth()) } }

    /** Accounts whose next statement should be out by [today], each with the first day it lacks. */
    fun due(today: LocalDate): List<Pair<String, LocalDate>> = byAccount.mapNotNull { (account, ranges) ->
        val end = ranges.lastOrNull()?.second ?: return@mapNotNull null
        val card = account.contains("/${Cards.PREFIX}")
        val late = if (card) !end.plusMonths(1).isAfter(today) else end.isBefore(today.withDayOfMonth(1).minusDays(1))
        if (late) account to end.plusDays(1) else null
    }.sortedBy { it.second }

    /** Stretches with no statement between two uploaded ones. */
    fun gaps(): List<Span> = byAccount.flatMap { (account, ranges) ->
        ranges.zipWithNext { a, b -> Span(account, a.second.plusDays(1), b.first.minusDays(1)) }
    }.sortedBy { it.from }
}

object Ledger {
    /** Oldest first. Within a day the running balance gives the order. */
    fun ordered(txns: List<Txn>): List<Txn> =
        txns.groupBy { it.account }.values.flatMap { account ->
            var last: Long? = null
            account.groupBy { it.date }.toSortedMap().values.flatMap { day ->
                val left = day.sortedWith(compareBy({ it.seq }, { it.id })).toMutableList()
                val out = mutableListOf<Txn>()
                // The bank's own order settles it; working it out from balances is for records without one.
                if (left.all { it.seq > 0 }) {
                    last = left.last().balance
                    return@flatMap left
                }
                while (left.isNotEmpty()) {
                    val next = left.firstOrNull { it.balance - it.amount == last }
                        ?: left.firstOrNull { t -> left.none { o -> o !== t && o.balance == t.balance - t.amount } }
                        ?: left.first()
                    left.remove(next); out.add(next); last = next.balance
                }
                out
            }
        }.sortedBy { it.date }
}
