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

/** "Split every payment to this place this way", made from one payment and applied to later ones. */
data class SplitRule(val payee: String, val mode: Split.Mode, val people: List<String>, val typed: Map<String, String>, val since: java.time.LocalDate) {
    fun body(): Map<String, Any> = mapOf("mode" to mode.name, "people" to people, "parts" to people.map { typed[it].orEmpty() }, "since" to since.toEpochDay())

    companion object {
        fun of(r: Record): SplitRule? {
            val mode = Split.Mode.entries.firstOrNull { it.name == r.str("mode") } ?: return null
            val people = r.list("people")
            return SplitRule(r.id, mode, people, people.zip(r.list("parts")).toMap(), java.time.LocalDate.ofEpochDay(r.long("since")))
        }
    }
}

object SplitRules {
    private fun prefix(txn: String) = "auto|$txn|"

    /**
     * The shares that rules add to payments which have none. Their ids come from the payment and the
     * person, so two phones doing this make one share, not two, and their stamp of 1 loses to anything
     * done by hand. A payment that ever had an automatic share is left alone, so removing one sticks.
     */
    fun shares(items: List<Item>, rules: Map<String, SplitRule>, records: Map<String, Record>, author: String): List<Record> {
        if (rules.isEmpty()) return emptyList()
        val done = records.values.filter { it.kind == Kind.SHARE && it.id.startsWith("auto|") }.mapTo(mutableSetOf()) { it.id.substringBeforeLast('|') + "|" }
        return items.flatMap { item ->
            val rule = rules[item.payee]
            if (rule == null || item.txn.amount >= 0 || !item.txn.date.isAfter(rule.since) || item.shares.isNotEmpty() ||
                item.category == Categories.LENT || prefix(item.id) in done) return@flatMap emptyList<Record>()
            Split.shares(-item.txn.amount - item.refunded, rule.people, rule.mode, rule.typed).orEmpty().map { (person, amount) ->
                Record(Kind.SHARE, prefix(item.id) + person.lowercase(), 1, author, mapOf("txn" to item.id, "person" to person, "amount" to amount, "paid" to false))
            }
        }
    }

    /**
     * Makes two names one person: what to save, each as a record id and its new body, or null to remove
     * it. Shares of one payment in the same state are added together.
     */
    fun merge(records: Collection<Record>, from: String, into: String): List<Triple<String, String, Map<String, Any>?>> {
        fun isFrom(name: String) = name.equals(from, true)
        val live = records.filter { !it.deleted }
        val out = mutableListOf<Triple<String, String, Map<String, Any>?>>()
        val shares = live.filter { it.kind == Kind.SHARE }
        val grown = mutableMapOf<String, Long>()
        for (share in shares.filter { isFrom(it.str("person")) }) {
            val other = shares.firstOrNull { it.str("person").equals(into, true) && it.str("txn") == share.str("txn") && it.flag("paid") == share.flag("paid") }
            if (other == null) out.add(Triple(Kind.SHARE, share.id, share.body + ("person" to into)))
            else {
                grown[other.id] = (grown[other.id] ?: other.long("amount")) + share.long("amount")
                out.add(Triple(Kind.SHARE, share.id, null))
            }
        }
        grown.forEach { (id, amount) -> out.add(Triple(Kind.SHARE, id, shares.first { it.id == id }.body + ("amount" to amount))) }
        for (record in live.filter { it.kind == Kind.SPLIT_RULE }) {
            val rule = SplitRule.of(record) ?: continue
            if (rule.people.none(::isFrom)) continue
            val people = rule.people.map { if (isFrom(it) || it.equals(into, true)) into else it }.distinct()
            val typed = people.associateWith { name ->
                val parts = rule.people.filter { (if (isFrom(it)) into else it).equals(name, true) }.mapNotNull { rule.typed[it]?.toBigDecimalOrNull() }
                if (parts.isEmpty()) "" else parts.reduce { a, b -> a + b }.toPlainString()
            }
            out.add(Triple(Kind.SPLIT_RULE, record.id, rule.copy(people = people, typed = typed).body()))
        }
        return out
    }
}
