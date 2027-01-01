package com.jithintm.sift.extras

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.jithintm.sift.R
import com.jithintm.sift.core.*
import com.jithintm.sift.data.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private val short = DateTimeFormatter.ofPattern("d MMM")

private fun notices(context: Context, channel: String, name: String, importance: Int = NotificationManager.IMPORTANCE_DEFAULT) =
    context.getSystemService(NotificationManager::class.java)
        .also { it.createNotificationChannel(NotificationChannel(channel, name, importance).apply {
            if (channel == "pinned") lockscreenVisibility = Notification.VISIBILITY_SECRET
        }) }

/** What the app still thinks may have been charged twice, however long ago. */
fun doubles(view: View, prefs: Prefs) = Doubles.find(view.items, view.recurring, prefs.notDoubles, LocalDate.MIN)

/** Says once about each likely double charge; several at once make one notification. */
fun doubleAlerts(context: Context, view: View, prefs: Prefs, today: LocalDate) {
    if (!prefs.doubleAlerts) return
    val manager = notices(context, "doubles", "Double charge alerts")
    if (!manager.areNotificationsEnabled()) return
    // Old ones are listed in the app, but are not news.
    val fresh = doubles(view, prefs).filter { it.key !in prefs.doublesSent && !it.first.txn.date.isBefore(today.minusDays(45)) }
    if (fresh.isEmpty()) return
    prefs.doublesSent = prefs.doublesSent + fresh.map { it.key }
    val text = if (prefs.lock) "Open the app to see it." else
        fresh.joinToString("\n") { "${it.first.payee}: ${rupees(-it.first.txn.amount)} twice on ${it.first.txn.date.format(short)}" }
    manager.notify(8, Notification.Builder(context, "doubles").setSmallIcon(R.drawable.ic_stat)
        .setContentTitle(if (fresh.size == 1) "Possible double charge" else "${fresh.size} possible double charges")
        .setContentText(text.substringBefore('\n')).setStyle(Notification.BigTextStyle().bigText(text))
        .setVisibility(Notification.VISIBILITY_PRIVATE)
        .setContentIntent(openApp(context, OpenTo.LEAKS, 43)).setAutoCancel(true).build())
}

/** A repeating split has just added what friends owe: the time to send them the bill. */
fun splitAlert(context: Context, added: List<Pair<String, Long>>, prefs: Prefs) {
    if (added.isEmpty()) return
    val manager = notices(context, "splits", "Monthly splits")
    if (!manager.areNotificationsEnabled()) return
    val text = if (prefs.lock) "Open the app to send the bill." else
        added.groupBy { it.first }.entries.joinToString { (person, list) -> "$person owes ${rupees(list.sumOf { it.second })}" }
    manager.notify(9, Notification.Builder(context, "splits").setSmallIcon(R.drawable.ic_stat).setContentTitle("Split added: send the bill?")
        .setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setVisibility(Notification.VISIBILITY_PRIVATE)
        .setContentIntent(openApp(context, OpenTo.OWES, 41)).setAutoCancel(true).build())
}

/** The optional notification that stays: this month's spend and the balance. */
fun pinned(context: Context) {
    val manager = notices(context, "pinned", "Always-on summary", NotificationManager.IMPORTANCE_LOW)
    if (!Prefs(context).pinned || !manager.areNotificationsEnabled()) { manager.cancel(7); return }
    val (prefs, view) = load(context)
    val end = view.coverage.end
    val (title, text) = when {
        prefs.lock -> "Sift" to "Locked · tap to open"
        end == null -> "Sift" to "Add a statement to see your spending"
        else -> {
            val month = YearMonth.from(end)
            val spent = Insights.totals(view.items, view.coverage, month).spent
            val name = month.month.name.lowercase().replaceFirstChar(Char::uppercase)
            "${rupees(spent)} spent in $name" to
                if (view.accounts.isEmpty()) "Up to ${end.format(short)}" else "Balance ${rupees(view.accounts.sumOf { it.balance })} · up to ${end.format(short)}"
        }
    }
    manager.notify(7, Notification.Builder(context, "pinned").setSmallIcon(R.drawable.ic_stat).setContentTitle(title).setContentText(text)
        .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
        // Kept off the lock screen altogether: "private" still shows amounts on phones set to show everything.
        .setVisibility(Notification.VISIBILITY_SECRET)
        .setContentIntent(openApp(context, OpenTo.HOME, 42)).build())
}
