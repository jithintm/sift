package com.jithintm.sift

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
