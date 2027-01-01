package com.jithintm.sift.core

import java.time.LocalDate
import kotlin.math.abs

/** One payment in a Google Pay statement. [amount] is negative for money paid. */
data class GPayRow(val date: LocalDate, val name: String, val amount: Long, val ref: String, val method: String, val time: Int = -1) {
    val lite: Boolean get() = method.replace(" ", "").contains("UPILite", true)
    val card: Boolean get() = method.replace(" ", "").contains("CreditCard", true)
    /** Last four digits of the account behind the payment. */
    val digits: String get() = Regex("""(\d{4})\s*$""").find(method)?.groupValues?.get(1).orEmpty()
}

data class GPayStatement(val from: LocalDate, val to: LocalDate, val rows: List<GPayRow>)

data class GPayImport(
    val records: List<Record>,
    /** New UPI Lite and card payments: no bank statement lists these. */
    val added: Int, val moneyOut: Long, val duplicates: Int,
    /** Paid from a bank account and already there from its statement. */
    val inBank: Int,
    /** Paid from a bank account whose statement has not been added. */
    val missing: Int,
    /** How many of [added] were paid by card. */
    val card: Int,
    /** Payments already saved that now get their time of day. */
    val timed: Int = 0,
)

/**
 * Google Pay's transaction statement. Bank payments in it repeat the bank's own statement, so only
 * UPI Lite and card payments, which no bank lists one by one, are taken from it.
 */
object GPay {
    const val WALLET = "UPILITE"
    const val CARD = "GPAYCARD"
    /** Whether a payment came from Google Pay and not from a bank account's statement. */
    fun own(account: String) = account.startsWith("$WALLET:") || account.startsWith("$CARD:") || account.startsWith(Cards.PREFIX)
    /** HDFC and others collect a card bill about this long after closing it. */
    private const val BILL_LAG = 18L
    /** A bill holds about a month of payments, so one older than this was settled some other way. */
    private const val BILL_REACH = 55L

    /**
     * How much of each card bill paid from a bank is for card payments already listed one by one, so
     * that they are not counted twice. A bill for an uploaded card statement is all listed. Otherwise
     * bills cover the oldest Google Pay card payments first.
     */
    fun covered(txns: List<Txn>, spans: List<Span> = emptyList()): Map<String, Long> {
        val paid = txns.filter { it.account.startsWith("$CARD:") && it.amount < 0 }.sortedBy { it.date }
        val statements = spans.filter { it.account.startsWith(Cards.PREFIX) && it.due > 0 }
        if (paid.isEmpty() && statements.isEmpty()) return emptyMap()
        val left = paid.map { -it.amount }.toLongArray()
        return txns.filter { it.amount < 0 && !own(it.account) && Categories.isCardBill(it.narration) }.sortedBy { it.date }.associate { bill ->
            val named = Regex("""[Xx*]{4,}(\d{4})""").find(bill.narration)?.groupValues?.get(1)
            val itemised = statements.any {
                (named == null || it.account.endsWith(named)) && kotlin.math.abs(-bill.amount - it.due) <= 100 &&
                    bill.date.isAfter(it.to) && !bill.date.isAfter(it.to.plusDays(40))
            }
            var room = -bill.amount
            if (!itemised) for (i in paid.indices) {
                if (paid[i].date > bill.date.minusDays(BILL_LAG)) break
                if (paid[i].date < bill.date.minusDays(BILL_REACH)) continue
                val take = minOf(room, left[i]); left[i] -= take; room -= take
            }
            bill.id to if (itemised) -bill.amount else -bill.amount - room
        }
    }
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val date = """(\d{1,2})\s*([A-Za-z]{3})[a-z]*\s*,?\s*(\d{4})"""
    private val head = Regex("""^$date\s+(.+?)\s*(?:₹|Rs\.?|INR)\s*([\d,]+(?:\.\d{1,2})?)$""")
    private val clock = Regex("""^\s*(\d{1,2}):(\d{2})\s*([AP])\.?M""", RegexOption.IGNORE_CASE)
    private val period = Regex("""$date\s*[-–]\s*$date""")
    private val reference = Regex("""(?:reference\s*number|Transaction\s*ID)\s*:\s*([A-Za-z0-9-]+)""", RegexOption.IGNORE_CASE)
    private val method = Regex("""(?:Paid\s*by|Received\s*in)\s*(.*(?:Bank|Card|Lite).*)$""", RegexOption.IGNORE_CASE)

    private fun day(d: String, m: String, y: String): LocalDate? = (months.indexOf(m.lowercase()) + 1).takeIf { it > 0 }
        ?.let { runCatching { LocalDate.of(y.toInt(), it, d.toInt()) }.getOrNull() }

    /** Words of each page, made into lines of text. */
    fun lines(pages: List<List<Word>>): List<String> = pages.flatMap { words ->
        val out = mutableListOf<MutableList<Word>>()
        for (w in words.sortedWith(compareBy({ it.y }, { it.x }))) {
            val last = out.lastOrNull()
            if (last != null && abs(last[0].y - w.y) < 3f) last.add(w) else out.add(mutableListOf(w))
        }
        out.map { l -> l.sortedBy { it.x }.joinToString(" ") { it.text } }
    }

    fun matches(lines: List<String>): Boolean = lines.take(12).joinToString("").replace(" ", "").let {
        it.contains("Transactionstatement", true) && (it.contains("GooglePay", true) || it.contains("Transactiondetails", true))
    }

    fun parse(lines: List<String>): GPayStatement {
        val rows = mutableListOf<GPayRow>()
        var open = false
        for (line in lines) {
            val h = head.find(line.trim())
            if (h != null) {
                val (d, m, y, what, amount) = h.destructured
                val on = day(d, m, y)
                val text = what.trim()
                val paid = Regex("""^Paid\s*to\s*(.+)$""", RegexOption.IGNORE_CASE).find(text)
                val got = Regex("""^Received\s*from\s*(.+)$""", RegexOption.IGNORE_CASE).find(text)
                val paise = parseMoney(amount)
                // Top-ups and transfers between one's own accounts are not spending.
                open = on != null && paise != null && (paid != null || got != null)
                if (open) rows.add(GPayRow(on!!, (paid ?: got)!!.groupValues[1].trim(), if (paid != null) -paise!! else paise!!, "", ""))
                continue
            }
            if (!open) continue
            clock.find(line)?.let {
                val (hour, minute, half) = it.destructured
                val at = (hour.toInt() % 12 + if (half.equals("p", true)) 12 else 0) * 60 + minute.toInt()
                if (rows.last().time < 0) rows[rows.lastIndex] = rows.last().copy(time = at)
            }
            reference.find(line)?.let { if (rows.last().ref.isEmpty()) rows[rows.lastIndex] = rows.last().copy(ref = it.groupValues[1]) }
            method.find(line)?.let { if (rows.last().method.isEmpty()) rows[rows.lastIndex] = rows.last().copy(method = it.groupValues[1].trim()) }
        }
        if (rows.isEmpty()) throw UnreadableStatement("No payments were found in this Google Pay statement.")
        val span = lines.take(12).firstNotNullOfOrNull { period.find(it) }?.destructured?.let { (d, m, y, d2, m2, y2) ->
            day(d, m, y)?.let { a -> day(d2, m2, y2)?.let { a to it } }
        }
        return GPayStatement(span?.first ?: rows.minOf { it.date }, span?.second ?: rows.maxOf { it.date }, rows)
    }

    fun plan(statement: GPayStatement, existing: Map<String, Record>, author: String, now: Long): GPayImport {
        val records = mutableListOf<Record>()
        // The reference may sit anywhere in the narration, even across a wrap, so look for it as text.
        val bankTxns = existing.values.filter { it.kind == Kind.TXN && !it.deleted && !own(it.str("account")) }
        val banked = bankTxns
            .joinToString("|") { (it.str("narration") + "|" + it.str("ref")).replace(" ", "") }
        var timed = 0
        fun id(r: GPayRow) = Importer.hash("${if (r.card) "card" else "lite"}|${r.ref.ifEmpty { "${r.date}|${r.amount}|${r.name}" }}")
        // Card payments an uploaded card statement already has, other than ones this statement saved itself.
        val mine = statement.rows.filter { it.card }.map(::id).toSet()
        val onCard = existing.values.filter { it.kind == Kind.TXN && !it.deleted && it.str("account").startsWith(Cards.PREFIX) && it.id !in mine }.toMutableList()
        /** The same record with the time of day, when it had none. */
        fun withTime(record: Record, time: Int) {
            if (time < 0 || "time" in record.body) return
            timed++
            records.add(record.copy(updated = maxOf(now, record.updated + 1), author = author, body = record.body + ("time" to time.toLong())))
        }
        var added = 0; var out = 0L; var duplicates = 0; var inBank = 0; var missing = 0; var card = 0
        val inDay = mutableMapOf<LocalDate, Int>()
        val wallets = mutableSetOf<String>()
        val cards = mutableSetOf<String>()
        for (r in statement.rows) {
            if (!r.lite && !r.card) {
                if (r.ref.isNotEmpty() && r.ref in banked) {
                    inBank++
                    bankTxns.firstOrNull { r.ref in (it.str("narration") + "|" + it.str("ref")).replace(" ", "") }?.let { withTime(it, r.time) }
                } else missing++
                continue
            }
            val kind = if (r.card) "CARD" else "LITE"
            val account = "${if (r.card) CARD else WALLET}:${r.digits.ifEmpty { "0000" }}"
            (if (r.card) cards else wallets).add(account)
            val id = id(r)
            val old = existing["${Kind.TXN}/$id"]
            if (old != null && !old.deleted) { duplicates++; withTime(old, r.time); continue }
            if (r.card) {
                fun apart(it: Record) = kotlin.math.abs(it.long("date") - r.date.toEpochDay())
                val known = onCard.filter { it.long("amount") == r.amount && apart(it) <= 2 }.minByOrNull(::apart)
                if (known != null) { onCard.remove(known); duplicates++; continue }
            }
            added++
            if (r.card) card++
            if (r.amount < 0) out -= r.amount
            records.add(Record(Kind.TXN, id, now, author, mapOf("account" to account, "date" to r.date.toEpochDay(),
                "narration" to "UPI-${r.name.replace('-', ' ')}-$kind-${r.ref}", "ref" to r.ref, "amount" to r.amount, "balance" to 0L,
                "seq" to inDay.merge(r.date, 1, Int::plus)!!) + if (r.time >= 0) mapOf("time" to r.time.toLong()) else emptyMap()))
        }
        // No covered dates for the card: Google Pay sees only part of what was spent on it.
        for (account in cards) if (existing["${Kind.ACCOUNT}/$account"]?.deleted != false)
            records.add(Record(Kind.ACCOUNT, account, now, author, mapOf("name" to "Credit card")))
        for (account in wallets) {
            if (existing["${Kind.ACCOUNT}/$account"]?.deleted != false) records.add(Record(Kind.ACCOUNT, account, now, author, mapOf("name" to "UPI Lite")))
            records.add(Record(Kind.STATEMENT, "$account|${statement.from}|${statement.to}", now, author,
                mapOf("account" to account, "from" to statement.from.toEpochDay(), "to" to statement.to.toEpochDay())))
        }
        return GPayImport(records, added, out, duplicates, inBank, missing, card, timed)
    }
}
