package com.jithintm.sift.core

import java.time.LocalDate
import java.time.YearMonth

/** What a month brings in and takes out, and how a change would move it. Nothing here is saved. */
object WhatIf {
    data class Base(val income: Long, val spend: Long, val months: List<YearMonth>)

    /** The middle month of the last three that statements cover fully, looking back a year. */
    fun base(items: List<Item>, coverage: Coverage, today: LocalDate): Base? {
        val months = (0L..12L).map { YearMonth.from(today).minusMonths(it) }.filter { coverage.month(it) == Cover.FULL }.take(3)
        if (months.isEmpty()) return null
        val totals = months.map { Insights.totals(items, coverage, it) }
        fun middle(values: List<Long>) = values.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }
        return Base(middle(totals.map { it.income }), middle(totals.map { it.spent }), months)
    }

    /** A repeating amount as a monthly one. */
    fun monthly(amount: Long, every: Every): Long = amount * every.perYear / 12

    /**
     * What is left each month. [raise] and [emi] are monthly. [changed] replaces repeating payments,
     * each given as its monthly amount before and after.
     */
    fun left(income: Long, spend: Long, raise: Long = 0, emi: Long = 0, changed: List<Pair<Long, Long>> = emptyList()): Long =
        income + raise - spend - emi - changed.sumOf { it.second - it.first }
}
