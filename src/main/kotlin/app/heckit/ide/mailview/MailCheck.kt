package app.heckit.ide.mailview

import com.intellij.openapi.util.text.StringUtil
import java.net.URI

/** Ergebnis einer Prüfung im Reiter „Check“: [detail] steht klein darunter (Linkziel, Bildadresse …). */
class CheckItem(val level: Level, val text: String, val detail: String? = null) {
    enum class Level { ERROR, WARNING, INFO, OK }
}

class CheckSection(val title: String, val items: List<CheckItem>)

/**
 * Prüfungen für Mail-Entwickler (Reiter „Check“): Gmail-Kürzung, Links, Bilder, Vorschau im Posteingang, Zugänglichkeit,
 * bekannte Lücken der Mailprogramme und die Header, die Massenversender brauchen. Nur Hinweise, die Datei bleibt unverändert.
 * Bewusst ohne HTML-Parser (Abhängigkeit): Mail-HTML ist schlicht genug für reguläre Ausdrücke, Fehlgriffe sind nur Hinweise.
 */
object MailCheck {
    /** Ab dieser Größe des HTML-Teils kürzt Gmail die Mail („[Nachricht gekürzt]“). */
    const val GMAIL_CLIP_BYTES = 102 * 1024
    private const val GMAIL_WARN_BYTES = 90 * 1024
    /** Längere Betreffs schneiden Handys im Posteingang ab (iOS Mail, Gmail-App: etwa 35-45 Zeichen). */
    private const val SUBJECT_MAX = 60

    fun check(mail: ParsedMail): List<CheckSection> = listOfNotNull(
        size(mail),
        links(mail),
        images(mail),
        inbox(mail),
        accessibility(mail),
        clients(mail),
        delivery(mail),
    )

    private fun msg(key: String, vararg args: Any) = MailViewBundle.message(key, *args)

    // --- Größe -------------------------------------------------------------------------------------------------------

    private fun size(mail: ParsedMail): CheckSection? {
        val html = mail.html ?: return null
        val bytes = html.toByteArray(Charsets.UTF_8).size
        val size = StringUtil.formatFileSize(bytes.toLong())
        val item = when {
            bytes > GMAIL_CLIP_BYTES -> CheckItem(CheckItem.Level.ERROR, msg("check.size.clipped", size), msg("check.size.clipped.detail"))
            bytes > GMAIL_WARN_BYTES -> CheckItem(CheckItem.Level.WARNING, msg("check.size.near", size))
            else -> CheckItem(CheckItem.Level.OK, msg("check.size.ok", size))
        }
        return CheckSection(msg("check.section.size"), listOf(item))
    }

    // --- Links -------------------------------------------------------------------------------------------------------

    class Link(val href: String, val text: String)

    private val ANCHOR = Regex("""<a\b([^>]*)>(.*?)</a\s*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val TEXT_URL = Regex("""\bhttps?://[^\s<>"')\]]+""", RegexOption.IGNORE_CASE)
    /** Linktext, der wie eine Adresse aussieht (mit oder ohne http, z. B. „www.example.com/abc“). */
    private val URL_LIKE = Regex("""^(https?://)?(www\.)?([a-z0-9-]+\.)+[a-z]{2,}(:\d+)?([/?#]\S*)?$""", RegexOption.IGNORE_CASE)

    fun links(html: String): List<Link> = ANCHOR.findAll(html).map { m ->
        Link(attribute(m.groupValues[1], "href")?.let(::decode)?.trim() ?: "", visibleText(m.groupValues[2]))
    }.toList()

    private fun links(mail: ParsedMail): CheckSection? {
        val items = ArrayList<CheckItem>()
        val html = mail.html
        val all = html?.let(::links).orEmpty()
        for (link in all) {
            val href = link.href
            val shown = StringUtil.trimMiddle(link.text.ifBlank { msg("check.link.noText") }, 60)
            val lower = href.lowercase()
            when {
                href.isEmpty() || href == "#" -> items += CheckItem(CheckItem.Level.WARNING, msg("check.link.empty", shown))
                lower.startsWith("javascript:") -> items += CheckItem(CheckItem.Level.ERROR, msg("check.link.script", shown), href)
                lower.startsWith("mailto:") || lower.startsWith("tel:") || lower.startsWith("sms:") || lower.startsWith("cid:") -> Unit
                lower.startsWith("http://") || lower.startsWith("https://") -> {
                    val host = host(href)
                    val textHost = link.text.trim().takeIf { URL_LIKE.matches(it) }?.let { host(if (it.contains("://")) it else "https://$it") }
                    if (textHost != null && host != null && bare(textHost) != bare(host))
                        items += CheckItem(CheckItem.Level.ERROR, msg("check.link.mismatch", link.text.trim(), host), href)
                    if (host != null && isLocalHost(host)) items += CheckItem(CheckItem.Level.ERROR, msg("check.link.local", shown, host), href)
                    else if (host != null && isStagingHost(host)) items += CheckItem(CheckItem.Level.WARNING, msg("check.link.staging", shown, host), href)
                    if (lower.startsWith("http://") && (host == null || !isLocalHost(host)))
                        items += CheckItem(CheckItem.Level.WARNING, msg("check.link.http", shown), href)
                }
                lower.startsWith("{{") || lower.startsWith("%") || lower.startsWith("*|") || lower.startsWith("[") ->
                    items += CheckItem(CheckItem.Level.WARNING, msg("check.link.placeholder", shown), href)
                !lower.contains(':') -> items += CheckItem(CheckItem.Level.ERROR, msg("check.link.relative", shown), href)
            }
        }
        // Links im Text-Teil: dieselben Hosts prüfen (dort gibt es keinen Linktext).
        val textLinks = mail.text?.let { TEXT_URL.findAll(it).map { m -> m.value.trimEnd('.', ',', ';', ':') }.distinct().toList() }.orEmpty()
        for (url in textLinks) {
            val host = host(url) ?: continue
            if (isLocalHost(host)) items += CheckItem(CheckItem.Level.ERROR, msg("check.link.text.local", host), url)
            else if (isStagingHost(host)) items += CheckItem(CheckItem.Level.WARNING, msg("check.link.text.staging", host), url)
        }
        if (all.isEmpty() && textLinks.isEmpty()) return null
        if (items.isEmpty()) items += CheckItem(CheckItem.Level.OK, msg("check.link.ok", all.size + textLinks.size))
        val tracked = all.count { it.href.contains("utm_", ignoreCase = true) }
        if (tracked > 0) items += CheckItem(CheckItem.Level.INFO, msg("check.link.utm", tracked, all.size))
        return CheckSection(msg("check.section.links", all.size + textLinks.size), items)
    }

    private fun host(url: String): String? = runCatching { URI(url.replace(" ", "%20")).host }.getOrNull()?.lowercase()
        ?: Regex("""^[a-z]+://([^/:?#]+)""", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)?.lowercase()

    private fun bare(host: String) = host.removePrefix("www.")

    private val LOCAL_SUFFIXES = listOf(".test", ".local", ".localhost", ".ddev.site", ".lndo.site", ".docker", ".internal", ".invalid", ".example", ".lan", ".home.arpa")

    fun isLocalHost(host: String): Boolean = host == "localhost" || host == "0.0.0.0" || host == "[::1]" || host == "::1" ||
        host.startsWith("127.") || host.startsWith("10.") || host.startsWith("192.168.") ||
        Regex("""^172\.(1[6-9]|2\d|3[01])\.""").containsMatchIn(host) || LOCAL_SUFFIXES.any { host.endsWith(it) } ||
        host == "host.docker.internal" || !host.contains('.')

    fun isStagingHost(host: String): Boolean =
        Regex("""(^|[.-])(staging|stage|stg|preview|preprod|dev|develop|qa|uat|test)([.-]|\d)""").containsMatchIn(host)

    // --- Bilder ------------------------------------------------------------------------------------------------------

    private val IMG = Regex("""<img\b([^>]*)>""", RegexOption.IGNORE_CASE)

    private fun images(mail: ParsedMail): CheckSection? {
        val html = mail.html ?: return null
        val images = IMG.findAll(html).map { it.groupValues[1] }.toList()
        if (images.isEmpty()) return null
        val items = ArrayList<CheckItem>()
        var noAlt = 0
        val noAltSources = ArrayList<String>()
        for (attributes in images) {
            val src = attribute(attributes, "src")?.let(::decode)?.trim().orEmpty()
            if (attribute(attributes, "alt") == null) { noAlt++; noAltSources += src }
            val lower = src.lowercase()
            when {
                src.isEmpty() -> items += CheckItem(CheckItem.Level.ERROR, msg("check.img.empty"))
                lower.startsWith("cid:") -> {
                    val id = src.substring(4).removePrefix("<").removeSuffix(">")
                    if (mail.inlineParts.keys.none { it.equals(id, ignoreCase = true) }) items += CheckItem(CheckItem.Level.ERROR, msg("check.img.cid", id), src)
                }
                lower.startsWith("http://") || lower.startsWith("https://") -> {
                    val host = host(src)
                    if (host != null && isLocalHost(host)) items += CheckItem(CheckItem.Level.ERROR, msg("check.img.local", host), src)
                    else if (host != null && isStagingHost(host)) items += CheckItem(CheckItem.Level.WARNING, msg("check.img.staging", host), src)
                    if (lower.startsWith("http://") && (host == null || !isLocalHost(host))) items += CheckItem(CheckItem.Level.WARNING, msg("check.img.http"), src)
                }
                lower.startsWith("data:") -> items += CheckItem(CheckItem.Level.WARNING, msg("check.img.data"))
                !lower.contains(':') -> items += CheckItem(CheckItem.Level.ERROR, msg("check.img.relative"), src)
            }
        }
        if (noAlt > 0) items += CheckItem(CheckItem.Level.WARNING, msg("check.img.alt", noAlt, images.size),
            noAltSources.filter { it.isNotEmpty() }.take(5).joinToString("\n") { StringUtil.trimMiddle(it, 90) }.ifEmpty { null })
        val big = mail.inlineParts.values.filter { it.data.size > 1024 * 1024 }
        for (part in big) items += CheckItem(CheckItem.Level.WARNING, msg("check.img.big", part.name, StringUtil.formatFileSize(part.data.size.toLong())))
        if (items.isEmpty()) items += CheckItem(CheckItem.Level.OK, msg("check.img.ok", images.size))
        return CheckSection(msg("check.section.images", images.size), items)
    }

    // --- Posteingang ---------------------------------------------------------------------------------------------------

    private fun inbox(mail: ParsedMail): CheckSection {
        val items = ArrayList<CheckItem>()
        val from = mail.from.firstOrNull()
        when {
            from == null -> items += CheckItem(CheckItem.Level.ERROR, msg("check.inbox.noFrom"))
            from.name.isNullOrBlank() -> items += CheckItem(CheckItem.Level.INFO, msg("check.inbox.fromAddress", from.address ?: ""))
            else -> items += CheckItem(CheckItem.Level.OK, msg("check.inbox.from", from.name))
        }
        val subject = mail.subject?.trim().orEmpty()
        when {
            subject.isEmpty() -> items += CheckItem(CheckItem.Level.ERROR, msg("check.inbox.noSubject"))
            subject.length > SUBJECT_MAX -> items += CheckItem(CheckItem.Level.WARNING, msg("check.inbox.subjectLong", subject.length, SUBJECT_MAX),
                subject.take(40) + "…")
            else -> items += CheckItem(CheckItem.Level.OK, msg("check.inbox.subject", subject.length))
        }
        val preheader = preheader(mail)
        when {
            preheader.isEmpty() -> items += CheckItem(CheckItem.Level.WARNING, msg("check.inbox.noPreheader"))
            PREHEADER_NOISE.containsMatchIn(preheader.take(60)) ->
                items += CheckItem(CheckItem.Level.WARNING, msg("check.inbox.preheaderNoise"), preheader)
            else -> items += CheckItem(CheckItem.Level.INFO, msg("check.inbox.preheader"), preheader)
        }
        return CheckSection(msg("check.section.inbox"), items)
    }

    private val PREHEADER_NOISE = Regex("""(?i)view (this|it|in)|im browser|webversion|web version|online ansehen|trouble viewing|nicht richtig angezeigt|\{\{|\*\|""")

    /** Die ersten rund 100 Zeichen des sichtbaren Texts, wie Gmail und iOS Mail sie unter dem Betreff zeigen. */
    fun preheader(mail: ParsedMail): String {
        val text = mail.html?.let(::visibleText) ?: mail.text.orEmpty()
        return text.replace(Regex("[\\s​‌‍͏­﻿]+"), " ").trim().take(100)
    }

    // --- Zugänglichkeit ----------------------------------------------------------------------------------------------

    private fun accessibility(mail: ParsedMail): CheckSection? {
        val html = mail.html ?: return null
        val items = ArrayList<CheckItem>()
        val htmlTag = Regex("""<html\b([^>]*)>""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
        if (htmlTag == null || attribute(htmlTag, "lang").isNullOrBlank()) items += CheckItem(CheckItem.Level.WARNING, msg("check.a11y.lang"))
        val title = Regex("""<title\b[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)?.groupValues?.get(1)
        if (title.isNullOrBlank()) items += CheckItem(CheckItem.Level.INFO, msg("check.a11y.title"))
        val tables = Regex("""<table\b([^>]*)>""", RegexOption.IGNORE_CASE).findAll(html).map { it.groupValues[1] }.toList()
        val layout = tables.count { attribute(it, "role") == null }
        if (layout > 0) items += CheckItem(CheckItem.Level.INFO, msg("check.a11y.tables", layout, tables.size))
        if (items.isEmpty()) items += CheckItem(CheckItem.Level.OK, msg("check.a11y.ok"))
        return CheckSection(msg("check.section.a11y"), items)
    }

    // --- Mailprogramme -----------------------------------------------------------------------------------------------

    /** Bekannte Lücken (Auswahl nach caniemail.com); [clients] steht im Hinweis. */
    private class ClientRule(val pattern: Regex, val feature: String, val clients: String)

    private val CLIENT_RULES = listOf(
        ClientRule(Regex("""display\s*:\s*(inline-)?flex""", RegexOption.IGNORE_CASE), "display: flex", "Outlook (Windows)"),
        ClientRule(Regex("""display\s*:\s*(inline-)?grid""", RegexOption.IGNORE_CASE), "display: grid", "Outlook (Windows), Gmail (non-Google accounts)"),
        ClientRule(Regex("""position\s*:\s*(absolute|fixed|sticky)""", RegexOption.IGNORE_CASE), "position: absolute/fixed", "Gmail, Outlook"),
        ClientRule(Regex("""background(-image)?\s*:[^;"]*url\(""", RegexOption.IGNORE_CASE), "background-image", "Outlook (Windows) without VML"),
        ClientRule(Regex("""<svg\b""", RegexOption.IGNORE_CASE), "<svg>", "Gmail, Outlook"),
        ClientRule(Regex("""<(video|audio)\b""", RegexOption.IGNORE_CASE), "<video>/<audio>", "Gmail, Outlook, Yahoo"),
        ClientRule(Regex("""<(form|input|button|select|textarea)\b""", RegexOption.IGNORE_CASE), "<form>/<input>", "Gmail, Outlook, Apple Mail (partly)"),
        ClientRule(Regex("""<script\b""", RegexOption.IGNORE_CASE), "<script>", "all clients"),
        ClientRule(Regex("""var\(\s*--""", RegexOption.IGNORE_CASE), "CSS variables", "Gmail, Outlook"),
        ClientRule(Regex("""@font-face|fonts\.googleapis\.com""", RegexOption.IGNORE_CASE), "Web fonts", "Gmail, Outlook (Windows)"),
        ClientRule(Regex("""<link\b[^>]*stylesheet""", RegexOption.IGNORE_CASE), "<link rel=stylesheet>", "Gmail, Outlook.com, Yahoo"),
        ClientRule(Regex("""box-shadow""", RegexOption.IGNORE_CASE), "box-shadow", "Gmail, Outlook"),
        ClientRule(Regex("""<(iframe|object|embed)\b""", RegexOption.IGNORE_CASE), "<iframe>/<object>", "all clients"),
    )

    private fun clients(mail: ParsedMail): CheckSection? {
        val html = mail.html ?: return null
        val items = CLIENT_RULES.filter { it.pattern.containsMatchIn(html) }
            .map { CheckItem(CheckItem.Level.WARNING, msg("check.client.rule", it.feature, it.clients)) }
            .ifEmpty { listOf(CheckItem(CheckItem.Level.OK, msg("check.client.ok"))) }
        return CheckSection(msg("check.section.clients"), items + CheckItem(CheckItem.Level.INFO, msg("check.client.source")))
    }

    // --- Zustellung (Massenversand) ------------------------------------------------------------------------------------

    private fun delivery(mail: ParsedMail): CheckSection {
        val items = ArrayList<CheckItem>()
        val headers = mail.headers.orEmpty()
        fun header(name: String): String? = Regex("""(?im)^$name:[ \t]*((?:.*)(?:\r?\n[ \t].*)*)""").find(headers)?.groupValues?.get(1)
            ?.replace(Regex("\r?\n[ \t]+"), " ")?.trim()
        if (mail.html != null && mail.text == null) items += CheckItem(CheckItem.Level.WARNING, msg("check.delivery.noText"))
        val unsubscribe = header("List-Unsubscribe")
        val post = header("List-Unsubscribe-Post")
        when {
            unsubscribe == null -> items += CheckItem(CheckItem.Level.INFO, msg("check.delivery.noUnsubscribe"))
            post?.contains("One-Click", ignoreCase = true) != true || !unsubscribe.contains("https:", ignoreCase = true) ->
                items += CheckItem(CheckItem.Level.WARNING, msg("check.delivery.noOneClick"), unsubscribe)
            else -> items += CheckItem(CheckItem.Level.OK, msg("check.delivery.oneClick"))
        }
        val fromDomain = mail.from.firstOrNull()?.address?.substringAfter('@', "")?.lowercase()?.takeIf { it.isNotEmpty() }
        val dkim = Regex("""(?im)^DKIM-Signature:((?:.*)(?:\r?\n[ \t].*)*)""").findAll(headers)
            .mapNotNull { Regex("""(?:^|;)\s*d=([^;\s]+)""").find(it.groupValues[1])?.groupValues?.get(1)?.lowercase() }.toList()
        when {
            dkim.isEmpty() -> items += CheckItem(CheckItem.Level.INFO, msg("check.delivery.noDkim"))
            fromDomain != null && dkim.none { aligned(it, fromDomain) } ->
                items += CheckItem(CheckItem.Level.WARNING, msg("check.delivery.dkimAlign", dkim.joinToString(", "), fromDomain))
            else -> items += CheckItem(CheckItem.Level.OK, msg("check.delivery.dkim", dkim.first()))
        }
        val replyTo = mail.replyTo.firstOrNull()?.address
        if (replyTo != null && fromDomain != null && !replyTo.lowercase().endsWith("@$fromDomain"))
            items += CheckItem(CheckItem.Level.INFO, msg("check.delivery.replyTo", replyTo))
        return CheckSection(msg("check.section.delivery"), items)
    }

    /** DMARC-Ausrichtung (relaxed): gleiche Domain oder Subdomain derselben Organisation (vereinfacht: letzte zwei Teile). */
    private fun aligned(signer: String, from: String): Boolean {
        fun org(d: String) = d.split('.').takeLast(2).joinToString(".")
        return signer == from || org(signer) == org(from)
    }

    // --- Hilfen ------------------------------------------------------------------------------------------------------

    private fun attribute(attributes: String, name: String): String? =
        Regex("""(?:^|\s)$name\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""", RegexOption.IGNORE_CASE).find(attributes)
            ?.let { m -> m.groups[1]?.value ?: m.groups[2]?.value ?: m.groups[3]?.value }
            ?: if (Regex("""(?:^|\s)$name(?:\s|$)""", RegexOption.IGNORE_CASE).containsMatchIn(attributes)) "" else null

    private fun decode(value: String): String = StringUtil.unescapeXmlEntities(value).replace("&nbsp;", " ")

    /** Sichtbarer Text: ohne head, style, script, Kommentare und Tags, Entities aufgelöst. */
    fun visibleText(html: String): String {
        var s = html.replace(Regex("""(?is)<head\b.*?</head\s*>|<style\b.*?</style\s*>|<script\b.*?</script\s*>|<!--.*?-->"""), " ")
        s = s.replace(Regex("""(?s)<[^>]*>"""), " ")
        s = s.replace("&nbsp;", " ").replace("&zwnj;", "").replace("&zwj;", "").replace("&shy;", "").replace("&#847;", "")
        s = s.replace(Regex("""&#(\d+);""")) { m -> m.groupValues[1].toIntOrNull()?.let { runCatching { String(Character.toChars(it)) }.getOrNull() } ?: "" }
        s = s.replace(Regex("""&#x([0-9a-fA-F]+);""")) { m -> m.groupValues[1].toIntOrNull(16)?.let { runCatching { String(Character.toChars(it)) }.getOrNull() } ?: "" }
        return StringUtil.unescapeXmlEntities(s).replace(Regex("\\s+"), " ").trim()
    }
}
