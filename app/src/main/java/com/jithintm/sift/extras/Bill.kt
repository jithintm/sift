package com.jithintm.sift.extras

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.jithintm.sift.R
import com.jithintm.sift.core.*
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

// What someone owes, drawn as a paper bill to send them.

private const val WIDTH = 1080
private const val MARGIN = 48f
private const val PAD = 72f
private const val ROW = 124f
private const val ROWS = 30
private const val INK = 0xFF111614.toInt()
private const val FAINT = 0xFF6B7471.toInt()
private const val BEHIND = 0xFFC3F0D9.toInt()

private val date = DateTimeFormatter.ofPattern("d MMM yyyy")

/** What goes on the payment part of a bill. [amount] is what is asked for now. */
data class Payment(val upi: String, val name: String, val amount: Long, val style: QrStyle)

class BillImage(val bitmap: Bitmap, /** The style asked for could not be read back, so the plain one was used. */ val plain: Boolean)

fun drawBill(context: Context, debt: Debt, pay: Payment, today: LocalDate): BillImage {
    val photo = if (pay.style.fill.photo) qrPhoto(context) else null
    val link = if (pay.upi.isEmpty()) "" else Upi.link(pay.upi, pay.name, pay.amount, "Shared expenses")
    val first = paint(context, debt, pay, link, photo, today, pay.style)
    if (link.isEmpty() || readsWhenSent(first.first, first.second, link)) return BillImage(first.first, false)
    if (pay.style.plain) return BillImage(first.first, false)
    first.first.recycle()
    return BillImage(paint(context, debt, pay, link, null, today, QrStyle()).first, true)
}

/** Chat apps shrink and recompress pictures, so the code is read from a copy treated the same way. */
private fun readsWhenSent(bill: Bitmap, box: RectF, link: String): Boolean {
    val scale = minOf(1f, 1600f / maxOf(bill.width, bill.height))
    val small = Bitmap.createScaledBitmap(bill, (bill.width * scale).toInt(), (bill.height * scale).toInt(), true)
    val jpeg = java.io.ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 70, it) }.toByteArray()
    val sent = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
    return readQr(sent, RectF(box.left * scale, box.top * scale, box.right * scale, box.bottom * scale)) == link
}

private fun paint(context: Context, debt: Debt, pay: Payment, link: String, photo: Bitmap?, today: LocalDate, style: QrStyle): Pair<Bitmap, RectF> {
    val upi = pay.upi
    val open = debt.shares.filter { !it.second.paid }.sortedBy { it.first.txn.date }
    // A very long bill would be unreadable once a chat shrinks it, so the oldest items are summed into one line.
    val earlier = open.dropLast(ROWS)
    val shown = open.takeLast(ROWS)
    val rows = shown.size + if (earlier.isEmpty()) 0 else 1
    val side = 760f
    val height = (560 + rows * ROW + if (upi.isEmpty()) 0f else side + 210f + if (pay.amount != debt.owed) 70f else 0f).toInt()

    val bitmap = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(BEHIND)

    // The paper, torn off at the top and bottom.
    val left = MARGIN
    val right = WIDTH - MARGIN
    val top = MARGIN
    val bottom = height - MARGIN
    val teeth = 24
    val step = (right - left) / teeth
    val paper = Path().apply {
        moveTo(left, top)
        for (i in 0 until teeth) { lineTo(left + step * i + step / 2, top + 20); lineTo(left + step * (i + 1), top) }
        lineTo(right, bottom)
        for (i in teeth downTo 1) { lineTo(left + step * i - step / 2, bottom - 20); lineTo(left + step * (i - 1), bottom) }
        close()
    }
    canvas.drawPath(paper, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() })

    // A typewriter face, like a printed receipt. It has no rupee sign; Android takes that from the system font.
    val face = ResourcesCompat.getFont(context, R.font.courier_prime) ?: Typeface.MONOSPACE
    val heavy = ResourcesCompat.getFont(context, R.font.courier_prime_bold) ?: Typeface.MONOSPACE
    fun paint(size: Float, colour: Int = INK, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size; color = colour; typeface = if (bold) heavy else face
    }
    val x = left + PAD
    val end = right - PAD
    fun text(s: String, y: Float, p: TextPaint, atEnd: Boolean = false, middle: Boolean = false) {
        p.textAlign = if (atEnd) Paint.Align.RIGHT else if (middle) Paint.Align.CENTER else Paint.Align.LEFT
        canvas.drawText(s, if (atEnd) end else if (middle) WIDTH / 2f else x, y, p)
    }
    val dashes = Paint().apply { color = FAINT; strokeWidth = 3f; this.style = Paint.Style.STROKE; pathEffect = DashPathEffect(floatArrayOf(14f, 12f), 0f) }
    fun rule(y: Float) = canvas.drawLine(x, y, end, y, dashes)

    var y = top + 130
    val title = paint(56f, bold = true).apply { letterSpacing = 0.08f }
    text(TextUtils.ellipsize("FOR ${debt.person.uppercase()}", title, end - x, TextUtils.TruncateAt.END).toString(), y, title, middle = true)
    y += 56
    text(today.format(date), y, paint(32f, FAINT), middle = true)
    y += 48
    rule(y)

    fun row(name: String, sub: String, amount: Long) {
        val money = paint(40f, bold = true)
        val sum = rupees(amount, true)
        val named = paint(40f)
        text(TextUtils.ellipsize(name, named, end - x - money.measureText(sum) - 32, TextUtils.TruncateAt.END).toString(), y + 60, named)
        text(sum, y + 60, money, atEnd = true)
        text(sub, y + 102, paint(30f, FAINT))
        y += ROW
    }
    y += 12
    if (earlier.isNotEmpty()) row("Earlier items", "${earlier.size} in all", earlier.sumOf { it.second.amount })
    shown.forEach { (item, share) ->
        val lent = item.category == Categories.LENT
        val of = if (!lent && share.amount < -item.txn.amount) " · share of ${rupees(-item.txn.amount, true)}" else ""
        row(if (lent) "Money lent" else item.payee, item.txn.date.format(date) + of, share.amount)
    }
    y += 24
    rule(y)
    y += 96
    text("TOTAL", y, paint(48f, bold = true).apply { letterSpacing = 0.08f })
    text(rupees(debt.owed, true), y, paint(64f, bold = true), atEnd = true)
    var box = RectF()
    if (upi.isNotEmpty()) {
        if (pay.amount != debt.owed) {
            y += 70
            text("Asking now", y, paint(36f))
            text(rupees(pay.amount, true), y, paint(44f, bold = true), atEnd = true)
        }
        y += 60
        box = RectF((WIDTH - side) / 2, y, (WIDTH + side) / 2, y + side)
        drawQr(canvas, box, link, style, photo)
        y += side + 56
        text("Scan to pay ${rupees(pay.amount, true)}", y, paint(34f, bold = true), middle = true)
        y += 46
        text(upi, y, paint(30f, FAINT), middle = true)
    }
    return bitmap to box
}

/** Draws the bill and returns the share sheet intent; nothing is sent until the user picks an app and sends it. */
fun billIntent(context: Context, debt: Debt, pay: Payment, drawn: Bitmap): Intent {
    val upi = pay.upi
    val folder = File(context.cacheDir, "bills").apply { mkdirs() }
    // Only the latest bill is kept.
    folder.listFiles()?.forEach { it.delete() }
    val file = File(folder, "bill-${System.currentTimeMillis()}.png")
    file.outputStream().use { drawn.compress(Bitmap.CompressFormat.PNG, 100, it) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    // The link opens a page that hands over to a UPI app; what follows "#" is never sent to a server.
    val how = if (upi.isEmpty()) "" else "\nPay to UPI ID: $upi\nOr open: https://jithintm.github.io/sift/pay/#pa=${Uri.encode(upi)}&am=${Upi.plain(pay.amount)}"
    val send = Intent(Intent.ACTION_SEND).setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_TEXT, "Hi ${debt.person}, you owe me ${rupees(debt.owed, true)}.$how")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // The preview in the share sheet reads the picture through the clip data.
    send.clipData = ClipData.newRawUri(null, uri)
    return Intent.createChooser(send, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
