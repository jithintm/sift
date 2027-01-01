package com.jithintm.sift.core

import java.time.LocalDate
import kotlin.math.abs

/** A word on a page. [y] grows downwards. */
data class Word(val text: String, val x: Float, val y: Float, val right: Float)

class UnreadableStatement(message: String) : Exception(message)

val BANKS = listOf("HDFC", "SBI", "IDFC", "Federal", "Other")

/**
 * Reads a bank statement table from the positions of its words. The columns are found from the
 * headings, and every row is checked against the running balance, so one reader serves several banks.
 */
object Parser {
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val numeric = Regex("""^(\d{1,2})[/.-](\d{1,2})[/.-](\d{2}|\d{4})$""")
    private val named = Regex("""^(\d{1,2})[ -]([A-Za-z]{3,9})[ ,-]+(\d{2}|\d{4})$""")
    private val moneyWord = Regex("""^-?[\d,]*\d\.\d{2}(?i:\s?\(?(cr|dr)\)?)?$""")

    private fun makeDate(d: String, m: Int, y: String): LocalDate? =
        runCatching { LocalDate.of(y.toInt().let { if (y.length == 2) 2000 + it else it }, m, d.toInt()) }.getOrNull()

    /** A date starting at word [i], and how many words it took. */
    private fun dateAt(line: List<Word>, i: Int): Pair<LocalDate, Int>? {
        numeric.find(line[i].text)?.destructured?.let { (d, m, y) -> makeDate(d, m.toInt(), y)?.let { return it to 1 } }
        for (n in 1..3) {
            if (i + n > line.size) break
            val text = line.subList(i, i + n).joinToString(" ") { it.text }
            val (d, m, y) = named.find(text)?.destructured ?: continue
            val month = months.indexOf(m.take(3).lowercase()) + 1
            if (month > 0) makeDate(d, month, y)?.let { return it to n }
        }
        return null
    }

    private class Amount(val value: Long, val word: Word)

    private fun money(w: Word): Amount? {
        val t = w.text.trim()
        val dr = t.contains("dr", true)
        val v = parseMoney(t.replace(Regex("""(?i)\s?\(?(cr|dr)\)?$"""), "")) ?: return null
        return Amount(if (dr) -abs(v) else v, w)
    }

    private fun lines(words: List<Word>): List<List<Word>> {
        val out = mutableListOf<MutableList<Word>>()
        for (w in words.sortedWith(compareBy({ it.y }, { it.x }))) {
            val last = out.lastOrNull()
            if (last != null && abs(last[0].y - w.y) < 3f) last.add(w) else out.add(mutableListOf(w))
        }
        return out.map { l -> l.sortedBy { it.x } }
    }

    private class Columns(val debitRight: Float, val creditRight: Float)

    private fun columns(line: List<Word>): Columns? {
        fun find(vararg names: String) = line.firstOrNull { w -> names.any { w.text.trim('(', ')', '.').startsWith(it, ignoreCase = true) } }
        find("Narration", "Description", "Particulars", "Details", "Transaction", "Remarks") ?: return null
        find("Date", "Txn", "Tran") ?: return null
        val debit = find("Withdrawal", "Debit", "Dr") ?: return null
        val credit = find("Deposit", "Credit", "Cr") ?: return null
        val balance = find("Balance", "Closing") ?: return null
        // Amounts are right aligned under their headings.
        val starts = listOf(debit.x, credit.x, balance.x).sorted()
        fun right(from: Float): Float {
            val end = starts.firstOrNull { it > from } ?: Float.MAX_VALUE
            return line.filter { it.x >= from && it.x < end }.maxOf { it.right }
        }
        return Columns(right(debit.x), right(credit.x))
    }

    private class Pending(
        val date: LocalDate, val amounts: List<Amount>, val y: Float, val left: Float, val refLeft: Float, val textRight: Float,
    ) {
        /** Narration and reference pieces with their height, to be joined top to bottom. */
        val narration = mutableListOf<Pair<Float, String>>()
        val ref = StringBuilder()
        var bottom = y
        var top = y
    }

    fun detectBank(header: String): String {
        val h = header.uppercase()
        return when {
            "HDFC" in h -> "HDFC"
            "STATE BANK" in h || "SBIN0" in h -> "SBI"
            "IDFC" in h || "IDFB0" in h -> "IDFC"
            "FEDERAL" in h || "FDRL0" in h -> "Federal"
            else -> "Other"
        }
    }

    fun parse(pages: List<List<Word>>): Statement {
        var cols: Columns? = null
        val header = StringBuilder()
        val pending = mutableListOf<Pending>()
        var summary: List<Long>? = null
        var opening: Long? = null
        var inSummary = false
        for (page in pages) {
            var current: Pending? = null
            val loose = mutableListOf<List<Word>>() // Lines above a row that may belong to it.
            val onPage = mutableListOf<Pending>()
            for (line in lines(page)) {
                val text = line.joinToString(" ") { it.text }
                if (columns(line)?.also { cols = it } != null) { current = null; loose.clear(); continue }
                if (cols == null) { header.appendLine(text); continue }
                if (text.contains("STATEMENT SUMMARY", ignoreCase = true)) { inSummary = true; current = null; continue }
                if (inSummary) {
                    val numbers = line.mapNotNull { parseMoney(it.text) }
                    if (summary == null && numbers.size >= 4) summary = numbers
                    continue
                }
                if (text.contains("opening balance", ignoreCase = true)) {
                    line.mapNotNull(::money).lastOrNull()?.let { opening = it.value }
                    continue
                }
                // The date sits first, or second after a serial number.
                val at = (0..1).firstOrNull { it < line.size && (it == 0 || line[0].text.all(Char::isDigit)) && dateAt(line, it) != null }
                val found = at?.let { dateAt(line, it) }
                var end = line.size
                while (end > 0 && (moneyWord.matches(line[end - 1].text) || line[end - 1].text.uppercase() in setOf("-", "CR", "DR"))) end--
                val amounts = line.drop(end).filter { moneyWord.matches(it.text) }.mapNotNull(::money)
                if (found != null && amounts.size >= 2) {
                    val start = at + found.second
                    val middle = mutableListOf<Word>()
                    var i = start
                    var valueDate: Word? = null
                    while (i < end) {
                        val d = dateAt(line.subList(0, end), i)
                        if (d != null) { valueDate = line[i]; i += d.second } else middle.add(line[i++])
                    }
                    val last = middle.lastOrNull()
                    val ref = last?.takeIf { middle.size > 1 && it.text.length >= 6 && it.text.count(Char::isDigit) * 2 > it.text.length }
                    val words = if (ref == null) middle else middle.dropLast(1)
                    val textRight = listOfNotNull(amounts.first().word.x, valueDate?.takeIf { v -> words.any { it.x < v.x } }?.x).min()
                    val row = Pending(found.first, amounts, line.first().y,
                        words.firstOrNull()?.x ?: line[at].right, ref?.x ?: textRight, textRight)
                    row.narration.add(row.y to words.joinToString(" ") { it.text })
                    ref?.let { row.ref.append(it.text) }
                    // Some banks print the first part of a description above the dated line.
                    while (loose.isNotEmpty() && row.top - loose.last().first().y < 14f) {
                        val above = loose.removeAt(loose.lastIndex)
                        if (above.all { it.x >= row.left - 4 && it.x < row.textRight }) {
                            row.top = above.first().y
                            row.narration.add(row.top to above.joinToString(" ") { it.text })
                        }
                    }
                    loose.clear()
                    onPage.add(row)
                    current = row
                } else if (found == null || amounts.isEmpty()) {
                    val row = current
                    val wraps = row != null && line.first().y - row.bottom < 20f && line.all { it.x >= row.left - 6 && it.x < row.textRight }
                    if (wraps) {
                        // Banks wrap in the middle of words, so the pieces are joined without a space.
                        row!!.narration.add(line.first().y to line.filter { it.x < row.refLeft - 2 }.joinToString(" ") { it.text })
                        row.ref.append(line.filter { it.x >= row.refLeft - 2 }.joinToString("") { it.text })
                        row.bottom = line.first().y
                    } else {
                        current = null
                        loose.add(line)
                    }
                }
            }
            pending.addAll(onPage)
        }
        val c = cols ?: throw UnreadableStatement("This doesn't look like a bank account statement: the table headings were not found.")
        if (pending.isEmpty()) throw UnreadableStatement("No transactions were found in this statement.")

        // Some banks list the newest first. Keep whichever direction agrees with the balances.
        fun agreements(list: List<Pending>) = list.zipWithNext().count { (a, b) ->
            val diff = b.amounts.last().value - a.amounts.last().value
            b.amounts.dropLast(1).any { abs(it.value) == abs(diff) && it.value != 0L }
        }
        val ordered = if (agreements(pending.asReversed()) > agreements(pending)) pending.asReversed() else pending

        val s = summary
        var mismatches = 0
        var previous: Long? = s?.first() ?: opening
        val rows = ordered.map { p ->
            val balance = p.amounts.last().value
            val candidates = p.amounts.dropLast(1).takeLast(2)
            val delta = previous?.let { balance - it }
            // The running balance decides the direction; the column is only the fallback.
            val agreed = candidates.firstOrNull { delta != null && it.value != 0L && abs(it.value) == abs(delta) }
            val signed = if (agreed != null) delta!! else {
                if (delta != null) mismatches++
                val used = candidates.lastOrNull { it.value != 0L } ?: candidates.last()
                val credit = abs(used.word.right - c.creditRight) < abs(used.word.right - c.debitRight)
                if (credit) abs(used.value) else -abs(used.value)
            }
            previous = balance
            val narration = p.narration.sortedBy { it.first }.joinToString("") { it.second }.trim()
            Row(p.date, narration, p.ref.toString(), signed, balance)
        }

        val warnings = mutableListOf<String>()
        var reconciled = mismatches == 0
        if (mismatches > 0) warnings.add("$mismatches transaction(s) don't add up with the running balance. A row may be missing or misread.")
        if (s != null && s.first() + rows.sumOf { it.amount } != s.last()) {
            reconciled = false
            warnings.add("The transactions don't add up to the statement's closing balance.")
        }

        val head = header.toString()
        val account = Regex("""(?i)(?:account|a/c)\s*(?:no|number|num)?\b[^\dXx*\n]{0,8}([\dXx*]{6,})""")
            .find(head)?.groupValues?.get(1)?.takeLast(4)?.takeIf { it.all(Char::isDigit) } ?: ""
        val period = Regex("""(?i)(?:from|period)\D{0,12}?(\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4})\s*(?:to|-)\s*:?\s*(\d{1,2}[/.-]\d{1,2}[/.-]\d{2,4})""")
            .find(head)?.let { m ->
                fun day(t: String) = numeric.find(t)?.destructured?.let { (d, mo, y) -> makeDate(d, mo.toInt(), y) }
                val from = day(m.groupValues[1])
                val to = day(m.groupValues[2])
                if (from != null && to != null && !from.isAfter(to)) from to to else null
            }
        val first = rows.minOf { it.date }
        val last = rows.maxOf { it.date }
        return Statement(detectBank(head), account, minOf(period?.first ?: first, first), maxOf(period?.second ?: last, last), rows, warnings, reconciled)
    }
}
