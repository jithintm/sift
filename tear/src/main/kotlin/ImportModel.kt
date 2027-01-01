import com.jithintm.sift.core.*
import dev.tear.host.*
import dev.tear.host.json.JsonValue
import java.time.LocalDate

/** One account's true history, uploaded as overlapping date ranges in any order. */
class ImportModel : Model<ImportModel.Account>("import", "overlapping uploads", 8, ::Account) {
    class Account : Model.App {
        private val start = LocalDate.of(2026, 1, 1)
        private val truth = mutableListOf<Row>()
        private var records = mapOf<String, Record>()
        private val days = mutableSetOf<Int>()
        private var balance = 10_000L

        override fun choices(): List<Choice> = buildList {
            // Build the history first: a few amounts, few days, so that rows repeat and balances come back.
            if (days.isEmpty()) {
                val day = truth.lastOrNull()?.let { (it.date.toEpochDay() - start.toEpochDay()).toInt() } ?: 0
                for (amount in listOf(-200, -100, 100, 200)) {
                    add(op("pay", "day" to day, "amount" to amount))
                    if (day < 3) add(op("pay", "day" to day + 1, "amount" to amount))
                }
            }
            if (truth.isNotEmpty()) for (from in 0..3) for (to in from..3) add(op("upload", "from" to from, "to" to to))
        }

        override fun run(action: JsonValue) {
            if (action.op == "pay") {
                balance += action.arg("amount")
                truth.add(Row(start.plusDays(action.arg("day").toLong()), "x", "", action.arg("amount").toLong(), balance))
                return
            }
            val from = action.arg("from"); val to = action.arg("to")
            val rows = truth.filter { it.date >= start.plusDays(from.toLong()) && it.date <= start.plusDays(to.toLong()) }
            if (rows.isEmpty()) return
            val statement = Statement("HDFC", "1234", rows.first().date, rows.last().date, rows, emptyList(), true)
            records = records + Importer.plan(statement, "HDFC:1234", records, "d", 1).records.associateBy { it.key }
            days.addAll(from..to)
        }

        override fun invariants() {
            val want = truth.filter { (it.date.toEpochDay() - start.toEpochDay()).toInt() in days }
            val got = Ledger.ordered(Snapshot(records.values).txns)
            fun bag(l: List<Triple<LocalDate, Long, Long>>) = l.groupingBy { it }.eachCount()
            assertCond(bag(got.map { Triple(it.date, it.amount, it.balance) }) == bag(want.map { Triple(it.date, it.amount, it.balance) }),
                "each-payment-once", "have ${got.size}, want ${want.size}")
            if (want.isNotEmpty()) assertCond(got.last().balance == want.last().balance, "latest-balance",
                "shows ${got.last().balance}, account has ${want.last().balance}: ${got.map { "${it.date.dayOfMonth}:${it.amount}>${it.balance}" }}")
        }
    }
}
