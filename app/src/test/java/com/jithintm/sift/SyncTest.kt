package com.jithintm.sift

import com.jithintm.sift.core.*
import org.junit.Assert.*
import org.junit.Test

/** A cloud in memory that refuses what the security rules refuse. */
private class Cloud {
    val profiles = mutableMapOf<String, CloudProfile>()
    val devices = mutableMapOf<String, MutableMap<String, CloudDevice>>()
    val keys = mutableMapOf<String, MutableMap<String, ByteArray>>()
    val recovery = mutableMapOf<String, ByteArray>()
    val batches = mutableMapOf<String, MutableList<Batch>>()
    var clock = 1_000_000_000L
    var loseAck = false

    fun remote(uid: String, email: String) = object : Remote {
        override val me = Me(uid, email)
        fun member(p: String) = profiles[p]?.takeIf { uid in it.members } ?: error("denied")
        fun owner(p: String) = member(p).also { check(it.owner == uid) { "denied" } }
        override fun create(profile: String) { check(profile !in profiles); profiles[profile] = CloudProfile(profile, uid, listOf(uid), emptyList(), mapOf(uid to email)) }
        override fun profile(id: String) = profiles[id]?.takeIf { uid in it.members || email in it.invited }
        override fun mine() = profiles.values.filter { uid in it.members || email in it.invited }
        override fun join(profile: String) { val p = profiles.getValue(profile); check(email in p.invited); profiles[profile] = p.copy(members = p.members + uid, emails = p.emails + (uid to email)) }
        override fun invite(profile: String, email: String) { val p = owner(profile); profiles[profile] = p.copy(invited = p.invited + email) }
        override fun removeMember(profile: String, uid: String?, email: String) { val p = owner(profile); profiles[profile] = p.copy(members = p.members - setOfNotNull(uid), invited = p.invited - email, emails = p.emails.filterKeys { it != uid }) }
        override fun leave(profile: String) { val p = member(profile); profiles[profile] = p.copy(members = p.members - uid, invited = p.invited - email, emails = p.emails - uid) }
        override fun delete(profile: String) { owner(profile); profiles.remove(profile); devices.remove(profile); keys.remove(profile); batches.remove(profile) }
        override fun devices(profile: String) = member(profile).let { devices[profile]?.values?.toList().orEmpty() }
        override fun putDevice(profile: String, device: CloudDevice) { member(profile); devices.getOrPut(profile) { mutableMapOf() }[device.id] = device }
        override fun removeDevice(profile: String, device: String) { member(profile); devices[profile]?.remove(device); keys[profile]?.remove(device) }
        override fun keys(profile: String) = member(profile).let { keys[profile]?.keys?.toSet().orEmpty() }
        override fun key(profile: String, device: String) = member(profile).let { keys[profile]?.get(device) }
        override fun putKey(profile: String, device: String, wrapped: ByteArray) { member(profile); keys.getOrPut(profile) { mutableMapOf() }[device] = wrapped }
        override fun recovery(profile: String) = member(profile).let { recovery[profile] }
        override fun putRecovery(profile: String, locked: ByteArray) { member(profile); recovery[profile] = locked }
        override fun push(profile: String, batch: String, device: String, data: ByteArray) {
            member(profile)
            batches.getOrPut(profile) { mutableListOf() }.add(Batch(batch, device, ++clock, data))
            if (loseAck) { loseAck = false; error("connection lost") }
        }
        override fun pull(profile: String, after: Long) = member(profile).let { batches[profile].orEmpty().filter { it.at > after } }
    }
}

private class Phone(override val device: String) : Store {
    override val deviceName = device
    private val key = Crypto.newDeviceKey()
    override fun deviceKey() = key
    val links = mutableMapOf<String, Link>()
    val records = mutableMapOf<String, MutableMap<String, Record>>()
    val marks = mutableMapOf<String, MutableSet<String>>()
    override fun link(profile: String) = links[profile]
    override fun saveLink(link: Link) { links[link.profile] = link }
    override fun removeLink(profile: String) { links.remove(profile); marks.remove(profile) }
    override fun markAll(profile: String) { marks.getOrPut(profile) { mutableSetOf() }.addAll(records[profile]?.keys.orEmpty()) }
    override fun dirty(profile: String) = marks[profile].orEmpty().map { records.getValue(profile).getValue(it) }
    override fun sent(profile: String, records: List<Record>) { records.forEach { if (this.records.getValue(profile)[it.key]?.updated == it.updated) marks[profile]?.remove(it.key) } }
    override fun merge(profile: String, records: List<Record>) {
        val map = this.records.getOrPut(profile) { mutableMapOf() }
        records.forEach { if (it.beats(map[it.key])) map[it.key] = it }
    }
    fun edit(id: String, value: String?, at: Long, profile: String = "p") {
        val r = Record(Kind.NOTE, id, at, device, value?.let { mapOf("v" to it) } ?: emptyMap(), value == null)
        records.getOrPut(profile) { mutableMapOf() }[r.key] = r
        if (profile in links) marks.getOrPut(profile) { mutableSetOf() }.add(r.key)
    }
    fun note(id: String, profile: String = "p") = records[profile]?.get("${Kind.NOTE}/$id")?.takeUnless { it.deleted }?.str("v")
}

class SyncTest {
    private val cloud = Cloud()
    private val a = Phone("a")
    private val b = Phone("b")
    private fun his(phone: Phone) = Sync(cloud.remote("u1", "me@x.in"), phone)
    private fun hers(phone: Phone) = Sync(cloud.remote("u2", "her@x.in"), phone)

    private fun shared(): Pair<Sync, Sync> {
        a.edit("t1", "rent", 10)
        val mine = his(a).also { it.turnOn("p") }
        mine.invite("p", "Her@x.in")
        val theirs = hers(b).also { it.join("p") }
        mine.sync("p")
        theirs.sync("p")
        return mine to theirs
    }

    @Test fun spouseGetsTheProfileWithoutFilesOrPasswords() {
        shared()
        assertEquals("rent", b.note("t1"))
    }

    @Test fun cloudHoldsNoReadableData() {
        a.edit("t1", "secret-shop-name", 10)
        his(a).turnOn("p")
        assertFalse(cloud.batches.getValue("p").any { String(it.data, Charsets.ISO_8859_1).contains("secret-shop") })
    }

    @Test fun offlineEditsOnBothSidesMergeAndTheNewestWins() {
        val (mine, theirs) = shared()
        a.edit("t1", "older", 100); a.edit("t2", "mine", 100)
        b.edit("t1", "newer", 200); b.edit("t3", "hers", 100)
        theirs.sync("p"); mine.sync("p"); theirs.sync("p")
        for (phone in listOf(a, b)) assertEquals(listOf("newer", "mine", "hers"), listOf("t1", "t2", "t3").map { phone.note(it) })
    }

    @Test fun deletionTravelsAndAnOlderEditDoesNotBringItBack() {
        val (mine, theirs) = shared()
        a.edit("t1", null, 300)
        b.edit("t1", "stale", 200)
        mine.sync("p"); theirs.sync("p"); mine.sync("p")
        assertNull(a.note("t1")); assertNull(b.note("t1"))
    }

    @Test fun aLostAnswerFromTheServerIsSentAgainHarmlessly() {
        val (mine, theirs) = shared()
        a.edit("t2", "once", 100)
        cloud.loseAck = true
        assertThrows(IllegalStateException::class.java) { mine.sync("p") }
        mine.sync("p"); theirs.sync("p")
        assertEquals("once", b.note("t2"))
        assertTrue(a.marks["p"].isNullOrEmpty())
    }

    @Test fun mySecondPhoneMustBeAllowedByHand() {
        a.edit("t1", "rent", 10)
        val first = his(a).also { it.turnOn("p") }
        val second = his(b).also { it.join("p") }
        assertEquals(State.WAITING, second.sync("p").state)
        val ask = first.sync("p").asks.single()
        assertEquals(second.myCode(), ask.code)
        first.allow(ask)
        assertEquals(State.SYNCED, second.sync("p").state)
        assertEquals("rent", b.note("t1"))
    }

    @Test fun theRecoveryCodeOpensItWithNoOtherPhone() {
        a.edit("t1", "rent", 10)
        val code = his(a).turnOn("p")
        val second = his(b).also { it.join("p") }
        assertFalse(second.recover("p", "AAAA-BBBB"))
        assertTrue(second.recover("p", code.lowercase().replace("-", " ")))
        assertEquals("rent", b.note("t1"))
    }

    @Test fun aRemovedPersonGetsNothingNewAndKeepsNothingInTheCloud() {
        val (mine, theirs) = shared()
        val oldKey = b.links.getValue("p").key!!
        mine.remove("p", "her@x.in")
        a.edit("t2", "after", 500); mine.sync("p")
        assertEquals(State.GONE, theirs.sync("p").state)
        assertNull(b.note("t2"))
        assertEquals("rent", b.note("t1"))
        val last = cloud.batches.getValue("p").last()
        assertThrows(Exception::class.java) { Crypto.decrypt(oldKey, last.data, "sift:p/${last.id}") }
        // A phone added later can still read what was sent before the key changed.
        val c = Phone("c")
        assertTrue(his(c).also { it.join("p") }.recover("p", a.links.getValue("p").recovery))
        assertEquals("rent", c.note("t1")); assertEquals("after", c.note("t2"))
    }

    @Test fun turningSyncOffDeletesTheCloudCopyAndKeepsThePhoneCopy() {
        val (mine, theirs) = shared()
        mine.turnOff("p")
        assertTrue(cloud.profiles.isEmpty()); assertTrue(cloud.batches.isEmpty())
        assertEquals(State.GONE, theirs.sync("p").state)
        assertEquals("rent", a.note("t1")); assertEquals("rent", b.note("t1"))
    }

    @Test fun changesMadeWhileRemovedArriveAfterRejoining() {
        val (mine, theirs) = shared()
        mine.remove("p", "her@x.in")
        theirs.sync("p")
        b.edit("t5", "made while away", 500)
        mine.invite("p", "her@x.in")
        theirs.join("p")
        mine.sync("p")
        theirs.sync("p")
        mine.sync("p")
        assertEquals("made while away", a.note("t5"))
    }
}
