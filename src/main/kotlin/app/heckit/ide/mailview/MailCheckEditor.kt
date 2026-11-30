package app.heckit.ide.mailview

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.intellij.icons.AllIcons
import com.intellij.ide.BrowserUtil
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.FileEditorState
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.UserDataHolderBase
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.components.ActionLink
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.panels.VerticalLayout
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import com.intellij.util.ui.components.BorderLayoutPanel
import java.awt.Dimension
import java.awt.Rectangle
import java.beans.PropertyChangeListener
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.Scrollable
import javax.swing.SwingConstants

/** Herkunft einer Mail aus Mailpit, damit der Reiter „Check“ dessen HTML-Prüfung abfragen kann. */
object MailpitCheck {
    class Ref(val box: MailBox, val id: String)
    val SOURCE = Key.create<Ref>("mailview.mailpit.source")

    /** Mailpits html-check (caniemail) als Abschnitt; null, wenn die Antwort nichts Brauchbares enthält. */
    fun section(json: String): CheckSection? {
        val root = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull() ?: return null
        val items = ArrayList<CheckItem>()
        root.getAsJsonObject("Total")?.let { total ->
            fun pct(key: String) = total.get(key)?.takeIf { it.isJsonPrimitive }?.asDouble?.let { Math.round(it * 10) / 10.0 }
            items += CheckItem(CheckItem.Level.INFO, MailViewBundle.message("check.mailpit.total",
                pct("Supported") ?: 0.0, pct("Partial") ?: 0.0, pct("Unsupported") ?: 0.0))
        }
        val warnings = root.getAsJsonArray("Warnings")?.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject }.orEmpty()
        for (w in warnings) {
            val title = w.str("Title") ?: w.str("Slug") ?: continue
            val unsupported = w.getAsJsonArray("Results")?.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject }
                ?.filter { it.str("Support") == "no" }?.mapNotNull { it.str("Family") }?.distinct().orEmpty()
            val score = w.getAsJsonObject("Score")?.get("Unsupported")?.takeIf { it.isJsonPrimitive }?.asDouble ?: 0.0
            val level = if (score >= 25 || unsupported.size >= 3) CheckItem.Level.WARNING else CheckItem.Level.INFO
            val text = if (unsupported.isEmpty()) MailViewBundle.message("check.mailpit.partial", title)
                else MailViewBundle.message("check.mailpit.unsupported", title, unsupported.joinToString(", "))
            items += CheckItem(level, text, w.str("URL"))
        }
        if (items.isEmpty()) return null
        return CheckSection(MailViewBundle.message("check.section.mailpit"), items)
    }

    private fun JsonObject.str(key: String): String? = get(key)?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
}

/**
 * Reiter „Check“: Prüfungen für Mail-Entwickler ([MailCheck]) als Liste mit Symbol je Ergebnis. Bei Mails aus Mailpit
 * kommt dessen HTML-Prüfung (caniemail) dazu, im Hintergrund geladen.
 */
class MailCheckEditor(private val project: Project, private val file: VirtualFile) : UserDataHolderBase(), FileEditor {
    private val list = object : JPanel(VerticalLayout(JBUI.scale(2))), Scrollable {
        override fun getPreferredScrollableViewportSize(): Dimension = preferredSize
        override fun getScrollableUnitIncrement(r: Rectangle, o: Int, d: Int) = JBUI.scale(16)
        override fun getScrollableBlockIncrement(r: Rectangle, o: Int, d: Int) = r.height
        override fun getScrollableTracksViewportWidth() = true
        override fun getScrollableTracksViewportHeight() = false
    }.apply { border = JBUI.Borders.empty(10, 14) }
    private val root = BorderLayoutPanel().addToCenter(JBScrollPane(list).apply { border = JBUI.Borders.empty() })
    private var sections: List<CheckSection> = emptyList()
    private var mailpit: CheckSection? = null
    private var mailpitState = MailpitState.NONE

    private enum class MailpitState { NONE, LOADING, DONE, FAILED }

    init {
        MailSource(file, this) { result ->
            sections = result.fold({ MailCheck.check(it) }, {
                listOf(CheckSection(MailViewBundle.message("editor.check"),
                    listOf(CheckItem(CheckItem.Level.ERROR, MailViewBundle.message("preview.error", it.message ?: it.javaClass.simpleName)))))
            })
            if (result.getOrNull()?.html != null) loadMailpit()
            rebuild()
        }
    }

    private fun loadMailpit() {
        val ref = file.getUserData(MailpitCheck.SOURCE) ?: return
        if (mailpitState != MailpitState.NONE) return
        mailpitState = MailpitState.LOADING
        ApplicationManager.getApplication().executeOnPooledThread {
            val result = runCatching { ref.box.htmlCheck(ref.id)?.let(MailpitCheck::section) }
            ApplicationManager.getApplication().invokeLater({
                mailpit = result.getOrNull()
                mailpitState = if (result.isSuccess) MailpitState.DONE else MailpitState.FAILED
                rebuild()
            }, { project.isDisposed || !file.isValid })
        }
    }

    private fun rebuild() {
        list.removeAll()
        val counts = sections.flatMap { it.items }.groupingBy { it.level }.eachCount()
        list.add(JBLabel(MailViewBundle.message("check.summary", counts[CheckItem.Level.ERROR] ?: 0, counts[CheckItem.Level.WARNING] ?: 0)).apply {
            foreground = UIUtil.getContextHelpForeground()
            border = JBUI.Borders.emptyBottom(4)
        })
        sections.forEach(::addSection)
        when (mailpitState) {
            MailpitState.LOADING -> addSection(CheckSection(MailViewBundle.message("check.section.mailpit"),
                listOf(CheckItem(CheckItem.Level.INFO, MailViewBundle.message("check.mailpit.loading")))))
            MailpitState.FAILED -> addSection(CheckSection(MailViewBundle.message("check.section.mailpit"),
                listOf(CheckItem(CheckItem.Level.INFO, MailViewBundle.message("check.mailpit.failed")))))
            else -> mailpit?.let(::addSection)
        }
        list.revalidate()
        list.repaint()
    }

    private fun addSection(section: CheckSection) {
        list.add(JBLabel(section.title).apply {
            font = JBUI.Fonts.label().asBold()
            border = JBUI.Borders.empty(10, 0, 2, 0)
        })
        for (item in section.items) list.add(row(item))
    }

    private fun row(item: CheckItem): JComponent {
        val icon = when (item.level) {
            CheckItem.Level.ERROR -> AllIcons.General.Error
            CheckItem.Level.WARNING -> AllIcons.General.Warning
            CheckItem.Level.INFO -> AllIcons.General.Information
            CheckItem.Level.OK -> AllIcons.General.InspectionsOK
        }
        val panel = JPanel(VerticalLayout(0)).apply { isOpaque = false; border = JBUI.Borders.emptyLeft(4) }
        // Als HTML mit maskiertem Text: Texte wie „<html> has no lang“ würden sonst als Markup gelesen.
        panel.add(JBLabel("<html>" + StringUtil.escapeXmlEntities(item.text) + "</html>", icon, SwingConstants.LEFT).apply { setCopyable(true); setAllowAutoWrapping(true) })
        val detail = item.detail ?: return panel
        val indent = icon.iconWidth + JBUI.scale(4) + 4
        if (detail.startsWith("https://www.caniemail.com/")) {
            panel.add(ActionLink(MailViewBundle.message("check.mailpit.more")) { BrowserUtil.browse(detail) }.apply { border = JBUI.Borders.emptyLeft(indent) })
        } else {
            for (line in detail.lines()) panel.add(JBLabel(StringUtil.trimMiddle(line, 160)).apply {
                foreground = UIUtil.getContextHelpForeground()
                font = JBUI.Fonts.smallFont()
                border = JBUI.Borders.emptyLeft(indent)
                setCopyable(true)
            })
        }
        return panel
    }

    /** Für die Marketplace-Screenshots. */
    internal fun sectionTitles(): List<String> = sections.map { it.title }

    override fun getComponent(): JComponent = root
    override fun getPreferredFocusedComponent(): JComponent = list
    override fun getName(): String = MailViewBundle.message("editor.check")
    override fun setState(state: FileEditorState) = Unit
    override fun isModified(): Boolean = false
    override fun isValid(): Boolean = file.isValid
    override fun getFile(): VirtualFile = file
    override fun addPropertyChangeListener(listener: PropertyChangeListener) = Unit
    override fun removePropertyChangeListener(listener: PropertyChangeListener) = Unit
    override fun dispose() = Unit
}
