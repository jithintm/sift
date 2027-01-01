package com.jithintm.sift.core

import java.time.temporal.ChronoUnit
import kotlin.math.abs

object Resolve {
    /**
     * Every transaction of one profile, newest first, with the user's choices applied. [all] is every
     * profile in view: a trip or a refund link may join payments of two of them.
     */
    fun items(profile: String, s: Snapshot, all: Collection<Snapshot> = listOf(s)): List<Item> {
        val shares = s.shares.groupBy { it.txn }
        val trips = all.flatMap { it.trips }.associateBy { it.id }
        val amounts = all.flatMap { it.txns }.associate { it.id to it.amount }
        val links = all.fold(emptyMap<String, String>()) { m, x -> m + x.refunds }.filter { (credit, debit) -> credit in amounts && debit in amounts }
        val refunded = links.entries.groupBy({ it.value }, { amounts.getValue(it.key) }).mapValues { (debit, back) -> back.sum().coerceAtMost((-amounts.getValue(debit)).coerceAtLeast(0)) }
        val wallet = all.flatMap { it.spans }.filter { it.account.startsWith("${GPay.WALLET}:") }
        val covered = GPay.covered(s.txns, s.spans)
        return Ledger.ordered(s.txns).asReversed().map { t ->
            val payee = Categories.payee(t.narration, s.aliases)
            val auto = Categories.of(t, payee, s.rules, s.words)
            val chosen = s.categoryOf[t.id]?.takeIf { it.isNotEmpty() }
            val moved = t.narration.startsWith("UPI-LITE-", true) && wallet.any { !t.date.isBefore(it.from) && !t.date.isAfter(it.to) }
            Item(profile, t, payee, chosen ?: when {
                moved -> Categories.SELF
                // A card pays shops, so a name that reads like a person's is not a transfer.
                (t.account.startsWith("${GPay.CARD}:") || t.account.startsWith(Cards.PREFIX)) && auto.category == Categories.TRANSFERS -> Categories.OTHER
                else -> auto.category
            }, (auto.tags + s.tags[t.id].orEmpty()).distinct(),
                note = s.notes[t.id].orEmpty(), outside = t.id in s.outside, trip = trips[s.tripOf[t.id]],
                shares = shares[t.id].orEmpty(), refunded = refunded[t.id] ?: 0, covered = covered[t.id] ?: 0, refundOf = links[t.id],
                reviewed = t.id in s.reviewed, awaiting = t.id in s.awaiting, skipped = t.id in s.skipped && chosen == null && payee !in s.rules, chosen = chosen != null || payee in s.rules)
        }
    }

    private val longNumber = Regex("""\d{10,}""")

    /**
     * Finds money moved between the accounts in view and marks both sides as a self transfer. The same
     * amount is not enough: the two narrations must share a reference number, or one must name the
     * other account. Categories the user picked are left alone.
     */
    fun markTransfers(items: List<Item>): List<Item> {
        val credits = items.filter { it.txn.amount > 0 }.groupBy { it.txn.amount }
        val used = mutableSetOf<String>()
        val moved = mutableSetOf<Pair<String, String>>()
        fun names(a: Item, b: Item): Boolean {
            val digits = b.txn.account.substringAfter(':')
            return digits.length == 4 && Regex("[Xx*]{2,}$digits(?!\\d)").containsMatchIn(a.txn.narration)
        }
        for (out in items.filter { it.txn.amount < 0 }) {
            val refs = longNumber.findAll(out.txn.narration + " " + out.txn.ref).map { it.value }.toSet()
            val into = credits[-out.txn.amount]?.firstOrNull { c ->
                (c.txn.account != out.txn.account || c.profile != out.profile) && (c.profile to c.id) !in moved && c.id !in used &&
                    abs(ChronoUnit.DAYS.between(out.txn.date, c.txn.date)) <= 2 &&
                    (longNumber.findAll(c.txn.narration + " " + c.txn.ref).any { it.value in refs } || names(out, c) || names(c, out))
            } ?: continue
            used.add(into.id)
            moved.add(out.profile to out.id)
            moved.add(into.profile to into.id)
        }
        return items.map { if ((it.profile to it.id) in moved && !it.chosen) it.copy(category = Categories.SELF) else it }
    }
}
