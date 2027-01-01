package com.jithintm.sift.core

import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import org.json.JSONArray
import org.json.JSONObject

data class Me(val uid: String, val email: String)

/** A profile as the cloud knows it: who may open it, never what is in it. */
data class CloudProfile(val id: String, val owner: String, val members: List<String>, val invited: List<String>, val emails: Map<String, String>)

data class CloudDevice(val id: String, val uid: String, val name: String, val publicKey: ByteArray)

/** One encrypted bundle of changed records. [at] is the server's time. */
class Batch(val id: String, val device: String, val at: Long, val data: ByteArray)

/** The cloud, as little of it as sync needs. */
interface Remote {
    val me: Me
    fun create(profile: String)
    fun profile(id: String): CloudProfile?
    /** Profiles I belong to or have been invited to. */
    fun mine(): List<CloudProfile>
    fun join(profile: String)
    fun invite(profile: String, email: String)
    fun removeMember(profile: String, uid: String?, email: String)
    fun leave(profile: String)
    fun delete(profile: String)
    fun devices(profile: String): List<CloudDevice>
    fun putDevice(profile: String, device: CloudDevice)
    fun removeDevice(profile: String, device: String)
    fun keys(profile: String): Set<String>
    fun key(profile: String, device: String): ByteArray?
    fun putKey(profile: String, device: String, wrapped: ByteArray)
    fun recovery(profile: String): ByteArray?
    fun putRecovery(profile: String, locked: ByteArray)
    fun push(profile: String, batch: String, device: String, data: ByteArray)
    fun pull(profile: String, after: Long): List<Batch>
}

/** What this phone keeps about one synced profile. [key] is null while another phone has yet to allow this one. */
data class Link(val profile: String, val key: ByteArray?, val cursor: Long = 0, val recovery: String = "")

/** The phone's side: its records, what still has to be sent, and the links. */
interface Store {
    val device: String
    val deviceName: String
    fun deviceKey(): ByteArray
    fun link(profile: String): Link?
    fun saveLink(link: Link)
    fun removeLink(profile: String)
    /** Marks everything in the profile as still to be sent. */
    fun markAll(profile: String)
    fun dirty(profile: String): List<Record>
    /** Forgets the mark, unless the record has changed again since it was read. */
    fun sent(profile: String, records: List<Record>)
    fun merge(profile: String, records: List<Record>)
}

/** A device that wants the key and has to be allowed by hand. */
data class Ask(val profile: String, val device: CloudDevice, val email: String) {
    val code get() = Crypto.checkCode(device.publicKey)
}

/** What is wrapped for each phone: the profile key and the recovery code. */
private class Secret(val key: ByteArray, val recovery: String) {
    fun pack(): ByteArray = byteArrayOf(recovery.length.toByte()) + recovery.toByteArray() + key
    companion object {
        fun unpack(b: ByteArray) = Secret(b.copyOfRange(1 + b[0], b.size), String(b, 1, b[0].toInt()))
    }
}

enum class State { SYNCED, WAITING, GONE }

data class Result(val state: State, val asks: List<Ask> = emptyList(), val cloud: CloudProfile? = null)

object Wire {
    fun encode(records: List<Record>): ByteArray {
        val list = JSONArray()
        records.forEach { r ->
            list.put(JSONObject().put("k", r.kind).put("i", r.id).put("u", r.updated).put("a", r.author)
                .put("d", r.deleted).put("b", JSONObject(r.body)))
        }
        return ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(list.toString().toByteArray()) } }.toByteArray()
    }

    fun decode(bytes: ByteArray): List<Record> {
        val list = JSONArray(GZIPInputStream(bytes.inputStream()).use { it.readBytes() }.toString(Charsets.UTF_8))
        return (0 until list.length()).map { n ->
            val o = list.getJSONObject(n)
            val b = o.getJSONObject("b")
            val body: Map<String, Any> = b.keys().asSequence().associateWith { key ->
                val v = b.get(key)
                if (v is JSONArray) List(v.length()) { v.getString(it) } else v
            }
            Record(o.getString("k"), o.getString("i"), o.getLong("u"), o.getString("a"), body, o.getBoolean("d"))
        }
    }
}

class Sync(private val remote: Remote, private val store: Store) {
    private val overlap = 5 * 60_000L
    private val perBatch = 800

    private fun context(profile: String) = "sift:$profile"
    private fun myDevice() = CloudDevice(store.device, remote.me.uid, store.deviceName, Crypto.publicKey(store.deviceKey()))
    fun myCode(): String = Crypto.checkCode(Crypto.publicKey(store.deviceKey()))

    /** Puts a profile that is only on this phone into the cloud. Returns the recovery code. */
    fun turnOn(profile: String): String {
        val key = Crypto.newProfileKey()
        val code = Crypto.recoveryCode()
        remote.create(profile)
        remote.putDevice(profile, myDevice())
        remote.putKey(profile, store.device, Crypto.wrap(myDevice().publicKey, Secret(key, code).pack(), context(profile)))
        remote.putRecovery(profile, Vault.lock(key, code))
        store.saveLink(Link(profile, key, recovery = code))
        store.markAll(profile)
        sync(profile)
        return code
    }

    /** Takes up a profile made on another phone, or shared by someone. */
    fun join(profile: String) {
        val found = remote.mine().firstOrNull { it.id == profile } ?: error("Not shared with this account")
        if (remote.me.uid !in found.members) remote.join(profile)
        remote.putDevice(profile, myDevice())
        if (store.link(profile) == null) {
            store.saveLink(Link(profile, null))
            // A phone that was here before may have changes the others never got; the newest still wins.
            store.markAll(profile)
        }
        sync(profile)
    }

    /** For when no other phone is at hand. False when the code is wrong. */
    fun recover(profile: String, typed: String): Boolean {
        val locked = remote.recovery(profile) ?: return false
        val code = Crypto.cleanCode(typed)
        val key = Vault.open(locked, code) ?: return false
        remote.putKey(profile, store.device, Crypto.wrap(myDevice().publicKey, Secret(key, code).pack(), context(profile)))
        store.saveLink(Link(profile, key, recovery = code))
        sync(profile)
        return true
    }

    fun sync(profile: String): Result {
        var link = store.link(profile) ?: return Result(State.GONE)
        val cloud = remote.profile(profile)
        if (cloud == null || remote.me.uid !in cloud.members) {
            // Removed, or the owner turned sync off: the data already here stays, as phone only.
            store.removeLink(profile)
            return Result(State.GONE)
        }
        val wrapped = remote.key(profile, store.device)
        if (wrapped == null) return Result(State.WAITING, cloud = cloud)
        val secret = Secret.unpack(Crypto.unwrap(store.deviceKey(), wrapped, context(profile)))
        val key = secret.key
        if (link.key == null || !key.contentEquals(link.key) || secret.recovery != link.recovery) {
            link = link.copy(key = key, recovery = secret.recovery)
            store.saveLink(link)
        }

        // Receive first, so that what is sent is never older than what is already there.
        // Look a little behind a recent cursor for batches that landed late, without re-reading old ones forever.
        val recent = System.currentTimeMillis() - link.cursor < 2 * overlap
        val batches = remote.pull(profile, if (recent) (link.cursor - overlap).coerceAtLeast(0) else link.cursor)
        val incoming = batches.filter { it.device != store.device || link.cursor == 0L }
            .flatMap { Wire.decode(Crypto.decrypt(key, it.data, "${context(profile)}/${it.id}")) }
        if (incoming.isNotEmpty()) store.merge(profile, incoming)

        store.dirty(profile).chunked(perBatch).forEach { records ->
            val id = UUID.randomUUID().toString()
            remote.push(profile, id, store.device, Crypto.encrypt(key, Wire.encode(records), "${context(profile)}/$id"))
            store.sent(profile, records)
        }
        batches.maxOfOrNull { it.at }?.let { latest -> if (latest > link.cursor) store.saveLink(link.copy(cursor = latest)) }
        return Result(State.SYNCED, admit(profile, secret, cloud), cloud)
    }

    /** Gives the key to a newly invited person's first phone; any other new phone has to be allowed by hand. */
    private fun admit(profile: String, secret: Secret, cloud: CloudProfile): List<Ask> {
        val devices = remote.devices(profile).filter { it.uid in cloud.members }
        val keyed = remote.keys(profile)
        val asks = mutableListOf<Ask>()
        val trusted = devices.filter { it.id in keyed }.map { it.uid }.toMutableSet()
        for (d in devices.filter { it.id !in keyed }) {
            if (d.uid != remote.me.uid && d.uid !in trusted && cloud.owner == remote.me.uid) {
                allow(profile, secret, d)
                trusted += d.uid
            } else if (cloud.owner == remote.me.uid || d.uid == remote.me.uid) asks += Ask(profile, d, cloud.emails[d.uid].orEmpty())
        }
        return asks
    }

    private fun allow(profile: String, secret: Secret, device: CloudDevice) =
        remote.putKey(profile, device.id, Crypto.wrap(device.publicKey, secret.pack(), context(profile)))

    fun allow(ask: Ask) {
        val link = store.link(ask.profile) ?: return
        allow(ask.profile, Secret(link.key ?: return, link.recovery), ask.device)
    }

    fun refuse(ask: Ask) = remote.removeDevice(ask.profile, ask.device.id)

    fun invite(profile: String, email: String) = remote.invite(profile, email.trim().lowercase())

    /** Takes someone off and changes the key, so nothing sent from now on can be read by them. */
    fun remove(profile: String, email: String) {
        val cloud = remote.profile(profile) ?: return
        val link = store.link(profile) ?: return
        val uid = cloud.emails.entries.firstOrNull { it.value == email }?.key?.takeIf { it != cloud.owner }
        val gone = remote.devices(profile).filter { it.uid == uid }
        remote.removeMember(profile, uid, email)
        gone.forEach { remote.removeDevice(profile, it.id) }
        val key = Crypto.rotate(link.key ?: return)
        val keyed = remote.keys(profile)
        remote.devices(profile).filter { it.id in keyed && it.uid != uid }.forEach { allow(profile, Secret(key, link.recovery), it) }
        if (link.recovery.isNotEmpty()) remote.putRecovery(profile, Vault.lock(key, link.recovery))
        store.saveLink(link.copy(key = key))
    }

    /** Back to phone only. The owner removes the cloud copy; anyone else just leaves. */
    fun turnOff(profile: String) {
        val cloud = remote.profile(profile)
        // Someone already removed has nothing to leave, and the cloud would refuse them.
        if (cloud != null && remote.me.uid in cloud.members) {
            if (cloud.owner == remote.me.uid) remote.delete(profile) else {
                remote.removeDevice(profile, store.device)
                remote.leave(profile)
            }
        }
        store.removeLink(profile)
    }
}
