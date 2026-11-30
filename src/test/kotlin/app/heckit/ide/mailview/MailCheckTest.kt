package app.heckit.ide.mailview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class MailCheckTest {
    private fun mail(html: String, headers: String = "") = MailParser.parse("""
        From: Demo Shop <hello@example.com>
        To: max@example.org
        Subject: Your order
        Date: Thu, 20 Nov 2026 09:14:03 +0000
        Message-ID: <abc@example.com>
        MIME-Version: 1.0
        $headers
        Content-Type: text/html; charset=utf-8

        $html
    """.trimIndent().replace(Regex("\n\\s*\n(?=Content-Type)"), "\n").toByteArray())

    @Test
    fun linkTextAndTarget() {
        val links = MailCheck.links("""<a href="https://evil.example.net/x">www.example.com/login</a> <a href='http://localhost:8000/a'>Shop</a>""")
        assertEquals(2, links.size)
        assertEquals("https://evil.example.net/x", links[0].href)
        assertEquals("www.example.com/login", links[0].text)
        assertEquals("Shop", links[1].text)
    }

    @Test
    fun localAndStagingHosts() {
        assertTrue(MailCheck.isLocalHost("localhost"))
        assertTrue(MailCheck.isLocalHost("shop.ddev.site"))
        assertTrue(MailCheck.isLocalHost("app.test"))
        assertTrue(MailCheck.isLocalHost("192.168.1.10"))
        assertFalse(MailCheck.isLocalHost("example.com"))
        assertTrue(MailCheck.isStagingHost("staging.example.com"))
        assertTrue(MailCheck.isStagingHost("shop-dev.example.com"))
        assertFalse(MailCheck.isStagingHost("developer.example.com"))
        assertFalse(MailCheck.isStagingHost("example.com"))
    }

    @Test
    fun preheaderSkipsHeadAndStyles() {
        val parsed = mail("""<html><head><title>T</title><style>p{color:red}</style></head><body><div style="display:none">Your parcel is on its way&nbsp;&zwnj;&nbsp;</div><p>Hello</p></body></html>""")
        assertEquals("Your parcel is on its way Hello", MailCheck.preheader(parsed))
    }

    @Test
    fun sectionsFindProblems() {
        val parsed = mail("""<html><body><a href="https://evil.example.net/">www.example.com</a><img src="http://localhost/logo.png"><div style="display:flex"></div></body></html>""")
        val items = MailCheck.check(parsed).flatMap { it.items }
        assertTrue(items.any { it.level == CheckItem.Level.ERROR && it.detail == "https://evil.example.net/" })
        assertTrue(items.any { it.level == CheckItem.Level.ERROR && it.detail == "http://localhost/logo.png" })
        assertTrue(items.any { it.text.contains("display: flex") })
    }

    @Test
    fun gmailClipping() {
        val parsed = mail("<html><body>" + "x".repeat(MailCheck.GMAIL_CLIP_BYTES + 10) + "</body></html>")
        val size = MailCheck.check(parsed).first()
        assertEquals(CheckItem.Level.ERROR, size.items.single().level)
    }

    @Test
    fun folderWithEmlMaildirAndThunderbird() {
        val dir = Files.createTempDirectory("mailfolder").toFile()
        fun eml(subject: String) = "From: a@example.com\r\nSubject: $subject\r\nDate: Thu, 20 Nov 2026 09:14:03 +0000\r\n\r\nHi\r\n"
        dir.resolve("one.eml").writeText(eml("One"))
        dir.resolve("box/cur").mkdirs(); dir.resolve("box/new").mkdirs(); dir.resolve("box/tmp").mkdirs()
        dir.resolve("box/cur/1700000000.M1P2.host,S=12:2,S").writeText(eml("Two"))
        dir.resolve("Local Folders").mkdirs()
        dir.resolve("Local Folders/Inbox").writeText("From - Thu Nov 20 09:14:03 2026\n" + eml("Three").replace("\r\n", "\n") +
            "\nFrom - Thu Nov 20 09:15:03 2026\n" + eml("Four").replace("\r\n", "\n"))
        dir.resolve("Local Folders/Inbox.msf").writeText("// mork")
        dir.resolve("notes.txt").writeText("From me to you")
        val entries = MailFolder.scan(dir)
        assertEquals(listOf("Four", "One", "Three", "Two"), entries.mapNotNull { it.subject }.sorted())
        val four = entries.first { it.subject == "Four" }
        assertTrue(String(MailFolder.read(four)).contains("Subject: Four"))
        val one = entries.first { it.subject == "One" }
        assertEquals(eml("One"), String(MailFolder.read(one)))
    }
}
