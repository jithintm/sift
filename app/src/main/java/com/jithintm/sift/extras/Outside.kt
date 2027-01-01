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
import com.jithintm.sift.R
import com.jithintm.sift.core.*
import com.jithintm.sift.data.*
import com.jithintm.sift.ui.MainActivity
import java.time.LocalDate
import java.time.YearMonth

// What the app shows outside its own screens: the home screen widget and bill reminders.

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
    // With app lock on, amounts must not be readable from the home screen.
    if (prefs.lock || end == null) {
        remote.setTextViewText(R.id.month, "Sift")
        remote.setTextViewText(R.id.spent, if (prefs.lock) "Locked" else "No statements")
        remote.setTextViewText(R.id.detail, "Tap to open")
    } else {
        val month = YearMonth.from(end)
        val totals = Insights.totals(view.items, view.coverage, month)
        val next = (0L..1L).flatMap { Insights.bills(view.recurring, view.coverage, month.plusMonths(it), LocalDate.now()) }.firstOrNull { it.due == Due.UPCOMING }
        remote.setTextViewText(R.id.month, month.month.name.lowercase().replaceFirstChar(Char::uppercase))
        remote.setTextViewText(R.id.spent, rupees(totals.spent) + " spent")
        remote.setTextViewText(R.id.detail, listOfNotNull(
            view.budgets["Total"]?.let { "${rupees((it - totals.budgeted))} left in budget" },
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

/** Once a day, mention bills due within two days. */
class Reminders : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) { schedule(context); return }
        val (prefs, view) = load(context)
        refreshOutside(context)
        if (!prefs.remindBills) return
        val today = LocalDate.now()
        val due = (0L..1L).flatMap { Insights.bills(view.recurring, view.coverage, YearMonth.from(today).plusMonths(it), today) }
            .filter { it.due == Due.UPCOMING && it.date == today.plusDays(2) }
        if (due.isEmpty()) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("bills", "Bill reminders", NotificationManager.IMPORTANCE_DEFAULT))
        val text = if (prefs.lock) "Open the app to see it." else due.joinToString { "${it.payee} about ${rupees(it.amount)}" }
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
