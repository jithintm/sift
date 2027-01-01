package com.jithintm.sift

import com.jithintm.sift.data.*
import com.jithintm.sift.core.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

private val on = LocalDate.of(2026, 11, 10)

private fun paid(id: String, amount: Long = -380_00, payee: String = "Swiggy", account: String = "HDFC:1", time: Int = -1,
                 date: LocalDate = on, narration: String = "UPI-SWIGGY", category: String = "Food", refunded: Long = 0) =
    Item("me", Txn(id, account, date, narration, id, amount, 0, 0, time), payee, category, emptyList(), refunded = refunded)

private fun found(vararg items: Item, recurring: List<Recurring> = emptyList(), dismissed: Set<String> = emptySet()) =
    Doubles.find(items.toList(), recurring, dismissed, on.minusDays(45))

class DoubleChargeTest {
    @Test fun sameDaySameAmountSamePlace() = assertEquals("a+b", found(paid("a"), paid("b")).single().key)

    @Test fun notADuplicateIsRemembered() = assertTrue(found(paid("a"), paid("b"), dismissed = setOf("a+b")).isEmpty())

    @Test fun ordinaryRepeatsAreLeftAlone() {
        assertTrue("another day", found(paid("a"), paid("b", date = on.plusDays(1))).isEmpty())
        assertTrue("another amount", found(paid("a"), paid("b", amount = -381_00)).isEmpty())
        assertTrue("another place", found(paid("a"), paid("b", payee = "Zomato")).isEmpty())
        assertTrue("two statements of one payment", found(paid("a"), paid("b", account = "GPAY:1")).isEmpty())
        assertTrue("small change", found(paid("a", amount = -20_00), paid("b", amount = -20_00)).isEmpty())
        assertTrue("hours apart", found(paid("a", time = 600), paid("b", time = 900)).isEmpty())
        assertTrue("wallet top-up", found(paid("a", narration = "PAYTM ADD MONEY"), paid("b", narration = "PAYTM ADD MONEY")).isEmpty())
        assertTrue("own transfer", found(paid("a", category = Categories.SELF), paid("b", category = Categories.SELF)).isEmpty())
        assertTrue("refunded", found(paid("a", refunded = 380_00), paid("b")).isEmpty())
        assertTrue("money came back", found(paid("a"), paid("b"), paid("c", amount = 380_00, date = on.plusDays(3))).isEmpty())
        assertTrue("old", found(paid("a", date = on.minusDays(90)), paid("b", date = on.minusDays(90))).isEmpty())
    }

    private val monthly = listOf(Recurring("Swiggy", "HDFC:1", 380_00, 380_00, Every.MONTH, on, listOf(on.minusMonths(2), on.minusMonths(1), on), false))

    @Test fun aSubscriptionDoubledOnceStillCounts() = assertEquals(1, found(paid("a"), paid("b"), recurring = monthly).size)

    @Test fun aBillThatAlwaysComesInPairsIsLeftAlone() {
        val before = on.minusMonths(1)
        val all = listOf(paid("a"), paid("b"), paid("c", date = before), paid("d", date = before))
        assertTrue(Doubles.find(all, monthly, emptySet(), LocalDate.MIN).isEmpty())
    }

    @Test fun minutesApartStillCounts() = assertEquals(1, found(paid("a", time = 600), paid("b", time = 603)).size)
}

class UpiTest {
    @Test fun link() = assertEquals("upi://pay?pa=jo@okbank&pn=Jo%20K&am=1250.50&cu=INR&tn=Dinner%20%26%20cab",
        Upi.link("jo@okbank", "Jo K", 1250_50, "Dinner & cab"))

    @Test fun nameDefaultsToTheHandle() = assertEquals("upi://pay?pa=jo@okbank&pn=jo&am=5.00&cu=INR", Upi.link("jo@okbank", "", 500, ""))

    @Test fun typedAmounts() {
        assertEquals(1250_50L, Upi.paise("1,250.5"))
        for (bad in listOf("", "0", "-5", "1.234", "abc", "999999999")) assertNull(bad, Upi.paise(bad))
    }
}

class LeaksTest {
    private fun dated(id: String, months: Long, amount: Long, payee: String = "Cafe", category: String = "Food", narration: String = "UPI-X") =
        paid(id, amount = amount, payee = payee, date = on.minusMonths(months), category = category, narration = narration)

    @Test fun feesOfTheLastYearOnly() {
        val fees = Leaks.fees(listOf(dated("a", 1, -118_00, "SMS charges", "Charges"), dated("b", 2, -118_00, "SMS charges", "Charges"),
            dated("c", 14, -500_00, "Old fee", "Charges"), dated("d", 1, -99_00)), on)
        assertEquals(listOf(Leaks.Fee("SMS charges", 236_00, 2)), fees)
    }

    @Test fun autopaysAreMandatesStillRunning() {
        val gym = Recurring("Gym", "HDFC:1", 1000_00, 1000_00, Every.MONTH, on, listOf(on), false)
        val old = Recurring("Old loan", "HDFC:1", 900_00, 900_00, Every.MONTH, on.minusMonths(8), listOf(on.minusMonths(8)), true)
        val items = listOf(dated("a", 0, -1000_00, "Gym", narration = "ACH D- GYM"))
        assertEquals(listOf("Gym"), Leaks.autopays(listOf(gym, old), items, on).map { it.payee })
        assertTrue(Leaks.autopays(listOf(gym), listOf(dated("a", 0, -1000_00, "Gym")), on).isEmpty())
    }

    @Test fun aSubscriptionWhosePriceJustRose() {
        val items = listOf(dated("a", 2, -119_00, "Music", narration = "UPI-AUTOPAY-MUSIC"), dated("b", 1, -119_00, "Music", narration = "UPI-AUTOPAY-MUSIC"),
            dated("c", 0, -179_00, "Music", narration = "UPI-AUTOPAY-MUSIC"))
        assertEquals(listOf(179_00L), Leaks.autopays(emptyList(), items, on).map { it.amount })
        assertEquals(listOf(119_00L to 179_00L), Leaks.creep(emptyList(), items, on).map { it.before to it.now })
        assertTrue("stopped", Leaks.autopays(emptyList(), items, on.plusMonths(6)).isEmpty())
    }

    @Test fun aCardBillIsNeitherAutopayNorDearer() {
        val n = "CC 000000000000 AUTOPAY SI-TAD"
        val items = listOf(dated("a", 2, -5000_00, Plan.CARD_BILL, narration = n), dated("b", 1, -5000_00, Plan.CARD_BILL, narration = n),
            dated("c", 0, -9000_00, Plan.CARD_BILL, narration = n))
        assertTrue(Leaks.autopays(emptyList(), items, on).isEmpty())
        assertTrue(Leaks.creep(emptyList(), items, on).isEmpty())
    }

    @Test fun aBillThatAlwaysVariesHasNotRisen() {
        val items = listOf(500, 800, 900).mapIndexed { i, r -> dated("v$i", 2L - i, -r * 100L, "Power", narration = "ACH D- POWER") }
        assertTrue(Leaks.creep(emptyList(), items, on).isEmpty())
    }

    @Test fun bankFeeWordings() {
        fun category(narration: String) = Categories.of(Txn("t", "a", on, narration, "r", -100_00, 0), "x", emptyMap(), emptyMap()).category
        for (n in listOf("DEBIT CARD ANNUAL FEE", "ATM DECLINE CHG", "LATE PAYMENT FEE", "MIN BAL PENALTY")) assertEquals(n, "Charges", category(n))
        assertNotEquals("Charges", category("UPI-SAMPLE SCHOOL-school@oksbi-ANNUAL FEE"))
    }

    @Test fun aLikelyRefundIsOffered() {
        val bought = paid("a", amount = -1299_00, payee = "Amazon")
        val back = paid("b", amount = 1299_00, payee = "Amazon Refunds", date = on.plusDays(5), category = "Other")
        val other = paid("c", amount = 50_00, payee = "Someone", date = on.plusDays(5))
        val early = paid("d", amount = 1299_00, date = on.minusDays(1))
        assertEquals(listOf("b"), Leaks.candidates(bought, listOf(bought, back, other, early)).map { it.id })
    }

    @Test fun aPlaceThatGotDearer() {
        val visits = (0L..2L).map { dated("n$it", it, -240_00) } + (3L..5L).map { dated("o$it", it, -200_00) }
        assertEquals(listOf(Leaks.Creep("Cafe", 200_00, 240_00, null)), Leaks.creep(emptyList(), visits, on))
        assertTrue("too few visits", Leaks.creep(emptyList(), visits.take(5), on).isEmpty())
    }

    @Test fun waitingForMoneyBackUntilItComes() {
        val asked = paid("a").copy(awaiting = true)
        assertEquals(listOf("a"), Leaks.waiting(listOf(asked, paid("b"))).map { it.id })
        assertTrue(Leaks.waiting(listOf(asked.copy(refunded = 380_00))).isEmpty())
    }
}

class VersionTest {
    @Test fun betasComeInOrderBeforeTheRelease() {
        val order = listOf("0.4.16", "0.5.0-beta.1", "0.5.0-beta.2", "0.5.0-beta.10", "0.5.0", "0.5.1-beta.1")
        for (i in order.indices) for (j in order.indices) assertEquals("${order[i]} after ${order[j]}", i > j, Release.newer(order[i], order[j]))
    }
}

class WhatIfTest {
    @Test fun aChangedPaymentReplacesTheOldAmount() {
        assertEquals(20_000L, WhatIf.left(100_000, 80_000))
        assertEquals(13_000L, WhatIf.left(100_000, 80_000, raise = 5_000, emi = 10_000, changed = listOf(20_000L to 22_000L)))
        assertEquals(1_000L, WhatIf.monthly(12_000, Every.YEAR))
    }
}

class SharedBudgetTest {
    private fun record(kind: String, id: String, v: Long, updated: Long) = Record(kind, id, updated, "d", mapOf("v" to v, "covers" to listOf("a", "b")))

    @Test fun onlyTogetherShowsASharedBudgetAndTheNewestCounts() {
        val profiles = listOf(Profile("a", "Me"), Profile("b", "Home"))
        fun map(vararg r: Record) = r.associateBy { it.key }
        val records = mapOf(
            "a" to map(record(Kind.SHARED_BUDGET, "Food", 500, 1)),
            "b" to map(record(Kind.SHARED_BUDGET, "Food", 700, 2)),
            TOGETHER to map(record(Kind.BUDGET, "Food", 100, 3), record(Kind.BUDGET, "Travel", 200, 1)))
        val together = View.of(TOGETHER, profiles, records)
        assertEquals(mapOf("Food" to 700L, "Travel" to 200L), together.budgets)
        assertEquals("b", together.sharedBudgets.getValue("Food").profile)
        assertTrue(View.of("a", profiles, records).budgets.isEmpty())
        // A partner whose phone has only the shared profile still sees it.
        assertEquals(700L, View.of("b", profiles.drop(1), records).budgets["Food"])
    }
}
