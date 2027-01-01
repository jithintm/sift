import com.jithintm.sift.core.*
import com.jithintm.sift.data.*
import dev.tear.host.*
import dev.tear.host.json.JsonValue

/** A cloud in memory that refuses what the security rules refuse. */
private class Cloud {
    val profiles = mutableMapOf<String, CloudProfile>()
    val devices = mutableMapOf<String, LinkedHashMap<String, CloudDevice>>()
    val keys = mutableMapOf<String, MutableMap<String, ByteArray>>()
    val recovery = mutableMapOf<String, ByteArray>()
    val batches = mutableMapOf<String, MutableList<Batch>>()
    private var clock = 0L
    var loseAck = false
    var loseRequest = false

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
        override fun delete(profile: String) { owner(profile); profiles.remove(profile); devices.remove(profile); keys.remove(profile); batches.remove(profile); recovery.remove(profile) }
        override fun devices(profile: String) = member(profile).let { devices[profile]?.values?.toList().orEmpty() }
        override fun putDevice(profile: String, device: CloudDevice) { member(profile); devices.getOrPut(profile) { LinkedHashMap() }[device.id] = device }
        override fun removeDevice(profile: String, device: String) { member(profile); devices[profile]?.remove(device); keys[profile]?.remove(device) }
        override fun keys(profile: String) = member(profile).let { keys[profile]?.keys?.toSet().orEmpty() }
        override fun key(profile: String, device: String) = member(profile).let { keys[profile]?.get(device) }
        override fun putKey(profile: String, device: String, wrapped: ByteArray) { member(profile); keys.getOrPut(profile) { mutableMapOf() }[device] = wrapped }
        override fun recovery(profile: String) = member(profile).let { recovery[profile] }
        override fun putRecovery(profile: String, locked: ByteArray) { member(profile); recovery[profile] = locked }
        override fun push(profile: String, batch: String, device: String, data: ByteArray) {
            member(profile)
            if (loseRequest) { loseRequest = false; throw IllegalStateException("connection lost") }
            clock = maxOf(clock + 1, System.currentTimeMillis())
            batches.getOrPut(profile) { mutableListOf() }.add(Batch(batch, device, clock, data))
            if (loseAck) { loseAck = false; throw IllegalStateException("connection lost") }
        }
        override fun pull(profile: String, after: Long) = member(profile).let { batches[profile].orEmpty().filter { it.at > after } }
    }
}

/** A phone: the app's real Library, with the same Store the app gives the sync engine. */
private class Phone(override val device: String, cloud: Cloud, uid: String, email: String) : Store {
    val db = Db()
    val library = Library(db, device)
    val sync = Sync(cloud.remote(uid, email), this)
    val mail = email
    private val key = Crypto.newDeviceKey()
    override val deviceName = device
    override fun deviceKey() = key
    override fun link(profile: String) = db.link(profile)
    override fun saveLink(link: Link) = db.saveLink(link)
    override fun removeLink(profile: String) = db.removeLink(profile)
    override fun markAll(profile: String) = db.markAll(profile)
    override fun dirty(profile: String) = db.dirty(profile).mapNotNull { (k, i) -> library.records[profile]?.get("$k/$i") }
    override fun sent(profile: String, records: List<Record>) = db.unmark(profile, records.filter { library.records[profile]?.get(it.key)?.updated == it.updated })
    override fun merge(profile: String, records: List<Record>) = library.merge(profile, records, fromCloud = true)

    fun notes() = library.records[P].orEmpty().values.filter { it.kind == Kind.NOTE }.associate { it.id to if (it.deleted) null else it.str("v") }
}

private const val P = "p"

/** Two people, three phones, edits and syncs in any order. Once everyone has synced, every linked phone agrees. */
class SyncModel : Model<SyncModel.Family>("sync", "phones converge", 14, ::Family) {
    class Family : Model.App {
        private val cloud = Cloud()
        private val a = Phone("a", cloud, "u1", "me@x.in")
        private val b = Phone("b", cloud, "u2", "her@x.in")
        private val a2 = Phone("c", cloud, "u1", "me@x.in")
        private val phones = listOf(a, b, a2)
        private var count = 0
        private var settled = false
        /** The newest edit each phone has made to each note. */
        private val made = mutableMapOf<Pair<Int, String>, Record>()
        private val had = mutableSetOf(0)

        init { a.sync.turnOn(P) }

        private fun has(i: Int) = phones[i].db.link(P) != null
        private fun invited() = cloud.profiles[P]?.let { b.mail in it.invited || "u2" in it.members } == true

        override fun choices(): List<Choice> = buildList {
            add(op("settle"))
            for (i in 0..2) {
                if (i in had) {
                    add(op("edit", "phone" to i, "note" to 0))
                    add(op("edit", "phone" to i, "note" to 1))
                    add(op("delete", "phone" to i, "note" to 0))
                }
                if (has(i)) add(op("sync", "phone" to i))
                if (has(i)) add(op("syncLosingReply", "phone" to i))
                if (has(i)) add(op("syncFailing", "phone" to i))
            }
            if (cloud.profiles[P] != null && has(0)) {
                if (!invited()) add(op("invite")) else add(op("remove"))
                if (invited() && !has(1)) add(op("join", "phone" to 1))
                if (!has(2)) add(op("join", "phone" to 2))
                if (has(1)) add(op("leave", "phone" to 1))
            }
        }

        override fun run(action: JsonValue) {
            settled = action.op == "settle"
            if (action.op == "edit" || action.op == "delete") {
                val i = action.arg("phone"); val id = "n${action.arg("note")}"
                phones[i].library.apply(listOf(Change(P, Kind.NOTE, id, if (action.op == "edit") mapOf("v" to "v${++count}") else null)))
                made[i to id] = phones[i].library.records.getValue(P).getValue("${Kind.NOTE}/$id")
                return
            }
            when (action.op) {
                // Everyone online, until nothing is left to send or fetch.
                "settle" -> repeat(3) { phones.forEach { if (it.db.link(P) != null) it.sync.sync(P) } }
                "sync" -> phones[action.arg("phone")].sync.sync(P)
                "syncLosingReply" -> {
                    cloud.loseAck = true
                    try { phones[action.arg("phone")].sync.sync(P) } catch (e: IllegalStateException) { if (e.message != "connection lost") throw e }
                    cloud.loseAck = false
                }
                "syncFailing" -> {
                    cloud.loseRequest = true
                    try { phones[action.arg("phone")].sync.sync(P) } catch (e: IllegalStateException) { if (e.message != "connection lost") throw e }
                    cloud.loseRequest = false
                }
                "invite" -> a.sync.invite(P, b.mail)
                "remove" -> a.sync.remove(P, b.mail)
                "join" -> { had += action.arg("phone"); phones[action.arg("phone")].sync.join(P) }
                "leave" -> phones[action.arg("phone")].sync.turnOff(P)
            }
        }

        /** Phones may disagree while edits are still offline, so they are compared only after a settle. */
        override fun invariants() {
            if (!settled) return
            val linked = phones.filter { it.db.link(P)?.key != null }
            // Agreeing is not enough: nobody who is still linked may have had a newer edit thrown away.
            for ((from, edit) in made) if (phones[from.first] in linked) for (p in linked) {
                val now = p.library.records[P]?.get(edit.key)
                assertCond(now != null && !edit.beats(now), "newest-edit-kept",
                    "${phones[from.first].device} made ${edit.body} but ${p.device} has ${now?.body}")
            }
            for (p in linked.drop(1)) assertCond(p.notes() == linked[0].notes(), "phones-agree",
                "${linked[0].device}=${linked[0].notes()} ${p.device}=${p.notes()}")
        }
    }
}
