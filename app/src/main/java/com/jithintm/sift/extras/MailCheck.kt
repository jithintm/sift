package com.jithintm.sift.extras

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.jithintm.sift.R
import com.jithintm.sift.core.LoginRefused
import com.jithintm.sift.data.Mail
import com.jithintm.sift.data.Prefs

private const val JOB = 50
private val one = Any()

/** Looks for statements not seen before. Returns how many, and remembers what is waiting to be added. */
fun checkMail(prefs: Prefs): Int = synchronized(one) {
    val address = prefs.mailAddress
    if (address.isEmpty()) return 0
    val found = Mail.find(address, prefs.mailPassword, prefs.mailSender)
    // Turned off while we were looking.
    if (prefs.mailAddress != address) return 0
    val waiting = found.filter { it.id !in prefs.mailDone }
    val new = waiting.count { it.id !in prefs.mailTold }
    prefs.mailFound = Mail.write(waiting)
    prefs.mailTold = prefs.mailTold + waiting.map { it.id }
    prefs.mailRefused = false
    new
}

private fun tell(context: Context, title: String, text: String) {
    val manager = context.getSystemService(NotificationManager::class.java)
    if (!manager.areNotificationsEnabled()) return
    manager.createNotificationChannel(NotificationChannel("mail", "Statements from email", NotificationManager.IMPORTANCE_DEFAULT))
    manager.notify(10, Notification.Builder(context, "mail").setSmallIcon(R.drawable.ic_stat).setContentTitle(title).setContentText(text)
        .setContentIntent(openApp(context, OpenTo.MAIL, 44)).setAutoCancel(true).build())
}

/** Once a day, when there is a connection. Banks send monthly, so this speaks up about once a month. */
class MailCheck : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            val prefs = Prefs(this)
            if (!prefs.mailRefused) try {
                val new = checkMail(prefs)
                if (new > 0) tell(this, if (new == 1) "A statement in your email" else "$new statements in your email", "Tap to add")
            } catch (e: LoginRefused) {
                // Said once. Nothing more is tried until the password is entered again.
                prefs.mailRefused = true
                tell(this, "Sift can't read your email", "Gmail refused the app password. Tap, then set it up again in Settings.")
            } catch (e: Exception) {
                // No connection or a busy server: tomorrow.
            }
            jobFinished(params, false)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        fun schedule(context: Context) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            if (Prefs(context).mailAddress.isEmpty()) return jobs.cancel(JOB)
            if (jobs.getPendingJob(JOB) != null) return
            jobs.schedule(JobInfo.Builder(JOB, ComponentName(context, MailCheck::class.java))
                .setPeriodic(24 * 3600_000L).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build())
        }
    }
}
