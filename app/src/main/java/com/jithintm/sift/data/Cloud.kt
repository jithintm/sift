package com.jithintm.sift.data

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.*
import com.jithintm.sift.BuildConfig
import com.jithintm.sift.core.*
import java.util.Date
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/** Firebase is only started once someone asks to sync, so a phone-only user talks to nobody. */
object Cloud {
    val available = BuildConfig.FIREBASE_PROJECT.isNotEmpty()
    val testing = BuildConfig.EMULATOR_HOST.isNotEmpty()
    private var started = false

    @Synchronized
    private fun start(context: Context) {
        if (started) return
        if (FirebaseApp.getApps(context).isEmpty()) FirebaseApp.initializeApp(context.applicationContext, FirebaseOptions.Builder()
            .setProjectId(BuildConfig.FIREBASE_PROJECT).setApplicationId(BuildConfig.FIREBASE_APP).setApiKey(BuildConfig.FIREBASE_KEY).build())
        val db = FirebaseFirestore.getInstance()
        if (testing) {
            db.useEmulator(BuildConfig.EMULATOR_HOST, 8080)
            FirebaseAuth.getInstance().useEmulator(BuildConfig.EMULATOR_HOST, 9099)
        }
        // Nothing is cached on disk: the app's own database is the copy on this phone.
        db.firestoreSettings = FirebaseFirestoreSettings.Builder(db.firestoreSettings)
            .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build()
        started = true
    }

    fun me(context: Context): Me? {
        if (!available) return null
        start(context)
        val user = FirebaseAuth.getInstance().currentUser ?: return null
        return Me(user.uid, user.email.orEmpty().lowercase())
    }

    /** Shows Google's account sheet. Needs the activity. */
    suspend fun signIn(activity: Context) {
        start(activity)
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(GetSignInWithGoogleOption.Builder(BuildConfig.FIREBASE_WEB_CLIENT).build()).build()
        val result = CredentialManager.create(activity).getCredential(activity, request)
        use(GoogleIdTokenCredential.createFrom(result.credential.data).idToken)
    }

    /** The local emulator accepts a made-up Google token, so tests need no real accounts. */
    fun signInForTest(context: Context, email: String) {
        check(testing)
        start(context)
        use(JSONObject().put("sub", email).put("email", email).put("email_verified", true).toString())
    }

    private fun use(idToken: String) {
        FirebaseAuth.getInstance().signInWithCredential(GoogleAuthProvider.getCredential(idToken, null))
    }

    fun signOut() = FirebaseAuth.getInstance().signOut()
}

/** [Remote] on Firestore. Every call blocks, so it runs off the main thread. */
class FirestoreRemote(override val me: Me) : Remote {
    private val db = FirebaseFirestore.getInstance()
    private fun <T> Task<T>.now(): T = Tasks.await(this, 30, TimeUnit.SECONDS)
    private fun doc(profile: String) = db.collection("profiles").document(profile)
    private fun device(profile: String, id: String) = doc(profile).collection("devices").document(id)
    private fun keyDoc(profile: String, id: String) = doc(profile).collection("keys").document(id)
    private fun recoveryDoc(profile: String) = doc(profile).collection("secret").document("recovery")

    private fun DocumentSnapshot.strings(name: String) = (get(name) as? List<*>)?.map { it.toString() }.orEmpty()
    private fun DocumentSnapshot.cloud() = CloudProfile(id, getString("owner").orEmpty(), strings("members"), strings("invited"),
        (get("emails") as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value.toString() }.orEmpty())

    override fun create(profile: String) {
        doc(profile).set(mapOf("owner" to me.uid, "members" to listOf(me.uid), "invited" to emptyList<String>(),
            "emails" to mapOf(me.uid to me.email))).now()
    }

    override fun profile(id: String): CloudProfile? = try {
        doc(id).get(Source.SERVER).now().takeIf { it.exists() }?.cloud()
    } catch (e: java.util.concurrent.ExecutionException) {
        if ((e.cause as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) null else throw e
    }

    override fun mine(): List<CloudProfile> = listOf("members" to me.uid, "invited" to me.email).flatMap { (field, value) ->
        db.collection("profiles").whereArrayContains(field, value).get(Source.SERVER).now().documents.map { it.cloud() }
    }.distinctBy { it.id }

    override fun join(profile: String) {
        doc(profile).update(FieldPath.of("members"), FieldValue.arrayUnion(me.uid), FieldPath.of("emails", me.uid), me.email).now()
    }

    override fun invite(profile: String, email: String) { doc(profile).update("invited", FieldValue.arrayUnion(email)).now() }

    override fun removeMember(profile: String, uid: String?, email: String) {
        val more = if (uid == null) emptyArray<Any>() else arrayOf(
            FieldPath.of("members"), FieldValue.arrayRemove(uid), FieldPath.of("emails", uid), FieldValue.delete())
        doc(profile).update(FieldPath.of("invited"), FieldValue.arrayRemove(email), *more).now()
    }

    override fun leave(profile: String) = removeMember(profile, me.uid, me.email)

    override fun delete(profile: String) {
        // Contents first: the rules need the profile to exist to tell who is asking.
        val inside = listOf("batches", "keys", "devices").flatMap { doc(profile).collection(it).get(Source.SERVER).now().documents }
        (inside.map { it.reference } + recoveryDoc(profile)).chunked(20).forEach { refs ->
            val write = db.batch()
            refs.forEach { write.delete(it) }
            write.commit().now()
        }
        doc(profile).delete().now()
    }

    override fun devices(profile: String) = doc(profile).collection("devices").get(Source.SERVER).now().documents.map {
        CloudDevice(it.id, it.getString("uid").orEmpty(), it.getString("name").orEmpty(), it.getBlob("publicKey")!!.toBytes())
    }

    override fun putDevice(profile: String, device: CloudDevice) {
        device(profile, device.id).set(mapOf("uid" to device.uid, "name" to device.name, "publicKey" to Blob.fromBytes(device.publicKey))).now()
    }

    override fun removeDevice(profile: String, device: String) {
        db.batch().delete(keyDoc(profile, device)).delete(device(profile, device)).commit().now()
    }

    override fun keys(profile: String) = doc(profile).collection("keys").get(Source.SERVER).now().documents.map { it.id }.toSet()
    override fun key(profile: String, device: String) = keyDoc(profile, device).get(Source.SERVER).now().getBlob("wrapped")?.toBytes()
    override fun putKey(profile: String, device: String, wrapped: ByteArray) {
        keyDoc(profile, device).set(mapOf("wrapped" to Blob.fromBytes(wrapped))).now()
    }

    override fun recovery(profile: String) = recoveryDoc(profile).get(Source.SERVER).now().getBlob("locked")?.toBytes()
    override fun putRecovery(profile: String, locked: ByteArray) {
        recoveryDoc(profile).set(mapOf("locked" to Blob.fromBytes(locked))).now()
    }

    override fun push(profile: String, batch: String, device: String, data: ByteArray) {
        doc(profile).collection("batches").document(batch).set(mapOf("uid" to me.uid, "device" to device,
            "at" to FieldValue.serverTimestamp(), "data" to Blob.fromBytes(data))).now()
    }

    override fun pull(profile: String, after: Long): List<Batch> = doc(profile).collection("batches")
        .whereGreaterThan("at", Timestamp(Date(after))).orderBy("at").get(Source.SERVER).now().documents.map {
            Batch(it.id, it.getString("device").orEmpty(), it.getTimestamp("at")!!.toDate().time, it.getBlob("data")!!.toBytes())
        }
}
