package com.jithintm.sift.extras

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.jithintm.sift.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.jithintm.sift.R
import com.jithintm.sift.core.*
import com.jithintm.sift.data.*
import com.jithintm.sift.ui.MainActivity
import java.time.LocalDate
import java.time.YearMonth

// What the app shows outside its own screens: the home screen widget and notifications.

private fun load(context: Context): Pair<Prefs, View> {
    val prefs = Prefs(context)
    val library = Library(Db(context), prefs.device)
    val id = prefs.view.takeIf { v -> v == TOGETHER || library.profiles.any { it.id == v } } ?: library.profiles.first().id
    return prefs to library.view(id)
}

private fun openApp(context: Context) = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

private fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) {
    val (prefs, view) = load(context)
    val remote = RemoteViews(context.packageName, R.layout.widget)
    val end = view.coverage.end
    remote.setInt(R.id.widget, "setBackgroundResource",
        listOf(R.drawable.widget_back_0, R.drawable.widget_back_1, R.drawable.widget_back_2, R.drawable.widget_back_3)[prefs.palette.coerceIn(0, 3)])
    remote.setViewVisibility(R.id.bar, android.view.View.GONE)
    // With app lock on, amounts must not be readable from the home screen.
    if (prefs.lock || end == null) {
        remote.setTextViewText(R.id.month, "Sift")
        remote.setTextViewText(R.id.spent, if (prefs.lock) "Locked" else "No statements")
        remote.setTextViewText(R.id.detail, "Tap to open")
    } else {
        val month = YearMonth.from(end)
        val totals = Insights.totals(view.items, view.coverage, month)
        val next = (0L..1L).flatMap { Insights.bills(view.recurring, view.coverage, month.plusMonths(it), LocalDate.now()) }.firstOrNull { it.due == Due.UPCOMING }
        remote.setTextViewText(R.id.month, "Spent in " + month.month.name.lowercase().replaceFirstChar(Char::uppercase))
        remote.setTextViewText(R.id.spent, rupees(totals.spent))
        view.limit("Total", month)?.takeIf { it > 0 }?.let { limit ->
            remote.setViewVisibility(R.id.bar, android.view.View.VISIBLE)
            remote.setProgressBar(R.id.bar, 1000, (totals.budgeted * 1000 / limit).coerceIn(0, 1000).toInt(), false)
        }
        remote.setTextViewText(R.id.detail, listOfNotNull(
            view.limit("Total", month)?.let { if (it >= totals.budgeted) "${rupees(it - totals.budgeted)} left in budget" else "${rupees(totals.budgeted - it)} over budget" },
            next?.let { "Next: ${it.payee} ${rupees(it.amount)} on ${it.date.dayOfMonth}/${it.date.monthValue}" },
            "Data up to ${end.dayOfMonth}/${end.monthValue}/${end.year}",
        ).joinToString("\n"))
    }
    remote.setOnClickPendingIntent(R.id.widget, openApp(context))
    manager.updateAppWidget(ids, remote)
}

class SpendWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = draw(context, manager, ids)
}

fun refreshOutside(context: Context) {
    val manager = AppWidgetManager.getInstance(context)
    val ids = manager.getAppWidgetIds(ComponentName(context, SpendWidget::class.java))
    if (ids.isNotEmpty()) draw(context, manager, ids)
}

/**
 * Says once when a budget reaches four fifths, and once when it is passed. Statements arrive after
 * the fact, so last month still counts.
 */
fun budgetAlerts(context: Context, view: View, prefs: Prefs, today: LocalDate) {
    val manager = context.getSystemService(NotificationManager::class.java)
    if (!prefs.budgetAlerts || !manager.areNotificationsEnabled()) return
    val month = view.coverage.end?.let(YearMonth::from) ?: return
    if (month < YearMonth.from(today).minusMonths(1)) return
    val limits = view.budgets.keys.associateWith { view.limit(it, month)!! }
    val sent = prefs.alerted
    val fresh = Budgets.alerts(limits) { view.used(it, month) }.filter { "${prefs.view}|${it.key(month)}" !in sent }
    if (fresh.isEmpty()) return
    // Passing the limit also settles the earlier warning.
    prefs.alerted = (sent + fresh.flatMap { a -> listOfNotNull("${prefs.view}|${a.key(month)}", "${prefs.view}|${a.copy(over = false).key(month)}") })
        .filter { it.split('|')[1] >= month.minusMonths(2).toString() }.toSet()
    manager.createNotificationChannel(NotificationChannel("budgets", "Budget alerts", NotificationManager.IMPORTANCE_DEFAULT))
    val text = if (prefs.lock) "Open the app to see it." else fresh.joinToString("\n") { a ->
        val name = if (a.name == "Total") "Monthly budget" else a.name
        if (a.over) "$name: over by ${rupees(a.used - a.limit)}" else "$name: ${rupees(a.used)} of ${rupees(a.limit)}"
    }
    manager.notify(3, Notification.Builder(context, "budgets").setSmallIcon(R.drawable.ic_stat)
        .setContentTitle(if (fresh.any { it.over }) "Over budget" else "Close to a budget").setContentText(text.substringBefore('\n'))
        .setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(openApp(context)).setAutoCancel(true).build())
}

/** Once a day, mention bills due within two days. */
class Reminders : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) { schedule(context); UpdateCheck.schedule(context); return }
        val (prefs, view) = load(context)
        refreshOutside(context)
        if (!prefs.remindBills) return
        val today = LocalDate.now()
        val due = (0L..1L).flatMap { Insights.bills(view.recurring, view.coverage, YearMonth.from(today).plusMonths(it), today) }
            .filter { it.due == Due.UPCOMING && it.date == today.plusDays(2) }
            .filter { view.cardDues.isEmpty() || it.payee != Plan.CARD_BILL }
        val cards = view.cardDues.filter { !it.paid && it.date == today.plusDays(2) }
        if (due.isEmpty() && cards.isEmpty()) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("bills", "Bill reminders", NotificationManager.IMPORTANCE_DEFAULT))
        val held = view.accounts.sumOf { it.balance }
        val lines = cards.map { "Card ··${it.digits}: ${rupees(it.amount)}" + if (view.accounts.isNotEmpty() && held < it.amount) ", balance only ${rupees(held)}" else "" } +
            due.map { "${it.payee} about ${rupees(it.amount)}" }
        val text = if (prefs.lock) "Open the app to see it." else lines.joinToString()
        manager.notify(1, Notification.Builder(context, "bills").setSmallIcon(R.drawable.ic_stat).setContentTitle("Bill due in 2 days")
            .setContentText(text).setContentIntent(openApp(context)).setAutoCancel(true).build())
    }

    companion object {
        fun schedule(context: Context) {
            val alarms = context.getSystemService(AlarmManager::class.java)
            val intent = PendingIntent.getBroadcast(context, 1, Intent(context, Reminders::class.java), PendingIntent.FLAG_IMMUTABLE)
            if (!Prefs(context).remindBills) { alarms.cancel(intent); return }
            val nine = java.time.ZonedDateTime.now().withHour(9).withMinute(0).let { if (it.isBefore(java.time.ZonedDateTime.now())) it.plusDays(1) else it }
            alarms.setInexactRepeating(AlarmManager.RTC_WAKEUP, nine.toInstant().toEpochMilli(), AlarmManager.INTERVAL_DAY, intent)
        }
    }
}

/** Twice a day, look for a newer Sift and say so once for each version. */
class UpdateCheck : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = Prefs(context)
        if (!prefs.notifyUpdates) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                val updater = AppUpdater(context, prefs)
                updater.check(force = true)
                updater.release?.takeIf { updater.announce && it.version != prefs.notifiedVersion }?.let { r ->
                    val manager = context.getSystemService(NotificationManager::class.java)
                    if (!manager.areNotificationsEnabled()) return@let
                    manager.createNotificationChannel(NotificationChannel("updates", "App updates", NotificationManager.IMPORTANCE_DEFAULT))
                    manager.notify(2, Notification.Builder(context, "updates").setSmallIcon(R.drawable.ic_stat)
                        .setContentTitle("Sift ${r.version}${if (r.beta) " beta" else ""} is ready").setContentText("Tap to see what's new and update")
                        .setContentIntent(openApp(context)).setAutoCancel(true).build())
                    prefs.notifiedVersion = r.version
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        fun schedule(context: Context) {
            if (BuildConfig.EMULATOR_HOST.isNotEmpty()) return
            val alarms = context.getSystemService(AlarmManager::class.java)
            val intent = PendingIntent.getBroadcast(context, 2, Intent(context, UpdateCheck::class.java), PendingIntent.FLAG_IMMUTABLE)
            if (!Prefs(context).notifyUpdates) { alarms.cancel(intent); return }
            alarms.setInexactRepeating(AlarmManager.RTC, System.currentTimeMillis() + AlarmManager.INTERVAL_HOUR, AlarmManager.INTERVAL_HALF_DAY, intent)
        }
    }
}
