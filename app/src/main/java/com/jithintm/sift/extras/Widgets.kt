package com.jithintm.sift.extras

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextPaint
import android.text.TextUtils
import android.widget.RemoteViews
import androidx.core.content.res.ResourcesCompat
import com.jithintm.sift.R
import com.jithintm.sift.core.*
import com.jithintm.sift.data.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.max
import kotlin.math.sqrt

// Widgets that are drawn whole, to whatever size they have been dragged to.

private val shortDate = DateTimeFormatter.ofPattern("d MMM")

/** A canvas measured in dp. [w] and [h] are the room inside the padding. */
internal class Sheet(val canvas: Canvas, val w: Float, val h: Float, val ink: Int, val accent: Int, private val face: Typeface) {
    /** What a screen reader is told in place of the picture. */
    val said = StringBuilder()

    fun tint(colour: Int, alpha: Float) = colour and 0x00FFFFFF or ((alpha * 255).toInt() shl 24)
    val soft = tint(ink, 0.65f)

    fun brush(size: Float, colour: Int = ink, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size; color = colour; typeface = face
        if (bold) fontVariationSettings = "'wght' 800"
    }

    /** Draws [s] with its baseline at [y], cut short to [room]; returns the width used. */
    fun text(s: String, x: Float, y: Float, p: TextPaint, room: Float = w - x, align: Paint.Align = Paint.Align.LEFT): Float {
        val shown = TextUtils.ellipsize(s, p, max(0f, room), TextUtils.TruncateAt.END).toString()
        p.textAlign = align
        canvas.drawText(shown, x, y, p)
        if (shown.isNotEmpty()) said.append(shown).append(", ")
        return p.measureText(shown)
    }

    /** [s] at the largest size up to [size] that fits in [room]. */
    fun big(s: String, y: Float, size: Float, room: Float = w) {
        val p = brush(size, bold = true)
        if (p.measureText(s) > room) p.textSize = size * room / p.measureText(s)
        text(s, 0f, y, p)
    }

    fun title(s: String) = text(s, 0f, 12f, brush(13f, bold = true))

    fun dot(x: Float, y: Float, r: Float, colour: Int) = canvas.drawCircle(x, y, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colour })

    /** A line of a list: a name over a note, with a sum at the end. */
    fun row(y: Float, name: String, note: String, sum: String, sumColour: Int = ink, left: Float = 0f) {
        val money = brush(13f, sumColour, true)
        val used = money.measureText(sum)
        text(sum, w, y + 13, money, used + 1, Paint.Align.RIGHT)
        text(name, left, y + 13, brush(13f), w - left - used - 8)
        text(note, left, y + 27, brush(10.5f, soft), w - left - used - 8)
    }
}

/** What there is to draw from. [end] is the last day anything is known about. */
internal class Known(val view: View, val end: LocalDate, val today: LocalDate)

private fun Sheet.categories(known: Known) {
    val month = YearMonth.from(known.end)
    val all = Insights.byCategory(known.view.items.filter { it.month == month })
    title("Where ${month.month.name.lowercase().replaceFirstChar(Char::uppercase)} went")
    if (all.isEmpty()) { text("Nothing spent yet", 0f, 40f, brush(12f, soft)); return }
    val total = all.sumOf { it.second }
    val top = if (all.size > 4) all.take(3) + ("Other" to all.drop(3).sumOf { it.second }) else all
    val shades = floatArrayOf(1f, 0.66f, 0.42f, 0.24f)
    // The ring sits beside the list when there is room across, and above it when there is not.
    val beside = w >= h * 1.25f
    val d = if (beside) minOf(h - 24, w * 0.34f) else minOf(w, h - 24 - top.size * 18f).coerceAtLeast(0f)
    if (d >= 48) {
        val stroke = d * 0.15f
        val x = if (beside) 0f else (w - d) / 2
        val box = RectF(x + stroke / 2, 22 + stroke / 2, x + d - stroke / 2, 22 + d - stroke / 2)
        val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke }
        var from = -90f
        top.forEachIndexed { i, (_, sum) ->
            val sweep = 360f * sum / total
            arc.color = tint(accent, shades[i])
            canvas.drawArc(box, from, max(0.5f, sweep - if (top.size > 1) 2f else 0f), false, arc)
            from += sweep
        }
        val p = brush(d * 0.15f, bold = true)
        val sum = rupees(total)
        if (p.measureText(sum) > d - stroke * 2.4f) p.textSize *= (d - stroke * 2.4f) / p.measureText(sum)
        text(sum, x + d / 2, 22 + d / 2 + p.textSize / 3, p, d, Paint.Align.CENTER)
    }
    val left = if (beside && d >= 48) d + 14 else 0f
    var y = if (beside) 22f + max(0f, (minOf(h - 22, d) - top.size * 20f) / 2) else 28f + if (d >= 48) d else 0f
    top.forEachIndexed { i, (name, sum) ->
        if (y + 14 > h) return
        dot(left + 4, y + 9, 4f, tint(accent, shades[i]))
        val money = rupees(sum)
        val used = brush(12f, bold = true).measureText(money)
        text(money, w, y + 13, brush(12f, bold = true), used + 1, Paint.Align.RIGHT)
        text(name, left + 14, y + 13, brush(12f), w - left - 14 - used - 6)
        y += if (beside) 20f else 18f
    }
}

private fun Sheet.bills(known: Known) {
    title("Bills coming up")
    val month = YearMonth.from(known.today)
    val repeating = (0L..2L).flatMap { Insights.bills(known.view.recurring, known.view.coverage, month.plusMonths(it), known.today) }
        .filter { it.due == Due.UPCOMING && !it.date.isBefore(known.today) }
        .filter { known.view.cardDues.isEmpty() || it.payee != Plan.CARD_BILL }
        .map { Triple(it.payee, it.date, it.amount) }
    val cards = known.view.cardDues.filter { !it.paid && !it.date.isBefore(known.today) }.map { Triple("Card ··${it.digits}", it.date, it.amount) }
    val next = (repeating + cards).sortedBy { it.second }.take(max(1, ((h - 22) / 34).toInt()))
    if (next.isEmpty()) text("None in the next few weeks", 0f, 40f, brush(12f, soft))
    next.forEachIndexed { i, (name, date, amount) ->
        val days = java.time.temporal.ChronoUnit.DAYS.between(known.today, date)
        val soon = when (days) { 0L -> "today"; 1L -> "tomorrow"; else -> "in $days days" }
        row(22f + i * 34, name, "${date.format(shortDate)} · $soon", rupees(amount))
    }
}

private fun Sheet.latest(known: Known) {
    title("Latest payments")
    val list = known.view.items.sortedByDescending { it.txn.date }.take(max(1, ((h - 22) / 34).toInt()))
    list.forEachIndexed { i, item ->
        val y = 22f + i * 34
        dot(11f, y + 15, 11f, tint(accent, 0.22f))
        text(item.payee.take(1).uppercase(), 11f, y + 19.5f, brush(12f, bold = true), 20f, Paint.Align.CENTER)
        val money = item.txn.amount
        row(y, item.payee, "${item.txn.date.format(shortDate)} · ${item.category}", (if (money > 0) "+" else "−") + rupees(kotlin.math.abs(money)),
            if (money > 0) accent else ink, 30f)
    }
}

private fun Sheet.heat(known: Known) {
    val month = YearMonth.from(known.end)
    val spent = known.view.items.filter { it.month == month }.groupBy { it.txn.date.dayOfMonth }.mapValues { (_, l) -> l.sumOf { it.spend } }
    val accounts = known.view.accounts.map { it.key }
    val title = month.format(DateTimeFormatter.ofPattern("MMMM"))
    val used = text(title, 0f, 12f, brush(13f, bold = true))
    val sum = rupees(spent.values.sum())
    if (brush(13f, bold = true).measureText(sum) < w - used - 8) text(sum, w, 12f, brush(13f, soft, true), w, Paint.Align.RIGHT)
    val first = month.atDay(1).dayOfWeek.value - 1
    val weeks = (first + month.lengthOfMonth() + 6) / 7
    val cw = w / 7
    val ch = (h - 22) / weeks
    val most = max(1L, spent.values.maxOrNull() ?: 1L)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val from = said.length
    for (day in 1..month.lengthOfMonth()) {
        val at = first + day - 1
        val x = (at % 7) * cw
        val y = 22 + (at / 7) * ch
        val covered = accounts.isEmpty() || accounts.any { known.view.coverage.covered(it, month.atDay(day)) }
        // The square root keeps one rent day from washing every other day out.
        val strength = sqrt((spent[day] ?: 0L).toFloat() / most)
        fill.color = if (!covered) tint(ink, 0.05f) else if (strength == 0f) tint(ink, 0.11f) else tint(accent, 0.25f + 0.75f * strength)
        val r = minOf(cw, ch) * 0.24f
        canvas.drawRoundRect(x + 1.5f, y + 1.5f, x + cw - 1.5f, y + ch - 1.5f, r, r, fill)
        if (ch >= 14) {
            val dark = (0.299f * (accent shr 16 and 255) + 0.587f * (accent shr 8 and 255) + 0.114f * (accent and 255)) < 140
            val colour = if (strength > 0.55f) (if (dark) 0xFFFFFFFF.toInt() else 0xFF111614.toInt()) else if (covered) ink else soft
            text("$day", x + cw / 2, y + ch / 2 + 3.5f, brush(minOf(10f, ch * 0.55f), colour), cw, Paint.Align.CENTER)
        }
    }
    // Thirty day numbers are noise to a screen reader.
    said.setLength(from)
}

private fun Sheet.owed(known: Known) {
    title("Owed to you")
    val debts = Insights.debts(known.view.items).filter { it.owed > 0 }.sortedByDescending { it.owed }
    big(rupees(debts.sumOf { it.owed }), 44f, 28f)
    if (debts.isEmpty()) { text("All settled", 0f, 64f, brush(12f, soft)); return }
    val room = max(0, ((h - 52) / 22).toInt())
    debts.take(room).forEachIndexed { i, debt ->
        val y = 54f + i * 22
        dot(9f, y + 10, 9f, tint(accent, 0.22f))
        text(debt.person.take(1).uppercase(), 9f, y + 14, brush(11f, bold = true), 18f, Paint.Align.CENTER)
        val money = rupees(debt.owed)
        val used = brush(12f, bold = true).measureText(money)
        text(money, w, y + 14, brush(12f, bold = true), used + 1, Paint.Align.RIGHT)
        text(debt.person, 24f, y + 14, brush(12f), w - 24 - used - 6)
    }
}

private fun Sheet.balance(known: Known) {
    title("Total balance")
    val accounts = known.view.accounts
    if (accounts.isEmpty()) { text("Add a bank statement", 0f, 40f, brush(12f, soft)); return }
    big(rupees(accounts.sumOf { it.balance }), 44f, 30f)
    text("up to ${known.end.format(shortDate)}", 0f, 60f, brush(11f, soft))
    val lists = Ledger.ordered(known.view.items.map { it.txn }).groupBy { it.account }.values
    val points = (89L downTo 0L).mapNotNull { back ->
        val day = known.end.minusDays(back)
        lists.mapNotNull { l -> l.lastOrNull { !it.date.isAfter(day) }?.balance }.takeIf { it.isNotEmpty() }?.sum()
    }
    if (points.size < 2 || h < 90) return
    val low = points.min()
    val range = max(1L, points.max() - low).toFloat()
    val top = 70f
    val line = Path()
    points.forEachIndexed { i, v ->
        val x = w * i / (points.size - 1)
        val y = h - 3 - (h - 3 - top) * (v - low) / range
        if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
    }
    canvas.drawPath(Path(line).apply { lineTo(w, h); lineTo(0f, h); close() }, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tint(accent, 0.16f) })
    canvas.drawPath(line, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accent; style = Paint.Style.STROKE; strokeWidth = 2.5f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    })
}

private const val PAD = 14f

/** A widget that is one picture; tapping it opens [opens]. */
abstract class Drawn internal constructor(private val opens: String, private val code: Int, private val drawing: Sheet.(Known) -> Unit) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = draw(context, manager, ids)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = draw(context, manager, intArrayOf(id))

    internal fun draw(context: Context, manager: AppWidgetManager, ids: IntArray, data: Pair<Prefs, View> = load(context)) {
        val (prefs, view) = data
        val look = styleOf(context, prefs)
        val end = view.coverage.end ?: view.items.maxOfOrNull { it.txn.date }
        val density = context.resources.displayMetrics.density
        val face = ResourcesCompat.getFont(context, R.font.jakarta) ?: Typeface.DEFAULT
        ids.forEach { id ->
            val options = manager.getAppWidgetOptions(id)
            val wide = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 }?.coerceAtMost(420) ?: 170
            val tall = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 }?.coerceAtMost(420) ?: 170
            val bitmap = Bitmap.createBitmap((wide * density).toInt(), (tall * density).toInt(), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.scale(density, density)
            canvas.translate(PAD, PAD)
            val sheet = Sheet(canvas, wide - 2 * PAD, tall - 2 * PAD, look.ink, look.bar, face)
            // With app lock on, nothing about money may be readable from the home screen.
            if (prefs.lock || end == null) {
                sheet.title("Sift")
                sheet.text(if (prefs.lock) "Locked · tap to open" else "Add a statement", 0f, 36f, sheet.brush(12f, sheet.soft))
            } else sheet.drawing(Known(view, end, LocalDate.now()))
            val remote = RemoteViews(context.packageName, R.layout.widget_drawn)
            paint(remote, look)
            remote.setImageViewBitmap(R.id.picture, bitmap)
            remote.setContentDescription(R.id.picture, sheet.said.toString().trimEnd(',', ' '))
            remote.setOnClickPendingIntent(R.id.widget, openApp(context, opens, code))
            manager.updateAppWidget(id, remote)
        }
    }
}

class CategoryWidget : Drawn(OpenTo.INSIGHTS, 20, { categories(it) })
class BillsWidget : Drawn(OpenTo.BILLS, 21, { bills(it) })
class LatestWidget : Drawn(OpenTo.SPENDS, 22, { latest(it) })
class HeatWidget : Drawn(OpenTo.CALENDAR, 23, { heat(it) })
class OwedWidget : Drawn(OpenTo.OWES, 24, { owed(it) })
class BalanceWidget : Drawn(OpenTo.BALANCE, 25, { balance(it) })
class DashboardWidget : Drawn(OpenTo.HOME, 26, { dashboard(it) })
class PaceWidget : Drawn(OpenTo.INSIGHTS, 27, { pace(it) })
class FlowWidget : Drawn(OpenTo.INSIGHTS, 28, { flow(it) })
class BudgetsWidget : Drawn(OpenTo.BUDGETS, 29, { budgets(it) })
class GoalsWidget : Drawn(OpenTo.GOALS, 30, { goals(it) })
class WorthWidget : Drawn(OpenTo.WORTH, 31, { worth(it) })

internal fun refreshDrawn(context: Context, manager: AppWidgetManager) {
    // Read once, and only if something is placed: with every widget on the home screen it would otherwise be read twelve times.
    val data = lazy { load(context) }
    listOf(CategoryWidget(), BillsWidget(), LatestWidget(), HeatWidget(), OwedWidget(), BalanceWidget(),
        DashboardWidget(), PaceWidget(), FlowWidget(), BudgetsWidget(), GoalsWidget(), WorthWidget()).forEach { widget ->
        val ids = manager.getAppWidgetIds(ComponentName(context, widget.javaClass))
        if (ids.isNotEmpty()) widget.draw(context, manager, ids, data.value)
    }
}
