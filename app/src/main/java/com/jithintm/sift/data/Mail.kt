package com.jithintm.sift.data

import android.content.Context
import com.jithintm.sift.BuildConfig
import com.jithintm.sift.core.Attachment
import com.jithintm.sift.core.Imap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.time.LocalDate
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Statements from Gmail, for those who turned it on. Read on this phone; nothing in the mailbox is changed. */
object Mail {
    /** Banks Sift can read, by the domains they write from. Anyone else can be added by hand. */
    private val banks = listOf("hdfcbank.net", "hdfcbank.com", "hdfcbank.bank.in", "sbi.co.in", "sbi.bank.in",
        "idfcfirstbank.com", "idfcfirst.bank.in", "federalbank.co.in", "federal.bank.in")

    fun query(extra: String): String {
        val senders = banks + extra.split(',', ' ').map { it.trim().lowercase() }.filter { it.matches(Regex("[a-z0-9@._+-]+")) }
        return "has:attachment filename:pdf newer_than:400d from:(${senders.joinToString(" OR ")})"
    }

    private fun <T> session(address: String, password: String, block: (Imap) -> T): T {
        // Test builds talk to a stand-in on the computer running the emulator.
        val host = BuildConfig.EMULATOR_HOST.ifEmpty { "imap.gmail.com" }
        val plain = Socket()
        plain.use {
            plain.connect(InetSocketAddress(host, 993), 30_000)
            plain.soTimeout = 30_000
            val socket = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(plain, host, 993, true) as SSLSocket
            // A bare socket does not check that the certificate is for this server unless told to.
            socket.sslParameters = socket.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
            socket.startHandshake()
            val imap = Imap(socket.inputStream, socket.outputStream)
            imap.login(address, password)
            imap.open()
            return block(imap).also { imap.close() }
        }
    }

    fun find(address: String, password: String, sender: String): List<Attachment> =
        session(address, password) { it.find(query(sender)) }.filter { it.size <= 15_000_000 }

    /** Saves one attachment for the usual import to read. Only the latest is kept. */
    fun download(context: Context, prefs: Prefs, a: Attachment): File {
        val bytes = session(prefs.mailAddress, prefs.mailPassword) { it.download(a) }
        val folder = File(context.cacheDir, "mail").apply { deleteRecursively(); mkdirs() }
        return File(folder, "statement.pdf").apply { writeBytes(bytes) }
    }

    fun write(list: List<Attachment>): String = JSONArray(list.map {
        JSONObject().put("m", it.message).put("s", it.section).put("n", it.name).put("e", it.encoding).put("z", it.size).put("f", it.from).put("d", it.date.toEpochDay())
    }).toString()

    fun read(text: String): List<Attachment> = runCatching {
        val all = JSONArray(text)
        (0 until all.length()).map { all.getJSONObject(it) }.map {
            Attachment(it.getString("m"), it.getString("s"), it.getString("n"), it.getString("e"), it.getLong("z"), it.getString("f"), LocalDate.ofEpochDay(it.getLong("d")))
        }
    }.getOrDefault(emptyList())
}
