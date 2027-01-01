package com.jithintm.sift.extras

import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.jithintm.sift.core.*
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.max

// The richer widgets: comparisons, trends and several figures at once.

private val monthShort = DateTimeFormatter.ofPattern("MMM")
private val monthLong = DateTimeFormatter.ofPattern("MMMM")
private val dayShort = DateTimeFormatter.ofPattern("d MMM")
private const val GOOD = 0xFF2E8B57.toInt()
private const val OVER = 0xFFD9534F.toInt()

private fun Known.covered(month: YearMonth) = view.coverage.month(month) != Cover.NONE

/** What had been spent by the end of each day of [month], up to [last]. */
private fun Known.running(month: YearMonth, last: Int): List<Long> {
    val byDay = view.items.filter { it.month == month }.groupBy { it.txn.date.dayOfMonth }.mapValues { (_, l) -> l.sumOf { it.spend } }
    var sum = 0L
    return (1..last).map { sum += byDay[it] ?: 0L; sum }
}

/** This month's running total, and last month's in outline, in the box from [top] to [bottom]. */
private fun Sheet.paceLines(known: Known, top: Float, bottom: Float) {
    val month = YearMonth.from(known.end)
    val before = month.minusMonths(1)
    val now = known.running(month, known.end.dayOfMonth)
    val then = if (known.covered(before)) known.running(before, before.lengthOfMonth()) else emptyList()
    val most = max(1L, max(now.maxOrNull() ?: 0L, then.maxOrNull() ?: 0L)).toFloat()
    fun path(values: List<Long>) = Path().apply {
        values.forEachIndexed { i, v ->
            val x = w * i / 30f
            val y = bottom - (bottom - top) * v / most
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
    }
    fun pen(colour: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colour; style = Paint.Style.STROKE; strokeWidth = width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    canvas.drawLine(0f, bottom, w, bottom, pen(tint(ink, 0.12f), 1f))
    if (then.isNotEmpty()) canvas.drawPath(path(then), pen(tint(ink, 0.28f), 2f).apply { pathEffect = android.graphics.DashPathEffect(floatArrayOf(5f, 4f), 0f) })
    if (now.isNotEmpty()) {
        val x = w * (now.size - 1) / 30f
        canvas.drawPath(path(now).apply { lineTo(x, bottom); lineTo(0f, bottom); close() }, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tint(accent, 0.16f) })
        canvas.drawPath(path(now), pen(accent, 2.8f))
        dot(x, bottom - (bottom - top) * now.last() / most, 4f, accent)
    }
}

/** This month against last month up to the same day, or null when last month is unknown. */
private fun Known.ahead(): Long? {
    val month = YearMonth.from(end)
    val before = month.minusMonths(1)
    if (!covered(before)) return null
    val day = minOf(end.dayOfMonth, before.lengthOfMonth())
    return running(month, end.dayOfMonth).last() - running(before, day).last()
}

internal fun Sheet.pace(known: Known) {
    val month = YearMonth.from(known.end)
    title("Spending pace · ${month.format(monthShort)}")
    big(rupees(known.running(month, known.end.dayOfMonth).last()), 42f, 26f)
    val ahead = known.ahead()
    if (ahead == null) text("by ${known.end.format(dayShort)}", 0f, 58f, brush(11f, soft))
    else text("${rupees(kotlin.math.abs(ahead))} ${if (ahead > 0) "more" else "less"} than ${month.minusMonths(1).format(monthShort)} by this day",
        0f, 58f, brush(11f, if (ahead > 0) OVER else GOOD, true))
    if (h > 90) paceLines(known, 68f, h - 4)
}

internal fun Sheet.flow(known: Known) {
    title("Money in and out")
    val month = YearMonth.from(known.end)
    val months = (5L downTo 0L).map { month.minusMonths(it) }
    val totals = months.map { m -> if (known.covered(m)) Insights.totals(known.view.items, known.view.coverage, m) else null }
    val now = totals.last()
    val kept = (now?.income ?: 0L) - (now?.spent ?: 0L)
    val legend = "${month.format(monthShort)}: ${rupees(kotlin.math.abs(kept))} ${if (kept >= 0) "kept" else "short"}"
    text(legend, 0f, 30f, brush(11f, if (kept >= 0) GOOD else OVER, true))
    var end = w
    listOf("Out" to accent, "In" to tint(accent, 0.38f)).forEach { (name, colour) ->
        val used = text(name, end, 30f, brush(10f, soft), w, Paint.Align.RIGHT)
        dot(end - used - 7, 26.5f, 3.5f, colour)
        end -= used + 20
    }
    val top = 40f
    val bottom = h - 14
    val most = max(1L, totals.maxOf { max(it?.income ?: 0L, it?.spent ?: 0L) }).toFloat()
    val slot = w / months.size
    val bar = minOf(11f, slot * 0.3f)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    months.forEachIndexed { i, m ->
        val mid = slot * i + slot / 2
        text(m.format(monthShort), mid, h - 2, brush(9.5f, soft), slot, Paint.Align.CENTER)
        val t = totals[i]
        if (t == null) dot(mid, bottom - 4, 2f, tint(ink, 0.25f))
        else listOf(t.income to tint(accent, 0.38f), t.spent to accent).forEachIndexed { side, (value, colour) ->
            val height = max(2f, (bottom - top) * value / most)
            paint.color = colour
            val x = if (side == 0) mid - bar - 1 else mid + 1
            canvas.drawRoundRect(x, bottom - height, x + bar, bottom, bar / 2.5f, bar / 2.5f, paint)
        }
    }
    said.append("in ${rupees(now?.income ?: 0L)}, out ${rupees(now?.spent ?: 0L)}")
}

private fun Sheet.meter(y: Float, name: String, sum: String, fraction: Float, colour: Int) {
    val money = brush(11f, soft)
    val used = money.measureText(sum)
    text(sum, w, y + 11, money, used + 1, Paint.Align.RIGHT)
    text(name, 0f, y + 11, brush(12f, bold = true), w - used - 8)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tint(ink, 0.11f) }
    canvas.drawRoundRect(0f, y + 17, w, y + 24, 3.5f, 3.5f, paint)
    paint.color = colour
    if (fraction > 0) canvas.drawRoundRect(0f, y + 17, max(7f, w * fraction.coerceAtMost(1f)), y + 24, 3.5f, 3.5f, paint)
}

internal fun Sheet.budgets(known: Known) {
    val month = YearMonth.from(known.end)
    title("Budgets · ${month.format(monthLong)}")
    val all = known.view.budgets.keys.mapNotNull { name ->
        known.view.limit(name, month)?.takeIf { it > 0 }?.let { Triple(name, known.view.used(name, month), it) }
    }.sortedWith(compareByDescending<Triple<String, Long, Long>> { it.first == "Total" }.thenByDescending { it.second.toFloat() / it.third })
    if (all.isEmpty()) { text("No budgets yet · tap to set one", 0f, 40f, brush(12f, soft)); return }
    all.take(max(1, ((h - 20) / 34).toInt())).forEachIndexed { i, (name, used, limit) ->
        val part = used.toFloat() / limit
        meter(22f + i * 34, if (name == "Total") "Everything" else name, "${rupees(used)} of ${rupees(limit)}", part, if (part > 1) OVER else accent)
    }
}

internal fun Sheet.goals(known: Known) {
    title("Savings goals")
    val paid = Goals.payments(known.view.goals, known.view.items, known.view.goalOf)
    if (known.view.goals.isEmpty()) { text("No goals yet · tap to add one", 0f, 40f, brush(12f, soft)); return }
    val shown = known.view.goals.take(max(1, ((h - 20) / 46).toInt()))
    shown.forEachIndexed { i, goal ->
        val saved = Goals.saved(goal, paid[goal.id].orEmpty())
        val part = if (goal.target > 0) saved.toFloat() / goal.target else 0f
        val y = 22f + i * 46
        meter(y, goal.name, "${(part * 100).toInt()}%", part, accent)
        val need = Goals.needed(goal, saved, known.today)
        val how = if (saved >= goal.target) " · reached" else if (need != null) " · ${rupees(need)} a month" else ""
        text("${rupees(saved)} of ${rupees(goal.target)}$how", 0f, y + 37, brush(10f, soft))
    }
}

internal fun Sheet.worth(known: Known) {
    title("Net worth")
    val points = NetWorth.history(known.view.items.map { it.txn }, known.view.worth, YearMonth.from(known.end), 12)
    val now = points.lastOrNull()
    if (now == null) { text("Add a bank statement", 0f, 40f, brush(12f, soft)); return }
    big(rupees(now.net), 42f, 28f)
    val before = points.getOrNull(points.lastIndex - 1)
    if (before != null) {
        val change = now.net - before.net
        text("${if (change >= 0) "▲" else "▼"} ${rupees(kotlin.math.abs(change))} since ${before.month.format(monthShort)}", 0f, 58f, brush(11f, if (change >= 0) GOOD else OVER, true))
    }
    val owing = if (now.loans > 0) " · loans ${rupees(now.loans)}" else ""
    if (h > 84) text("Bank ${rupees(now.bank)} · other ${rupees(now.assets)}$owing", 0f, h - 2, brush(10f, soft))
    if (h < 120 || points.size < 2) return
    val top = 68f
    val bottom = h - 18
    val most = max(1L, points.maxOf { max(it.net, 0L) }).toFloat()
    val slot = w / points.size
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    points.forEachIndexed { i, p ->
        val height = max(3f, (bottom - top) * max(p.net, 0L) / most)
        paint.color = if (i == points.lastIndex) accent else tint(accent, 0.3f)
        canvas.drawRoundRect(slot * i + slot * 0.18f, bottom - height, slot * (i + 1) - slot * 0.18f, bottom, 3f, 3f, paint)
    }
}

internal fun Sheet.dashboard(known: Known) {
    val month = YearMonth.from(known.end)
    title("${month.format(monthLong)} so far")
    big(rupees(known.running(month, known.end.dayOfMonth).last()), 44f, 30f)
    known.ahead()?.let {
        text("${if (it > 0) "▲" else "▼"} ${rupees(kotlin.math.abs(it))} vs ${month.minusMonths(1).format(monthShort)}", w, 12f,
            brush(11f, if (it > 0) OVER else GOOD, true), w * 0.5f, Paint.Align.RIGHT)
    }
    // The lower rows have fixed heights; the chart takes what is left.
    val lower = 128f
    if (h - lower > 74) paceLines(known, 56f, h - lower)
    var y = h - lower + 14
    val all = Insights.byCategory(known.view.items.filter { it.month == month })
    val total = all.sumOf { it.second }
    if (total > 0) {
        val top = all.take(3)
        val shades = floatArrayOf(1f, 0.62f, 0.36f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val whole = RectF(0f, y, w, y + 10)
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(whole, 5f, 5f, Path.Direction.CW) })
        paint.color = tint(ink, 0.11f); canvas.drawRect(whole, paint)
        var x = 0f
        top.forEachIndexed { i, (_, sum) -> val width = w * sum / total; paint.color = tint(accent, shades[i]); canvas.drawRect(x, y, x + width - 1.5f, y + 10, paint); x += width }
        canvas.restore()
        top.forEachIndexed { i, (name, sum) ->
            val at = w / 3 * i
            dot(at + 4, y + 23, 3.5f, tint(accent, shades[i]))
            text(name, at + 11, y + 27, brush(10.5f, soft), w / 3 - 14)
            text(rupees(sum), at, y + 42, brush(12.5f, bold = true), w / 3 - 6)
        }
    }
    y += 54
    canvas.drawLine(0f, y, w, y, Paint().apply { color = tint(ink, 0.14f); strokeWidth = 1f })
    val bill = (0L..1L).flatMap { Insights.bills(known.view.recurring, known.view.coverage, YearMonth.from(known.today).plusMonths(it), known.today) }
        .filter { it.due == Due.UPCOMING && !it.date.isBefore(known.today) }.minByOrNull { it.date }
    val half = w / 2 - 6
    text("Next bill", 0f, y + 17, brush(10.5f, soft), half)
    text(bill?.let { "${rupees(it.amount)} · ${it.date.format(dayShort)}" } ?: "None soon", 0f, y + 33, brush(13f, bold = true), half)
    bill?.let { text(it.payee, 0f, y + 48, brush(10.5f, soft), half) }
    if (known.view.accounts.isNotEmpty()) {
        text("Balance", w, y + 17, brush(10.5f, soft), half, Paint.Align.RIGHT)
        text(rupees(known.view.accounts.sumOf { it.balance }), w, y + 33, brush(13f, bold = true), half, Paint.Align.RIGHT)
        text("up to ${known.end.format(dayShort)}", w, y + 48, brush(10.5f, soft), half, Paint.Align.RIGHT)
    }
}
