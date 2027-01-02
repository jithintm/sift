package com.jithintm.sift.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Settings that stay on this phone. */
class Prefs(context: Context) {
    private val p = context.getSharedPreferences("sift", Context.MODE_PRIVATE)

    val device: String = p.getString("device", null) ?: UUID.randomUUID().toString().take(8).also { p.edit().putString("device", it).apply() }
    /** Synced profiles taken off this phone only, which must not come back by themselves. */
    var skipped: Set<String> get() = p.getStringSet("skipped", emptySet()).orEmpty(); set(v) = p.edit().putStringSet("skipped", v).apply()
    /** This phone's private key, itself encrypted by the Android Keystore. */
    fun deviceKey(make: () -> ByteArray): ByteArray = p.getString("deviceKey", null)?.let { Keys.open(Base64.decode(it, Base64.NO_WRAP)) }
        ?: make().also { p.edit().putString("deviceKey", Base64.encodeToString(Keys.seal(it), Base64.NO_WRAP)).apply() }
    var signedIn: Boolean get() = p.getBoolean("signedIn", false); set(v) = p.edit().putBoolean("signedIn", v).apply()
    /** The account that the linked profiles belong to. */
    var account: String get() = p.getString("account", "")!!; set(v) = p.edit().putString("account", v).apply()
    var checkedAt: Long get() = p.getLong("checkedAt", 0); set(v) = p.edit().putLong("checkedAt", v).apply()
    var skippedVersion: String get() = p.getString("skippedVersion", "")!!; set(v) = p.edit().putString("skippedVersion", v).apply()
    var betaUpdates: Boolean get() = p.getBoolean("betaUpdates", false); set(v) = p.edit().putBoolean("betaUpdates", v).apply()
    /** The newer release last found, so that it is still offered after a restart. */
    var foundRelease: String get() = p.getString("foundRelease", "")!!; set(v) = p.edit().putString("foundRelease", v).apply()
    var notifyUpdates: Boolean get() = p.getBoolean("notifyUpdates", true); set(v) = p.edit().putBoolean("notifyUpdates", v).apply()
    /** The version a notification was last shown for. */
    var notifiedVersion: String get() = p.getString("notifiedVersion", "")!!; set(v) = p.edit().putString("notifiedVersion", v).apply()
    var askedNotify: Boolean get() = p.getBoolean("askedNotify", false); set(v) = p.edit().putBoolean("askedNotify", v).apply()
    var view: String get() = p.getString("view", "") ?: ""; set(v) = p.edit().putString("view", v).apply()
    var dark: String get() = p.getString("dark", "system") ?: "system"; set(v) = p.edit().putString("dark", v).apply()
    var homeOrder: List<String> get() = p.getString("homeOrder", "")!!.split(',').filter { it.isNotEmpty() }; set(v) = p.edit().putString("homeOrder", v.joinToString(",")).apply()
    var homeHidden: Set<String> get() = p.getStringSet("homeHidden", null)?.toSet() ?: com.jithintm.sift.core.HomeCards.hiddenByDefault; set(v) = p.edit().putStringSet("homeHidden", v).apply()
    var categoryOrder: List<String> get() = p.getString("categoryOrder", "")!!.split('\n').filter { it.isNotEmpty() }; set(v) = p.edit().putString("categoryOrder", v.joinToString("\n")).apply()
    var grid: Boolean get() = p.getBoolean("grid", false); set(v) = p.edit().putBoolean("grid", v).apply()
    var compact: Boolean get() = p.getBoolean("compact", false); set(v) = p.edit().putBoolean("compact", v).apply()
    /** Folders picked for statements, and the files already added from anywhere. */
    var folders: Set<String> get() = p.getStringSet("folders", emptySet())!!.toSet(); set(v) = p.edit().putStringSet("folders", v).apply()
    var seen: Set<String> get() = p.getStringSet("seen", emptySet())!!.toSet(); set(v) = p.edit().putStringSet("seen", v).apply()
    var palette: Int get() = p.getInt("palette", 0); set(v) = p.edit().putInt("palette", v).apply()
    var lock: Boolean get() = p.getBoolean("lock", false); set(v) = p.edit().putBoolean("lock", v).apply()
    var hideRecents: Boolean get() = p.getBoolean("hideRecents", false); set(v) = p.edit().putBoolean("hideRecents", v).apply()
    var budgetAlerts: Boolean get() = p.getBoolean("budgetAlerts", true); set(v) = p.edit().putBoolean("budgetAlerts", v).apply()
    /** The budget warnings already given. */
    var alerted: Set<String> get() = p.getStringSet("alerted", emptySet())!!; set(v) = p.edit().putStringSet("alerted", v).apply()
    var doubleAlerts: Boolean get() = p.getBoolean("doubleAlerts", true); set(v) = p.edit().putBoolean("doubleAlerts", v).apply()
    /** Pairs the user said are not a double charge, and pairs already notified about. */
    var notDoubles: Set<String> get() = p.getStringSet("notDoubles", emptySet())!!.toSet(); set(v) = p.edit().putStringSet("notDoubles", v).apply()
    var doublesSent: Set<String> get() = p.getStringSet("doublesSent", emptySet())!!.toSet(); set(v) = p.edit().putStringSet("doublesSent", v).apply()
    var pinned: Boolean get() = p.getBoolean("pinned", false); set(v) = p.edit().putBoolean("pinned", v).apply()
    var askedPinned: Boolean get() = p.getBoolean("askedPinned", false); set(v) = p.edit().putBoolean("askedPinned", v).apply()
    /** The name shown to someone paying by the QR code, and how the code is drawn. */
    var payeeName: String get() = p.getString("payeeName", "")!!; set(v) = p.edit().putString("payeeName", v).apply()
    var qrStyle: String get() = p.getString("qrStyle", "")!!; set(v) = p.edit().putString("qrStyle", v).apply()
    /** Added to reminders so that a friend can pay straight away. */
    var upiId: String get() = p.getString("upiId", "")!!; set(v) = p.edit().putString("upiId", v).apply()
    var remindBills: Boolean get() = p.getBoolean("remind", false); set(v) = p.edit().putBoolean("remind", v).apply()
    var rememberPasswords: Boolean get() = p.getBoolean("remember", true); set(v) = p.edit().putBoolean("remember", v).apply()

    // Statement passwords, encrypted with a key that cannot leave this phone.
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("statements", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("statements", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    private fun unseal(stored: String): String? = runCatching {
        val bytes = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
    }.getOrNull()

    private fun seal(text: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    fun passwords(): List<String> = p.getStringSet("passwords", emptySet()).orEmpty().mapNotNull(::unseal)

    fun remember(password: String) {
        if (!rememberPasswords || password.isEmpty() || password in passwords()) return
        p.edit().putStringSet("passwords", p.getStringSet("passwords", emptySet()).orEmpty() + seal(password)).apply()
    }

    fun forgetPasswords() = p.edit().remove("passwords").apply()

    // Statements from email. None of this is ever a record, so it is neither synced nor backed up.
    var mailAddress: String get() = p.getString("mailAddress", "")!!; set(v) = p.edit().putString("mailAddress", v).apply()
    var mailPassword: String get() = unseal(p.getString("mailPassword", "")!!).orEmpty(); set(v) = p.edit().putString("mailPassword", seal(v)).apply()
    var mailSender: String get() = p.getString("mailSender", "")!!; set(v) = p.edit().putString("mailSender", v).apply()
    var mailFound: String get() = p.getString("mailFound", "")!!; set(v) = p.edit().putString("mailFound", v).apply()
    /** Attachments already added or cleared, and those already mentioned. */
    var mailDone: Set<String> get() = p.getStringSet("mailDone", emptySet())!!.toSet(); set(v) = p.edit().putStringSet("mailDone", v).apply()
    var mailTold: Set<String> get() = p.getStringSet("mailTold", emptySet())!!.toSet(); set(v) = p.edit().putStringSet("mailTold", v).apply()
    var mailRefused: Boolean get() = p.getBoolean("mailRefused", false); set(v) = p.edit().putBoolean("mailRefused", v).apply()

    fun forgetMail() = p.edit().apply { listOf("mailAddress", "mailPassword", "mailSender", "mailFound", "mailDone", "mailTold", "mailRefused").forEach(::remove) }.apply()
}
