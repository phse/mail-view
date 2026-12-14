package app.heckit.ide.mailview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.util.Base64

/** Eingebettete Bilder im Mailtext: Nummern im HTML, Bild zur Nummer, Dateiname mit Bildendung. */
class MailImagesTest {
    private val png = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==")
    private val pngBase64 = Base64.getEncoder().encodeToString(png)

    private fun mail(html: String, partName: String = "logo.png"): ParsedMail {
        val eml = """
            Subject: Bilder
            MIME-Version: 1.0
            Content-Type: multipart/related; boundary="b"

            --b
            Content-Type: text/html; charset=utf-8

            $html
            --b
            Content-Type: image/png; name="$partName"
            Content-ID: <Logo@Example>
            Content-Transfer-Encoding: base64

            $pngBase64
            --b--
        """.trimIndent().replace("\n", "\r\n")
        return MailParser.parse(eml.toByteArray())
    }

    @Test
    fun tagsOnlyEmbeddedImages() {
        val html = """<p><img alt="a" src="cid:logo@example"> <img data-src="x.png" src='data:image/png;base64,$pngBase64'>""" +
            """ <img src="https://example.com/remote.png"> <IMG SRC=cid:missing@example></p>"""
        val tagged = MailImages.tag(html, mail(html))
        assertEquals(2, Regex(MailImages.ATTRIBUTE).findAll(tagged).count())
        assertEquals(true, tagged.contains("""<img ${MailImages.ATTRIBUTE}="0" alt="a" src="cid:logo@example">"""))
        assertEquals(true, tagged.contains("""<img ${MailImages.ATTRIBUTE}="1" data-src="x.png""""))
        assertEquals(true, tagged.contains("""<img src="https://example.com/remote.png">"""))
    }

    @Test
    fun imageByIndex() {
        val html = """<img src="cid:Logo@Example"><img src="data:image/png;base64,$pngBase64">"""
        val parsed = mail(html)
        val part = MailImages.image(parsed, 0)!!
        assertSame(parsed.inlineParts.values.single(), part)
        val data = MailImages.image(parsed, 1)!!
        assertEquals("image-2.png", data.name)
        assertEquals(png.toList(), data.data.toList())
        assertNull(MailImages.image(parsed, 2))
    }

    @Test
    fun namesGetAnImageExtension() {
        val html = """<img src="cid:logo@example">"""
        assertEquals("logo.png", MailImages.image(mail(html, partName = "logo"), 0)!!.name)
        assertEquals("image-3.jpg", MailImages.imageName(null, "image/jpeg", byteArrayOf(1, 2), 2))
        assertEquals("photo.gif", MailImages.imageName("photo", "application/octet-stream", "GIF89a".toByteArray(), 0))
        assertEquals("data", MailImages.imageName("data", "application/octet-stream", byteArrayOf(1, 2), 0))
    }

    @Test
    fun percentEncodedSvg() {
        val (type, data) = MailImages.decodeDataUri("data:image/svg+xml;charset=utf-8,%3Csvg%20xmlns%3D%22http%3A%2F%2Fwww.w3.org%2F2000%2Fsvg%22%2F%3E+")!!
        assertEquals("image/svg+xml", type)
        assertEquals("""<svg xmlns="http://www.w3.org/2000/svg"/>+""", String(data))
        assertEquals("image-1.svg", MailImages.imageName(null, type, data, 0))
        assertNull(MailImages.decodeDataUri("data:image/png;base64,"))
    }
}
