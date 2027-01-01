package com.jithintm.sift.data

import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jithintm.sift.core.*
import com.jithintm.sift.core.State
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The engine's view of this phone. The records live on the main thread, so they are touched only there. */
private class PhoneStore(private val library: Library, private val db: Db, private val prefs: Prefs, private val merged: () -> Unit) : Store {
    private fun <T> main(block: () -> T): T = runBlocking(Dispatchers.Main.immediate) { block() }
    override val device = prefs.device
    override val deviceName: String = Build.MODEL
    override fun deviceKey() = prefs.deviceKey(Crypto::newDeviceKey)
    override fun link(profile: String) = db.link(profile)
    override fun saveLink(link: Link) = db.saveLink(link)
    override fun removeLink(profile: String) = db.removeLink(profile)
    override fun markAll(profile: String) = main { db.markAll(profile) }
    override fun dirty(profile: String) = main { db.dirty(profile).mapNotNull { (kind, id) -> library.records[profile]?.get("$kind/$id") } }
    override fun sent(profile: String, records: List<Record>) = main {
        // A record changed since it was read keeps its mark and goes with the next round.
        db.unmark(profile, records.filter { library.records[profile]?.get(it.key)?.updated == it.updated })
    }
    override fun merge(profile: String, records: List<Record>) = main { library.merge(profile, records, fromCloud = true); merged() }
}

/** What one synced profile looks like on screen. */
data class Shared(val state: State, val cloud: CloudProfile?, val asks: List<Ask> = emptyList(), val recovery: String = "")

/** Runs sync and holds what the screens show about it. Every cloud call happens off the main thread, one at a time. */
class SyncHub(private val context: Context, private val library: Library, private val db: Db, private val prefs: Prefs, private val changed: () -> Unit) {
    var me by mutableStateOf(if (prefs.signedIn) Cloud.me(context) else null)
        private set
    val profiles = mutableStateMapOf<String, Shared>()
    var busy by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
    var synced by mutableStateOf<Long?>(null)
        private set
    private val lock = Mutex()
    private val store by lazy { PhoneStore(library, db, prefs, changed) }

    init {
        db.linked().forEach { id -> profiles[id] = Shared(if (db.link(id)?.key == null) State.WAITING else State.SYNCED, null) }
    }

    private fun engine(who: Me) = Sync(FirestoreRemote(who), store)

    /** Signed in as someone other than the account the linked profiles belong to. */
    val otherAccount: Boolean get() = me != null && db.linked().isNotEmpty() && prefs.account.isNotEmpty() && prefs.account != me?.email

    /** What the cloud last said was said to one account; it means nothing to the next. */
    private fun forgetAnswers() {
        profiles.keys.toList().forEach { profiles[it] = Shared(profiles.getValue(it).state, null) }
        problem = null
        synced = null
    }

    /** Runs one cloud job; a failure is put into words and nothing on the phone is lost. */
    private suspend fun <T> job(block: suspend (Sync, Me) -> T): T? = lock.withLock {
        val who = me ?: return null
        // Another account can't see the linked profiles, and would take that as having been removed from them.
        if (otherAccount) {
            problem = "These profiles sync with ${prefs.account}. Sign in with that account."
            return null
        }
        busy = true
        try {
            withContext(Dispatchers.IO) { block(engine(who), who) }.also { problem = null }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Sift", "sync", e)
            problem = "Couldn't reach the cloud. Your changes are saved here and will be sent later."
            null
        } finally {
            busy = false
        }
    }

    fun signedIn() {
        prefs.signedIn = true
        forgetAnswers()
        me = Cloud.me(context)
    }

    fun signOut() {
        Cloud.signOut()
        prefs.signedIn = false
        me = null
        forgetAnswers()
    }

    val code: String get() = Crypto.checkCode(Crypto.publicKey(store.deviceKey()))

    private fun one(sync: Sync, id: String) {
        val result = sync.sync(id)
        val view = if (result.state == State.GONE) null else Shared(result.state, result.cloud, result.asks, db.link(id)?.recovery.orEmpty())
        runBlocking(Dispatchers.Main) { if (view == null) profiles.remove(id) else profiles[id] = view }
    }

    /** Brings in profiles made on another phone or shared with this account, then syncs everything linked. */
    suspend fun run() {
        job { sync, who ->
            prefs.account = who.email
            val found = FirestoreRemote(who).mine().filter { db.link(it.id) == null && it.id !in prefs.skipped }
            for (cloud in found) {
                runBlocking(Dispatchers.Main) {
                    if (library.profiles.none { it.id == cloud.id }) library.placeholder(cloud.id)
                }
                sync.join(cloud.id)
            }
            for (id in db.linked()) one(sync, id)
            runBlocking(Dispatchers.Main) {
                // The untouched first profile of a new install gives way to what arrived.
                if (found.isNotEmpty()) library.profiles.filter { it.name == "Me" && library.empty(it.id) && db.link(it.id) == null }
                    .forEach { library.deleteProfile(it.id) }
                synced = System.currentTimeMillis()
                changed()
            }
        }
    }

    /** Returns the recovery code. */
    suspend fun turnOn(profile: Profile): String? = job { sync, _ ->
        runBlocking(Dispatchers.Main) { library.profiles.firstOrNull { it.id == profile.id }?.let(library::name) }
        prefs.account = me!!.email
        prefs.skipped -= profile.id
        sync.turnOn(profile.id).also { one(sync, profile.id) }
    }

    suspend fun turnOff(id: String): Boolean = job { sync, _ ->
        sync.turnOff(id)
        runBlocking(Dispatchers.Main) { profiles.remove(id) }
        true
    } == true

    suspend fun invite(id: String, email: String) = job { sync, _ -> sync.invite(id, email); one(sync, id) }
    suspend fun remove(id: String, email: String) = job { sync, _ -> sync.remove(id, email); one(sync, id) }
    suspend fun allow(ask: Ask) = job { sync, _ -> sync.allow(ask); one(sync, ask.profile) }
    suspend fun refuse(ask: Ask) = job { sync, _ -> sync.refuse(ask); one(sync, ask.profile) }
    suspend fun recover(id: String, code: String): Boolean? = job { sync, _ -> sync.recover(id, code).also { if (it) one(sync, id) } }

    /**
     * Takes a synced profile off this phone only; it stays in the cloud and does not come back by itself.
     * Waits for a running sync, which could otherwise link the profile again after it was deleted.
     */
    suspend fun forget(id: String, delete: () -> Unit) = lock.withLock {
        prefs.skipped += id
        profiles.remove(id)
        delete()
    }

    val hidden: Boolean get() = prefs.skipped.isNotEmpty()
    fun bringBack() { prefs.skipped = emptySet() }
}
