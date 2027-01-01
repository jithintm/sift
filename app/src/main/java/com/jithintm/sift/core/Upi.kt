package com.jithintm.sift.core

import java.net.URLEncoder

/** The payment request that UPI apps read from a QR code. */
object Upi {
    /** Several UPI apps cap payments made from a saved QR picture to a person at this much. */
    const val PICTURE_CAP = 2_000_00L

    fun plain(paise: Long) = "${paise / 100}.${(paise % 100).toString().padStart(2, '0')}"

    private fun part(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun link(id: String, name: String, paise: Long, note: String) =
        // The "@" stays as it is: apps expect to see the address whole.
        "upi://pay?pa=${part(id).replace("%40", "@")}&pn=${part(name.ifBlank { id.substringBefore('@') })}" +
            "&am=${plain(paise)}&cu=INR" + if (note.isBlank()) "" else "&tn=${part(note.take(50))}"

    /** "1,250.5" as typed, in paise; null when it is not a sensible amount. */
    fun paise(typed: String): Long? = typed.replace(",", "").trim().toBigDecimalOrNull()
        ?.takeIf { it.signum() > 0 && it.scale() <= 2 && it.precision() - it.scale() <= 7 }?.movePointRight(2)?.toLong()
}
