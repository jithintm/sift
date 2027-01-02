package com.jithintm.sift.extras

import com.jithintm.sift.ui.palettes
import androidx.compose.ui.graphics.toArgb
import android.util.SizeF
import android.os.Build
import android.graphics.Paint
import android.graphics.Canvas
import android.graphics.Bitmap
import android.graphics.RectF
import android.graphics.Typeface
import android.content.res.Configuration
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
import com.jithintm.sift.ui.AppActivity
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

// What the app shows outside its own screens: the home screen widgets and notifications.

internal fun load(context: Context): Pair<Prefs, View> {
    val prefs = Prefs(context)
    val library = Library(Db(context), prefs.device)
    val id = prefs.view.takeIf { v -> v == TOGETHER || library.profiles.any { it.id == v } } ?: library.profiles.first().id
    return prefs to library.view(id)
}

const val ADD_STATEMENT = "com.jithintm.sift.ADD"

/** The extra that names the screen a notification or widget opens: one of the [OpenTo] names. */
const val OPEN_SCREEN = "com.jithintm.sift.SCREEN"

object OpenTo {
    const val HOME = "home"
    const val BUDGETS = "budgets"
    const val BILLS = "bills"
    const val INSIGHTS = "insights"
    const val SPENDS = "spends"
    const val CALENDAR = "calendar"
    const val OWES = "owes"
    const val BALANCE = "balance"
    const val GOALS = "goals"
    const val MAIL = "mail"
    const val WORTH = "worth"
    const val LEAKS = "leaks"
}

/** Each target has its own [code]: PendingIntents that differ only in extras would otherwise be shared. */
internal fun openApp(context: Context, screen: String?, code: Int) = PendingIntent.getActivity(context, code,
    Intent(context, AppActivity::class.java).apply { if (screen != null) putExtra(OPEN_SCREEN, screen) }, PendingIntent.FLAG_IMMUTABLE)

private fun addStatement(context: Context, code: Int) = PendingIntent.getActivity(context, code,
    Intent(context, AppActivity::class.java).setAction(ADD_STATEMENT), PendingIntent.FLAG_IMMUTABLE)

/** The colours a widget uses: the app's palette and dark setting, with the backdrop and icon to match. */
internal class Look(val backdrop: Int, val add: Int, val ink: Int, val bar: Int)

internal fun styleOf(context: Context, prefs: Prefs): Look {
    val dark = prefs.dark == "dark" || (prefs.dark == "system" &&
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
    val palette = prefs.palette.coerceIn(palettes.indices)
    val ink = if (dark) 0xFFECEFEE.toInt() else 0xFF111614.toInt()
    val bar = if (dark) palettes[palette].hero.toArgb() else ink
    val backdrop = if (dark) R.drawable.widget_back_dark
        else listOf(R.drawable.widget_back_0, R.drawable.widget_back_1, R.drawable.widget_back_2, R.drawable.widget_back_3, R.drawable.widget_back_4, R.drawable.widget_back_5, R.drawable.widget_back_6, R.drawable.widget_back_7)[palette]
    return Look(backdrop, if (dark) R.drawable.widget_add_dark else R.drawable.widget_add, ink, bar)
}

/** Sets the backdrop and the colour of each text view in [texts]. */
internal fun paint(remote: RemoteViews, look: Look, vararg texts: Int) {
    remote.setInt(R.id.widget, "setBackgroundResource", look.backdrop)
    texts.forEach { remote.setTextColor(it, look.ink) }
}

/** This month's figures. Null while the app is locked, or before any statement has been added. */
private class Figures(val month: YearMonth, val spent: Long, val budgeted: Long, val limit: Long?, val next: String?, val end: LocalDate)

private fun figuresOf(prefs: Prefs, view: View): Figures? {
    val end = view.coverage.end ?: return null
    // With app lock on, amounts must not be readable from the home screen.
    if (prefs.lock) return null
    val month = YearMonth.from(end)
    val totals = Insights.totals(view.items, view.coverage, month)
    val next = (0L..1L).flatMap { Insights.bills(view.recurring, view.coverage, month.plusMonths(it), LocalDate.now()) }.firstOrNull { it.due == Due.UPCOMING }
    return Figures(month, totals.spent, totals.budgeted, view.limit("Total", month),
        next?.let { "${it.payee} ${rupees(it.amount)} on ${it.date.dayOfMonth}/${it.date.monthValue}" }, end)
}

private fun monthName(m: YearMonth) = m.month.name.lowercase().replaceFirstChar(Char::uppercase)

private fun drawSpend(context: Context, manager: AppWidgetManager, ids: IntArray) {
    val (prefs, view) = load(context)
    val look = styleOf(context, prefs)
    val figures = figuresOf(prefs, view)
    // A short widget has room for the figure only; a taller one shows the months behind it too.
    fun views(tall: Boolean): RemoteViews {
        val remote = RemoteViews(context.packageName, R.layout.widget)
        paint(remote, look, R.id.month, R.id.spent, R.id.detail, R.id.next)
        remote.setTextColor(R.id.detail, look.ink and 0x00FFFFFF or 0xB3000000.toInt())
        remote.setTextColor(R.id.next, look.ink and 0x00FFFFFF or 0xB3000000.toInt())
        remote.setImageViewResource(R.id.add, look.add)
        remote.setViewVisibility(R.id.chart, android.view.View.GONE)
        remote.setViewVisibility(R.id.next, android.view.View.GONE)
        if (figures == null) {
            remote.setTextViewText(R.id.month, "Sift")
            remote.setTextViewText(R.id.spent, if (prefs.lock) "Locked" else "No statements")
            remote.setTextViewText(R.id.detail, if (prefs.lock) "Tap to open" else "Tap + to add one")
        } else {
            remote.setTextViewText(R.id.month, "Spent in " + monthName(figures.month))
            remote.setTextViewText(R.id.spent, rupees(figures.spent))
            val budget = figures.limit?.let { if (it >= figures.budgeted) "${rupees(it - figures.budgeted)} left of ${rupees(it)}" else "${rupees(figures.budgeted - it)} over budget" }
            remote.setTextViewText(R.id.detail, listOfNotNull(budget,
                "Up to ${figures.end.dayOfMonth}/${figures.end.monthValue}/${figures.end.year}").joinToString("\n"))
            if (tall) figures.next?.let {
                remote.setTextViewText(R.id.next, "Next: $it")
                remote.setViewVisibility(R.id.next, android.view.View.VISIBLE)
            }
            if (tall) {
                val months = (5L downTo 0L).map { figures.month.minusMonths(it) }
                val spent = months.map { if (view.coverage.month(it) == Cover.NONE) null else Insights.totals(view.items, view.coverage, it).spent }
                remote.setImageViewBitmap(R.id.chart, bars(months, spent, look.bar, look.ink))
                remote.setViewVisibility(R.id.chart, android.view.View.VISIBLE)
            }
        }
        remote.setOnClickPendingIntent(R.id.widget, openApp(context, OpenTo.HOME, 0))
        remote.setOnClickPendingIntent(R.id.month, openApp(context, OpenTo.INSIGHTS, 4))
        remote.setOnClickPendingIntent(R.id.spent, openApp(context, OpenTo.INSIGHTS, 4))
        remote.setOnClickPendingIntent(R.id.next, openApp(context, OpenTo.BILLS, 5))
        remote.setOnClickPendingIntent(R.id.add, addStatement(context, 2))
        return remote
    }
    val remote = if (Build.VERSION.SDK_INT >= 31) RemoteViews(mapOf(SizeF(110f, 90f) to views(false), SizeF(160f, 170f) to views(true))) else views(true)
    manager.updateAppWidget(ids, remote)
}

/** Just this month's spend, with the + to add a statement. */
private fun drawSmall(context: Context, manager: AppWidgetManager, ids: IntArray) {
    val (prefs, view) = load(context)
    val look = styleOf(context, prefs)
    val figures = figuresOf(prefs, view)
    val remote = RemoteViews(context.packageName, R.layout.widget_small)
    paint(remote, look, R.id.month, R.id.spent)
    remote.setImageViewResource(R.id.add, look.add)
    if (figures == null) {
        remote.setTextViewText(R.id.month, "Sift")
        remote.setTextViewText(R.id.spent, if (prefs.lock) "Locked" else "No statements")
    } else {
        remote.setTextViewText(R.id.month, "Spent in " + monthName(figures.month))
        remote.setTextViewText(R.id.spent, rupees(figures.spent))
    }
    remote.setOnClickPendingIntent(R.id.widget, openApp(context, OpenTo.HOME, 0))
    remote.setOnClickPendingIntent(R.id.add, addStatement(context, 12))
    manager.updateAppWidget(ids, remote)
}

/** Budget used this month as a ring. */
private fun drawRing(context: Context, manager: AppWidgetManager, ids: IntArray) {
    val (prefs, view) = load(context)
    val look = styleOf(context, prefs)
    val figures = figuresOf(prefs, view)
    val remote = RemoteViews(context.packageName, R.layout.widget_ring)
    paint(remote, look, R.id.month, R.id.detail)
    if (figures == null) {
        remote.setTextViewText(R.id.month, "Budget used")
        remote.setImageViewBitmap(R.id.ring, ring(0f, "", look))
        remote.setTextViewText(R.id.detail, if (prefs.lock) "Locked" else "No statements")
    } else {
        remote.setTextViewText(R.id.month, "Budget in " + monthName(figures.month))
        val limit = figures.limit?.takeIf { it > 0 }
        if (limit == null) {
            remote.setImageViewBitmap(R.id.ring, ring(0f, "", look))
            remote.setTextViewText(R.id.detail, "No monthly budget set")
        } else {
            val fraction = figures.budgeted.toFloat() / limit
            remote.setImageViewBitmap(R.id.ring, ring(fraction, "${(fraction * 100).roundToInt()}%", look))
            remote.setTextViewText(R.id.detail, if (limit >= figures.budgeted) "${rupees(limit - figures.budgeted)} left of ${rupees(limit)}"
                else "${rupees(figures.budgeted - limit)} over budget")
        }
    }
    remote.setOnClickPendingIntent(R.id.widget, openApp(context, OpenTo.HOME, 0))
    manager.updateAppWidget(ids, remote)
}

/** Six rounded bars, the latest in full colour. A month without a statement is only a dot. */
private fun bars(months: List<YearMonth>, spent: List<Long?>, colour: Int, ink: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(600, 240, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 26f; textAlign = Paint.Align.CENTER }
    val most = spent.maxOf { it ?: 0L }.coerceAtLeast(1)
    val slot = 600f / months.size
    months.forEachIndexed { i, m ->
        val x = slot * i + slot / 2
        paint.color = if (i == months.lastIndex) colour else colour and 0x00FFFFFF or 0x40000000
        val value = spent[i]
        if (value == null) canvas.drawCircle(x, 190f, 6f, paint)
        else canvas.drawRoundRect(x - 34f, 196f - (180f * value / most).coerceAtLeast(20f), x + 34f, 196f, 20f, 20f, paint)
        paint.color = ink and 0x00FFFFFF or 0x99000000.toInt()
        canvas.drawText(m.month.name.take(3).lowercase().replaceFirstChar(Char::uppercase), x, 232f, paint)
    }
    return bitmap
}

/** A ring filled to [fraction] of the way round, with [label] in the middle. */
private fun ring(fraction: Float, label: String, look: Look): Bitmap {
    val bitmap = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 22f; strokeCap = Paint.Cap.ROUND }
    val box = RectF(22f, 22f, 218f, 218f)
    arc.color = look.ink and 0x00FFFFFF or 0x33000000
    canvas.drawArc(box, 0f, 360f, false, arc)
    if (fraction > 0f) {
        arc.color = look.bar
        canvas.drawArc(box, -90f, 360f * fraction.coerceAtMost(1f), false, arc)
    }
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.ink; textSize = 54f; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    canvas.drawText(label, 120f, 120f + text.textSize / 3, text)
    return bitmap
}

class SpendWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = drawSpend(context, manager, ids)
}

class SpendSmallWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = drawSmall(context, manager, ids)
}

class BudgetRingWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = drawRing(context, manager, ids)
}

fun refreshOutside(context: Context) {
    val manager = AppWidgetManager.getInstance(context)
    fun ids(widget: Class<*>) = manager.getAppWidgetIds(ComponentName(context, widget))
    ids(SpendWidget::class.java).takeIf { it.isNotEmpty() }?.let { drawSpend(context, manager, it) }
    ids(SpendSmallWidget::class.java).takeIf { it.isNotEmpty() }?.let { drawSmall(context, manager, it) }
    ids(BudgetRingWidget::class.java).takeIf { it.isNotEmpty() }?.let { drawRing(context, manager, it) }
    refreshDrawn(context, manager)
    pinned(context)
}

/**
 * Says once when a budget reaches four fifths, and once when it is passed. Statements arrive after
 * the fact, so last month still counts. A trip with its own budget is judged the same way, keyed by
 * the month it ends in, so it also says once.
 */
fun budgetAlerts(context: Context, view: View, prefs: Prefs, today: LocalDate) {
    val manager = context.getSystemService(NotificationManager::class.java)
    if (!prefs.budgetAlerts || !manager.areNotificationsEnabled()) return
    val month = view.coverage.end?.let(YearMonth::from) ?: return
    if (month < YearMonth.from(today).minusMonths(1)) return
    val limits = view.budgets.keys.associateWith { view.limit(it, month)!! }
    val trips = view.trips.filter { it.budget > 0 }.mapNotNull { t ->
        (t.to ?: t.from)?.let(YearMonth::from)?.takeIf { it >= month.minusMonths(1) }?.let { t to it }
    }
    val tripNames = trips.associate { (t, _) -> "trip:${t.id}" to t.name }
    val alerts = Budgets.alerts(limits) { view.used(it, month) }.map { it to month } +
        trips.flatMap { (t, m) ->
            Budgets.alerts(mapOf("trip:${t.id}" to t.budget)) { view.items.filter { item -> item.trip?.id == t.id }.sumOf { it.spend } }.map { it to m }
        }
    val sent = prefs.alerted
    val fresh = alerts.filter { (a, m) -> "${prefs.view}|${a.key(m)}" !in sent }
    if (fresh.isEmpty()) return
    // Passing the limit also settles the earlier warning.
    prefs.alerted = (sent + fresh.flatMap { (a, m) -> listOf("${prefs.view}|${a.key(m)}", "${prefs.view}|${a.copy(over = false).key(m)}") })
        .filter { it.split('|')[1] >= month.minusMonths(2).toString() }.toSet()
    manager.createNotificationChannel(NotificationChannel("budgets", "Budget alerts", NotificationManager.IMPORTANCE_DEFAULT))
    val text = if (prefs.lock) "Open the app to see it." else fresh.joinToString("\n") { (a, _) ->
        val name = if (a.name == "Total") "Monthly budget" else tripNames[a.name]?.let { "Trip $it" } ?: a.name
        if (a.over) "$name: over by ${rupees(a.used - a.limit)}" else "$name: ${rupees(a.used)} of ${rupees(a.limit)}"
    }
    manager.notify(3, Notification.Builder(context, "budgets").setSmallIcon(R.drawable.ic_stat)
        .setContentTitle(if (fresh.any { it.first.over }) "Over budget" else "Close to a budget").setContentText(text.substringBefore('\n'))
        .setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(openApp(context, OpenTo.BUDGETS, 3)).setAutoCancel(true).build())
}

/** Once a day, mention bills due within two days. */
class Reminders : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) { schedule(context); UpdateCheck.schedule(context); pinned(context); return }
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
            .setContentText(text).setContentIntent(openApp(context, OpenTo.BILLS, 1)).setAutoCancel(true).build())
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
                        .setContentTitle("Sift ${r.version}${if (r.beta && '-' !in r.version) " beta" else ""} is ready").setContentText("Tap to see what's new and update")
                        .setContentIntent(openApp(context, null, 6)).setAutoCancel(true).build())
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
            alarms.setInexactRepeating(AlarmManager.RTC, System.currentTimeMillis() + AlarmManager.INTERVAL_HOUR, AlarmManager.INTERVAL_HOUR, intent)
        }
    }
}
