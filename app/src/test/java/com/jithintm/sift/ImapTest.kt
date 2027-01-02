package com.jithintm.sift

import com.jithintm.sift.core.Imap
import com.jithintm.sift.core.LoginRefused
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.Base64

class ImapTest {
    private val sent = ByteArrayOutputStream()
    private fun imap(vararg lines: String) = Imap(("* OK ready\r\n" + lines.joinToString("") { "$it\r\n" }).byteInputStream(), sent)
    private fun literal(s: String) = "{${s.toByteArray().size}}\r\n$s"

    @Test fun aRefusedPasswordSaysSo() {
        assertThrows(LoginRefused::class.java) { imap("A1 NO [AUTHENTICATIONFAILED] Invalid credentials (can't \"log\" in").login("a@x.in", "p\"w") }
        assertEquals("A1 LOGIN \"a@x.in\" \"p\\\"w\"\r\n", sent.toString())
    }

    @Test fun lineBreaksCannotSlipIntoACommand() {
        assertThrows(IllegalArgumentException::class.java) { imap().login("a@x.in\r\nA9 DELETE", "p") }
        assertEquals("", sent.toString())
    }

    @Test fun allMailIsOpenedReadOnly() {
        imap("* LIST (\\HasNoChildren) \"/\" \"INBOX\"", "* LIST (\\All \\HasNoChildren) \"/\" \"[Gmail]/Alle Nachrichten\"", "A1 OK done",
            "* OK [UIDVALIDITY 3] UIDs valid", "A2 OK [READ-ONLY] done").open()
        assertTrue(sent.toString().endsWith("A2 EXAMINE \"[Gmail]/Alle Nachrichten\"\r\n"))
    }

    @Test fun findsPdfsInNestedMessages() {
        val structure = "((\"TEXT\" \"PLAIN\" (\"CHARSET\" \"utf-8\") NIL NIL \"7BIT\" 12 1 NIL NIL NIL)" +
            "((\"IMAGE\" \"PNG\" NIL NIL NIL \"BASE64\" 99 NIL (\"INLINE\" (\"FILENAME\" \"logo.png\")) NIL)" +
            "(\"APPLICATION\" \"OCTET-STREAM\" (\"NAME\" \"=?utf-8?B?${Base64.getEncoder().encodeToString("Nov statement.pdf".toByteArray())}?=\") NIL NIL \"BASE64\" 4000 NIL (\"ATTACHMENT\" NIL) NIL) \"RELATED\") \"MIXED\")"
        val found = imap("* SEARCH 7", "A1 OK done",
            "* 1 FETCH (X-GM-MSGID 123456 UID 7 INTERNALDATE \" 3-Dec-2026 09:15:00 +0530\" BODYSTRUCTURE $structure BODY[HEADER.FIELDS (FROM)] ${literal("From: HDFC Bank <estatement@example.net>\r\n\r\n")})",
            "A2 OK done").find("has:attachment")
        val a = found.single()
        assertEquals(listOf("123456", "2.2", "Nov statement.pdf", "HDFC Bank"), listOf(a.message, a.section, a.name, a.from))
        assertEquals(LocalDate.of(2026, 12, 3), a.date)
        assertTrue(sent.toString().contains("A1 UID SEARCH X-GM-RAW \"has:attachment\""))
        assertTrue(sent.toString().contains("BODY.PEEK[HEADER.FIELDS (FROM)]"))
    }

    @Test fun nothingFoundAsksNothingMore() {
        assertTrue(imap("* SEARCH", "A1 OK done").find("x").isEmpty())
        assertFalse(sent.toString().contains("FETCH"))
    }

    @Test fun anAttachmentIsDecoded() {
        val body = Base64.getMimeEncoder().encodeToString("%PDF-1.7 hello".toByteArray())
        val a = com.jithintm.sift.core.Attachment("5", "2", "a.pdf", "BASE64", 1, "", LocalDate.EPOCH)
        val got = imap("* SEARCH 9", "A1 OK done", "* 1 FETCH (UID 9 BODY[2] ${literal(body)})", "A2 OK done").download(a)
        assertEquals("%PDF-1.7 hello", String(got))
        assertTrue(sent.toString().contains("UID FETCH 9 (BODY.PEEK[2])"))
    }
}
