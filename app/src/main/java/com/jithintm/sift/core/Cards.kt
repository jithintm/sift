package com.jithintm.sift.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** One line of a card statement. [amount] is negative for a purchase. [payment] settles an earlier bill. */
data class CardRow(val date: LocalDate, val time: Int, val name: String, val amount: Long, val payment: Boolean)

data class CardStatement(
    val card: String, val digits: String, val from: LocalDate, val to: LocalDate, val rows: List<CardRow>,
    /** What the bank will collect for this statement, in whole rupees. */
    val due: Long,
    /** The rows add up to the statement's own totals. */
    val checked: Boolean,
    /** When the bank collects it. */
    val dueOn: LocalDate? = null,
)

data class CardImport(
    val records: List<Record>,
    val added: Int, val moneyOut: Long, val duplicates: Int,
    /** Purchases Google Pay had already listed, now filed under the card. */
    val claimed: Int,
    val refunds: Int,
)

/** HDFC Bank credit card statements. */
object Cards {
    const val PREFIX = "CARD:"
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private const val DAY = """(\d{1,2})\s*([A-Za-z]{3})[a-z]*\s*,?\s*(\d{4})"""
    private val period = Regex("""Billing\s*Period\s*$DAY\s*[-–]\s*$DAY""", RegexOption.IGNORE_CASE)
    private val number = Regex("""(?:Card\s*No\.?|Number)\D{0,6}\d{4,6}[Xx*]{4,}(\d{4})""", RegexOption.IGNORE_CASE)
    // Date | time, description, reward points, then "+" for money back, the rupee sign and the amount.
    private val row = Regex("""^(\d{2})/(\d{2})/(\d{4})\s*\|?\s*(\d{2}):(\d{2})\s+(.+?)\s+(?:[+-]\s*\d+\s+)?(\+\s*)?(?:[^\d\s+]\s?)?([\d,]+\.\d{2})(?:\s+\S)?$""")
    private val dueDate = Regex("""[\d,]+\.\d{2}\s+$DAY\s*$""")
    private val money = Regex("""[\d,]+\.\d{2}""")
    private val city = Regex("""\s*(BENGALURU|BANGALORE|MUMBAI|GURGAON|GURUGRAM|NEW ?DELHI|DELHI|CHENNAI|HYDERABAD|PUNE|KOCHI|ERNAKULAM|KOLKATA|NOIDA)\s*$""", RegexOption.IGNORE_CASE)

    private fun day(d: String, m: String, y: String): LocalDate? = (months.indexOf(m.lowercase()) + 1).takeIf { it > 0 }
        ?.let { runCatching { LocalDate.of(y.toInt(), it, d.toInt()) }.getOrNull() }

    fun matches(lines: List<String>): Boolean = lines.take(30).joinToString("").replace(" ", "").let {
        it.contains("CreditCardStatement", true) && it.contains("BillingPeriod", true)
    }

    /** "EMI ABC*CHAIPOINTPune" is Chaipoint. */
    private fun shop(text: String): String = text.trim().removePrefix("EMI ").substringAfter('*').replace(city, "").replace('-', ' ').trim().ifEmpty { text.trim() }

    fun parse(lines: List<String>): CardStatement {
        val all = lines.joinToString("\n")
        val span = period.find(all)?.destructured?.let { (d, m, y, d2, m2, y2) -> day(d, m, y)?.let { a -> day(d2, m2, y2)?.let { a to it } } }
        val rows = lines.mapNotNull { line ->
            val g = row.find(line.trim())?.groupValues ?: return@mapNotNull null
            val date = runCatching { LocalDate.of(g[3].toInt(), g[2].toInt(), g[1].toInt()) }.getOrNull() ?: return@mapNotNull null
            val paise = parseMoney(g[8]) ?: return@mapNotNull null
            val back = g[7].isNotBlank()
            val what = g[6]
            val payment = back && Regex("AUTOPAY|PAYMENT|THANK ?YOU|NETBANKING|BBPS|NEFT|IMPS", RegexOption.IGNORE_CASE).containsMatchIn(what)
            CardRow(date, g[4].toInt() * 60 + g[5].toInt(), shop(what), if (back) paise else -paise, payment)
        }
        if (span == null || rows.isEmpty()) throw UnreadableStatement("This card statement could not be read. Only HDFC Bank card statements are supported so far.")
        // Previous dues, payments received, purchases and charges in one line, at times followed by the total due.
        val totals = lines.asSequence().filter { '+' in it }.map { l -> money.findAll(l).mapNotNull { parseMoney(it.value) }.toList() }.firstOrNull { it.size == 4 || it.size == 5 }
        val bought = rows.filter { it.amount < 0 }.sumOf { -it.amount }
        val back = rows.filter { it.amount > 0 }.sumOf { it.amount }
        val checked = totals != null && back == totals[1] && bought == totals[2] + totals[3]
        val due = totals?.let { it.getOrNull(4) ?: ((it[0] - it[1] + it[2] + it[3] + 50) / 100 * 100).coerceAtLeast(0) } ?: 0
        val title = lines.firstNotNullOfOrNull { Regex("""^(?:DUPLICATE\s+)?(.*?)\s*Credit\s*Card\s*Statement""", RegexOption.IGNORE_CASE).find(it.trim()) }
        return CardStatement(title?.groupValues?.get(1).orEmpty().ifBlank { "HDFC" }, number.find(all)?.groupValues?.get(1) ?: "0000",
            span.first, span.second, rows, due, checked,
            // Printed beside the minimum due, after the statement's period has ended.
            lines.firstNotNullOfOrNull { l -> dueDate.find(l.trim())?.destructured?.let { (d, m, y) -> day(d, m, y) }?.takeIf { it.isAfter(span.second) } })
    }

    private fun near(a: LocalDate, b: LocalDate) = abs(ChronoUnit.DAYS.between(a, b)) <= 2

    fun plan(statement: CardStatement, existing: Map<String, Record>, author: String, now: Long): CardImport {
        val account = "$PREFIX${statement.digits}"
        val txns = existing.values.filter { it.kind == Kind.TXN && !it.deleted }
        fun date(r: Record) = LocalDate.ofEpochDay(r.long("date"))
        val ids = statement.rows.mapIndexed { i, r ->
            val nth = statement.rows.take(i).count { it.date == r.date && it.time == r.time && it.amount == r.amount && it.name == r.name }
            Importer.hash("card|${statement.digits}|${r.date}|${r.time}|${r.amount}|${r.name}|$nth")
        }
        // Google Pay rows an earlier import filed under this card remember which card line they were.
        val claims = txns.filter { it.str("account") == account && "cardId" in it.body }.associateBy { it.str("cardId") }
        val listed = txns.filter { it.str("account").startsWith("${GPay.CARD}:") }.toMutableList()
        val records = mutableListOf<Record>()
        var added = 0; var out = 0L; var duplicates = 0; var claimed = 0; var refunds = 0
        val saved = mutableListOf<Triple<String, CardRow, String>>()
        statement.rows.forEachIndexed { i, r ->
            if (r.payment) return@forEachIndexed
            val id = ids[i]
            val mine = existing["${Kind.TXN}/$id"]?.takeIf { !it.deleted }
            fun same(it: Record) = it.long("amount") == r.amount && near(date(it), r.date)
            // Only the very same line counts as saved already: the same sum a day later is another payment.
            val earlier = mine ?: claims[id]
            val fromPay = if (earlier == null) listed.filter(::same).minByOrNull { abs(ChronoUnit.DAYS.between(date(it), r.date)) } else null
            if (earlier != null) { duplicates++; saved.add(Triple(earlier.id, r, earlier.str("narration"))); return@forEachIndexed }
            if (fromPay != null) {
                listed.remove(fromPay)
                claimed++
                records.add(fromPay.copy(updated = maxOf(now, fromPay.updated + 1), author = author, body = fromPay.body + mapOf("account" to account, "cardId" to id)))
                saved.add(Triple(fromPay.id, r, fromPay.str("narration")))
                return@forEachIndexed
            }
            added++
            if (r.amount < 0) out -= r.amount
            val narration = "UPI-${r.name}-CARD-${statement.digits}"
            saved.add(Triple(id, r, narration))
            records.add(Record(Kind.TXN, id, now, author, mapOf("account" to account, "date" to r.date.toEpochDay(), "narration" to narration,
                "ref" to "", "amount" to r.amount, "balance" to 0L, "seq" to i + 1L, "time" to r.time.toLong())))
        }
        // Money back from a shop belongs to the purchase it undoes.
        fun key(name: String) = name.lowercase().filter { it.isLetterOrDigit() }
        val purchases = saved.filter { it.second.amount < 0 }
        // How much of each purchase has already come back, so a second refund goes to the next one.
        val returned = mutableMapOf<String, Long>()
        for ((id, r, _) in saved.filter { it.second.amount > 0 }) {
            val linked = existing["${Kind.REFUND}/$id"]?.takeUnless { it.deleted }?.str("v") ?: continue
            returned[linked] = (returned[linked] ?: 0) + r.amount
        }
        for ((id, r, _) in saved.filter { it.second.amount > 0 }) {
            if (existing["${Kind.REFUND}/$id"] != null) continue
            val bought = purchases.lastOrNull { (pid, p, _) -> key(p.name) == key(r.name) && -p.amount - (returned[pid] ?: 0) >= r.amount && !p.date.isAfter(r.date.plusDays(1)) } ?: continue
            refunds++
            returned[bought.first] = (returned[bought.first] ?: 0) + r.amount
            records.add(Record(Kind.REFUND, id, now, author, mapOf("v" to bought.first)))
        }
        if (existing["${Kind.ACCOUNT}/$account"]?.deleted != false)
            records.add(Record(Kind.ACCOUNT, account, now, author, mapOf("name" to "${statement.card} card")))
        records.add(Record(Kind.STATEMENT, "$account|${statement.from}|${statement.to}", now, author,
            mapOf("account" to account, "from" to statement.from.toEpochDay(), "to" to statement.to.toEpochDay(), "due" to statement.due) + statement.dueOn?.let { mapOf("dueOn" to it.toEpochDay()) }.orEmpty()))
        return CardImport(records, added, out, duplicates, claimed, refunds)
    }
}
