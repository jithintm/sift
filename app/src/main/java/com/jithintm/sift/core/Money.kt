package com.jithintm.sift.core

import kotlin.math.abs

/** Money is in paise everywhere. */
fun rupees(paise: Long, decimals: Boolean = false): String {
    val v = abs(paise)
    val whole = (if (decimals) v / 100 else (v + 50) / 100).toString()
    val head = whole.dropLast(3)
    val grouped = if (head.isEmpty()) whole else
        head.reversed().chunked(2).joinToString(",").reversed() + "," + whole.takeLast(3)
    val frac = if (decimals && v % 100 != 0L) "." + (v % 100).toString().padStart(2, '0') else ""
    return (if (paise < 0) "-₹" else "₹") + grouped + frac
}

/** "1,234.5" to paise, or null when the text is not an amount. */
fun parseMoney(s: String): Long? {
    val m = Regex("""^(-?)([\d,]+)(?:\.(\d{1,2}))?$""").find(s.trim()) ?: return null
    val (sign, whole, frac) = m.destructured
    val w = whole.replace(",", "").toLongOrNull() ?: return null
    val p = w * 100 + frac.padEnd(2, '0').toLong()
    return if (sign == "-") -p else p
}

/** "7:09 pm" from minutes after midnight. */
fun clockTime(minutes: Int): String = "${(minutes / 60 + 11) % 12 + 1}:${(minutes % 60).toString().padStart(2, '0')} ${if (minutes < 720) "am" else "pm"}"
