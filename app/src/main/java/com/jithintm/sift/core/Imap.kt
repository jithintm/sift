package com.jithintm.sift.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// Just enough of IMAP, as Gmail speaks it, to find PDF attachments and fetch one without changing anything.

/** Gmail would not take the address and app password. */
class LoginRefused : IOException("Gmail refused the address or app password")

/** A PDF attached to a message. [message] is Gmail's own id for it, and [section] says which part. */
data class Attachment(val message: String, val section: String, val name: String, val encoding: String, val size: Long, val from: String, val date: LocalDate) {
    val id: String get() = "$message/$section"
}

class Imap(input: InputStream, private val out: OutputStream) {
    private val input = PushbackInputStream(input.buffered())
    private var tag = 0

    init {
        if (response().firstOrNull() != "*") throw IOException("Not a mail server")
    }

    private fun next(): Int = input.read().also { if (it < 0) throw IOException("The mail server closed the connection") }

    private fun restOfLine() {
        while (next() != '\n'.code) Unit
    }

    /** One reply: words and quoted text as strings, literals as bytes, brackets as lists, NIL as null. */
    private fun response(): List<Any?> {
        val stack = mutableListOf(mutableListOf<Any?>())
        while (true) {
            val c = next().toChar()
            // What follows a status is free text, which may hold unmatched brackets and quotes.
            if (stack.size == 1 && stack[0].size == 2 && (stack[0][1] as? String) in STATUS) {
                if (c != '\n') restOfLine()
                return stack[0]
            }
            when (c) {
                '\r' -> { restOfLine(); return stack[0] }
                ' ' -> Unit
                '(' -> stack.add(mutableListOf())
                ')' -> if (stack.size > 1) { val done = stack.removeAt(stack.lastIndex); stack.last().add(done) }
                '"' -> {
                    val text = ByteArrayOutputStream()
                    while (true) {
                        var b = next()
                        if (b == '"'.code) break
                        if (b == '\\'.code) b = next()
                        text.write(b)
                    }
                    stack.last().add(text.toString("UTF-8"))
                }
                '{' -> {
                    val digits = StringBuilder()
                    while (true) { val d = next().toChar(); if (d == '}') break; digits.append(d) }
                    restOfLine()
                    val length = digits.toString().toIntOrNull()?.takeIf { it in 0..MOST } ?: throw IOException("Too large to read")
                    val bytes = ByteArray(length)
                    var got = 0
                    while (got < length) {
                        val n = input.read(bytes, got, length - got)
                        if (n < 0) throw IOException("The mail server closed the connection")
                        got += n
                    }
                    stack.last().add(bytes)
                }
                else -> {
                    val word = StringBuilder().append(c)
                    var square = if (c == '[') 1 else 0
                    while (true) {
                        val b = next()
                        val d = b.toChar()
                        if (square == 0 && (d == ' ' || d == '(' || d == ')' || d == '\r')) { input.unread(b); break }
                        if (d == '[') square++
                        if (d == ']') square--
                        word.append(d)
                    }
                    stack.last().add(word.toString().takeUnless { it == "NIL" })
                }
            }
        }
    }

    /** Sends one command and returns what came back before it was answered. */
    private fun ask(command: String): List<List<Any?>> {
        val mine = "A${++tag}"
        out.write("$mine $command\r\n".toByteArray())
        out.flush()
        val replies = mutableListOf<List<Any?>>()
        while (true) {
            val reply = response()
            if (reply.firstOrNull() == mine) {
                if (reply.getOrNull(1) != "OK") throw IOException("The mail server refused a request")
                return replies
            }
            replies.add(reply)
        }
    }

    private fun quoted(s: String): String {
        require(s.none { it == '\r' || it == '\n' })
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    }

    fun login(address: String, password: String) {
        try {
            ask("LOGIN ${quoted(address)} ${quoted(password)}")
        } catch (e: IOException) {
            if (e.message == "The mail server refused a request") throw LoginRefused()
            throw e
        }
    }

    /** Opens All Mail read-only, so archived messages are found too and nothing is marked read. */
    fun open() {
        val all = ask("LIST \"\" \"*\"").firstOrNull { r -> (r.getOrNull(2) as? List<*>)?.any { it.toString().equals("\\All", true) } == true }
        ask("EXAMINE ${quoted(all?.getOrNull(4)?.let(::text) ?: "INBOX")}")
    }

    private fun search(what: String) = ask("UID SEARCH $what").filter { it.getOrNull(1) == "SEARCH" }.flatMap { it.drop(2) }.mapNotNull { (it as? String)?.toLongOrNull() }

    /** PDF attachments of the newest messages that match a Gmail search. */
    fun find(query: String, newest: Int = 40): List<Attachment> {
        val found = search("X-GM-RAW ${quoted(query)}").sorted().takeLast(newest)
        if (found.isEmpty()) return emptyList()
        return ask("UID FETCH ${found.joinToString(",")} (X-GM-MSGID INTERNALDATE BODYSTRUCTURE BODY.PEEK[HEADER.FIELDS (FROM)])")
            .filter { it.getOrNull(2) == "FETCH" }.flatMap { reply ->
                val fields = (reply[3] as List<*>).chunked(2).filter { it.size == 2 }
                fun field(start: String) = fields.firstOrNull { (it[0] as? String)?.uppercase()?.startsWith(start) == true }?.get(1)
                val message = field("X-GM-MSGID") as? String ?: return@flatMap emptyList()
                val date = (field("INTERNALDATE") as? String)?.let { runCatching { ZonedDateTime.parse(it.trim(), STAMP).toLocalDate() }.getOrNull() } ?: LocalDate.EPOCH
                val from = sender(field("BODY[")?.let(::text).orEmpty())
                parts(field("BODYSTRUCTURE") as? List<*> ?: return@flatMap emptyList(), "").map { Attachment(message, it.section, it.name, it.encoding, it.size, from, date) }
            }.sortedByDescending { it.date }
    }

    fun download(a: Attachment): ByteArray {
        require(a.message.all(Char::isDigit) && a.section.all { it.isDigit() || it == '.' })
        val uid = search("X-GM-MSGID ${a.message}").firstOrNull() ?: throw IOException("That message is no longer there")
        val body = ask("UID FETCH $uid (BODY.PEEK[${a.section}])").filter { it.getOrNull(2) == "FETCH" }
            .flatMap { (it[3] as List<*>) }.filterIsInstance<ByteArray>().firstOrNull() ?: throw IOException("The attachment didn't arrive")
        return when (a.encoding.lowercase()) {
            "base64" -> java.util.Base64.getMimeDecoder().decode(body)
            "quoted-printable" -> unquote(String(body, Charsets.ISO_8859_1), false)
            else -> body
        }
    }

    fun close() {
        runCatching { ask("LOGOUT") }
    }

    private class Part(val section: String, val name: String, val encoding: String, val size: Long)

    private fun text(v: Any?): String = when (v) { is ByteArray -> v.toString(Charsets.UTF_8); null -> ""; else -> v.toString() }

    private fun parts(body: List<*>, prefix: String): List<Part> {
        if (body.firstOrNull() is List<*>) return body.takeWhile { it is List<*> }.flatMapIndexed { i, child -> parts(child as List<*>, "$prefix${i + 1}.") }
        fun pairs(v: Any?) = (v as? List<*>)?.chunked(2)?.filter { it.size == 2 }?.associate { text(it[0]).lowercase() to text(it[1]) }.orEmpty()
        val disposition = body.drop(7).filterIsInstance<List<*>>().firstOrNull { text(it.firstOrNull()).lowercase() in setOf("attachment", "inline") }
        val name = filename(pairs(disposition?.getOrNull(1)), "filename").ifEmpty { filename(pairs(body.getOrNull(2)), "name") }
        if (!text(body.getOrNull(1)).equals("pdf", true) && !name.endsWith(".pdf", true)) return emptyList()
        return listOf(Part(prefix.dropLast(1).ifEmpty { "1" }, name.ifEmpty { "statement.pdf" }, text(body.getOrNull(5)), text(body.getOrNull(6)).toLongOrNull() ?: 0))
    }

    /** A file name, whether given plainly, as encoded words, or split and percent-encoded. */
    private fun filename(params: Map<String, String>, key: String): String {
        params[key]?.let { return words(it) }
        val pieces = params["$key*"] ?: generateSequence(0) { it + 1 }
            .map { params["$key*$it*"] ?: params["$key*$it"] }.takeWhile { it != null }.joinToString("")
        if (pieces.isEmpty()) return ""
        val encoded = pieces.substringAfter("''", pieces)
        return runCatching { java.net.URLDecoder.decode(encoded.replace("+", "%2B"), "UTF-8") }.getOrDefault(encoded)
    }

    private fun words(s: String): String = ENCODED.replace(s.replace(Regex("\\?=\\s+=\\?"), "?==?")) { m ->
        val (charset, kind, data) = m.destructured
        runCatching {
            val bytes = if (kind.equals("B", true)) java.util.Base64.getMimeDecoder().decode(data) else unquote(data, true)
            String(bytes, charset(charset))
        }.getOrDefault(m.value)
    }

    private fun unquote(s: String, header: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '=' && i + 1 < s.length && (s[i + 1] == '\r' || s[i + 1] == '\n')) {
                i += if (s.startsWith("\r\n", i + 1)) 3 else 2
                continue
            }
            val hex = if (c == '=' && i + 2 < s.length) s.substring(i + 1, i + 3).toIntOrNull(16) else null
            if (hex != null) { out.write(hex); i += 3 }
            else { out.write(if (header && c == '_') ' '.code else c.code); i++ }
        }
        return out.toByteArray()
    }

    private fun sender(header: String): String {
        val from = words(header.substringAfter(':', "").trim())
        return from.substringBefore('<').trim().trim('"').ifEmpty { from.substringAfter('<').substringBefore('>') }
    }

    private companion object {
        val STATUS = setOf("OK", "NO", "BAD", "BYE", "PREAUTH")
        val ENCODED = Regex("=\\?([^?]+)\\?([BbQq])\\?([^?]*)\\?=")
        val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("d-MMM-yyyy HH:mm:ss Z", Locale.US)
        const val MOST = 25 * 1024 * 1024
    }
}
