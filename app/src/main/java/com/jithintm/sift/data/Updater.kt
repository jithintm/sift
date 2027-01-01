package com.jithintm.sift.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jithintm.sift.BuildConfig
import com.jithintm.sift.core.Release
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

const val RELEASES = "https://api.github.com/repos/jithintm/sift/releases?per_page=30"

/** Looks for a newer Sift on GitHub, downloads it and hands it to Android to install. */
class AppUpdater(private val context: Context, private val prefs: Prefs) {
    sealed interface Step {
        data object Idle : Step
        data class Downloading(val done: Float) : Step
        data object Installing : Step
        data class Failed(val why: String) : Step
    }

    /** The trial build is for testing against local emulators and never updates itself. */
    val enabled = BuildConfig.EMULATOR_HOST.isEmpty()
    var beta by mutableStateOf(prefs.betaUpdates)
        private set
    var release by mutableStateOf(found())
        private set

    private fun found(): Release? = try {
        prefs.foundRelease.takeIf { enabled && it.isNotEmpty() }?.let { Release.parse(it, BuildConfig.VERSION_NAME, prefs.betaUpdates) }
    } catch (e: org.json.JSONException) {
        null
    }

    fun channel(on: Boolean) {
        beta = on
        prefs.betaUpdates = on
        prefs.foundRelease = ""
        prefs.checkedAt = 0
        release = null
        step = Step.Idle
    }
    var checking by mutableStateOf(false)
        private set
    var step by mutableStateOf<Step>(Step.Idle)

    /** Whether to bring the new version up unasked: not one that was put off. */
    val announce: Boolean get() = release.let { it != null && it.version != later }
    private var later by mutableStateOf(prefs.skippedVersion)

    fun later() {
        later = release?.version.orEmpty()
        prefs.skippedVersion = later
    }

    /** Each fresh start looks once, however recently the last one did. */
    private var looked = false

    /** On its own: at every fresh start and then hourly at most, unless [force]d; [asked] checks now and says what went wrong. */
    suspend fun check(asked: Boolean = false, force: Boolean = false): String? {
        if (!enabled) return "Updates are off in test builds."
        if (!asked && !force && looked && System.currentTimeMillis() - prefs.checkedAt < 3600_000L) return null
        checking = true
        try {
            val channel = beta
            val got = withContext(Dispatchers.IO) {
                val c = open(RELEASES)
                try {
                    // No release yet is not an error.
                    if (c.responseCode == 404) null
                    else Release.newest(c.inputStream.bufferedReader().readText(), BuildConfig.VERSION_NAME, channel)
                } finally {
                    c.disconnect()
                }
            }
            if (channel != beta) return null
            release = got?.first
            prefs.foundRelease = got?.second.orEmpty()
            prefs.checkedAt = System.currentTimeMillis()
            looked = true
            if (asked) {
                later = ""
                prefs.skippedVersion = ""
            }
            return if (release == null) "You have the latest version." else null
        } catch (e: java.io.IOException) {
            return "Couldn't reach GitHub. Check the connection and try again."
        } catch (e: org.json.JSONException) {
            return "GitHub sent something unexpected. Try again later."
        } finally {
            checking = false
        }
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 20_000
        readTimeout = 30_000
        setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream")
        setRequestProperty("User-Agent", "Sift")
    }

    /** True when Android has been told Sift may install apps; otherwise opens that setting. */
    fun allowed(): Boolean {
        if (context.packageManager.canRequestPackageInstalls()) return true
        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return false
    }

    suspend fun install() {
        val r = release ?: return
        if (step is Step.Downloading || step == Step.Installing || !allowed()) return
        step = Step.Downloading(0f)
        val file = File(context.cacheDir, "update.apk")
        try {
            withContext(Dispatchers.IO) {
                val digest = MessageDigest.getInstance("SHA-256")
                val c = open(r.url)
                try {
                    c.inputStream.use { input ->
                        file.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var total = 0L
                            var shown = 0
                            while (true) {
                                ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                output.write(buffer, 0, n)
                                digest.update(buffer, 0, n)
                                total += n
                                val percent = if (r.size > 0) (total * 100 / r.size).toInt() else 0
                                if (percent != shown) {
                                    shown = percent
                                    withContext(Dispatchers.Main) { step = Step.Downloading(percent / 100f) }
                                }
                            }
                            if (r.size > 0 && total != r.size) throw java.io.IOException("cut short")
                        }
                    }
                } finally {
                    c.disconnect()
                }
                val got = digest.digest().joinToString("") { "%02x".format(it) }
                check(r.sha256.isEmpty() || got == r.sha256) { "The download didn't match the published file." }
                withContext(Dispatchers.Main) { step = Step.Installing }
                hand(file)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            step = Step.Idle
            throw e
        } catch (e: java.io.IOException) {
            step = Step.Failed("The download stopped. Check the connection and try again.")
        } catch (e: IllegalStateException) {
            step = Step.Failed(e.message ?: "The update couldn't be installed.")
        } catch (e: Exception) {
            step = Step.Failed("The update couldn't be installed. Try again later.")
        } finally {
            // hand() copies the APK into the installer's own session before committing, so the cache copy is no longer needed.
            file.delete()
        }
    }

    /** Android checks that the new app is signed with the same key as this one before replacing it. */
    private fun hand(file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("sift.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val reply = PendingIntent.getBroadcast(context, id, Intent(context, InstallResult::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            session.commit(reply.intentSender)
        }
    }
}

/** Android's answer to an install: usually a screen to confirm it. */
class InstallResult : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> {}
            else -> failed?.invoke()
        }
    }

    companion object {
        /** Lets the open screen say that the install did not happen. */
        var failed: (() -> Unit)? = null
    }
}
