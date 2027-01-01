import com.jithintm.sift.core.*
import dev.tear.host.*
import dev.tear.host.json.JsonValue
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * A fixed sum on the same day each month, moved to the next working day for weekends and sometimes
 * a holiday or two, is one monthly repeat. So are two such sums to the same company.
 */
class RepeatModel : Model<RepeatModel.Bank>("repeats", "monthly debits are found", 9, ::Bank) {
    class Bank : Model.App {
        private var day = 0
        private var second = false
        private val late = mutableListOf<Int>()

        override fun choices(): List<Choice> = buildList {
            if (day == 0) for (d in listOf(1, 5, 7, 15, 28, 29, 30, 31)) for (two in 0..1) add(op("start", "day" to d, "two" to two))
            else if (late.size < 8) for (days in 0..2) add(op("month", "late" to days))
        }

        override fun run(action: JsonValue) {
            if (action.op == "start") { day = action.arg("day"); second = action.arg("two") == 1 }
            else late.add(action.arg("late"))
        }

        override fun invariants() {
            // Four short months can be exactly what a 28-day debit looks like, so judge from the fifth.
            if (late.size < 5) return
            val dates = late.mapIndexed { i, extra ->
                val month = LocalDate.of(2026, 1, 1).plusMonths(i.toLong())
                var d = month.withDayOfMonth(minOf(day, month.lengthOfMonth()))
                while (d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY) d = d.plusDays(1)
                d.plusDays(extra.toLong())
            }
            val sums = if (second) listOf(-1_000_000L, -3_800_000L) else listOf(-1_000_000L)
            val items = dates.flatMapIndexed { i, d ->
                sums.map { Item("p", Txn("$i$it", "HDFC:1", d, "ACH D- GROWW", "", it, 0), "Groww", Categories.INVEST, emptyList()) }
            }
            val coverage = Coverage(listOf(Span("p/HDFC:1", LocalDate.of(2026, 1, 1), dates.last())))
            val found = Insights.recurring(items, coverage)
            val text = "day $day, paid ${dates.map { "${it.monthValue}/${it.dayOfMonth}" }}, found ${found.map { "${it.amount}:${it.every}" }}"
            assertCond(found.size == sums.size && found.all { it.every == Every.MONTH }, "monthly-repeats-found", text)
            // The next one is expected in the following month, on or a little after the usual day. Dates
            // that were all equally late can't be told from a later usual day, so a few days are allowed.
            for (r in found) {
                val next = (1L..24L).map { r.expected(it) }.first { it > dates.last().plusDays(5) }
                val month = LocalDate.of(2026, 1, 1).plusMonths(late.size.toLong())
                val usual = month.withDayOfMonth(minOf(day, month.lengthOfMonth()))
                val off = java.time.temporal.ChronoUnit.DAYS.between(usual, next)
                assertCond(off in 0..4, "next-date", "$text; expects $next, usual day is $usual")
            }
        }
    }
}
