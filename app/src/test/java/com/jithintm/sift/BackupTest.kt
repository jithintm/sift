package com.jithintm.sift

import com.jithintm.sift.core.Record
import com.jithintm.sift.data.Backup
import com.jithintm.sift.data.Profile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackupTest {
    private val home = Profile("p1", "Home")
    private val rent = Record("expense", "r1", 1_767_225_600_000L, "phone", mapOf("title" to "Rent", "amount" to "12000.00", "paid" to true))
    private val trip = Record("trip", "t1", 1_767_312_000_000L, "phone", mapOf("name" to "Goa"), deleted = true)
    private val records = mapOf("p1" to mapOf(rent.key to rent, trip.key to trip))

    @Test fun roundTripRestoresProfilesAndRecords() {
        val bytes = Backup.write(listOf(home), records, "correct horse")
        val restored = Backup.read(bytes, "correct horse")
        assertEquals(listOf(home to listOf(rent, trip)), restored)
    }

    @Test fun wrongPasswordOpensNothing() {
        val bytes = Backup.write(listOf(home), records, "correct horse")
        assertNull(Backup.read(bytes, "wrong password"))
    }
}
