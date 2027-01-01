package com.jithintm.sift.core

import java.time.LocalDate
import kotlin.math.abs

/** One payment in a Google Pay statement. [amount] is negative for money paid. */
data class GPayRow(val date: LocalDate, val name: String, val amount: Long, val ref: String, val method: String) {
    val lite: Boolean get() = method.replace(" ", "").contains("UPILite", true)
    val card: Boolean get() = method.replace(" ", "").contains("CreditCard", true)
    /** Last four digits of the account behind the payment. */
    val digits: String get() = Regex("""(\d{4})\s*$""").find(method)?.groupValues?.get(1).orEmpty()
}

data class GPayStatement(val from: LocalDate, val to: LocalDate, val rows: List<GPayRow>)

data class GPayImport(
    val records: List<Record>,
    /** UPI Lite payments that are new: no bank statement lists these. */
    val added: Int, val moneyOut: Long, val duplicates: Int,
    /** Paid from a bank account and already there from its statement. */
    val inBank: Int,
    /** Paid from a bank account whose statement has not been added. */
    val missing: Int,
    val card: Int,
)

/**
 * Google Pay's transaction statement. Bank payments in it repeat the bank's own statement, so only
 * UPI Lite payments, which no bank lists, are taken from it.
 */
object GPay {
    const val WALLET = "UPILITE"
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val date = """(\d{1,2})\s*([A-Za-z]{3})[a-z]*\s*,?\s*(\d{4})"""
    private val head = Regex("""^$date\s+(.+?)\s*(?:₹|Rs\.?|INR)\s*([\d,]+(?:\.\d{1,2})?)$""")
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
        val banked = existing.values.filter { it.kind == Kind.TXN && !it.deleted && !it.str("account").startsWith("$WALLET:") }
            .joinToString("|") { (it.str("narration") + "|" + it.str("ref")).replace(" ", "") }
        var added = 0; var out = 0L; var duplicates = 0; var inBank = 0; var missing = 0; var card = 0
        val inDay = mutableMapOf<LocalDate, Int>()
        val wallets = mutableSetOf<String>()
        for (r in statement.rows) {
            if (!r.lite) {
                // Card payments wait for card statements: counting them beside the card bill would double them.
                if (r.card) card++ else if (r.ref.isNotEmpty() && r.ref in banked) inBank++ else missing++
                continue
            }
            val account = "$WALLET:${r.digits.ifEmpty { "0000" }}"
            wallets.add(account)
            val id = Importer.hash("lite|${r.ref.ifEmpty { "${r.date}|${r.amount}|${r.name}" }}")
            val old = existing["${Kind.TXN}/$id"]
            if (old != null && !old.deleted) { duplicates++; continue }
            added++
            if (r.amount < 0) out -= r.amount
            records.add(Record(Kind.TXN, id, now, author, mapOf("account" to account, "date" to r.date.toEpochDay(),
                "narration" to "UPI-${r.name.replace('-', ' ')}-LITE-${r.ref}", "ref" to r.ref, "amount" to r.amount, "balance" to 0L,
                "seq" to inDay.merge(r.date, 1, Int::plus)!!)))
        }
        for (account in wallets) {
            if (existing["${Kind.ACCOUNT}/$account"]?.deleted != false) records.add(Record(Kind.ACCOUNT, account, now, author, mapOf("name" to "UPI Lite")))
            records.add(Record(Kind.STATEMENT, "$account|${statement.from}|${statement.to}", now, author,
                mapOf("account" to account, "from" to statement.from.toEpochDay(), "to" to statement.to.toEpochDay())))
        }
        return GPayImport(records, added, out, duplicates, inBank, missing, card)
    }
}
