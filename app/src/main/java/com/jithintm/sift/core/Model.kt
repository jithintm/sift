package com.jithintm.sift.core

import java.time.LocalDate
import java.time.YearMonth

data class Row(val date: LocalDate, val narration: String, val ref: String, val amount: Long, val balance: Long)

/** [account] is the last four digits, or "" when none was printed. */
data class Statement(
    val bank: String,
    val account: String,
    val from: LocalDate,
    val to: LocalDate,
    val rows: List<Row>,
    val warnings: List<String>,
    /** False when the amounts do not add up with the balances, so the user must confirm. */
    val reconciled: Boolean,
)

/** [amount] is negative for money going out. [account] is "BANK:last4". */
data class Txn(
    val id: String,
    val account: String,
    val date: LocalDate,
    val narration: String,
    val ref: String,
    val amount: Long,
    val balance: Long,
    /** Place within its day as the bank printed it, from 1; 0 when not recorded. */
    val seq: Int = 0, /** Minutes after midnight, or -1: only Google Pay gives a time. */ val time: Int = -1,
)

data class Share(val id: String, val txn: String, val person: String, val amount: Long, val paid: Boolean)

data class AccountInfo(val id: String, val name: String, val holder: String) {
    val bank: String get() = id.substringBefore(':')
    val digits: String get() = id.substringAfter(':')
    val label: String get() = name.ifEmpty { "$bank ··$digits" }
}

/** The dates one uploaded statement covers. */
data class Span(val account: String, val from: LocalDate, val to: LocalDate, /** For a card statement, what will be collected for it. */ val due: Long = 0, val dueOn: LocalDate? = null)

data class Trip(val id: String, val name: String, val from: LocalDate?, val to: LocalDate?, val budget: Long, val inBudget: Boolean)

/** One profile, read from its records. */
class Snapshot(records: Collection<Record>) {
    private val live = records.filter { !it.deleted }.groupBy { it.kind }
    private fun of(kind: String) = live[kind].orEmpty()
    private fun values(kind: String) = of(kind).associate { it.id to it.str("v") }

    val txns = of(Kind.TXN).map {
        Txn(it.id, it.str("account"), LocalDate.ofEpochDay(it.long("date")), it.str("narration"), it.str("ref"), it.long("amount"), it.long("balance"), it.long("seq").toInt(),
            if ("time" in it.body) it.long("time").toInt() else -1)
    }
    val spans = of(Kind.STATEMENT).map { Span(it.str("account"), LocalDate.ofEpochDay(it.long("from")), LocalDate.ofEpochDay(it.long("to")), it.long("due"), it.long("dueOn").takeIf { d -> d != 0L }?.let(LocalDate::ofEpochDay)) }
    val accounts = of(Kind.ACCOUNT).associate { it.id to AccountInfo(it.id, it.str("name"), it.str("holder")) }
    val categoryOf = values(Kind.CATEGORY_OF)
    val notes = values(Kind.NOTE)
    val tags = of(Kind.TAGS).associate { it.id to it.list("v") }
    val outside = of(Kind.OUTSIDE).filter { it.flag("v") }.map { it.id }.toSet()
    val tripOf = values(Kind.TRIP_OF)
    val refunds = values(Kind.REFUND)
    val awaiting = of(Kind.AWAIT).map { it.id }.toSet()
    val shares = of(Kind.SHARE).map { Share(it.id, it.str("txn"), it.str("person"), it.long("amount"), it.flag("paid")) }
    val reviewed = of(Kind.REVIEWED).map { it.id }.toSet()
    /** Left unsorted on purpose, so no longer asked about. */
    val skipped = of(Kind.REVIEWED).filter { it.flag("skipped") }.map { it.id }.toSet()
    val rules = values(Kind.RULE)
    val words = values(Kind.WORD)
    val aliases = values(Kind.ALIAS)
    /** Categories the user added, name to parent ("" for none). */
    val categories = of(Kind.CATEGORY).associate { it.id to it.str("parent") }
    /** Pictures picked for categories, name to icon key. */
    val icons = of(Kind.CATEGORY).filter { it.str("icon").isNotEmpty() }.associate { it.id to it.str("icon") }
    val budgets = of(Kind.BUDGET).associate { it.id to it.long("v") }.filterValues { it > 0 }
    val rolls = of(Kind.BUDGET).filter { "since" in it.body }.associate { it.id to Roll(Budgets.monthAt(it.long("since")), it.long("carry")) }
    val sharedBudgets = of(Kind.SHARED_BUDGET).filter { it.long("v") > 0 }
    val trips = of(Kind.TRIP).map {
        fun day(n: String) = it.long(n).takeIf { v -> v != 0L }?.let(LocalDate::ofEpochDay)
        Trip(it.id, it.str("name"), day("from"), day("to"), it.long("budget"), it.flag("inBudget"))
    }
    val splitRules = of(Kind.SPLIT_RULE).mapNotNull(SplitRule::of).associateBy { it.payee }
    val fixed = of(Kind.FIXED).filter { it.flag("v") }.map { it.id }.toSet()
    val goals = of(Kind.GOAL).map(Goal::of)
    val goalOf = values(Kind.GOAL_OF)
    val worth = of(Kind.WORTH).map { Worth(it.id.substringBeforeLast('|'), LocalDate.ofEpochDay(it.long("day")), it.long("value"), it.flag("loan")) }
    val notBills = of(Kind.NOT_BILL).map { it.id }.toSet()

    /** The covered dates, keyed the same way as [Item.accountKey]. */
    fun spansFor(profile: String) = spans.map { it.copy(account = "$profile/${it.account}") }
}

/** A transaction with everything known about it. */
data class Item(
    val profile: String,
    val txn: Txn,
    val payee: String,
    val category: String,
    val tags: List<String>,
    val note: String = "",
    val outside: Boolean = false,
    val trip: Trip? = null,
    val shares: List<Share> = emptyList(),
    /** Money that came back for this payment through linked refunds. */
    val refunded: Long = 0,
    /** For a card bill, the part that is for card payments listed on their own. */
    val covered: Long = 0,
    /** For a refund, the payment it belongs to. */
    val refundOf: String? = null,
    val reviewed: Boolean = false,
    /** The user expects money back for this payment. */
    val awaiting: Boolean = false,
    val skipped: Boolean = false,
    val chosen: Boolean = false,
) {
    val id: String get() = txn.id
    /** One bank account of one profile. */
    val accountKey: String get() = "$profile/${txn.account}"
    val month: YearMonth get() = YearMonth.from(txn.date)
    private val moves: Boolean get() = category in Categories.ignored

    /** What the user spent: the payment less other people's shares and refunds. */
    val spend: Long
        get() = if (txn.amount >= 0 || moves || category == Categories.INVEST) 0
        else (-txn.amount - shares.sumOf { it.amount } - refunded - covered).coerceAtLeast(0)
    val invested: Long get() = if (txn.amount < 0 && category == Categories.INVEST) -txn.amount else 0
    val income: Long get() = if (txn.amount <= 0 || moves || refundOf != null) 0 else txn.amount
    /** The part of the spend that counts against monthly budgets. */
    val budgeted: Long get() = if (outside || (trip != null && !trip.inBudget)) 0 else spend
}

/** A word on a page. [y] grows downwards. */
data class Word(val text: String, val x: Float, val y: Float, val right: Float)

class UnreadableStatement(message: String) : Exception(message)
