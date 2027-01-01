package com.jithintm.sift.core

import java.security.MessageDigest

data class Import(val records: List<Record>, val added: Int, val duplicates: Int, val moneyOut: Long, val moneyIn: Long)

object Importer {
    fun hash(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(12).joinToString("") { "%02x".format(it) }

    /**
     * The id of a row depends only on what the bank printed, so the same payment gets the same id on
     * every upload and every phone. The narration is left out because it can wrap differently between
     * downloads; rows that otherwise look identical are told apart by counting them.
     */
    fun ids(account: String, rows: List<Row>): List<String> {
        val seen = mutableMapOf<String, Int>()
        return rows.map { r ->
            val base = "$account|${r.date}|${r.amount}|${r.balance}"
            val n = seen.merge(base, 1, Int::plus)!!
            hash("$base|$n")
        }
    }

    /** The records an upload adds to a profile that already has [existing] records. */
    fun plan(statement: Statement, account: String, existing: Map<String, Record>, author: String, now: Long): Import {
        val records = mutableListOf<Record>()
        var duplicates = 0
        var out = 0L
        var into = 0L
        val inDay = mutableMapOf<java.time.LocalDate, Int>()
        statement.rows.zip(ids(account, statement.rows)).forEach { (r, id) ->
            val seq = inDay.merge(r.date, 1, Int::plus)!!
            val old = existing["${Kind.TXN}/$id"]
            if (old != null && !old.deleted) { duplicates++; return@forEach }
            if (r.amount < 0) out -= r.amount else into += r.amount
            records.add(Record(Kind.TXN, id, now, author, mapOf("account" to account, "date" to r.date.toEpochDay(),
                "narration" to r.narration, "ref" to r.ref, "amount" to r.amount, "balance" to r.balance, "seq" to seq)))
        }
        val added = records.size
        if (existing["${Kind.ACCOUNT}/$account"]?.deleted != false) records.add(Record(Kind.ACCOUNT, account, now, author))
        records.add(Record(Kind.STATEMENT, "$account|${statement.from}|${statement.to}", now, author,
            mapOf("account" to account, "from" to statement.from.toEpochDay(), "to" to statement.to.toEpochDay())))
        return Import(records, added, duplicates, out, into)
    }
}
