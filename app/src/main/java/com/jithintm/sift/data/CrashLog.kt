package com.jithintm.sift.data

import android.content.Context
import android.content.Intent
import android.os.Build
import com.jithintm.sift.BuildConfig
import java.io.File

/**
 * The last crash, kept on this phone only. Exception messages are left out on purpose:
 * they can quote payees or amounts. Only class names and code locations are written.
 * Nothing is sent anywhere; the log leaves the phone only when the user shares it.
 */
object CrashLog {
    private const val FILE = "last-crash.txt"

    private var installed = false

    private fun file(context: Context) = File(context.filesDir, FILE)

    /** Call once, early in the first screen's onCreate. Chains to whatever handler was already installed. */
    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { file(app).writeText(describe(error)) }
            previous?.uncaughtException(thread, error)
        }
    }

    fun exists(context: Context): Boolean = file(context).isFile

    /** Opens the system share sheet with the last crash as plain text. Does nothing when there is no crash. */
    fun share(context: Context) {
        val body = runCatching { file(context).takeIf { it.isFile }?.readText() }.getOrNull() ?: return
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "Sift crash log")
            .putExtra(Intent.EXTRA_TEXT, body)
        context.startActivity(Intent.createChooser(send, "Share crash log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun describe(error: Throwable): String = buildString {
        appendLine("Sift ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE}), Android API ${Build.VERSION.SDK_INT}")
        var cause: Throwable? = error
        var depth = 0
        while (cause != null && depth < 5) {
            appendLine(if (depth == 0) cause.javaClass.name else "Caused by: ${cause.javaClass.name}")
            cause.stackTrace.take(40).forEach { appendLine("    at $it") }
            cause = cause.cause
            depth++
        }
    }
}
