package com.jithintm.sift.core

import java.time.YearMonth

/** A budget whose unused money moves on: counted from [since], starting with [carry]. */
data class Roll(val since: YearMonth, val carry: Long)

data class Alert(val name: String, val used: Long, val limit: Long, val over: Boolean) {
    fun key(m: YearMonth) = "$m|$name|${if (over) 100 else 80}"
}

object Budgets {
    fun monthIndex(m: YearMonth): Long = m.year * 12L + m.monthValue - 1
    fun monthAt(index: Long): YearMonth = YearMonth.of((index / 12).toInt(), (index % 12).toInt() + 1)

    /**
     * What is left over for [m] from the months before it. Only a month that statements cover in full
     * can add to it or draw it down, and spending more than was there is not carried on.
     */
    fun carry(limit: Long, roll: Roll, m: YearMonth, used: (YearMonth) -> Long, full: (YearMonth) -> Boolean): Long {
        var left = roll.carry
        var month = roll.since
        while (month < m) {
            if (full(month)) left = (limit + left - used(month)).coerceAtLeast(0)
            month = month.plusMonths(1)
        }
        return left
    }

    /** The budgets that have reached four fifths of their limit, or passed it. */
    fun alerts(limits: Map<String, Long>, used: (String) -> Long): List<Alert> = limits.mapNotNull { (name, limit) ->
        val spent = used(name)
        if (limit <= 0 || spent * 5 < limit * 4) null else Alert(name, spent, limit, spent > limit)
    }
}
