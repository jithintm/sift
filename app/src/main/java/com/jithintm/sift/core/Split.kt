package com.jithintm.sift.core

import kotlin.math.roundToLong

/** Works out what each person owes of a payment. Your own part is whatever is left. */
object Split {
    enum class Mode { EQUAL, PERCENT, AMOUNT }

    /**
     * Each person's share in paise, or null while what is typed does not add up. [open] is the part
     * not already settled. Percentages are of [open].
     */
    fun shares(open: Long, people: List<String>, mode: Mode, typed: Map<String, String>): List<Pair<String, Long>>? {
        if (people.isEmpty() || open <= 0) return null
        val out = when (mode) {
            Mode.EQUAL -> people.map { it to open / (people.size + 1) }
            Mode.AMOUNT -> people.map { it to (parseMoney(typed[it].orEmpty()) ?: return null) }
            Mode.PERCENT -> {
                val percents = people.map { typed[it]?.trim()?.toDoubleOrNull() ?: return null }
                if (percents.any { it <= 0 } || percents.sum() > 100.001) return null
                val amounts = percents.map { (open * it / 100).roundToLong() }.toMutableList()
                // Rounding must never add up to more than the payment.
                amounts[amounts.lastIndex] -= (amounts.sum() - open).coerceAtLeast(0)
                people.zip(amounts)
            }
        }
        return out.takeIf { list -> list.all { it.second > 0 } && list.sumOf { it.second } <= open }
    }

    /** [amount] as a percentage of [open], rounded down so that shares never add up to more than 100. */
    fun percent(amount: Long, open: Long): String =
        (amount * 10_000 / open).let { if (it % 100 == 0L) "${it / 100}" else "${it / 100}.${(it % 100).toString().padStart(2, '0')}" }

    /** What the fields start with, so that only the differences have to be typed. */
    fun start(open: Long, people: List<String>, mode: Mode): Map<String, String> = when (mode) {
        Mode.EQUAL -> emptyMap()
        Mode.PERCENT -> (100 / (people.size + 1)).let { each -> people.associateWith { "$each" } }
        Mode.AMOUNT -> (open / (people.size + 1)).let { each -> people.associateWith { "${each / 100}" + if (each % 100 != 0L) ".${(each % 100).toString().padStart(2, '0')}" else "" } }
    }
}
