package com.jithintm.sift

import com.jithintm.sift.core.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

private fun day(m: Int, d: Int) = LocalDate.of(2026, m, d)

class ParserTest {
    private fun line(y: Float, vararg w: Pair<String, Int>) = w.map { (t, x) -> Word(t, x.toFloat(), y, x + t.length * 5f) }
    private fun right(t: String, edge: Int) = t to (edge - t.length * 5)
    private fun page(vararg lines: List<Word>) = listOf(lines.flatMap { it })

    private val hdfcHead = line(100f, "Date" to 30, "Narration" to 160, "Chq./Ref.No." to 292, "Value" to 360, "Dt" to 390,
        "Withdrawal" to 420, "Amt." to 474, "Deposit" to 510, "Amt." to 548, "Closing" to 580, "Balance" to 620)
    private fun hdfc(y: Float, date: String, text: String, amount: String, credit: Boolean, balance: String) =
        line(y, date to 30, text to 75, "000123456" to 285, date to 362, right(amount, if (credit) 568 else 494), right(balance, 650))

    @Test fun hdfc() {
        val s = Parser.parse(page(
            line(30f, "HDFC" to 30, "BANK" to 60),
            line(50f, "Account" to 30, "No" to 75, ":" to 90, "50100012345678" to 100),
            line(60f, "From" to 30, ":" to 60, "01/11/2026" to 70, "To" to 140, ":" to 160, "30/11/2026" to 170),
            hdfcHead,
            hdfc(120f, "01/11/26", "UPI-DOMINOS PIZZA-DOM@HD", "450.00", false, "9,550.00"),
            line(130f, "FC-PAYMENT" to 75),
            hdfc(150f, "02/11/26", "NEFT CR-X-ACME SALARY-Y", "1,00,000.00", true, "1,09,550.00"),
            line(300f, "HDFC" to 30, "BANK" to 60),
            line(320f, "STATEMENT" to 30, "SUMMARY" to 90),
            line(340f, "10,000.00" to 30, "1" to 120, "1" to 160, "450.00" to 200, "1,00,000.00" to 300, "1,09,550.00" to 450),
        ))
        assertEquals("HDFC", s.bank)
        assertEquals("5678", s.account)
        assertEquals(day(11, 1) to day(11, 30), s.from to s.to)
        assertEquals(listOf(-450_00L, 1_00_000_00L), s.rows.map { it.amount })
        assertEquals("UPI-DOMINOS PIZZA-DOM@HDFC-PAYMENT", s.rows[0].narration)
        assertEquals("000123456", s.rows[0].ref)
        assertTrue(s.reconciled)
    }

    @Test fun sbiWithValueDateFirstCreditBeforeDebitAndNamedMonths() {
        val s = Parser.parse(page(
            line(20f, "State" to 30, "Bank" to 60, "of" to 85, "India" to 100),
            line(40f, "Account" to 30, "Number" to 75, ":" to 110, "XXXXXXX4321" to 120),
            line(100f, "Txn" to 30, "Date" to 48, "Value" to 90, "Date" to 118, "Description" to 160, "Ref" to 330, "No." to 348,
                "Credit" to 420, "Debit" to 500, "Balance" to 580),
            line(120f, "1" to 30, "Apr" to 40, "2026" to 58, "1" to 90, "Apr" to 100, "2026" to 118, "TO TRANSFER-UPI/DR/628/SWIGGY" to 160,
                right("200.00", 525), right("800.00", 610)),
            line(140f, "2" to 30, "Apr" to 40, "2026" to 58, "2" to 90, "Apr" to 100, "2026" to 118, "BY TRANSFER" to 160,
                right("50.00", 448), right("850.00", 610)),
        ))
        assertEquals("SBI", s.bank)
        assertEquals("4321", s.account)
        assertEquals(listOf(-200_00L, 50_00L), s.rows.map { it.amount })
        assertEquals("TO TRANSFER-UPI/DR/628/SWIGGY", s.rows[0].narration)
    }

    @Test fun idfcWrapsAboveAndBelowWithCrBalancesNewestFirst() {
        val s = Parser.parse(page(
            line(20f, "IDFC" to 30, "FIRST" to 60, "Bank" to 95),
            line(100f, "Date" to 30, "Value" to 90, "Date" to 118, "Transaction" to 170, "Details" to 230,
                "Withdrawals" to 400, "Deposits" to 480, "Balance" to 560),
            line(120f, "UPI/MOB/6283/ZOM" to 170),
            line(128f, "03" to 30, "Mar" to 44, "26" to 62, "03" to 90, "Mar" to 104, "26" to 122, right("100.00", 455), right("700.00CR", 600)),
            line(136f, "ATO" to 170),
            line(160f, "02" to 30, "Mar" to 44, "26" to 62, "02" to 90, "Mar" to 104, "26" to 122, "SALARY" to 170, right("300.00", 520), right("800.00CR", 600)),
        ))
        assertEquals("IDFC", s.bank)
        assertEquals(listOf(day(3, 2), day(3, 3)), s.rows.map { it.date })
        assertEquals(-100_00L, s.rows[1].amount)
        assertEquals("UPI/MOB/6283/ZOMATO", s.rows[1].narration)
        assertTrue(s.reconciled)
    }

    @Test fun warnsWhenARowIsMissing() {
        val s = Parser.parse(page(hdfcHead, hdfc(120f, "01/11/26", "A", "10.00", false, "90.00"), hdfc(140f, "02/11/26", "B", "10.00", false, "50.00")))
        assertFalse(s.reconciled)
    }

    @Test(expected = UnreadableStatement::class) fun refusesOtherPdfs() { Parser.parse(page(line(10f, "Hello" to 10))) }
}

/** Keeps records the way the database does. */
private class Book {
    val records = mutableMapOf<String, Record>()
    var clock = 0L
    fun put(vararg r: Record) = r.forEach { if (it.beats(records[it.key])) records[it.key] = it }
    fun set(kind: String, id: String, vararg body: Pair<String, Any>) = put(Record(kind, id, ++clock, "me", body.toMap()))
    fun upload(account: String, rows: List<Row>, from: LocalDate = rows.minOf { it.date }, to: LocalDate = rows.maxOf { it.date }): Import {
        val plan = Importer.plan(Statement("HDFC", "1111", from, to, rows, emptyList(), true), account, records, "me", ++clock)
        put(*plan.records.toTypedArray())
        return plan
    }
    val snapshot get() = Snapshot(records.values)
    val items get() = Resolve.items("p", snapshot)
}

class LedgerTest {
    private fun row(m: Int, d: Int, amount: Long, balance: Long, text: String = "x") = Row(day(m, d), text, "", amount, balance)

    private val a = listOf(row(9, 1, -100, 900), row(10, 1, -100, 800))
    private val b = listOf(row(10, 1, -100, 800, "wrapped differently"), row(11, 1, -50, 750))
    private val c = listOf(row(11, 1, -50, 750), row(12, 1, -50, 700))

    @Test fun anyUploadOrderGivesTheSameDataAndKeepsEdits() {
        val results = listOf(listOf(a, b, c), listOf(c, b, a), listOf(c, a, b), listOf(b, c, a)).map { order ->
            val book = Book()
            book.upload("HDFC:1111", order[0])
            val first = book.items.last().id
            book.set(Kind.NOTE, first, "v" to "keep me")
            order.drop(1).forEach { book.upload("HDFC:1111", it) }
            assertEquals("keep me", book.items.first { it.id == first }.note)
            book.items.map { it.id }.sorted()
        }
        assertEquals(1, results.toSet().size)
        assertEquals(4, results[0].size)
    }

    @Test fun identicalLookingPaymentsAreBothKept() {
        val rows = listOf(row(9, 1, -100, 900), row(9, 1, 100, 1000), row(9, 1, -100, 900))
        val book = Book()
        assertEquals(3, book.upload("HDFC:1111", rows).added)
        assertEquals(0, book.upload("HDFC:1111", rows).added)
    }

    @Test fun missingMonthsAreNoDataNotZero() {
        val book = Book()
        book.upload("HDFC:1111", listOf(row(8, 5, -100, 900)), day(8, 1), day(8, 31))
        book.upload("HDFC:1111", listOf(row(12, 5, -100, 800)), day(12, 1), day(12, 31))
        val coverage = Coverage(book.snapshot.spansFor("p"))
        assertEquals(Cover.FULL, coverage.month(YearMonth.of(2026, 8)))
        assertEquals(Cover.NONE, coverage.month(YearMonth.of(2026, 10)))
        assertEquals(listOf(day(9, 1) to day(11, 30)), coverage.gaps().map { it.from to it.to })
    }

    @Test fun aHoleInTheStatementsDoesNotEndASubscription() {
        val book = Book()
        fun month(m: Int) = book.upload("HDFC:1111", listOf(row(m, 5, -649_00, 1000_00L * m, "UPI-NETFLIX-n@ok-x")),
            day(m, 1), YearMonth.of(2026, m).atEndOfMonth())
        listOf(6, 7, 8, 12).forEach(::month)
        val coverage = Coverage(book.snapshot.spansFor("p"))
        val found = Insights.recurring(book.items, coverage).single()
        assertEquals("Netflix", found.payee)
        assertEquals(Every.MONTH, found.every)
        val next = Insights.bills(listOf(found), coverage, YearMonth.of(2027, 1), day(12, 31)).single()
        assertEquals(Due.UPCOMING, next.due)
    }

    @Test fun anUnpaidBillIsOnlyOverdueWhenAStatementShowsIt() {
        val book = Book()
        (6..8).forEach { m ->
            book.upload("HDFC:1111", listOf(row(m, 5, -500_00, 1000_00L * m, "UPI-GYM-g@ok-x")), day(m, 1), YearMonth.of(2026, m).atEndOfMonth())
        }
        val coverage = Coverage(book.snapshot.spansFor("p"))
        val recurring = Insights.recurring(book.items, coverage)
        assertEquals(Due.UNKNOWN, Insights.bills(recurring, coverage, YearMonth.of(2026, 9), day(9, 30)).single().due)
    }
}

class MoneyTest {
    private fun paid(payee: String, rupees: Long, month: Int, date: Int) =
        Item("p", Txn("$payee$month-$date-$rupees", "HDFC:1", day(month, date), "ACH D- $payee", "", -rupees * 100, 0), payee, "Investments", emptyList())
    private val halfYear = Coverage(listOf(Span("p/HDFC:1", day(6, 1), day(11, 30))))

    @Test fun twoSumsToOneCompanyOnTheSameDayAreBothCaught() {
        val items = (8..11).flatMap { m -> listOf(paid("Groww", 25000, m, 2), paid("Groww", 13750, m, 2)) }
        val found = Insights.recurring(items, halfYear)
        assertEquals(listOf(13750_00L, 25000_00L), found.map { it.amount })
        assertTrue(found.all { it.every == Every.MONTH })
    }

    @Test fun aHolidayDelayDoesNotBreakOrShiftTheSchedule() {
        // Due on the 3rd; October was pushed back to the 6th, and the latest to the 5th.
        val items = listOf(paid("Sip", 5000, 8, 3), paid("Sip", 5000, 9, 3), paid("Sip", 5000, 10, 6), paid("Sip", 5000, 11, 5))
        val found = Insights.recurring(items, halfYear).single()
        assertEquals(Every.MONTH, found.every)
        // 3 January 2027 is a Sunday, so the debit is expected on the Monday.
        assertEquals(LocalDate.of(2027, 1, 4), Insights.bills(listOf(found), halfYear, YearMonth.of(2027, 1), day(12, 1)).single().date)
    }

    @Test fun weeklyAndFortnightlySurviveALateDay() {
        val weekly = listOf(1, 8, 18, 22, 29).map { paid("Milk", 500, 10, it) }
        assertEquals(Every.WEEK, Insights.recurring(weekly, Coverage(listOf(Span("p/HDFC:1", day(10, 1), day(10, 31))))).single().every)
        val fortnightly = listOf(paid("Maid", 900, 10, 2), paid("Maid", 900, 10, 16), paid("Maid", 900, 11, 2), paid("Maid", 900, 11, 13))
        assertEquals(Every.FORTNIGHT, Insights.recurring(fortnightly, halfYear).single().every)
    }

    @Test fun bankEntriesAreNamedAndSorted() {
        fun of(text: String): Pair<String, String> {
            val payee = Categories.payee(text)
            return payee to Categories.of(Txn("t", "HDFC:1", day(1, 1), text, "", -100, 0), payee, emptyMap(), emptyMap()).category
        }
        assertEquals("UPI Lite top-up" to "Cash", of("UPI-LITE-123456789012-ADD"))
        assertEquals("Salary" to "Salary", of("ACH C- SAL-ACME SALRY"))
        assertEquals("Credit card bill" to "Bills", of("CC 000000000XXXXXX0000 AUTOPAY SI-TAD"))
        assertEquals("Forex charges" to "Charges", of("RFX 010126BTT00000 USD10.0@90.00"))
        assertEquals("Forex charges" to "Charges", of("010126BTT00000 DPO0000000000000 CGST"))
        assertEquals("Groww", of("UPI-AUTOPAY-GROWW-GROWW@ICICI").first.substringBefore(' '))
        assertEquals("BookMyShow" to "Entertainment", of("UPI-BIGTREEENTERTAINMEN-BOOKMYSHOW@AXB-UTIB0000100-1-UPI"))
    }

    @Test fun moneyLentIsOwedAndNotSpent() {
        val txn = Txn("t", "HDFC:1", day(3, 1), "UPI-RAVI", "", -500_00, 0)
        val item = Item("p", txn, "Ravi", Categories.LENT, emptyList(), shares = listOf(Share("s", "t", "Ravi", 500_00, false)))
        assertEquals(0L, item.spend)
        assertEquals(500_00L, Insights.debts(listOf(item)).single().owed)
    }

    @Test fun cashMachineHasAPlainName() {
        assertEquals("ATM withdrawal", com.jithintm.sift.core.Categories.payee("NWD-416021XXXXXX0000-SAMPLE ATM MUMBAI"))
        assertEquals("ATM withdrawal", com.jithintm.sift.core.Categories.payee("ATM WDL 1234 MG ROAD"))
    }

    private fun book(vararg rows: Pair<String, Long>): Book {
        val book = Book()
        var balance = 100_000_00L
        book.upload("HDFC:1111", rows.mapIndexed { i, (text, amount) -> balance += amount; Row(day(11, i + 1), text, "", amount, balance) })
        return book
    }
    private fun Book.find(text: String) = items.first { it.txn.narration == text }

    @Test fun splitsRefundsTripsAndOutsideBudget() {
        val book = book("UPI-DINNER-d@ok-1" to -900_00, "UPI-SHOP-s@ok-2" to -500_00, "UPI-SHOP-s@ok-3" to 200_00, "UPI-TV-t@ok-4" to -30_000_00,
            "UPI-HOTEL-h@ok-5" to -4_000_00, "UPI-GROWW-g@ok-6" to -1_000_00)
        book.set(Kind.SHARE, "s1", "txn" to book.find("UPI-DINNER-d@ok-1").id, "person" to "Anu", "amount" to 450_00L, "paid" to false)
        book.set(Kind.REFUND, book.find("UPI-SHOP-s@ok-3").id, "v" to book.find("UPI-SHOP-s@ok-2").id)
        book.set(Kind.OUTSIDE, book.find("UPI-TV-t@ok-4").id, "v" to true)
        book.set(Kind.TRIP, "goa", "name" to "Goa", "budget" to 0L, "inBudget" to false)
        book.set(Kind.TRIP_OF, book.find("UPI-HOTEL-h@ok-5").id, "v" to "goa")
        val items = book.items
        assertEquals(450_00L + 300_00 + 30_000_00 + 4_000_00, items.sumOf { it.spend })
        assertEquals(750_00L, items.sumOf { it.budgeted })
        assertEquals(1_000_00L, items.sumOf { it.invested })
        assertEquals(0L, items.sumOf { it.income })
    }

    @Test fun aRefundNeverExceedsItsPurchaseAndShrinksWhatCanBeSplit() {
        val book = book("UPI-SHOP-s@ok-1" to -500_00, "UPI-SHOP-s@ok-2" to 400_00, "UPI-SHOP-s@ok-3" to 400_00)
        val bought = book.find("UPI-SHOP-s@ok-1").id
        book.set(Kind.REFUND, book.find("UPI-SHOP-s@ok-2").id, "v" to bought)
        assertEquals(100_00L, book.find("UPI-SHOP-s@ok-1").spend)
        book.set(Kind.REFUND, book.find("UPI-SHOP-s@ok-3").id, "v" to bought)
        assertEquals(500_00L, book.find("UPI-SHOP-s@ok-1").refunded)
        assertEquals(0L, book.find("UPI-SHOP-s@ok-1").spend)
    }

    @Test fun twoCardRefundsGoToTwoPurchases() {
        val twice = cardLines("2 Mar, 2025 - 1 Apr, 2025", "C0.00 C0.00 + C400.00 + C0.00 =", "C400.00 21 Apr, 2025",
            "04/03/2025| 09:10 ACME TICKETSPUNE C 200.00 l", "05/03/2025| 09:10 ACME TICKETSPUNE C 200.00 l",
            "09/03/2025| 10:00 ACME TICKETSPUNE + C 200.00 l", "10/03/2025| 10:00 ACME TICKETSPUNE + C 200.00 l")
        val plan = Cards.plan(Cards.parse(twice), emptyMap(), "d", 1)
        assertEquals(2, plan.refunds)
        assertEquals(2, plan.records.filter { it.kind == Kind.REFUND }.map { it.str("v") }.toSet().size)
    }

    @Test fun goalMoneyIsSetAsideFromWhatIsFree() {
        val free = Free(1_000_00, day(12, 1), day(11, 1), 0, 0)
        assertEquals(700_00L to 300_00L, Plan.setAside(free, 300_00).let { it.amount to it.goals })
        assertEquals(free, Plan.setAside(free, 0))
    }

    @Test fun partPaymentsAndRepaymentMatching() {
        val book = book("UPI-LUNCH-l@ok-1" to -900_00, "UPI-ANU SHAH-anu@ok-2" to 100_00)
        val lunch = book.find("UPI-LUNCH-l@ok-1").id
        book.set(Kind.SHARE, "s1", "txn" to lunch, "person" to "Anu", "amount" to 300_00L, "paid" to false)
        val match = Insights.repayments(book.items).single()
        assertEquals("Anu", match.person)
        val saved = Insights.repay(Insights.debts(book.items).single(), 100_00) { "s2" }
        assertEquals(listOf(200_00L to false, 100_00L to true), saved.map { it.amount to it.paid })
    }

    @Test fun moneyBetweenOwnAccountsIsNotSpending() {
        val book = Book()
        book.upload("HDFC:1111", listOf(Row(day(11, 1), "UPI-ME-me@ok-628300000009-X", "", -500_00, 1), Row(day(11, 1), "UPI-SHOP-s@ok-628300000010-X", "", -200_00, 2)))
        book.upload("SBI:2222", listOf(Row(day(11, 1), "UPI-ME-me@ok-628300000009-X", "", 500_00, 3), Row(day(11, 1), "UPI-PAL-f@ok-628300000011-X", "", 200_00, 4)))
        val items = Resolve.markTransfers(book.items)
        assertEquals(200_00L, items.sumOf { it.spend })
        assertEquals(200_00L, items.sumOf { it.income })
    }

    @Test fun names() {
        assertEquals("Swiggy", Categories.payee("UPI-SWIGGY LIMITED-swiggy@ybl-x"))
        assertEquals("Ravi Kumar", Categories.payee("TO TRANSFER-UPI/DR/628300000001/RAVI KUMAR/SBIN/ravi@ok"))
        val t = Txn("1", "a", day(1, 1), "UPI-RAHUL-rahul@airtel-HDFC0000001-1", "", -5, 0)
        assertEquals("Transfers", Categories.of(t, "Rahul", emptyMap(), emptyMap()).category)
    }

    @Test fun formatsAndExports() {
        assertEquals("₹1,00,000", rupees(1_00_000_00))
        val book = book("=HYPERLINK(x)" to -100_00)
        assertTrue("\"'=HYPERLINK(x)\"" in Insights.csv(book.items, emptyMap()))
    }

    @Test fun lockedFilesNeedThePassword() {
        val locked = Vault.lock("hello".toByteArray(), "secret")
        assertEquals("hello", Vault.open(locked, "secret")?.decodeToString())
        assertNull(Vault.open(locked, "wrong"))
    }

    @Test fun aPaymentAndItsReturnOnTheFirstDayKeepTheBanksOrder() {
        val day = java.time.LocalDate.of(2026, 1, 2)
        for (first in listOf(-200L, 200L)) {
            val rows = listOf(Row(day, "x", "", first, 10_000 + first), Row(day, "y", "", -first, 10_000))
            val statement = Statement("HDFC", "1", day, day, rows, emptyList(), true)
            val records = Importer.plan(statement, "HDFC:1", emptyMap(), "d", 1).records
            org.junit.Assert.assertEquals(10_000L, Ledger.ordered(Snapshot(records).txns).last().balance)
        }
    }

    @Test fun aDebitPushedPastWeekendsIsStillExpectedOnItsUsualDay() {
        val dates = listOf("2026-01-07", "2026-02-09", "2026-03-09", "2026-04-08").map(java.time.LocalDate::parse)
        val items = dates.mapIndexed { i, d ->
            Item("p", Txn("$i", "HDFC:1", d, "ACH D- GROWW", "", -1_000_000, 0), "Groww", Categories.INVEST, emptyList())
        }
        val found = Insights.recurring(items, Coverage(listOf(Span("p/HDFC:1", dates.first(), dates.last())))).single()
        org.junit.Assert.assertEquals(java.time.LocalDate.parse("2026-05-07"), (1L..24L).map(found::expected).first { it > dates.last().plusDays(5) })
    }

    @Test fun inTogetherATripAndARefundCanSpanTwoProfiles() {
        fun txn(id: String, amount: Long) = Record(Kind.TXN, id, 1, "d", mapOf("account" to "HDFC:$id", "date" to 20_000L, "narration" to id, "amount" to amount, "balance" to 0L))
        fun records(vararg r: Record) = r.associateBy { it.key }.toMutableMap()
        val mine = records(txn("a", -500), Record(Kind.TRIP, "t", 1, "d", mapOf("name" to "Goa")))
        val hers = records(txn("b", -900), txn("c", 200), Record(Kind.TRIP_OF, "b", 1, "d", mapOf("v" to "t")),
            Record(Kind.REFUND, "c", 1, "d", mapOf("v" to "a")))
        val view = com.jithintm.sift.data.View.of(com.jithintm.sift.data.TOGETHER,
            listOf(com.jithintm.sift.data.Profile("1", "Me"), com.jithintm.sift.data.Profile("2", "Her")), mapOf("1" to mine, "2" to hers))
        org.junit.Assert.assertEquals("Goa", view.items.first { it.id == "b" }.trip?.name)
        org.junit.Assert.assertEquals(200L, view.items.first { it.id == "a" }.refunded)
    }

    @Test fun googlePayAddsOnlyUpiLiteAndTurnsTopUpsIntoMoves() {
        val lines = listOf("Transaction statement", "Google Pay", "Transaction statement period Sent Received", "01 July 2026 - 31 July 2026 ₹2,000 ₹0",
            "Date & time Transaction details Amount",
            "01 Jul, 2026 Paid to METRO RAIL ₹40", "08:31 AM UPI reference number: 111111111111", "Paid by UPI Lite | HDFC Bank 1234",
            "02 Jul, 2026 Top-up to UPI Lite ₹2,000", "UPI reference number: 222222222222", "Paid by HDFC Bank 1234",
            "03 Jul, 2026 Paid to Big Shop ₹1,616", "09:05 PM UPI reference number: 333333333333", "Paid by HDFC Bank 1234",
            "04 Jul, 2026 Paid to Fuel ₹2,000", "Transaction ID: abc-1", "Paid by Regalia Gold Credit Card | Visa credit card")
        org.junit.Assert.assertTrue(GPay.matches(lines))
        val statement = GPay.parse(lines)
        val topUp = Record(Kind.TXN, "top", 1, "d", mapOf("account" to "HDFC:1234", "date" to java.time.LocalDate.of(2026, 7, 2).toEpochDay(),
            "narration" to "UPI-LITE-ADD MONEY-222222222222", "ref" to "", "amount" to -200_000L, "balance" to 0L))
        val shop = topUp.copy(id = "shop", body = topUp.body + mapOf("narration" to "UPI-BIG SHOP-x@y-333333333333-UPI", "amount" to -161_600L))
        val plan = GPay.plan(statement, listOf(topUp, shop).associateBy { it.key }, "d", 2)
        org.junit.Assert.assertEquals(listOf(2, 1, 0, 1), listOf(plan.added, plan.inBank, plan.missing, plan.card))
        val all = (listOf(topUp, shop) + plan.records).associateBy { it.key }
        org.junit.Assert.assertEquals(0, GPay.plan(statement, all, "d", 3).added)
        // The time of day reaches both the new UPI Lite row and the bank row it matches, once.
        org.junit.Assert.assertEquals(8 * 60 + 31, statement.rows[0].time)
        org.junit.Assert.assertEquals(0, GPay.plan(statement, all, "d", 3).timed)
        val untimed = all.mapValues { it.value.copy(body = it.value.body - "time") }
        org.junit.Assert.assertTrue(GPay.plan(statement, untimed, "d", 3).timed >= 2)
        val items = Resolve.items("p", Snapshot(all.values))
        org.junit.Assert.assertEquals(4_000L + 200_000L + 161_600L, items.sumOf { it.spend })
    }

    @Test fun onlyANewerPublishedApkIsOffered() {
        fun json(tag: String, url: String = "https://github.com/a/b/releases/download/x/sift.apk", pre: Boolean = false) =
            """{"tag_name":"$tag","prerelease":$pre,"body":"## New\n**Faster**","assets":[{"name":"sift.apk","size":5,"browser_download_url":"$url","digest":"sha256:${"a".repeat(64)}"}]}"""
        org.junit.Assert.assertEquals("New\nFaster", Release.parse(json("v0.10.0"), "0.9.1")!!.notes)
        org.junit.Assert.assertNull(Release.parse(json("v0.3.0"), "0.3.0"))
        org.junit.Assert.assertNull(Release.parse(json("v0.2.9"), "0.3.0"))
        org.junit.Assert.assertNull(Release.parse(json("v1.0.0", pre = true), "0.3.0"))
        org.junit.Assert.assertNull(Release.parse(json("v1.0.0", url = "http://example.com/sift.apk"), "0.3.0"))
    }

    @Test fun channelsPickTheHighestVersionTheyAreAllowed() {
        fun one(tag: String, pre: Boolean, draft: Boolean = false) =
            """{"tag_name":"$tag","prerelease":$pre,"draft":$draft,"assets":[{"name":"s.apk","browser_download_url":"https://github.com/a/b/s.apk"}]}"""
        val list = "[" + listOf(one("v0.3.2", true), one("v0.3.3", true), one("v0.3.1", false), one("v0.9.0", false, draft = true)).joinToString() + "]"
        org.junit.Assert.assertEquals("0.3.1", Release.newest(list, "0.3.0", false)!!.first.version)
        org.junit.Assert.assertEquals("0.3.3", Release.newest(list, "0.3.0", true)!!.first.version)
        org.junit.Assert.assertNull(Release.newest(list, "0.3.3", true))
        // What was saved is read back the same way after a restart, and a promoted build reaches stable.
        org.junit.Assert.assertTrue(Release.parse(Release.newest(list, "0.3.0", true)!!.second, "0.3.0", true)!!.beta)
        org.junit.Assert.assertEquals("0.3.3", Release.newest("[" + one("v0.3.3", false) + "]", "0.3.1", false)!!.first.version)
    }

    @Test fun skippedPaymentsLeaveReviewUntilSorted() {
        val book = book("UPI-SOMEONE-s@ok-1" to -500_00)
        val id = book.find("UPI-SOMEONE-s@ok-1").id
        assertEquals(1, Insights.needsReview(book.items).size)
        book.set(Kind.REVIEWED, id, "v" to true, "skipped" to true)
        assertEquals(0, Insights.needsReview(book.items).size)
        org.junit.Assert.assertTrue(book.find("UPI-SOMEONE-s@ok-1").skipped)
        book.set(Kind.CATEGORY_OF, id, "v" to "Food")
        org.junit.Assert.assertFalse(book.find("UPI-SOMEONE-s@ok-1").skipped)
    }

    @Test fun aCardBillCountsOnlyWhatIsNotAlreadyListed() {
        fun txn(account: String, month: Int, day: Int, paise: Long, text: String) =
            Txn("$account$month$day", account, java.time.LocalDate.of(2026, month, day), text, "", paise, 0)
        val txns = listOf(txn("GPAYCARD:0000", 10, 11, -695_00, "UPI-CAFE-CARD-a"), txn("GPAYCARD:0000", 11, 10, -100_00, "UPI-X-CARD-b"),
            txn("HDFC:1111", 11, 12, -1_000_00, "CC 000111XXXXXX2222 AUTOPAY SI-TAD"))
        // The 10 November payment is too recent to be on the bill collected on the 12th.
        org.junit.Assert.assertEquals(695_00L, GPay.covered(txns).values.single())
        // With the bills in between missing, a much later one leaves the old payment alone.
        val late = listOf(txns[0], txn("HDFC:1111", 12, 20, -1_000_00, "CC 000111XXXXXX2222 AUTOPAY SI-TAD"))
        org.junit.Assert.assertEquals(0L, GPay.covered(late).values.single())
    }

    @Test fun aNameAlreadyOnFileIsSuggested() {
        val known = listOf("Ravi Kumar", "Anu Shah", "Binu")
        org.junit.Assert.assertEquals(listOf("Ravi Kumar"), Names.suggest(known, "Ravi K"))
        org.junit.Assert.assertEquals(listOf("Anu Shah"), Names.suggest(known, "sha"))
        org.junit.Assert.assertEquals(listOf("Binu"), Names.suggest(known, "Binu Thomas"))
        org.junit.Assert.assertEquals("Ravi Kumar", Names.canonical(known, " ravi  kumar "))
        org.junit.Assert.assertEquals("Ravi K", Names.canonical(known, "Ravi K"))
    }

    // Every shop, date and amount here is made up.
    private fun cardLines(period: String, totals: String, vararg rows: String) =
        listOf("DUPLICATE Sample Rewards Credit Card Statement", "Credit Card No. 400000XXXXXX1111", "Billing Period $period", totals) + rows

    private val spring = cardLines("2 Mar, 2025 - 1 Apr, 2025", "C500.00 C525.00 + C900.00 + C0.00 =", "C50.00 21 Apr, 2025",
        "04/03/2025| 09:10 ACME TICKETSPUNE C 200.00 l", "04/03/2025| 00:00 ACME TICKETSPUNE + C 25.00 l",
        "09/03/2025| 13:05 BLUE DINERPUNE + 5 C 150.00 l", "12/03/2025| 07:00 AUTOPAY THANK YOU (Ref# X1) + C 500.00 l",
        "31/03/2025| 20:45 EMI ABC*CHAIPOINTPune C 550.00 l")

    private fun payRow(id: String, day: java.time.LocalDate, paise: Long) = Record(Kind.TXN, id, 1, "d",
        mapOf("account" to "GPAYCARD:0000", "date" to day.toEpochDay(), "narration" to "UPI-Shop-CARD-$id", "ref" to id, "amount" to -paise, "balance" to 0L))

    @Test fun aCardStatementTakesOverGooglePayRowsAndSettlesItsBill() {
        org.junit.Assert.assertTrue(Cards.matches(spring))
        val s = Cards.parse(spring)
        org.junit.Assert.assertTrue(s.checked)
        org.junit.Assert.assertEquals(listOf("1111", "Sample Rewards", 875_00L), listOf(s.digits, s.card, s.due))
        org.junit.Assert.assertEquals("CHAIPOINT", s.rows.last().name)
        org.junit.Assert.assertEquals(java.time.LocalDate.of(2025, 4, 21), s.dueOn)
        // Read on a phone, the total due sits on the same line.
        val joined = Cards.parse(spring.map { if (it.startsWith("C500.00 C525")) "$it C875.00" else it })
        org.junit.Assert.assertTrue(joined.checked && joined.due == 875_00L)
        val pay = payRow("g", java.time.LocalDate.of(2025, 3, 9), 150_00)
        val plan = Cards.plan(s, mapOf(pay.key to pay), "d", 2)
        org.junit.Assert.assertEquals(listOf(3, 1, 1), listOf(plan.added, plan.claimed, plan.refunds))
        val all = (listOf(pay) + plan.records).associateBy { it.key }
        val again = Cards.plan(s, all, "d", 3)
        org.junit.Assert.assertEquals(listOf(0, 0, 4), listOf(again.added, again.claimed, again.duplicates))
        val bill = Record(Kind.TXN, "b", 1, "d", mapOf("account" to "HDFC:2222", "date" to java.time.LocalDate.of(2025, 4, 20).toEpochDay(),
            "narration" to "CC 000400000XXXXXX1111 AUTOPAY SI-TAD", "ref" to "", "amount" to -875_00L, "balance" to 0L))
        val items = Resolve.items("p", Snapshot(all.values + bill))
        org.junit.Assert.assertEquals(0L, items.first { it.id == "b" }.spend)
        org.junit.Assert.assertEquals(200_00L - 25_00L + 150_00L + 550_00L, items.sumOf { it.spend })
    }

    @Test fun theSameSumDaysApartIsTwoPayments() {
        val first = Cards.plan(Cards.parse(spring), emptyMap(), "d", 1).records.associateBy { it.key }
        // The next statement has another 550, two days after the last one of this statement.
        val next = Cards.parse(cardLines("2 Apr, 2025 - 1 May, 2025", "C875.00 C875.00 + C550.00 + C0.00 =",
            "02/04/2025| 20:45 ABC*CHAIPOINTPune C 550.00 l"))
        org.junit.Assert.assertEquals(1, Cards.plan(next, first, "d", 2).added)
    }

    @Test fun googlePayAndCardStatementsWorkInEitherOrder() {
        val day = java.time.LocalDate.of(2025, 3, 9)
        fun row(ref: String, on: java.time.LocalDate) = GPayRow(on, "Blue Diner", -150_00, ref, "Sample Credit Card 1111")
        fun statement(vararg rows: GPayRow) = GPayStatement(day, day.plusDays(5), rows.toList())
        val card = Cards.plan(Cards.parse(spring), emptyMap(), "d", 1).records.associateBy { it.key }
        // Card first: the payment is there already, a second one two days later is not.
        val pay = GPay.plan(statement(row("r1", day), row("r2", day.plusDays(2))), card, "d", 2)
        org.junit.Assert.assertEquals(listOf(1, 1), listOf(pay.added, pay.duplicates))
        // Google Pay first, claimed by the card, then a longer Google Pay statement.
        val early = GPay.plan(statement(row("r1", day)), emptyMap(), "d", 1).records.associateBy { it.key }
        val claimed = early + Cards.plan(Cards.parse(spring), early, "d", 2).records.associateBy { it.key }
        val longer = GPay.plan(statement(row("r1", day), row("r2", day.plusDays(2))), claimed, "d", 3)
        org.junit.Assert.assertEquals(listOf(1, 1), listOf(longer.added, longer.duplicates))
    }

    @Test fun aSplitByPercentOrAmountNeverExceedsThePayment() {
        val two = listOf("A", "B")
        org.junit.Assert.assertEquals(listOf("A" to 333_33L, "B" to 333_33L), Split.shares(1_000_00, two, Split.Mode.EQUAL, emptyMap()))
        org.junit.Assert.assertEquals(listOf("A" to 500_00L, "B" to 200_00L), Split.shares(1_000_00, two, Split.Mode.PERCENT, mapOf("A" to "50", "B" to "20")))
        org.junit.Assert.assertEquals(101L, Split.shares(101, two, Split.Mode.PERCENT, mapOf("A" to "50", "B" to "50"))!!.sumOf { it.second })
        org.junit.Assert.assertNull(Split.shares(1_000_00, two, Split.Mode.PERCENT, mapOf("A" to "60", "B" to "41")))
        org.junit.Assert.assertNull(Split.shares(1_000_00, two, Split.Mode.AMOUNT, mapOf("A" to "900", "B" to "101")))
        org.junit.Assert.assertNull(Split.shares(1_000_00, two, Split.Mode.AMOUNT, mapOf("A" to "900")))
        org.junit.Assert.assertEquals(mapOf("A" to "33.33", "B" to "33.33"), Split.start(100_00, two, Split.Mode.AMOUNT))
        org.junit.Assert.assertEquals(listOf("33", "50", "16.66"), listOf(330_00L, 500_00L, 166_69L).map { Split.percent(it, 1_000_00) })
    }

    @Test fun unusedBudgetMovesOnOnlyFromWholeMonths() {
        val jan = java.time.YearMonth.of(2025, 1)
        val used = mapOf(jan to 600_00L, jan.plusMonths(1) to 0L, jan.plusMonths(2) to 1_500_00L)
        fun carry(m: Long, vararg missing: Long) = Budgets.carry(1_000_00, Roll(jan, 0), jan.plusMonths(m), { used[it] ?: 0L }, { Budgets.monthIndex(it) - Budgets.monthIndex(jan) !in missing })
        org.junit.Assert.assertEquals(0L, carry(0))
        org.junit.Assert.assertEquals(400_00L, carry(1))
        org.junit.Assert.assertEquals("a month without statements adds nothing", 400_00L, carry(2, 1))
        org.junit.Assert.assertEquals(1_400_00L, carry(2))
        org.junit.Assert.assertEquals(900_00L, carry(3))
        org.junit.Assert.assertEquals(jan, Budgets.monthAt(Budgets.monthIndex(jan)))
    }

    @Test fun budgetsWarnAtFourFifthsAndWhenPassed() {
        val used = mapOf("A" to 79_00L, "B" to 80_00L, "C" to 101_00L)
        val alerts = Budgets.alerts(mapOf("A" to 100_00L, "B" to 100_00L, "C" to 100_00L)) { used.getValue(it) }
        org.junit.Assert.assertEquals(listOf("B" to false, "C" to true), alerts.map { it.name to it.over })
    }

    @Test fun anAccountIsDueOnceItsNextStatementShouldBeOut() {
        fun day(m: Int, d: Int) = java.time.LocalDate.of(2025, m, d)
        val cover = Coverage(listOf(Span("me/HDFC:1", day(1, 1), day(2, 28)), Span("me/CARD:2", day(2, 5), day(3, 4))))
        org.junit.Assert.assertEquals(emptyList<String>(), cover.due(day(3, 20)).map { it.first })
        org.junit.Assert.assertEquals(listOf("me/HDFC:1" to day(3, 1), "me/CARD:2" to day(3, 5)), cover.due(day(4, 4)))
        org.junit.Assert.assertFalse("card not covered to the end of the month", cover.whole(java.time.YearMonth.of(2025, 2)))
    }

    private fun payment(id: String, day: Int, paise: Long) = Record(Kind.TXN, id, 1, "d", mapOf("account" to "HDFC:1",
        "date" to java.time.LocalDate.of(2025, 1, day).toEpochDay(), "narration" to "UPI-ROOM RENT-x@ybl", "ref" to id, "amount" to -paise, "balance" to 0L))

    @Test fun aRepeatingSplitIsAppliedOnceToLaterPaymentsByBothPhones() {
        val base = listOf(payment("a", 1, 900_00), payment("b", 2, 900_00)).associateBy { it.key }
        val payee = Resolve.items("p", Snapshot(base.values)).first().payee
        val rule = SplitRule(payee, Split.Mode.EQUAL, listOf("Ravi", "Anu"), emptyMap(), java.time.LocalDate.of(2025, 1, 1))
        val all = base + Record(Kind.SPLIT_RULE, payee, 2, "d", rule.body()).let { it.key to it }
        fun added(records: Map<String, Record>, phone: String) = Snapshot(records.values).let {
            SplitRules.shares(Resolve.items("p", it), it.splitRules, records, phone)
        }
        val one = added(all, "one")
        org.junit.Assert.assertEquals("only the payment after the rule, once for each person", listOf("b" to 300_00L, "b" to 300_00L), one.map { it.str("txn") to it.long("amount") })
        org.junit.Assert.assertEquals(one.map { it.key }, added(all, "two").map { it.key })
        val after = all + one.associateBy { it.key }
        org.junit.Assert.assertEquals(0, added(after, "one").size)
        // Removing both shares sticks.
        val removed = after + one.associate { it.key to it.copy(deleted = true, updated = 99) }
        org.junit.Assert.assertEquals(0, added(removed, "one").size)
        // A share marked paid on one phone is not undone by the other making the same share.
        val paid = one.first().copy(updated = 50, body = one.first().body + ("paid" to true))
        org.junit.Assert.assertFalse(added(all, "two").first { it.key == paid.key }.beats(paid))
    }

    @Test fun mergingTwoNamesAddsTheirSharesTogether() {
        fun share(id: String, txn: String, person: String, paise: Long, paid: Boolean = false) =
            Record(Kind.SHARE, id, 1, "d", mapOf("txn" to txn, "person" to person, "amount" to paise, "paid" to paid))
        val changes = SplitRules.merge(listOf(share("1", "t", "Ravi K", 100), share("2", "t", "Ravi Kumar", 200),
            share("3", "u", "ravi k", 300), share("4", "v", "Ravi K", 50, paid = true), share("5", "v", "Ravi Kumar", 60)), "Ravi K", "Ravi Kumar")
        val by = changes.associate { it.second to it.third }
        org.junit.Assert.assertNull(by.getValue("1"))
        org.junit.Assert.assertEquals(300L, by.getValue("2")!!["amount"])
        org.junit.Assert.assertEquals("Ravi Kumar", by.getValue("3")!!["person"])
        org.junit.Assert.assertEquals("a paid share stays apart from an unpaid one", "Ravi Kumar", by.getValue("4")!!["person"])
        org.junit.Assert.assertEquals(setOf("1", "2", "3", "4"), by.keys)
    }

    @Test fun freeUntilSalaryTakesAwayTheCardDueAndNeedsFreshData() {
        fun day(m: Int, d: Int) = java.time.LocalDate.of(2025, m, d)
        fun txn(id: String, date: java.time.LocalDate, paise: Long, what: String) = Record(Kind.TXN, id, 1, "d",
            mapOf("account" to "HDFC:1", "date" to date.toEpochDay(), "narration" to what, "ref" to id, "amount" to paise, "balance" to 0L))
        val items = Resolve.items("p", Snapshot(listOf(txn("s", day(3, 1), 80_000_00, "NEFT CR-X-ACME-SALARY"))))
        val dues = listOf(CardDue("p/CARD:1", 5_000_00, day(3, 20), false), CardDue("p/CARD:2", 7_000_00, day(3, 20), true))
        val cover = Coverage(listOf(Span("p/HDFC:1", day(3, 1), day(3, 10))))
        val free = Plan.free(30_000_00, day(3, 10), day(3, 12), items, emptyList(), cover, dues)!!
        org.junit.Assert.assertEquals(listOf(25_000_00L, 5_000_00L), listOf(free.amount, free.cards))
        org.junit.Assert.assertEquals(day(4, 1), free.until)
        org.junit.Assert.assertNull("week-old data", Plan.free(30_000_00, day(3, 10), day(3, 25), items, emptyList(), cover, dues))
        org.junit.Assert.assertNull("no salary", Plan.free(30_000_00, day(3, 10), day(3, 12), emptyList(), emptyList(), cover, dues))
    }

    private fun money(id: String, month: Int, paise: Long, what: String, balance: Long = 0) = Record(Kind.TXN, id, 1, "d", mapOf("account" to "HDFC:1",
        "date" to java.time.LocalDate.of(2025, month, 5).toEpochDay(), "narration" to what, "ref" to id, "amount" to paise, "balance" to balance, "seq" to 1L))

    @Test fun aGoalCountsEachPaymentOnceAndHandMarksWin() {
        val items = Resolve.items("p", Snapshot(listOf(money("a", 1, -100_00, "UPI-FUND HOUSE-a@ybl"), money("b", 2, -100_00, "UPI-FUND HOUSE-a@ybl"),
            money("c", 3, -100_00, "UPI-FUND HOUSE-a@ybl"), money("d", 3, -50_00, "UPI-OTHER SHOP-b@ybl"))))
        val payee = items.first { it.id == "a" }.payee
        fun goal(id: String) = Goal(id, id, 1000_00, null, 0, 10_00, listOf(payee), java.time.LocalDate.of(2025, 2, 1))
        val got = Goals.payments(listOf(goal("x"), goal("y")), items, mapOf("c" to "", "d" to "y"))
        org.junit.Assert.assertEquals(mapOf("x" to listOf("b"), "y" to listOf("d")), got.mapValues { e -> e.value.map { it.id } })
        org.junit.Assert.assertEquals(110_00L, Goals.saved(goal("x"), got.getValue("x")))
    }

    @Test fun netWorthUsesTheLatestValueAndBothSidesOfTheFlowMatch() {
        val records = listOf(money("s", 1, 500_00, "NEFT CR-X-ACME-SALARY", 500_00), money("r", 2, -200_00, "UPI-ROOM RENT-x@ybl", 300_00))
        val items = Resolve.items("p", Snapshot(records))
        fun day(m: Int) = java.time.LocalDate.of(2025, m, 1)
        val values = listOf(Worth("Car loan", day(1), 100_00, true), Worth("car loan", day(2), 80_00, true), Worth("PPF", day(2), 50_00, false))
        val history = NetWorth.history(items.map { it.txn }, values, java.time.YearMonth.of(2025, 2), 3)
        org.junit.Assert.assertEquals(listOf(400_00L, 270_00L), history.map { it.net })
        val flow = Flow.of(items)
        org.junit.Assert.assertEquals(flow.from.sumOf { it.second }, flow.to.sumOf { it.second })
        org.junit.Assert.assertEquals("Saved" to 300_00L, flow.to.last())
    }

    @Test fun theBalanceHistoryFillsEveryDayAndDoesNotJumpForALaterAccount() {
        fun txn(id: String, account: String, day: Int, paise: Long, balance: Long) =
            Txn(id, account, java.time.LocalDate.of(2025, 1, day), "x", id, paise, balance, 1)
        val got = History.daily(listOf(txn("a", "one", 1, -10, 90), txn("b", "two", 3, 50, 1050), txn("c", "one", 3, -20, 70)))
        org.junit.Assert.assertEquals(listOf(1090L, 1090L, 1120L), got.map { it.second })
    }

    @Test fun daysWithoutAStatementAreGaps() {
        fun day(n: Int) = java.time.LocalDate.of(2025, 1, n)
        val txns = listOf(Txn("a", "one", day(1), "x", "a", -10, 90, 1), Txn("b", "one", day(5), "x", "b", -10, 500, 1))
        val gaps = History.gaps(txns) { _, d -> d.dayOfMonth <= 2 || d.dayOfMonth >= 5 }
        org.junit.Assert.assertEquals(setOf(day(3), day(4)), gaps)
    }

    @Test fun groupsRollUpThroughLevelsAndSurviveALoop() {
        val parents = mapOf("Sushi" to "Food", "Food" to "Essentials")
        org.junit.Assert.assertEquals("Essentials", Groups.top("Sushi", parents))
        org.junit.Assert.assertEquals("Rent", Groups.top("Rent", parents))
        org.junit.Assert.assertEquals(listOf("a", "b"), Groups.chain("a", mapOf("a" to "b", "b" to "a")))
    }

    @Test fun homeKeepsTheSavedOrderAndAddsNewCards() {
        val order = HomeCards.order(listOf("latest", "gone", "month", "latest"))
        org.junit.Assert.assertEquals(listOf("latest", "month", "accounts"), order.take(3))
        org.junit.Assert.assertEquals(HomeCards.all.size, order.size)
    }

    @Test fun aSavedOrderKeepsNewEntriesAtTheEnd() {
        org.junit.Assert.assertEquals(listOf("c", "a", "b"), arrange(listOf("c", "x", "c"), listOf("a", "b", "c")))
    }

    @Test fun habitsLeaveOutRentAndNeedEnoughTimedPayments() {
        fun item(id: String, day: Int, paise: Long, category: String, time: Int) =
            Item("p", Txn(id, "a", java.time.LocalDate.of(2025, 9, day), "x", id, -paise, 0, 1, time = time), "x", category, emptyList())
        val few = Habits.of(listOf(item("r", 1, 90_000, "Rent", -1), item("f", 6, 500, "Food", 20 * 60)))
        org.junit.Assert.assertNull(few.busiest)
        org.junit.Assert.assertNull(few.time)
        val many = Habits.of((1..8).map { item("t$it", it, 100, "Food", 19 * 60) })
        org.junit.Assert.assertEquals("in the evening" to 100, many.time)
        // One large purchase among evenly spread payments makes no busiest day; repeated Mondays do.
        org.junit.Assert.assertNull(Habits.of((1..7).map { item("w$it", it, 100, "Food", -1) } + item("big", 4, 5_000_000, "Shopping", -1)).busiest)
        org.junit.Assert.assertEquals(java.time.DayOfWeek.MONDAY, Habits.of(listOf(1, 8, 15, 22, 2, 3, 4, 5).map { item("m$it", it, 100, "Food", -1) }).busiest)
        org.junit.Assert.assertEquals(450L, Habits.perDay(listOf(item("a", 1, 900, "Food", -1)), java.time.YearMonth.of(2025, 9)) { it.dayOfMonth <= 2 })
    }

    @Test fun aNameSpeltTwoWaysIsOneTag() {
        val t = Txn("t", "a", java.time.LocalDate.of(2025, 9, 1), "ACH D- BAJAJFINANCE BAJAJFIN", "r", -100, 0, 1)
        org.junit.Assert.assertEquals(listOf("bajajfinance"), Categories.of(t, "x", emptyMap(), emptyMap()).tags.filter { it.startsWith("bajaj") })
    }
}
