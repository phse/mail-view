package app.heckit.ide.mailview

import com.intellij.openapi.util.text.StringUtil
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64

/**
 * Bilder im Mailtext, die in der Mail selbst stecken: `cid:`-Verweise, Teile mit Content-Location (.mht, Word) und
 * `data:`-Adressen. Die Vorschau nummeriert sie im HTML (`data-mv-image`), damit ein Rechts- oder Doppelklick das Bild
 * findet; geöffnet wird es als Datei mit Bildendung, damit die IDE es im Bildbetrachter zeigt.
 */
object MailImages {
    /** `<img … src=…>` mit dem Wert in Gruppe 1, 2 oder 3; nicht `data-src` (Nachladen per Skript). */
    private val IMG_SRC = Regex("""(?i)<img\b[^>]*?(?<![\w-])src\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+))""")

    const val ATTRIBUTE = "data-mv-image"

    /** Setzt `data-mv-image="<Nr>"` in jedes `<img>`, dessen Bild in der Mail steckt; Nummern wie in [image]. */
    fun tag(html: String, mail: ParsedMail): String {
        val tags = sources(html, mail)
        if (tags.isEmpty()) return html
        val result = StringBuilder(html.length + tags.size * 24)
        var last = 0
        tags.forEachIndexed { index, (match, _) ->
            val start = match.range.first + "<img".length
            result.append(html, last, start).append(" $ATTRIBUTE=\"").append(index).append('"')
            last = start
        }
        return result.append(html, last, html.length).toString()
    }

    /** Bild Nummer [index] (wie in `data-mv-image`) als Datei mit Bildendung im Namen; null, wenn es sich nicht lesen lässt. */
    fun image(mail: ParsedMail, index: Int): MailAttachment? {
        val html = mail.html ?: return null
        val src = sources(html, mail).getOrNull(index)?.second ?: return null
        val part = inlinePart(mail, src) ?: MailHtmlRenderer.locationPart(mail, src)
        if (part != null) {
            val name = imageName(part.name.takeUnless { it == MailViewBundle.message("attachment.unnamed") }, part.mimeType, part.data, index)
            return if (name == part.name) part else MailAttachment(name, part.mimeType, part.data, part.source)
        }
        val (mimeType, data) = decodeDataUri(src) ?: return null
        return MailAttachment(imageName(null, mimeType, data, index), mimeType, data)
    }

    private fun sources(html: String, mail: ParsedMail): List<Pair<MatchResult, String>> =
        IMG_SRC.findAll(html).mapNotNull { match ->
            val src = (match.groups[1] ?: match.groups[2] ?: match.groups[3])?.value?.trim() ?: return@mapNotNull null
            val embedded = src.startsWith("data:", ignoreCase = true) || inlinePart(mail, src) != null ||
                MailHtmlRenderer.locationPart(mail, src) != null
            if (embedded) match to src else null
        }.toList()

    private fun inlinePart(mail: ParsedMail, src: String): MailAttachment? {
        if (!src.startsWith("cid:", ignoreCase = true)) return null
        val id = src.substring(4)
        return mail.inlineParts[id] ?: mail.inlineParts.entries.firstOrNull { it.key.equals(id, ignoreCase = true) }?.value
    }

    /** `data:[<Typ>][;…][;base64],<Daten>`; ohne base64 Prozent-kodiert (SVG). */
    internal fun decodeDataUri(src: String): Pair<String, ByteArray>? {
        val uri = StringUtil.unescapeXmlEntities(src)
        val comma = uri.indexOf(',').takeIf { it > 0 } ?: return null
        val meta = uri.substring(5, comma).split(';').map { it.trim() }
        val mimeType = meta.first().lowercase().ifEmpty { "text/plain" }
        val payload = uri.substring(comma + 1)
        val data = runCatching {
            if (meta.any { it.equals("base64", ignoreCase = true) }) Base64.getMimeDecoder().decode(payload) else percentDecode(payload)
        }.getOrNull() ?: return null
        return if (data.isEmpty()) null else mimeType to data
    }

    /** Nur %XX; anders als URLDecoder bleibt „+“ ein Plus. */
    private fun percentDecode(text: String): ByteArray {
        val out = ByteArrayOutputStream(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '%' && i + 2 < text.length) {
                val value = text.substring(i + 1, i + 3).toIntOrNull(16)
                if (value != null) { out.write(value); i += 3; continue }
            }
            out.write(c.toString().toByteArray(Charsets.UTF_8))
            i++
        }
        return out.toByteArray()
    }

    /**
     * Vorhandener Name, wenn er schon eine Bildendung hat; sonst Name (oder „image-<Nr>“) mit der Endung, die zum Inhalt
     * passt (erst nach den ersten Bytes, dann nach dem MIME-Typ). Bleibt die Art offen, bleibt der Name, wie er ist.
     */
    internal fun imageName(name: String?, mimeType: String, data: ByteArray, index: Int): String {
        if (name != null && File(name).extension.lowercase() in EXTENSIONS) return name
        val extension = sniff(data) ?: MIME_EXTENSIONS[mimeType.lowercase()]
        val base = name?.takeIf { it.isNotBlank() } ?: "image-${index + 1}"
        return if (extension == null) base else "$base.$extension"
    }

    private fun sniff(data: ByteArray): String? {
        fun starts(vararg bytes: Int) = data.size >= bytes.size && bytes.indices.all { data[it].toInt() and 0xff == bytes[it] }
        val head = String(data, 0, minOf(data.size, 256), Charsets.ISO_8859_1)
        return when {
            starts(0x89, 0x50, 0x4E, 0x47) -> "png"
            starts(0xFF, 0xD8, 0xFF) -> "jpg"
            head.startsWith("GIF8") -> "gif"
            head.startsWith("RIFF") && head.startsWith("WEBP", 8) -> "webp"
            head.startsWith("BM") -> "bmp"
            head.startsWith("II*\u0000") || head.startsWith("MM\u0000*") -> "tiff"
            head.trimStart().let { it.startsWith("<svg") || it.startsWith("<?xml") && "<svg" in head } -> "svg"
            else -> null
        }
    }

    private val EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "tif", "tiff", "svg", "ico")
    private val MIME_EXTENSIONS = mapOf(
        "image/png" to "png", "image/jpeg" to "jpg", "image/jpg" to "jpg", "image/pjpeg" to "jpg", "image/gif" to "gif",
        "image/webp" to "webp", "image/bmp" to "bmp", "image/tiff" to "tiff", "image/svg+xml" to "svg",
        "image/x-icon" to "ico", "image/vnd.microsoft.icon" to "ico",
    )
}
