package com.jithintm.sift.core

import java.time.DayOfWeek
import java.time.YearMonth

/** Patterns in day-to-day spending. */
class Habits(
    /** Payments made on each day of the week, Monday first. Counted, not summed, so one big purchase is no habit. */
    val weekdays: List<Long>,
    /** The part of the day with most payments, and its share in percent. Only some statements give a time. */
    val time: Pair<String, Int>?,
) {
    /** The day that clearly stands out, with twice the payments of an average one. */
    val busiest: DayOfWeek? get() {
        val total = weekdays.sum()
        val top = weekdays.indices.maxBy { weekdays[it] }
        return if (total >= ENOUGH && weekdays[top] * 7 >= total * 2) DayOfWeek.of(top + 1) else null
    }

    companion object {
        /** Rent and loan instalments fall on whatever day the date lands on, which is no habit. */
        private val fixed = setOf("Rent", "EMI & loans")

        /** Fewer payments than this say nothing about a day or a time. */
        private const val ENOUGH = 8

        fun of(items: List<Item>): Habits {
            val daily = items.filter { it.spend > 0 && it.category !in fixed }
            val weekdays = (1..7).map { d -> daily.count { it.txn.date.dayOfWeek.value == d }.toLong() }
            val timed = daily.filter { it.txn.time >= 0 }
            val time = timed.takeIf { it.size >= ENOUGH }?.groupingBy { part(it.txn.time) }?.eachCount()?.maxByOrNull { it.value }
            return Habits(weekdays, time?.let { it.key to it.value * 100 / timed.size })
        }

        private fun part(minutes: Int) = when (minutes / 60) {
            in 5..11 -> "in the morning"
            in 12..16 -> "in the afternoon"
            in 17..20 -> "in the evening"
            else -> "at night"
        }

        /** The month's spend over the days of it that statements cover, or null when none are. */
        fun perDay(items: List<Item>, month: YearMonth, covered: (java.time.LocalDate) -> Boolean): Long? {
            val days = (1..month.lengthOfMonth()).count { covered(month.atDay(it)) }
            return if (days == 0) null else items.filter { it.month == month }.sumOf { it.spend } / days
        }
    }
}
