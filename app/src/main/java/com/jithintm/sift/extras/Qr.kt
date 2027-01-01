package com.jithintm.sift.extras

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import java.io.File
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

// The payment QR code on a bill: drawn here so that it can be styled, then read back to be sure it works.

/** The shape of each dot. */
enum class QrShape(val label: String) { SQUARE("Square"), DOTS("Round"), LIQUID("Liquid"), DIAMONDS("Diamonds"), HEARTS("Hearts"), STARS("Stars") }

/** What the dots are filled with. The photo ones need a picture. */
enum class QrFill(val label: String, val photo: Boolean = false) {
    INK("Ink"), GREEN("Green"), GRADIENT("Gradient"), PHOTO("Photo in dots", true), ART("Photo art", true)
}

data class QrStyle(val shape: QrShape = QrShape.SQUARE, val fill: QrFill = QrFill.INK) {
    val plain get() = this == QrStyle()
    override fun toString() = "${shape.name}/${fill.name}"

    companion object {
        fun of(saved: String) = QrStyle(QrShape.entries.firstOrNull { it.name == saved.substringBefore('/') } ?: QrShape.SQUARE,
            QrFill.entries.firstOrNull { it.name == saved.substringAfter('/') } ?: QrFill.INK)
    }
}

private const val DARK = 0xFF111614.toInt()
private const val DEEP = 0xFF0B5D3B.toInt()
private const val PLUM = 0xFF4A1D6B.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()
/** The blank border a scanner needs, in modules. */
private const val QUIET = 4

private fun photoFile(context: Context) = File(context.filesDir, "qr_photo.jpg")

fun qrPhoto(context: Context): Bitmap? = photoFile(context).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

/** Keeps a smaller private copy of the picked picture. */
fun saveQrPhoto(context: Context, uri: Uri): Boolean = runCatching {
    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        val longest = max(info.size.width, info.size.height)
        if (longest > 1200) decoder.setTargetSize(info.size.width * 1200 / longest, info.size.height * 1200 / longest)
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    photoFile(context).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
}.isSuccess

/** One dot of [shape] centred on [x],[y], [size] across. */
private fun dot(canvas: Canvas, shape: QrShape, x: Float, y: Float, size: Float, paint: Paint) {
    val r = size / 2
    when (shape) {
        QrShape.SQUARE -> canvas.drawRect(x - r, y - r, x + r, y + r, paint)
        QrShape.DOTS, QrShape.LIQUID -> canvas.drawCircle(x, y, r, paint)
        // Pointed shapes are drawn a little over their square, or too little of it is dark to read.
        QrShape.DIAMONDS -> canvas.drawPath(Path().apply {
            val d = r * 1.28f
            moveTo(x, y - d); lineTo(x + d, y); lineTo(x, y + d); lineTo(x - d, y); close()
        }, paint)
        QrShape.HEARTS -> canvas.drawPath(Path().apply {
            val h = r * 1.16f
            moveTo(x, y + h)
            cubicTo(x - h * 1.5f, y, x - h * 0.9f, y - h * 1.35f, x, y - h * 0.45f)
            cubicTo(x + h * 0.9f, y - h * 1.35f, x + h * 1.5f, y, x, y + h)
            close()
        }, paint)
        QrShape.STARS -> canvas.drawPath(Path().apply {
            for (i in 0 until 10) {
                val far = if (i % 2 == 0) r * 1.4f else r * 0.82f
                val a = Math.PI * i / 5 - Math.PI / 2
                val px = x + (far * cos(a)).toFloat()
                val py = y + (far * sin(a)).toFloat()
                if (i == 0) moveTo(px, py) else lineTo(px, py)
            }
            close()
        }, paint)
    }
}

/** The middle square of [photo], stretched over [box], with its colours passed through [matrix]. */
private fun photoPaint(photo: Bitmap, box: RectF, matrix: ColorMatrix) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
    val side = minOf(photo.width, photo.height)
    val scale = box.width() / side
    shader = BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setLocalMatrix(Matrix().apply {
            setTranslate(-(photo.width - side) / 2f, -(photo.height - side) / 2f)
            postScale(scale, scale)
            postTranslate(box.left, box.top)
        })
    }
    colorFilter = ColorMatrixColorFilter(matrix)
}

/** Darkened for dots, so that even a white picture stays readable on the white plate. */
private fun darker() = ColorMatrix().apply { setScale(0.42f, 0.42f, 0.42f, 1f) }

/** Washed out behind the dots, so that the picture shows without competing with them. */
private fun paler() = ColorMatrix(floatArrayOf(
    0.5f, 0f, 0f, 0f, 127f,
    0f, 0.5f, 0f, 0f, 127f,
    0f, 0f, 0.5f, 0f, 127f,
    0f, 0f, 0f, 1f, 0f))

/** Draws the code for [text] into [box], on a white plate. */
fun drawQr(canvas: Canvas, box: RectF, text: String, style: QrStyle, photo: Bitmap?) {
    val matrix = Encoder.encode(text, ErrorCorrectionLevel.H, mapOf(com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8")).matrix
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = WHITE
    canvas.drawRoundRect(box, 36f, 36f, paint)

    val count = matrix.width
    val cell = (box.width() / (count + QUIET * 2)).toInt().toFloat()
    val left = box.left + (box.width() - cell * count) / 2
    val top = box.top + (box.height() - cell * count) / 2
    val code = RectF(left, top, left + cell * count, top + cell * count)
    val corners = listOf(0 to 0, count - 7 to 0, 0 to count - 7)
    fun finder(x: Int, y: Int) = corners.any { (cx, cy) -> x in cx until cx + 7 && y in cy until cy + 7 }
    fun on(x: Int, y: Int) = x in 0 until count && y in 0 until count && matrix.get(x, y).toInt() == 1 && !finder(x, y)

    val art = style.fill == QrFill.ART && photo != null
    if (art) canvas.drawRect(code, photoPaint(photo!!, code, paler()))
    val fill = when {
        style.fill == QrFill.PHOTO && photo != null -> photoPaint(photo, code, darker())
        else -> Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (style.fill == QrFill.GREEN) DEEP else DARK
            if (style.fill == QrFill.GRADIENT) shader = LinearGradient(code.left, code.top, code.right, code.bottom, DEEP, PLUM, Shader.TileMode.CLAMP)
        }
    }
    // Over a picture, small dots leave it visible and light ones keep the blanks blank.
    val size = cell * if (art) 0.58f else 0.94f
    val light = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FFFFFF.toInt() }
    for (y in 0 until count) for (x in 0 until count) {
        if (finder(x, y)) continue
        val cx = left + (x + 0.5f) * cell
        val cy = top + (y + 0.5f) * cell
        if (!on(x, y)) { if (art) dot(canvas, style.shape, cx, cy, size * 0.8f, light); continue }
        dot(canvas, style.shape, cx, cy, size, fill)
        if (style.shape == QrShape.LIQUID) {
            if (on(x + 1, y)) canvas.drawRect(cx, cy - size / 2, cx + cell, cy + size / 2, fill)
            if (on(x, y + 1)) canvas.drawRect(cx - size / 2, cy, cx + size / 2, cy + cell, fill)
        }
    }
    // The three corner squares stay solid and dark: they are what a scanner looks for first.
    val round = if (style.shape == QrShape.SQUARE) 0f else cell * 1.8f
    val ink = if (style.fill == QrFill.GREEN || style.fill == QrFill.GRADIENT) DEEP else DARK
    corners.forEach { (fx, fy) ->
        // A white margin around each, which a picture behind would otherwise fill.
        paint.color = WHITE
        canvas.drawRect(left + (fx - 1) * cell, top + (fy - 1) * cell, left + (fx + 8) * cell, top + (fy + 8) * cell, paint)
        listOf(0 to ink, 1 to WHITE, 2 to ink).forEach { (step, colour) ->
            paint.color = colour
            val r = RectF(left + (fx + step) * cell, top + (fy + step) * cell, left + (fx + 7 - step) * cell, top + (fy + 7 - step) * cell)
            val by = (round - step * cell * 0.6f).coerceAtLeast(0f)
            canvas.drawRoundRect(r, by, by, paint)
        }
    }
}

/** Reads the code back out of the finished picture, as a phone would. */
fun readQr(bitmap: Bitmap, box: RectF): String? = runCatching {
    val w = box.width().toInt()
    val h = box.height().toInt()
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, box.left.toInt(), box.top.toInt(), w, h)
    QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, h, pixels))), mapOf(DecodeHintType.TRY_HARDER to true)).text
}.getOrNull()
