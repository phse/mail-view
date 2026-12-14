package app.heckit.ide.mailview

import com.intellij.icons.AllIcons
import com.intellij.ui.ColorUtil
import com.intellij.ide.ActivityTracker
import com.intellij.ide.projectView.ProjectView
import com.intellij.ide.util.PropertiesComponent
import com.intellij.ide.BrowserUtil
import com.intellij.ide.actions.RevealFileAction
import com.intellij.ide.highlighter.ArchiveFileType
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CustomShortcutSet
import com.intellij.openapi.actionSystem.KeyboardShortcut
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.actionSystem.Separator
import com.intellij.openapi.actionSystem.ex.ActionUtil
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileChooser.FileChooser
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.fileChooser.FileChooserFactory
import com.intellij.openapi.fileChooser.FileSaverDescriptor
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.FileEditorState
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.fileTypes.NativeFileType
import com.intellij.openapi.fileTypes.UnknownFileType
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.ui.JBMenuItem
import com.intellij.openapi.ui.JBPopupMenu
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.SystemInfo
import com.intellij.openapi.util.UserDataHolderBase
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.wm.IdeFocusManager
import com.intellij.testFramework.LightVirtualFile
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.EditorNotificationPanel
import com.intellij.ui.SearchTextField
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.panels.VerticalLayout
import com.intellij.ui.jcef.JBCefApp
import com.intellij.ui.jcef.JBCefBrowser
import com.intellij.ui.scale.JBUIScale
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import com.intellij.util.ui.WrapLayout
import com.intellij.util.ui.components.BorderLayoutPanel
import java.awt.AlphaComposite
import java.awt.Color
import java.awt.Cursor
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.MouseInfo
import java.awt.Rectangle
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.event.KeyAdapter
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import java.beans.PropertyChangeListener
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.util.zip.ZipInputStream
import javax.swing.Icon
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JPopupMenu
import javax.swing.JTextArea
import javax.swing.JViewport
import javax.swing.KeyStroke
import javax.swing.Scrollable
import javax.swing.SwingUtilities
import javax.swing.Timer
import javax.swing.event.DocumentEvent
import javax.swing.event.PopupMenuEvent
import javax.swing.event.PopupMenuListener
import org.cef.CefSettings
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.callback.CefContextMenuParams
import org.cef.callback.CefMenuModel
import org.cef.callback.CefPdfPrintCallback
import org.cef.handler.CefContextMenuHandlerAdapter
import org.cef.handler.CefDisplayHandlerAdapter
import org.cef.handler.CefLifeSpanHandlerAdapter
import org.cef.handler.CefRequestHandlerAdapter
import org.cef.misc.CefPdfPrintSettings
import org.cef.network.CefRequest

/**
 * Reiter „Mail“: die Mail so, wie ein Mailprogramm sie zeigt. Mit [controls] ist es die Vorschau unter der
 * mbox-Liste: Die Mail kommt dann über [showMail] statt aus der Datei, und oben stehen Blättern und „Im Tab öffnen“.
 */
class MailPreviewEditor(
    private val project: Project,
    private val file: VirtualFile,
    private val controls: MailListControls? = null,
) : UserDataHolderBase(), FileEditor {
    /** Beim Blättern liegt das Bild der vorigen Mail über der Ansicht, bis die neue steht, und blendet dann aus. */
    private var snapshot: BufferedImage? = null
    private var snapshotAlpha = 1f
    /** Bild nur vom sichtbaren Teil der Mail (Anhänge auf-/zuklappen): wandert mit ihr, statt die Ansicht zu decken. */
    private var snapshotArea: Rectangle? = null
    private val fadeTimer = Timer(16) { fadeStep() }
    private val root = BorderLayoutPanel()
    /**
     * Bild der vorigen Mail beim Überblenden. Liegt als eigene Ebene zwischen Mail und Knöpfen: Swing zeichnet bei
     * überlappenden Geschwistern jedes Neuzeichnen der Mail mitsamt dieser Ebene neu. Über das Elternteil gemalt
     * (paintChildren) rutschte der Browser teils daran vorbei - als Streifen in der neuen Farbe.
     */
    private val snapshotLayer = object : JComponent() {
        init { isVisible = false }
        override fun paintComponent(g: Graphics) {
            val image = snapshot ?: return
            val g2 = g.create() as Graphics2D
            g2.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, snapshotAlpha)
            val area = snapshotArea
            if (area == null) g2.drawImage(image, 0, 0, width, height, null)
            else SwingUtilities.convertPoint(browserHost, area.x, area.y, this).let { g2.drawImage(image, it.x, it.y, area.width, area.height, null) }
            g2.dispose()
        }
    }
    private val bannerHolder = JPanel(VerticalLayout(0))
    // Suchen in der Mail (Cmd+F): Leiste über der Mail, Treffer markiert die Seite selbst (FIND_SCRIPT).
    private val findField = SearchTextField(false)
    private val findCount = JBLabel().apply { foreground = UIUtil.getContextHelpForeground(); border = JBUI.Borders.empty(0, 8) }
    private val findBar = BorderLayoutPanel().apply {
        isVisible = false
        border = JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBUI.CurrentTheme.CustomFrameDecorations.separatorForeground()), JBUI.Borders.empty(3, 6))
    }

    private val attachmentsPanel = JPanel(VerticalLayout(JBUI.scale(4)))
    // Seit 2026.x rendert JCEF immer offscreen; scrollt Chromium dann selbst, ruckelt es. Deshalb bekommt der
    // Browser die volle Seitenhöhe und Swing scrollt (wie in den anderen Reitern), nur sehr lange Mails nicht.
    private val browser: JBCefBrowser? = if (JBCefApp.isSupported()) JBCefBrowser.createBuilder().build() else null
    private var pageHeight = 0
    private val browserHost = object : JPanel(null) {
        // Browser und Mausrad-Fläche liegen übereinander und füllen beide die ganze Fläche.
        override fun doLayout() = components.forEach { it.setBounds(0, 0, width, height) }
        override fun isOptimizedDrawingEnabled() = false

        override fun getPreferredSize(): Dimension {
            val extent = (parent?.parent as? JViewport)?.extentSize?.height ?: 0
            val viewport = maxOf(0, extent - (parent?.height ?: 0) + height)
            return Dimension(0, if (pageHeight in 1..MAX_SWING_HEIGHT) maxOf(pageHeight, viewport) else viewport)
        }

        // Bis die Seite ihre Höhe gemeldet hat, ist der Browser noch falsch bemessen (schmal und hoch) - nicht zeigen.
        override fun paintChildren(g: Graphics) {
            if (!loading) super.paintChildren(g)
        }
    }
    private var loading = true
    /** Nach dem Neuzeichnen wieder hierhin scrollen (Umschalten hell/dunkel), sonst -1. */
    private var pendingScroll = -1
    private val revealTimer = Timer(120) {
        loading = false
        if (findBar.isVisible && findField.text.isNotEmpty()) runFind(0)
        if (pendingScroll >= 0) {
            scrollContent.validate()
            scrollPane.verticalScrollBar.value = pendingScroll
            pendingScroll = -1
        }
        if (snapshot != null) fadeTimer.start()
        // Nach einem Umschalten (hell/dunkel) bleibt unter kurzen Seiten sonst das alte Offscreen-Bild stehen.
        browser?.cefBrowser?.invalidate()
        browserHost.repaint()
    }.apply { isRepeats = false }
    private var dark = MailViewSettings.darkOnOpen
    /** Textfassung statt HTML zeigen; gilt für diese Ansicht, auch beim Blättern in der mbox. */
    private var plainText = MailViewSettings.preferText
    /** Beginn des Mailtexts in der Seite (unter dem Kopf); bis dorthin wandern „Nur Text“ und „Dunkel“ mit. */
    private var contentTop = 0
    /** Breite der Vorschau (Desktop, Tablet, Handy); zuletzt gewählt gilt für weitere Mails bis zum IDE-Neustart. */
    private var width = MailViewSettings.width
    /** Vergrößerung des Mailinhalts in Prozent; gilt für diese Ansicht (auch beim Blättern), Start mit dem Standard aus den Einstellungen. */
    private var zoom = MailViewSettings.zoom
    /**
     * Beim Zoomen liegt ein Bild der Ansicht fest über ihr, bis Chromium in der neuen Größe gezeichnet hat: Swing
     * scrollt sonst schon an die neue Stelle, während der Browser noch das alte Bild zeigt (springt für ein Bild).
     */
    private var zoomFreeze = false
    private val zoomFreezeTimeout = Timer(700) { zoomDone() }.apply { isRepeats = false }
    /** Ein Zoom-Schritt ist an die Seite geschickt, sein Bild steht noch aus; [sentZoom] ist sein Wert. */
    private var zoomInFlight = false
    private var sentZoom = 100
    /** Leiste mit dem Zoom, für die sofortige Anzeige des neuen Werts. */
    private var zoomToolbar: com.intellij.openapi.actionSystem.ActionToolbar? = null
    /** Verkleinertes Bild des sichtbaren Browserteils beim letzten Abfragen und wie oft es gleich blieb. */
    private var lastFrame: IntArray? = null
    private var stableFrames = 0
    /** Der sichtbare Teil hat sich seit dem Scrollen nach dem Zoom geändert (neues Bild kam an). */
    private var frameChanged = false
    /** Zähler der Zoom-Schritte; seine Farbe ([markColor]) setzt die Seite links oben, sobald Swing gescrollt hat. */
    private var zoomGeneration = 0
    /** Fragt das Bild des Browsers ab, bis das Erkennungszeichen des letzten Schritts darin steht. */
    private val markPoll = Timer(16) { checkMark() }
    /** Aufgelaufene Mausrad-Drehung mit Cmd/Ctrl; Trackpads liefern viele kleine Schritte. */
    private var wheelZoom = 0.0
    private val toggles = ViewToggles({ togglePlainText() }, { toggleDark() }, { toggleWidth() })
    /** Ziel des Links unter dem Mauszeiger, unten links wie in Browsern (Chromium meldet es als Statustext). */
    private val linkStatus = object : JBLabel() {
        override fun paintComponent(g: Graphics) {
            val g2 = g.create() as Graphics2D
            g2.color = UIUtil.getToolTipBackground()
            g2.fillRect(0, 0, width, height)
            g2.color = JBUI.CurrentTheme.Tooltip.borderColor()
            g2.drawRect(0, 0, width - 1, height - 1)
            g2.dispose()
            super.paintComponent(g)
        }
    }.apply {
        isVisible = false
        foreground = UIUtil.getToolTipForeground()
        font = JBUI.Fonts.smallFont()
        border = JBUI.Borders.empty(2, 6)
    }
    /**
     * „Nur Text“ und „Dunkel“ liegen in Swing über der Mail, nicht in der Seite: So scrollen sie mit, bis sie oben
     * ankommen, und bleiben dann stehen (CSS sticky geht nicht, weil Swing scrollt und nicht die Seite).
     */
    private val togglesHost = object : JPanel(null) {
        override fun doLayout() {
            val content = components.last()
            content.setBounds(0, 0, width, height)
            snapshotLayer.setBounds(0, 0, width, height)
            val size = toggles.preferredSize
            val bar = scrollPane.verticalScrollBar.let { if (it.isVisible) it.width else 0 }
            // Die Knöpfe haben selbst einen Rand (Hover-Bereich), der den Abstand zur Ecke mitbringt.
            val margin = JBUI.scale(2)
            val top = SwingUtilities.convertPoint(browserHost, 0, contentTop, this).y + margin
            // Beim Umschalten springt die Scrollposition kurz auf 0 und zurück; solange die alte Mail darüber liegt,
            // bleiben die Knöpfe stehen, sonst hüpfen sie.
            val y = if (snapshot != null && toggles.height > 0) toggles.y else maxOf(margin, top)
            toggles.setBounds(width - bar - size.width - JBUI.scale(4), y, size.width, size.height)
            if (linkStatus.isVisible) {
                val status = linkStatus.preferredSize
                val statusWidth = minOf(status.width, maxOf(0, width - bar - JBUI.scale(40)))
                linkStatus.setBounds(0, height - status.height, statusWidth, status.height)
            }
        }
        override fun isOptimizedDrawingEnabled() = false
    }
    // Anhänge stehen über der Mail und scrollen mit weg.
    private val scrollContent = object : BorderLayoutPanel(), Scrollable {
        override fun getPreferredScrollableViewportSize(): Dimension = preferredSize
        override fun getScrollableUnitIncrement(r: Rectangle, o: Int, d: Int) = JBUI.scale(16)
        override fun getScrollableBlockIncrement(r: Rectangle, o: Int, d: Int) = r.height
        override fun getScrollableTracksViewportWidth() = true
        override fun getScrollableTracksViewportHeight() = false
    }.addToTop(attachmentsPanel).addToCenter(browserHost)
    private val scrollPane = JBScrollPane(scrollContent).apply {
        border = JBUI.Borders.empty()
        horizontalScrollBarPolicy = JBScrollPane.HORIZONTAL_SCROLLBAR_NEVER
    }
    private val fallback = JTextArea().apply { isEditable = false; lineWrap = true; wrapStyleWord = true }
    private var mail: ParsedMail? = null
    /** Bilder aus dem Mailtext nach ihrer Nummer (`data-mv-image`), erst beim Öffnen dekodiert; gilt für [mail]. */
    private val images = HashMap<Int, MailAttachment>()
    /** Schon geschriebene Anhänge und Bilder: Nochmal öffnen zeigt denselben Reiter statt einer zweiten Kopie. */
    private val materialized = HashMap<MailAttachment, File>()
    private var allowRemote = false
    private var attachmentsExpanded = MailViewSettings.expandAttachments

    init {
        if (browser != null) {
            Disposer.register(this, browser)
            installLinkHandling(browser)
            installContextMenu(browser)
            installHeightTracking(browser)
            browserHost.add(wheelCatcher(browser))
            browserHost.add(browser.component)
            togglesHost.add(linkStatus)
            togglesHost.add(toggles)
            togglesHost.add(snapshotLayer)
            togglesHost.add(scrollPane)
            scrollPane.verticalScrollBar.addAdjustmentListener { togglesHost.doLayout() }
            root.addToCenter(togglesHost)
            val toolbar = ActionManager.getInstance().createActionToolbar("MailView.Mail", DefaultActionGroup(SaveEmlAction(), SavePdfAction(), OpenInMailAppAction()), true)
            toolbar.targetComponent = scrollPane
            val bar = BorderLayoutPanel().addToCenter(toolbar.component)
            // Rechts der Zoom, in Listen danach „Im Tab öffnen“ und ganz außen das Blättern.
            val zoomOut = ZoomAction(-1)
            val zoomIn = ZoomAction(1)
            val zoomReset = ZoomResetAction()
            val rightGroup = DefaultActionGroup(zoomOut, zoomReset, zoomIn)
            // Kürzel über eigene, immer aktive Aktionen: Am Ende der Stufen (oder bei 100 %) sind die Knöpfe grau, die Taste
            // ginge dann an die IDE weiter (⌘0 klappt sonst im Projektbaum zu, ⌘+/⌘− faltet Code).
            ZoomShortcut { stepZoom(1) }.registerCustomShortcutSet(zoomShortcuts(KeyEvent.VK_EQUALS, KeyEvent.VK_PLUS, KeyEvent.VK_ADD), root, this)
            ZoomShortcut { stepZoom(-1) }.registerCustomShortcutSet(zoomShortcuts(KeyEvent.VK_MINUS, KeyEvent.VK_SUBTRACT), root, this)
            ZoomShortcut { setZoom(100) }.registerCustomShortcutSet(zoomShortcuts(KeyEvent.VK_0, KeyEvent.VK_NUMPAD0), root, this)
            val right = ActionManager.getInstance().createActionToolbar("MailView.MailList", rightGroup, true)
            right.targetComponent = scrollPane
            zoomToolbar = right
            bar.addToRight(right.component)
            controls?.let { controls ->
                val previous = NavigateAction(controls, -1)
                val next = NavigateAction(controls, 1)
                rightGroup.addAll(Separator.getInstance(), OpenInTabAction(controls), Separator.getInstance(), previous, PositionAction(controls), next)
                // ↑/↓ blättern auch, wenn der Fokus in der Vorschau liegt (in der Liste macht das die Tabelle selbst).
                previous.registerCustomShortcutSet(CustomShortcutSet(KeyStroke.getKeyStroke(KeyEvent.VK_UP, 0)), root, this)
                next.registerCustomShortcutSet(CustomShortcutSet(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0)), root, this)
            }
            installFind(browser)
            root.addToTop(JPanel(VerticalLayout(0)).apply { add(bar); add(findBar); add(bannerHolder) })
            attachmentsPanel.border = JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBUI.CurrentTheme.CustomFrameDecorations.separatorForeground()), JBUI.Borders.empty(6, 10))
        } else {
            root.addToCenter(JBScrollPane(fallback))
            attachmentsPanel.border = JBUI.Borders.compound(JBUI.Borders.customLineTop(JBUI.CurrentTheme.CustomFrameDecorations.separatorForeground()), JBUI.Borders.empty(6, 10))
            root.addToBottom(attachmentsPanel)
        }
        if (controls == null) {
            MailEditMode.apply(file)
            MailSource(file, this) { show(it) }
        }
    }

    /** Vorschau unter der mbox-Liste: neue Mail zeigen, mit Überblendung von der vorigen. */
    fun showMail(result: Result<ParsedMail>) {
        takeSnapshot()
        show(result)
    }

    /** Bild der aktuellen Ansicht festhalten; es liegt über der neuen, bis diese steht, und blendet dann aus. */
    private fun takeSnapshot() {
        if (browser != null && mail != null && scrollPane.width > 0 && scrollPane.height > 0) {
            val image = UIUtil.createImage(scrollPane, scrollPane.width, scrollPane.height, BufferedImage.TYPE_INT_ARGB)
            val g = image.createGraphics()
            scrollPane.paint(g)
            g.dispose()
            snapshot = image
            snapshotArea = null
            snapshotAlpha = 1f
            snapshotLayer.isVisible = true
            fadeTimer.stop()
            // Falls die neue Seite keine Höhe meldet (Fehlertext), trotzdem ausblenden.
            Timer(800) { if (snapshot != null && !fadeTimer.isRunning) fadeTimer.start() }.apply { isRepeats = false; start() }
        }
    }

    private fun takeBrowserSnapshot() {
        val area = browserHost.visibleRect
        if (browser == null || loading || area.isEmpty) return
        val image = UIUtil.createImage(browserHost, area.width, area.height, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.translate(-area.x, -area.y)
        browserHost.paint(g)
        g.dispose()
        snapshot = image
        snapshotArea = area
        snapshotAlpha = 1f
        snapshotLayer.isVisible = true
        fadeTimer.stop()
        Timer(SNAPSHOT_HOLD) { if (snapshot != null && !fadeTimer.isRunning) fadeTimer.start() }.apply { isRepeats = false; start() }
    }

    private fun fadeStep() {
        snapshotAlpha -= 0.12f
        if (snapshotAlpha <= 0f) {
            snapshot = null
            snapshotArea = null
            snapshotLayer.isVisible = false
            togglesHost.doLayout()
            fadeTimer.stop()
        }
        // Über das Elternteil neu zeichnen, sonst legt sich die halb durchsichtige Ebene über ihr eigenes altes Bild.
        togglesHost.repaint()
    }

    private fun show(result: Result<ParsedMail>) {
        val parsed = result.getOrElse {
            mail = null
            attachmentsPanel.isVisible = false
            showError(it)
            return
        }
        if (parsed !== mail) {
            allowRemote = MailViewSettings.loadRemote(parsed)
            images.clear()
        }
        mail = parsed
        render()
        updateBanners(parsed)
        updateAttachments(parsed)
    }

    private fun render(keepScroll: Boolean = false) {
        val parsed = mail ?: return
        if (browser != null) {
            toggles.isVisible = true
            toggles.update(plainText, parsed.html != null && parsed.text != null, dark, width)
            pendingScroll = if (keepScroll) scrollPane.verticalScrollBar.value else -1
            pageHeight = 0
            loading = true
            // Alles unter der Seite mit einfärben: Ist das Offscreen-Bild des Browsers kürzer als die Fläche (kurze
            // Mails), schimmert sonst der helle Hintergrund von Browser-Bauteil oder Viewport durch.
            val background = if (dark) DARK_BACKGROUND else Color.WHITE
            listOf(browserHost, browser.component, scrollContent, scrollPane.viewport).forEach { it.background = background }
            scrollPane.verticalScrollBar.value = 0
            // In voller Breite rechts Platz für die Knöpfe lassen, sonst liegen sie über dem Mailtext.
            browser.loadHTML(MailHtmlRenderer.render(parsed, allowRemote, HEIGHT_CALLBACK, dark, plainText,
                width.pixels, gutter(), zoom / 100.0))
        }
        else showText(parsed.text ?: StringUtil.stripHtml(parsed.html ?: "", true))
    }

    /** Platz rechts für die Knöpfe (CSS-Pixel, nur in voller Breite). */
    private fun gutter(): Int =
        if (width.pixels == null) ((toggles.preferredSize.width + JBUI.scale(6)) / JBUIScale.scale(1f)).toInt() else 0

    /**
     * Zoom ändern, ohne die Seite neu zu laden; die Stelle oben im Sichtbereich bleibt oben. Die Seite meldet danach
     * ihre Höhe samt dieser Stelle (ungezoomt, ab Beginn des Mailinhalts) zurück, siehe [applyZoomAnchor].
     */
    private fun setZoom(percent: Int) {
        val target = percent.coerceIn(ZOOM_STEPS.first(), ZOOM_STEPS.last())
        if (target == zoom || mail == null || loading) return
        zoom = target
        // Anzeige „125 %“ sofort nachziehen, auch nach Mausrad und Tastenkürzel.
        zoomToolbar?.updateActionsAsync()
        ActivityTracker.getInstance().inc()
        // Läuft noch ein Schritt, erst danach den neuesten Stand schicken: Zwischengrößen kämen sonst als verspätete
        // Bilder nach dem letzten an (schnelles Mausrad).
        if (!zoomInFlight) sendZoom()
    }

    private fun sendZoom() {
        // Scrollt Swing, kennt nur Swing die Stelle; scrollt die Seite selbst (sehr lang), ermittelt sie das Skript.
        val y = if (pageHeight in 1..MAX_SWING_HEIGHT) maxOf(0, scrollPane.verticalScrollBar.value - browserHost.y) else -1
        startZoomFreeze()
        zoomInFlight = true
        sentZoom = zoom
        browser?.cefBrowser?.executeJavaScript("window.mvZoom && mvZoom(${zoom / 100.0}, $y)", "", 0)
    }

    /** Ein Schritt ist im Bild: nächsten schicken, falls inzwischen weiter gezoomt wurde, sonst das feste Bild weg. */
    private fun zoomDone() {
        zoomInFlight = false
        markPoll.stop()
        if (zoom != sentZoom && mail != null && !loading) sendZoom() else endZoomFreeze()
    }

    private fun startZoomFreeze() {
        zoomFreezeTimeout.restart()
        if (zoomFreeze) return
        if (scrollPane.width <= 0 || scrollPane.height <= 0) return
        val image = UIUtil.createImage(scrollPane, scrollPane.width, scrollPane.height, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        scrollPane.paint(g)
        g.dispose()
        fadeTimer.stop()
        snapshot = image
        snapshotArea = null
        snapshotAlpha = 1f
        snapshotLayer.isVisible = true
        zoomFreeze = true
    }

    /** Ohne Überblenden weg: Altes und neues Bild unterscheiden sich in der Größe, überblendet sähe man beide doppelt. */
    private fun endZoomFreeze() {
        markPoll.stop()
        zoomInFlight = false
        if (!zoomFreeze) return
        zoomFreeze = false
        zoomFreezeTimeout.stop()
        snapshot = null
        snapshotLayer.isVisible = false
        togglesHost.doLayout()
        togglesHost.repaint()
    }

    /**
     * Nach dem Zoomen an dieselbe Stelle der Mail: [target] ist die Seiten-Y, die oben im Sichtbereich stehen soll.
     * Wird die Seite dabei zu lang für Swing (oder wieder kurz genug), wechselt das Scrollen zwischen Swing und Seite.
     * Danach setzt die Seite das Erkennungszeichen; erst wenn es im Bild steht, kommt das feste Bild weg.
     */
    private fun applyZoomAnchor(target: Int) {
        val generation = ++zoomGeneration
        val mark = "mvMark('${ColorUtil.toHtmlColor(markColor(generation))}')"
        // Die Scrollpane ist die Validierungswurzel; erst danach kennt der Balken die neue Höhe und der Browser seine
        // neue Größe - bevor die Seite scrollt bzw. das Zeichen gesetzt wird.
        scrollPane.validate()
        // Scrollt die Seite selbst, kommt die neue (kleinere) Fenstergröße erst verzögert bei Chromium an; vorher
        // begrenzte die alte Größe das Scrollen und die Stelle lag weiter oben. Darum warten, bis so weit gescrollt werden kann.
        if (pageHeight > MAX_SWING_HEIGHT) browser?.cefBrowser?.executeJavaScript(
            "(function go(n) { if (document.documentElement.scrollHeight - innerHeight >= $target || n > 30) { scrollTo(0, $target); $mark } " +
                "else requestAnimationFrame(() => go(n + 1)) })(0)", "", 0)
        else {
            scrollPane.verticalScrollBar.value = browserHost.y + target
            browser?.cefBrowser?.executeJavaScript(mark, "", 0)
        }
        lastFrame = visibleFrame()
        stableFrames = 0
        frameChanged = false
        if (zoomFreeze) markPoll.start()
    }

    /** Hintergrund des Kopfs mit leicht verschobenem Blau, abwechselnd nach oben und unten: so von Auge nicht zu sehen. */
    private fun markColor(generation: Int): Color {
        val bg = UIUtil.getPanelBackground()
        val blue = if (bg.blue >= 8) bg.blue - if (generation % 2 == 0) 6 else 0 else bg.blue + if (generation % 2 == 0) 6 else 0
        return Color(bg.red, bg.green, blue)
    }

    /**
     * Pixel links oben aus dem Bild des Browsers lesen; steht dort das Zeichen des letzten Schritts und bleibt der
     * sichtbare Teil [STABLE_POLLS] Abfragen lang gleich, ist das Bild fertig. Nur das Zeichen reichte nicht: Danach kamen teils
     * noch verspätete Bilder einer Zwischengröße oder ein noch leerer Bereich (Seite scrollt selbst).
     */
    private fun checkMark() {
        val component = browser?.cefBrowser?.uiComponent ?: return zoomDone()
        val image = BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.clipRect(0, 0, 2, 2)
        component.paint(g)
        g.dispose()
        val blue = Color(image.getRGB(0, 0)).blue
        val expected = markColor(zoomGeneration).blue
        val other = markColor(zoomGeneration + 1).blue
        val marked = Math.abs(blue - expected) < Math.abs(blue - other)
        val frame = visibleFrame()
        val same = frame != null && lastFrame?.contentEquals(frame) == true
        if (!same) frameChanged = true
        stableFrames = if (same) stableFrames + 1 else 0
        lastFrame = frame
        if (ZOOM_DEBUG) LOG.info("zoomtest mark blue=$blue expected=$expected marked=$marked stable=$stableFrames changed=$frameChanged")
        // Scrollt die Seite selbst (sehr lang), kam das Zeichen im Test nicht zuverlässig an; dort zählt nur, dass ein
        // neues Bild kam und es eine Weile gleich blieb.
        val selfScroll = pageHeight > MAX_SWING_HEIGHT
        // Einfarbig = Chromium hat den Bereich noch nicht gezeichnet (nach dem Wechsel des Scrollens zwischen Seite und Swing).
        val blank = frame == null || frame.all { it == frame[0] }
        if (!blank && stableFrames >= STABLE_POLLS && (marked || selfScroll && frameChanged)) zoomDone()
    }

    /** Sichtbarer Teil des Browsers, auf ein Zehntel verkleinert, als Pixel zum Vergleichen. */
    private fun visibleFrame(): IntArray? {
        val component = browser?.cefBrowser?.uiComponent ?: return null
        val area = SwingUtilities.convertRectangle(browserHost, browserHost.visibleRect, component)
        if (area.isEmpty) return null
        val w = maxOf(1, area.width / 10)
        val h = maxOf(1, area.height / 10)
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.scale(0.1, 0.1)
        g.translate(-area.x, -area.y)
        g.clipRect(area.x, area.y, area.width, area.height)
        component.paint(g)
        g.dispose()
        return image.getRGB(0, 0, w, h, null, 0, w)
    }

    /** Nur für den Bilder-Test im Screenshot-Helfer: Skript in der Seite, ihre letzte Meldung „mail-view:test=…“. */
    @Volatile internal var testMessage: String? = null
    /** Letzte Bild-Meldung der Seite (Doppel-/Rechtsklick), nur für den Bilder-Test. */
    @Volatile internal var imageMessageForTest: String? = null
    internal fun runScriptForTest(js: String) = browser?.cefBrowser?.executeJavaScript(js, "", 0)
    internal val browserForTest get() = browser?.component

    /** Nur für den Zoom-Test im Screenshot-Helfer. */
    internal fun zoomStep(direction: Int) = stepZoom(direction)
    internal val scrollBarForTest get() = scrollPane.verticalScrollBar
    internal fun debugState() = "zoom=$zoom bar=${scrollPane.verticalScrollBar.value}/${scrollPane.verticalScrollBar.maximum} " +
        "page=$pageHeight host=${browserHost.y}+${browserHost.height} top=$contentTop freeze=$zoomFreeze loading=$loading snap=${snapshot != null}"

    /** Nächste Stufe nach oben bzw. unten (wie Browser: 90, 100, 110, 125 …). */
    private fun stepZoom(direction: Int) {
        val next = if (direction > 0) ZOOM_STEPS.firstOrNull { it > zoom } else ZOOM_STEPS.lastOrNull { it < zoom }
        next?.let(::setZoom)
    }

    /** Cmd bzw. Strg mit der Taste; Cmd/Strg+Umschalt dazu, weil „+“ auf US-Tastaturen Umschalt+= ist. */
    private fun zoomShortcuts(vararg keys: Int): CustomShortcutSet {
        val modifier = if (SystemInfo.isMac) InputEvent.META_DOWN_MASK else InputEvent.CTRL_DOWN_MASK
        return CustomShortcutSet(*keys.flatMap { key ->
            listOf(KeyboardShortcut(KeyStroke.getKeyStroke(key, modifier), null),
                KeyboardShortcut(KeyStroke.getKeyStroke(key, modifier or InputEvent.SHIFT_DOWN_MASK), null))
        }.toTypedArray())
    }

    private fun showText(text: String) {
        if (browser != null) browser.loadHTML("<pre>${StringUtil.escapeXmlEntities(text)}</pre>") else fallback.text = text
    }

    /** Datei nicht lesbar: Hinweis mit Grund, Dateiname und Größe statt der Mail. */
    private fun showError(error: Throwable) {
        if (browser == null) {
            fallback.text = MailLoadError.text(error, file)
            return
        }
        bannerHolder.removeAll()
        root.revalidate()
        // Hell/Dunkel, Breite usw. betreffen nur eine Mail.
        toggles.isVisible = false
        pageHeight = 0
        loading = true
        listOf(browserHost, browser.component, scrollContent, scrollPane.viewport).forEach { it.background = UIUtil.getPanelBackground() }
        scrollPane.verticalScrollBar.value = 0
        val own = controls == null
        browser.loadHTML(MailHtmlRenderer.renderError(MailLoadError.reason(error, file.takeIf { own }), file.name.takeIf { own },
            StringUtil.formatFileSize(file.length).takeIf { own }, HEIGHT_CALLBACK))
    }

    /** Hinweise über der Mail: Termine und Kontakte aus Anhängen, blockierte externe Inhalte. */
    private fun updateBanners(parsed: ParsedMail) {
        bannerHolder.removeAll()
        for ((attachment, summary) in AttachmentPreview.summaries(parsed)) {
            val banner = EditorNotificationPanel(EditorNotificationPanel.Status.Info)
            banner.icon(if (summary.kind == AttachmentSummary.Kind.EVENT) AllIcons.Vcs.History else AllIcons.General.User)
            banner.text = summary.text
            banner.toolTipText = attachment.name
            banner.createActionLabel(MailViewBundle.message("attachments.menu.open")) { open(attachment) }
            banner.createActionLabel(MailViewBundle.message("attachments.save")) { save(attachment) }
            bannerHolder.add(banner)
        }
        if (!allowRemote && browser != null && MailHtmlRenderer.hasRemoteContent(parsed)) {
            val banner = EditorNotificationPanel(EditorNotificationPanel.Status.Info)
            banner.text = MailViewBundle.message("preview.remoteBlocked")
            banner.createActionLabel(MailViewBundle.message("preview.remoteLoad")) {
                allowRemote = true
                updateBanners(parsed)
                render()
            }
            parsed.from.firstNotNullOfOrNull { it.address?.substringAfter('@', "")?.takeIf(String::isNotEmpty) }?.let { domain ->
                banner.createActionLabel(MailViewBundle.message("preview.remoteTrust", domain)) {
                    MailViewSettings.trust(domain)
                    allowRemote = true
                    updateBanners(parsed)
                    render()
                }
            }
            bannerHolder.add(banner)
        }
        root.revalidate()
        root.repaint()
    }

    private fun updateAttachments(parsed: ParsedMail) {
        attachmentsPanel.removeAll()
        val all = parsed.attachments + MailHtmlRenderer.unreferencedInline(parsed)
        attachmentsPanel.isVisible = all.isNotEmpty()
        if (all.isNotEmpty()) {
            val toggle = JBLabel(MailViewBundle.message("attachments.label", all.size))
            toggle.cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            toggle.addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) {
                    // Rückt die Mail nach unten, zeichnet der Offscreen-Browser kurz an der alten Stelle bzw.
                    // verschoben (Ruckeln) - sein Bild wandert deshalb mit, bis er neu gezeichnet hat.
                    takeBrowserSnapshot()
                    attachmentsExpanded = !attachmentsExpanded
                    updateAttachments(parsed)
                }
            })
            toggle.icon = if (attachmentsExpanded) AllIcons.General.ArrowDown else AllIcons.General.ArrowRight
            attachmentsPanel.add(toggle)
            // Kacheln je Herkunft; aus einer winmail.dat ausgepackte Anhänge stehen gesammelt dahinter, mit Überschrift.
            if (attachmentsExpanded) for ((source, group) in all.groupBy { it.source }.entries.sortedBy { it.key != null }) {
                if (source != null) attachmentsPanel.add(JBLabel(MailViewBundle.message("attachments.from", source)).apply {
                    foreground = UIUtil.getContextHelpForeground()
                    toolTipText = MailViewBundle.message("attachments.from.tooltip", source)
                })
                attachmentsPanel.add(JPanel(WrapLayout(FlowLayout.LEFT, JBUI.scale(6), JBUI.scale(3))).apply {
                    isOpaque = false
                    // WrapLayout setzt außen denselben Abstand; links bündig mit dem Pfeil oben.
                    border = JBUI.Borders.empty(0, -6, 0, 0)
                    for (attachment in group) add(AttachmentChip(attachment, attachmentMenu(attachment), { open(attachment) }, { reveal(attachment) }, { openWithSystem(attachment) },
                        { FileListTransferable(listOf(materialize(attachment))) }))
                })
            }
        }
        attachmentsPanel.revalidate()
        attachmentsPanel.repaint()
    }

    /** Für die Marketplace-Screenshots. */
    internal fun expandAttachments() {
        attachmentsExpanded = true
        mail?.let { updateAttachments(it) }
    }

    private fun installFind(browser: JBCefBrowser) {
        val previous = object : DumbAwareAction(MailViewBundle.message("find.previous"), null, AllIcons.Actions.PreviousOccurence) {
            override fun actionPerformed(e: AnActionEvent) = runFind(-1)
        }
        val next = object : DumbAwareAction(MailViewBundle.message("find.next"), null, AllIcons.Actions.NextOccurence) {
            override fun actionPerformed(e: AnActionEvent) = runFind(1)
        }
        val close = object : DumbAwareAction(MailViewBundle.message("find.close"), null, AllIcons.Actions.Close) {
            override fun actionPerformed(e: AnActionEvent) = closeFind()
        }
        val tools = ActionManager.getInstance().createActionToolbar("MailView.Find", DefaultActionGroup(previous, next, close), true)
        tools.targetComponent = findField
        findBar.addToCenter(findField).addToRight(BorderLayoutPanel().addToLeft(findCount).addToCenter(tools.component))
        findField.addDocumentListener(object : DocumentAdapter() {
            override fun textChanged(e: DocumentEvent) = runFind(0)
        })
        findField.textEditor.addKeyListener(object : KeyAdapter() {
            override fun keyPressed(e: KeyEvent) {
                when {
                    e.keyCode == KeyEvent.VK_ENTER -> { runFind(if (e.isShiftDown) -1 else 1); e.consume() }
                    e.keyCode == KeyEvent.VK_ESCAPE -> { closeFind(); e.consume() }
                }
            }
        })
        // Cmd+F/Ctrl+F wie im Editor (Tastenbelegung aus der Keymap).
        object : DumbAwareAction() {
            override fun actionPerformed(e: AnActionEvent) = openFind()
        }.registerCustomShortcutSet(ActionManager.getInstance().getAction(IdeActions.ACTION_FIND).shortcutSet, root, this)
    }

    private fun openFind() {
        findBar.isVisible = true
        root.revalidate()
        findField.textEditor.selectAll()
        IdeFocusManager.getGlobalInstance().requestFocus(findField.textEditor, true)
        if (findField.text.isNotEmpty()) runFind(0)
    }

    private fun closeFind() {
        findBar.isVisible = false
        browser?.cefBrowser?.executeJavaScript("window.mvFind && mvFind('', 0)", "", 0)
        findCount.text = ""
        root.revalidate()
        IdeFocusManager.getGlobalInstance().requestFocus(browser?.component ?: root, true)
    }

    /** [step] 0 = neu suchen, 1/-1 = nächster/voriger Treffer. */
    private fun runFind(step: Int) {
        val query = findField.text.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ")
        browser?.cefBrowser?.executeJavaScript("window.mvFind && mvFind('$query', $step)", "", 0)
    }

    private fun showFindResult(parts: List<String>) {
        val current = parts.getOrNull(0)?.toIntOrNull() ?: 0
        val count = parts.getOrNull(1)?.toIntOrNull() ?: 0
        val top = parts.getOrNull(2)?.toIntOrNull() ?: -1
        findCount.text = when {
            findField.text.isEmpty() -> ""
            count == 0 -> MailViewBundle.message("find.none")
            else -> "$current / $count"
        }
        // Treffer in den sichtbaren Bereich holen (Swing scrollt, solange der Browser die volle Höhe hat).
        if (top >= 0 && pageHeight in 1..MAX_SWING_HEIGHT) {
            val bar = scrollPane.verticalScrollBar
            val y = browserHost.y + top
            val view = scrollPane.viewport.extentSize.height
            if (y < bar.value || y > bar.value + view - JBUI.scale(40)) bar.value = maxOf(0, y - view / 3)
        }
    }

    /** Die Mail als PDF, wie sie im Mail-Reiter steht (Kopf und Inhalt, für den Druck immer hell). */
    private inner class SavePdfAction : DumbAwareAction(MailViewBundle.message("export.pdf"), null, AllIcons.FileTypes.Any_type) {
        override fun actionPerformed(e: AnActionEvent) {
            val parsed = mail ?: return
            val cef = browser?.cefBrowser ?: return
            val descriptor = FileSaverDescriptor(MailViewBundle.message("export.pdf.title"), "", "pdf")
            val name = MailExport.emlName(if (file.extension?.lowercase() in MSG_EXTENSIONS) file.nameWithoutExtension else parsed.subject)
                .removeSuffix(".eml") + ".pdf"
            val target = FileChooserFactory.getInstance().createSaveFileDialog(descriptor, project).save(file.parent, name) ?: return
            val settings = CefPdfPrintSettings().apply { print_background = true }
            cef.printToPDF(target.file.path, settings, CefPdfPrintCallback { _, ok ->
                ApplicationManager.getApplication().invokeLater {
                    if (ok) LocalFileSystem.getInstance().refreshAndFindFileByIoFile(target.file)
                    else Messages.showErrorDialog(project, MailViewBundle.message("export.pdf.error"), MailViewBundle.message("export.pdf.title"))
                }
            })
        }
        override fun update(e: AnActionEvent) {
            e.presentation.isEnabled = mail != null && browser != null
            e.presentation.putClientProperty(ActionUtil.SHOW_TEXT_IN_TOOLBAR, true)
        }
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
    }

    /** Menü zu einer Adresse im Kopf, an der Mausposition. */
    private fun showContactMenu(index: Int) {
        val parsed = mail ?: return
        val people = MailHtmlRenderer.contacts(parsed)
        val person = people.getOrNull(index) ?: return
        val address = person.address ?: return
        val menu = JBPopupMenu()
        fun item(text: String, action: () -> Unit) = menu.add(JBMenuItem(text).apply { addActionListener { action() } })
        item(MailViewBundle.message("contact.add")) { Contacts.open(listOf(person)) }
        val all = people.filter { it.address != null }.distinctBy { it.address!!.lowercase() }
        if (all.size > 1) item(MailViewBundle.message("contact.addAll", all.size)) { Contacts.open(all) }
        menu.addSeparator()
        item(MailViewBundle.message("contact.copy")) { CopyPasteManager.getInstance().setContents(StringSelection(address)) }
        item(MailViewBundle.message("contact.write")) { BrowserUtil.browse("mailto:$address") }
        val component = browser?.component ?: return
        // Die Adresse bleibt als Knopf hervorgehoben, solange das Menü offen ist.
        fun mark(on: Boolean) = browser.cefBrowser.executeJavaScript(
            "document.querySelectorAll('a.contact[data-i=\"$index\"]').forEach(a => a.classList.toggle('active', $on))", "", 0)
        mark(true)
        menu.addPopupMenuListener(object : PopupMenuListener {
            override fun popupMenuWillBecomeVisible(e: PopupMenuEvent) = Unit
            override fun popupMenuWillBecomeInvisible(e: PopupMenuEvent) = mark(false)
            override fun popupMenuCanceled(e: PopupMenuEvent) = Unit
        })
        val pointer = MouseInfo.getPointerInfo()?.location ?: return
        SwingUtilities.convertPointFromScreen(pointer, component)
        menu.show(component, pointer.x, pointer.y)
    }

    /** Rechtsklick: alle Wege, auch die, die ein Klick bewusst nicht nimmt (Ausführen, Entpacken). */
    private fun attachmentMenu(attachment: MailAttachment): JPopupMenu {
        val menu = JBPopupMenu()
        // Swing-Menüs laufen ohne Schreib-Lock der IDE; refreshAndFindFile (Öffnen, Speichern) braucht ihn seit 2026.x.
        // Mit Sondertaste geht es per Klick direkt; die Taste steht rechts im Eintrag wie ein Tastenkürzel.
        fun item(key: String, click: ClickModifier? = null, action: () -> Unit) {
            menu.add(HintMenuItem(MailViewBundle.message(key), click?.hint).apply { addActionListener { ApplicationManager.getApplication().invokeLater(action) } })
        }
        item("attachments.menu.open", ClickModifier.OPEN) { open(attachment) }
        item("attachments.menu.reveal", ClickModifier.REVEAL) { reveal(attachment) }
        val extension = File(attachment.name).extension.lowercase()
        if (extension == "zip") item("attachments.menu.unzip") { unzip(attachment) }
        item(if (isRisky(attachment.name)) "attachments.menu.run" else "attachments.menu.system", ClickModifier.SYSTEM) { openWithSystem(attachment) }
        menu.addSeparator()
        item("attachments.save") { save(attachment) }
        item("attachments.saveToProject") { saveToProject(attachment) }
        return menu
    }

    private fun reveal(attachment: MailAttachment) = RevealFileAction.openFile(materialize(attachment))

    /** Mit dem Systemprogramm öffnen; Ausführbares und Archive nur nach Warnung. */
    private fun openWithSystem(attachment: MailAttachment) =
        if (isRisky(attachment.name)) run(attachment) else BrowserUtil.open(materialize(attachment).path)

    /** Schreibt den Anhang in einen eigenen Temp-Ordner, je Anhang nur einmal (solange die Datei noch da ist). */
    private fun materialize(attachment: MailAttachment): File {
        materialized[attachment]?.takeIf { it.isFile }?.let { return it }
        val dir = FileUtil.createTempDirectory("mail-view", null, true)
        return File(dir, MailExport.safeName(attachment.name)).apply { writeBytes(attachment.data) }.also { materialized[attachment] = it }
    }

    /** Bild Nummer [index] aus dem Mailtext; null, wenn die Mail inzwischen eine andere ist oder es sich nicht lesen lässt. */
    private fun embeddedImage(index: Int): MailAttachment? {
        val parsed = mail ?: return null
        return images[index] ?: MailImages.image(parsed, index)?.also { images[index] = it }
    }

    /** Eingebettetes Bild im Editor-Reiter (Bildbetrachter der IDE), wie ein Anhang per „Öffnen“. */
    private fun openImage(index: Int) {
        embeddedImage(index)?.let(::open)
    }

    private fun isRisky(name: String): Boolean {
        val fileType = FileTypeManager.getInstance().getFileTypeByFileName(name)
        return File(name).extension.lowercase() in REVEAL_EXTENSIONS || fileType is ArchiveFileType || fileType is NativeFileType
    }

    private fun open(attachment: MailAttachment) {
        val target = materialize(attachment)
        // Archive und Ausführbares nur im Finder/Explorer zeigen, was die IDE kennt (Mails, Bilder, Text, PDF mit
        // Plugin) im Editor, den Rest mit dem Standardprogramm.
        if (isRisky(target.name)) return RevealFileAction.openFile(target)
        val fileType = FileTypeManager.getInstance().getFileTypeByFileName(target.name)
        if (fileType == UnknownFileType.INSTANCE) return openUnknown(target)
        findInBackground(target) { virtualFile ->
            if (virtualFile != null) OpenFileDescriptor(project, virtualFile).navigate(true) else openUnknown(target)
        }
    }

    private fun openUnknown(target: File) =
        if (MailViewSettings.revealUnknown) RevealFileAction.openFile(target) else BrowserUtil.open(target.path)

    /**
     * Neu geschriebene Datei der IDE bekannt machen (synchrones Refresh) und danach im UI-Thread weitermachen. Das
     * Refresh nicht im UI-Thread: Die IDE meldet es dort als langsame Operation, die die Oberfläche einfrieren kann.
     */
    private fun findInBackground(target: File, then: (VirtualFile?) -> Unit) {
        val application = ApplicationManager.getApplication()
        application.executeOnPooledThread {
            val virtualFile = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(target)
            application.invokeLater({ then(virtualFile) }, project.disposed)
        }
    }

    private fun run(attachment: MailAttachment) {
        val answer = Messages.showYesNoDialog(project, MailViewBundle.message("attachments.run.warning", attachment.name),
            MailViewBundle.message("attachments.menu.run"), Messages.getWarningIcon())
        if (answer == Messages.YES) BrowserUtil.open(materialize(attachment).path)
    }

    /** Entpackt in einen neuen Ordner neben der Mail (oder einen gewählten) und zeigt ihn im Finder/Explorer. */
    private fun unzip(attachment: MailAttachment) {
        val descriptor = FileChooserDescriptorFactory.createSingleFolderDescriptor().withTitle(MailViewBundle.message("attachments.unzip.title"))
        val parent = FileChooser.chooseFile(descriptor, project, file.parent)?.toNioPath()?.toFile() ?: return
        val base = MailExport.safeName(File(attachment.name).nameWithoutExtension)
        val target = generateSequence(0) { it + 1 }.map { File(parent, if (it == 0) base else "$base ($it)") }.first { !it.exists() }
        try {
            ZipInputStream(ByteArrayInputStream(attachment.data)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val out = File(target, entry.name).canonicalFile
                    // Zip-Slip: Einträge wie ../../x dürfen nicht aus dem Zielordner heraus.
                    if (!out.path.startsWith(target.canonicalPath + File.separator)) continue
                    if (entry.isDirectory) out.mkdirs()
                    else { out.parentFile.mkdirs(); out.outputStream().use { zip.copyTo(it) } }
                }
            }
        } catch (e: IOException) {
            Messages.showErrorDialog(project, e.message ?: e.toString(), MailViewBundle.message("attachments.unzip.title"))
            return
        }
        LocalFileSystem.getInstance().refreshAndFindFileByIoFile(parent)?.refresh(true, true)
        RevealFileAction.openDirectory(target)
    }

    private fun save(attachment: MailAttachment, title: String = MailViewBundle.message("attachments.save.title")) {
        val descriptor = FileSaverDescriptor(title, "")
        val wrapper = FileChooserFactory.getInstance().createSaveFileDialog(descriptor, project)
            .save(file.parent ?: project.guessProjectDir(), MailExport.safeName(attachment.name)) ?: return
        wrapper.file.writeBytes(attachment.data)
        wrapper.virtualFile?.refresh(true, false)
    }

    /**
     * Ordner im Projekt wählen (Vorschlag: der zuletzt gewählte), Anhang dort ablegen, ohne zu überschreiben, und im
     * Projektbaum zeigen.
     */
    private fun saveToProject(attachment: MailAttachment, title: String = MailViewBundle.message("attachments.saveToProject.title")) {
        val base = project.guessProjectDir() ?: return save(attachment)
        val properties = PropertiesComponent.getInstance(project)
        val last = properties.getValue(LAST_PROJECT_DIR)?.let { LocalFileSystem.getInstance().findFileByPath(it) }
        val descriptor = FileChooserDescriptorFactory.createSingleFolderDescriptor()
            .withTitle(title).withRoots(base)
        val dir = FileChooser.chooseFile(descriptor, project, last ?: base) ?: return
        properties.setValue(LAST_PROJECT_DIR, dir.path)
        val target = MailExport.unique(dir.toNioPath().toFile(), attachment.name).apply { writeBytes(attachment.data) }
        findInBackground(target) { saved -> if (saved != null) ProjectView.getInstance(project).select(null, saved, true) }
    }

    private class FileListTransferable(private val files: List<File>) : Transferable {
        override fun getTransferDataFlavors() = arrayOf(DataFlavor.javaFileListFlavor)
        override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.javaFileListFlavor
        override fun getTransferData(flavor: DataFlavor): Any =
            if (flavor == DataFlavor.javaFileListFlavor) files else throw UnsupportedFlavorException(flavor)
    }

    /**
     * Die Seite meldet ihre Höhe; der Browser wird so hoch und die Scrollpane scrollt. Ist die Seite zu hoch für
     * einen Offscreen-Puffer, bleibt der Browser so hoch wie der Sichtbereich und scrollt selbst.
     */
    private fun installHeightTracking(browser: JBCefBrowser) {
        browser.jbCefClient.addDisplayHandler(object : CefDisplayHandlerAdapter() {
            override fun onStatusMessage(b: CefBrowser?, value: String?) {
                ApplicationManager.getApplication().invokeLater { showLinkStatus(value) }
            }

            override fun onConsoleMessage(b: CefBrowser?, level: CefSettings.LogSeverity?, message: String?, source: String?, line: Int): Boolean {
                if (message != null && message.startsWith(MailHtmlRenderer.ACTION_PREFIX)) {
                    val (action, selection) = message.removePrefix(MailHtmlRenderer.ACTION_PREFIX).split(':', limit = 2) + ""
                    val text = runCatching { URLDecoder.decode(selection, Charsets.UTF_8) }.getOrDefault("")
                    ApplicationManager.getApplication().invokeLater { mail?.let { Compose.open(project, it, action, text.trim()) } }
                    return true
                }
                if (message != null && message.startsWith(MailHtmlRenderer.IMAGE_PREFIX)) {
                    // „Nr:open“ (Doppelklick) oder „Nr:menu:Link:Auswahl“ (Rechtsklick), Link und Auswahl URI-kodiert.
                    imageMessageForTest = message
                    val parts = message.removePrefix(MailHtmlRenderer.IMAGE_PREFIX).split(':')
                    val index = parts[0].toIntOrNull() ?: return true
                    fun decoded(i: Int) = parts.getOrNull(i)?.let { runCatching { URLDecoder.decode(it, Charsets.UTF_8) }.getOrNull() }.orEmpty()
                    val link = decoded(2).takeIf { it.isNotEmpty() && !it.startsWith(MailHtmlRenderer.CONTACT_LINK) }
                    val selection = decoded(3)
                    ApplicationManager.getApplication().invokeLater {
                        if (parts.getOrNull(1) == "menu") showImageMenu(index, link, selection) else openImage(index)
                    }
                    return true
                }
                if (message != null && message.startsWith(TEST_PREFIX)) {
                    testMessage = message.removePrefix(TEST_PREFIX)
                    return true
                }
                if (message != null && message.startsWith(MailHtmlRenderer.FIND_PREFIX)) {
                    val parts = message.removePrefix(MailHtmlRenderer.FIND_PREFIX).split('/')
                    ApplicationManager.getApplication().invokeLater { showFindResult(parts) }
                    return true
                }
                val values = message?.removePrefix(HEIGHT_PREFIX)?.takeIf { it != message }?.split(',')?.map { it.toDoubleOrNull() ?: 0.0 } ?: return false
                ApplicationManager.getApplication().invokeLater {
                    if (ZOOM_DEBUG) LOG.info("zoomtest height ${values} before ${debugState()}")
                    contentTop = values.getOrElse(1) { 0.0 }.toInt()
                    updatePageHeight(values[0].toInt())
                    togglesHost.revalidate()
                    // Dritter Wert: Seiten-Y für oben im Sichtbereich nach einem Zoom, sonst -1.
                    values.getOrNull(2)?.takeIf { it >= 0 && !loading }?.let { applyZoomAnchor(it.toInt()) }
                }
                return true
            }
        }, browser.cefBrowser)
    }

    /**
     * Unsichtbare Fläche über dem Browser für das Mausrad: Das Offscreen-Bauteil würde es sonst selbst verarbeiten.
     * Solange Swing scrollt, geht es an die Scrollpane, sonst (lange Mails, Zoomen mit Cmd/Ctrl) an den Browser.
     * Swing schickt einem Bauteil mit Mausrad-Listener auch alle anderen Maus-Ereignisse; die werden deshalb an den
     * Browser weitergereicht, sonst kämen Klicks, Hover und Textauswahl dort nie an.
     */
    private fun wheelCatcher(browser: JBCefBrowser): JComponent = object : JComponent() {
        // Das Bauteil, das die Eingaben wirklich verarbeitet: browser.component ist nur ein Rahmen darum (gemessen per
        // DevTools - dorthin weitergereichte Ereignisse kamen nie an).
        private val input: java.awt.Component get() = browser.cefBrowser.uiComponent ?: browser.component

        init {
            addMouseWheelListener { e ->
                // Cmd/Strg + Mausrad zoomt die Mail (wie im Browser), nach oben vergrößert.
                if (e.isControlDown || e.isMetaDown) {
                    wheelZoom -= e.preciseWheelRotation
                    if (Math.abs(wheelZoom) >= 1.0) {
                        stepZoom(if (wheelZoom > 0) 1 else -1)
                        wheelZoom = 0.0
                    }
                    e.consume()
                    return@addMouseWheelListener
                }
                val swing = pageHeight in 1..MAX_SWING_HEIGHT && !e.isControlDown && !e.isMetaDown
                val target = if (swing) scrollPane else input
                target.dispatchEvent(SwingUtilities.convertMouseEvent(this, e, target))
            }
            val forward = object : MouseAdapter() {
                private fun pass(e: MouseEvent) = input.let { it.dispatchEvent(SwingUtilities.convertMouseEvent(e.component, e, it)) }
                override fun mousePressed(e: MouseEvent) = pass(e)
                override fun mouseReleased(e: MouseEvent) = pass(e)
                override fun mouseClicked(e: MouseEvent) = pass(e)
                override fun mouseEntered(e: MouseEvent) = pass(e)
                override fun mouseExited(e: MouseEvent) = pass(e)
                override fun mouseMoved(e: MouseEvent) = pass(e)
                override fun mouseDragged(e: MouseEvent) = pass(e)
            }
            addMouseListener(forward)
            addMouseMotionListener(forward)
        }

        // Mauszeiger des Browsers zeigen (Text, Link), nicht den eigenen.
        override fun getCursor(): Cursor = browser.component.cursor
    }

    private fun updatePageHeight(height: Int) {
        // Erst zeigen, wenn die Höhe kurz stabil ist und Chromium in der neuen Größe gezeichnet hat.
        if (loading) revealTimer.restart()
        if (height == pageHeight) return
        pageHeight = height
        val selfScroll = height > MAX_SWING_HEIGHT
        // Zurück zum Scrollen in Swing (nach Verkleinern): Die Seite selbst wieder nach oben, sonst bliebe sie versetzt.
        browser?.cefBrowser?.executeJavaScript(
            "document.documentElement.style.overflow = document.body.style.overflow = '${if (selfScroll) "auto" else "hidden"}'" +
                if (selfScroll) "" else "; scrollTo(0, 0)", "", 0)
        browserHost.revalidate()
    }

    /**
     * „Als .eml speichern“: Outlook-Dateien (.msg/.oft/winmail.dat) werden umgewandelt, Mails aus der mbox-Vorschau
     * unverändert gespeichert. Bei .eml selbst nicht nötig.
     */
    private inner class SaveEmlAction : DumbAwareAction(MailViewBundle.message("export.eml.save"), null, AllIcons.Actions.MenuSaveall) {
        private val converts = file.extension?.lowercase() in MSG_EXTENSIONS || isTnefFile(file)
        // Aus der Zwischenablage: gibt es noch nicht als Datei.
        private val unsaved = file is LightVirtualFile

        override fun actionPerformed(e: AnActionEvent) {
            val parsed = mail ?: return
            when {
                controls != null -> MailExport.saveEml(project, null, parsed.subject, controls.currentMail() ?: return)
                unsaved -> MailExport.saveEml(project, project.guessProjectDir(), parsed.subject, file.contentsToByteArray())
                // Outlook-Datei: Name der Datei übernehmen (winmail.dat sagt nichts, dort den Betreff).
                converts -> MailExport.saveEml(project, file.parent,
                    if (isTnefFile(file)) parsed.subject else file.nameWithoutExtension, EmlWriter.write(parsed))
                // .eml/.emlx/.mht: unveränderte Kopie unter eigenem Namen.
                else -> MailExport.saveCopy(project, file)
            }
        }
        override fun update(e: AnActionEvent) {
            e.presentation.text = MailViewBundle.message(if (controls == null && !converts && !unsaved) "export.copy" else "export.eml.save")
            e.presentation.isEnabled = mail != null
            e.presentation.putClientProperty(ActionUtil.SHOW_TEXT_IN_TOOLBAR, true)
        }
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
    }

    /**
     * Mail im Standard-Mailprogramm öffnen (dort z. B. mit echtem Zitat antworten): .eml/.emlx direkt, Outlook-Dateien
     * und Mails aus der mbox als .eml in einem Temp-Ordner.
     */
    private inner class OpenInMailAppAction : DumbAwareAction(MailViewBundle.message("action.openMailApp"), null, AllIcons.Actions.MoveToWindow) {
        override fun actionPerformed(e: AnActionEvent) {
            val parsed = mail ?: return
            val path = when {
                controls != null -> temp(parsed.subject, controls.currentMail() ?: return)
                file.extension?.lowercase() in setOf("eml", "emlx") && file.isInLocalFileSystem -> file.path
                else -> temp(if (file.extension?.lowercase() in MSG_EXTENSIONS) file.nameWithoutExtension else parsed.subject, EmlWriter.write(parsed))
            }
            BrowserUtil.open(path)
        }
        private fun temp(name: String?, data: ByteArray): String =
            File(FileUtil.createTempDirectory("mail-view", null, true), MailExport.emlName(name)).apply { writeBytes(data) }.path
        override fun update(e: AnActionEvent) {
            // .mht ist eine Webseite, kein Fall fürs Mailprogramm.
            e.presentation.isVisible = file.extension?.lowercase() !in setOf("mht", "mhtml")
            e.presentation.isEnabled = mail != null
            e.presentation.putClientProperty(ActionUtil.SHOW_TEXT_IN_TOOLBAR, true)
        }
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
    }

    private fun togglePlainText() {
        plainText = !plainText
        takeSnapshot()
        render(keepScroll = true)
    }

    /** Desktop → Tablet → Handy: Responsive Mails (Media Queries) zeigen so ihre schmale Fassung. */
    private fun toggleWidth() {
        width = width.next()
        MailViewSettings.width = width
        takeSnapshot()
        render(keepScroll = true)
    }

    /** Mail hell oder dunkel zeigen; Vorgabe ist das IDE-Theme, eine Wahl gilt danach für alle Mails. */
    private fun toggleDark() {
        dark = !dark
        MailViewSettings.dark = dark
        // Überblenden und an derselben Stelle bleiben: Es ändert sich nur die Farbe.
        takeSnapshot()
        render(keepScroll = true)
    }

    /** Mail vergrößern bzw. verkleinern (Cmd/Strg + Plus/Minus, Cmd/Strg + Mausrad). */
    private inner class ZoomAction(private val direction: Int) : DumbAwareAction(
        MailViewBundle.message(if (direction > 0) "preview.zoomIn" else "preview.zoomOut"), null,
        if (direction > 0) AllIcons.General.ZoomIn else AllIcons.General.ZoomOut,
    ) {
        override fun actionPerformed(e: AnActionEvent) = stepZoom(direction)
        override fun update(e: AnActionEvent) {
            e.presentation.isEnabled = mail != null && if (direction > 0) zoom < ZOOM_STEPS.last() else zoom > ZOOM_STEPS.first()
        }
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
    }

    /** Nur für die Tastenkürzel: immer aktiv, damit die Taste nicht an die IDE weitergeht. */
    private inner class ZoomShortcut(private val run: () -> Unit) : DumbAwareAction() {
        override fun actionPerformed(e: AnActionEvent) = run()
        override fun update(e: AnActionEvent) { e.presentation.isEnabled = mail != null }
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
    }

    /** Zeigt den Zoom („125 %“); Klick setzt ihn auf 100 % zurück (auch Cmd/Strg+0). */
    private inner class ZoomResetAction : DumbAwareAction(MailViewBundle.message("preview.zoomReset")) {
        override fun actionPerformed(e: AnActionEvent) = setZoom(100)
        override fun update(e: AnActionEvent) {
            e.presentation.text = "$zoom %"
            e.presentation.description = MailViewBundle.message("preview.zoomReset")
            e.presentation.isEnabled = mail != null && zoom != 100
            e.presentation.putClientProperty(ActionUtil.SHOW_TEXT_IN_TOOLBAR, true)
        }
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
    }

    /** Vorige/nächste Mail der mbox-Liste, in deren aktueller Reihenfolge. */
    private class NavigateAction(private val controls: MailListControls, private val delta: Int) : DumbAwareAction(
        MailViewBundle.message(if (delta < 0) "mbox.previous" else "mbox.next"), null,
        if (delta < 0) AllIcons.General.ArrowUp else AllIcons.General.ArrowDown,
    ) {
        override fun actionPerformed(e: AnActionEvent) = controls.move(delta)
        override fun update(e: AnActionEvent) {
            e.presentation.isEnabled = controls.canMove(delta)
        }
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
    }

    private class OpenInTabAction(private val controls: MailListControls) :
        DumbAwareAction(MailViewBundle.message("mbox.openTab"), null, AllIcons.Actions.MoveToWindow) {
        override fun actionPerformed(e: AnActionEvent) = controls.openInTab()
        override fun update(e: AnActionEvent) {
            e.presentation.putClientProperty(ActionUtil.SHOW_TEXT_IN_TOOLBAR, true)
        }
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
    }

    /** „3 / 303“ zwischen den Pfeilen; nur Anzeige. */
    private class PositionAction(private val controls: MailListControls) : DumbAwareAction() {
        override fun actionPerformed(e: AnActionEvent) = Unit
        override fun update(e: AnActionEvent) {
            e.presentation.text = controls.position()
            e.presentation.isEnabled = false
            e.presentation.putClientProperty(ActionUtil.SHOW_TEXT_IN_TOOLBAR, true)
        }
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
    }

    /** Statt des Chromium-Menüs (Zurück, Neu laden, …): Kopieren der Auswahl und die Einstellungen. */
    private fun installContextMenu(browser: JBCefBrowser) {
        browser.jbCefClient.addContextMenuHandler(object : CefContextMenuHandlerAdapter() {
            override fun onBeforeContextMenu(b: CefBrowser?, frame: CefFrame?, params: CefContextMenuParams, model: CefMenuModel) {
                model.clear()
                val selection = params.selectionText.orEmpty()
                val link = params.linkUrl.orEmpty().takeIf { it.isNotEmpty() && !it.startsWith(MailHtmlRenderer.CONTACT_LINK) }
                val x = params.xCoord
                val y = params.yCoord
                ApplicationManager.getApplication().invokeLater { showPageMenu(browser, selection, link, x, y) }
            }
        }, browser.cefBrowser)
    }

    private fun showPageMenu(browser: JBCefBrowser, selection: String, link: String?, x: Int, y: Int) {
        val component = browser.component
        if (component.isShowing) pageMenu(selection, link, null).show(component, x, y)
    }

    /** Rechtsklick auf ein Bild aus der Mail (meldet die Seite selbst, mit Link und Auswahl): Bild-Einträge vor dem Rest. */
    private fun showImageMenu(index: Int, link: String?, selection: String) {
        val component = browser?.component ?: return
        if (!component.isShowing) return
        val pointer = MouseInfo.getPointerInfo()?.location ?: return
        SwingUtilities.convertPointFromScreen(pointer, component)
        pageMenu(selection, link, embeddedImage(index)?.let { index to it }).show(component, pointer.x, pointer.y)
    }

    private fun pageMenu(selection: String, link: String?, image: Pair<Int, MailAttachment>?): JPopupMenu {
        val menu = JBPopupMenu()
        if (image != null) {
            val (index, attachment) = image
            // Wie im Anhang-Menü: Öffnen und Speichern brauchen den Schreib-Lock, den das Swing-Menü nicht hat.
            fun item(text: String, icon: Icon?, hint: String? = null, action: () -> Unit) =
                menu.add(HintMenuItem(text, hint).apply {
                    this.icon = icon
                    addActionListener { ApplicationManager.getApplication().invokeLater(action) }
                })
            // Doppelklick öffnet nur Bilder ohne Link; bei verlinkten öffnet der erste Klick schon den Link.
            item(MailViewBundle.message("image.open"), AllIcons.FileTypes.Image, MailViewBundle.message("image.open.hint").takeIf { link == null }) { openImage(index) }
            item(MailViewBundle.message("image.save"), AllIcons.Actions.MenuSaveall) { save(attachment, MailViewBundle.message("image.save.title")) }
            item(MailViewBundle.message("image.saveToProject"), AllIcons.Nodes.Folder) { saveToProject(attachment, MailViewBundle.message("image.saveToProject.title")) }
            menu.addSeparator()
        }
        if (link != null) {
            menu.add(JBMenuItem(MailViewBundle.message("action.openLink"), AllIcons.General.Web).apply {
                isEnabled = isExternal(link)
                addActionListener { BrowserUtil.browse(link) }
            })
            menu.add(JBMenuItem(MailViewBundle.message("action.copyLink"), AllIcons.Actions.Copy).apply {
                addActionListener { CopyPasteManager.getInstance().setContents(StringSelection(link.removePrefix("mailto:"))) }
            })
            menu.addSeparator()
        }
        if (selection.isNotBlank()) {
            menu.add(JBMenuItem(MailViewBundle.message("action.copy"), AllIcons.Actions.Copy).apply {
                addActionListener { CopyPasteManager.getInstance().setContents(StringSelection(selection)) }
            })
            menu.addSeparator()
        }
        menu.add(JBMenuItem(MailViewBundle.message("action.settings"), AllIcons.General.Settings).apply {
            addActionListener { ShowSettingsUtil.getInstance().showSettingsDialog(project, MailViewConfigurable::class.java) }
        })
        return menu
    }

    /** Links aus der Mail im System-Browser öffnen, nie in der Vorschau selbst. */
    private fun installLinkHandling(browser: JBCefBrowser) {
        browser.jbCefClient.addRequestHandler(object : CefRequestHandlerAdapter() {
            override fun onBeforeBrowse(b: CefBrowser?, frame: CefFrame?, request: CefRequest, userGesture: Boolean, isRedirect: Boolean): Boolean {
                val url = request.url ?: return false
                if (url.startsWith(MailHtmlRenderer.CONTACT_LINK)) {
                    val index = url.removePrefix(MailHtmlRenderer.CONTACT_LINK).toIntOrNull()
                    ApplicationManager.getApplication().invokeLater { index?.let(::showContactMenu) }
                    return true
                }
                if (isExternal(url)) {
                    BrowserUtil.browse(url)
                    return true
                }
                return false
            }
        }, browser.cefBrowser)
        browser.jbCefClient.addLifeSpanHandler(object : CefLifeSpanHandlerAdapter() {
            override fun onBeforePopup(b: CefBrowser?, frame: CefFrame?, targetUrl: String?, targetFrameName: String?): Boolean {
                if (targetUrl != null && isExternal(targetUrl)) BrowserUtil.browse(targetUrl)
                return true
            }
        }, browser.cefBrowser)
    }

    /** Linkziel unten links zeigen bzw. ausblenden (leer: Maus hat den Link verlassen). */
    private fun showLinkStatus(value: String?) {
        val text = value?.takeIf { it.isNotBlank() && !it.startsWith(MailHtmlRenderer.CONTACT_LINK) && !it.startsWith("data:") && !it.startsWith("about:") }
        linkStatus.text = text?.let { StringUtil.trimMiddle(it, 200) }
        linkStatus.isVisible = text != null
        togglesHost.doLayout()
        togglesHost.repaint()
    }

    private fun isExternal(url: String) = url.startsWith("http:") || url.startsWith("https:") || url.startsWith("mailto:")

    override fun getComponent(): JComponent = root
    override fun getPreferredFocusedComponent(): JComponent? = browser?.component ?: fallback
    override fun getName(): String = MailViewBundle.message("editor.mail")
    override fun setState(state: FileEditorState) = Unit
    override fun isModified(): Boolean = false
    override fun isValid(): Boolean = file.isValid
    override fun getFile(): VirtualFile = file
    override fun addPropertyChangeListener(listener: PropertyChangeListener) = Unit
    override fun removePropertyChangeListener(listener: PropertyChangeListener) = Unit
    override fun dispose() {
        zoomFreezeTimeout.stop()
        markPoll.stop()
        revealTimer.stop()
        fadeTimer.stop()
    }

    private companion object {
        /** Höher wird der Offscreen-Puffer zu groß (Retina: Breite × Höhe × 16 Byte). */
        const val MAX_SWING_HEIGHT = 8000
        /** So lange liegt das Bild der Mail nach dem Auf-/Zuklappen der Anhänge, bis der Browser neu gezeichnet hat. */
        const val SNAPSHOT_HOLD = 250
        /** Zuletzt gewählter Ordner für „In Projekt speichern“, pro Projekt. */
        const val LAST_PROJECT_DIR = "mailview.attachments.projectDir"
        /** Archive und alles, was beim Öffnen ausgeführt oder installiert würde. */
        val REVEAL_EXTENSIONS = setOf(
            "zip", "7z", "rar", "tar", "gz", "tgz", "bz2", "xz", "jar", "war", "dmg", "iso",
            "exe", "msi", "com", "scr", "bat", "cmd", "ps1", "vbs", "wsf", "hta", "lnk", "url", "reg",
            "app", "pkg", "command", "sh", "apk",
        )
        val DARK_BACKGROUND = Color(0x1a1a1a)
        const val HEIGHT_PREFIX = "mail-view:height="
        private const val HEIGHT_CALLBACK = "console.log('$HEIGHT_PREFIX' + h + ',' + top + ',' + anchor)"
        const val TEST_PREFIX = "mail-view:test="
        val ZOOM_STEPS = MailViewSettings.ZOOM_STEPS
        /** So viele Abfragen (je 16 ms) muss das Bild nach dem Zoomen gleich bleiben; kürzer kamen noch verspätete Bilder. */
        const val STABLE_POLLS = 5
        val ZOOM_DEBUG = System.getProperty("mailview.zoomtest") != null
        val LOG = com.intellij.openapi.diagnostic.logger<MailPreviewEditor>()
    }
}
