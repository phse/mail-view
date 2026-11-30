package app.heckit.ide.mailview

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorPolicy
import com.intellij.openapi.fileEditor.FileEditorProvider
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.fileTypes.FileTypeRegistry
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.io.ByteSequence
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.LightVirtualFile
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Ordner als Postfach: .eml/.emlx/.msg-Dateien, Maildir (cur/new) und mbox-Dateien (auch Thunderbird-Ordner ohne Endung,
 * samt Unterordnern `.sbd`) in einer Liste wie bei mbox, mit Volltextsuche. Gelesen wird nur, nichts wird verändert.
 */
object MailFolder {
    val SOURCE = Key.create<VirtualFile>("mailview.folder.source")

    private const val MAX_DEPTH = 8
    private const val MAX_FILES = 20_000
    private const val MAX_HEADER_BYTES = 64 * 1024
    private val SKIP_DIRS = setOf(".git", ".idea", "node_modules", "vendor", "tmp", ".svn", ".hg")
    private val FILE_EXTENSIONS = setOf("eml", "emlx", "msg")

    /** Alle Mails unter [dir]; mbox-Dateien liefern je Mail einen Eintrag. */
    fun scan(dir: File, isCancelled: () -> Boolean = { false }): List<MboxEntry> {
        val entries = ArrayList<MboxEntry>()
        var files = 0
        fun walk(folder: File, depth: Int) {
            val children = folder.listFiles()?.sortedBy { it.name } ?: return
            for (child in children) {
                if (isCancelled() || files >= MAX_FILES) return
                val name = child.name
                // Versteckte Ordner nur, wenn es Maildir++-Unterordner sind (.Sent, .Drafts mit cur/new).
                if (name.startsWith(".") && child.isDirectory && !isMaildirFolder(child)) continue
                if (child.isDirectory) {
                    // tmp eines Maildirs enthält halb zugestellte Mails, andere tmp-Ordner Build-Reste.
                    if (name in SKIP_DIRS || depth >= MAX_DEPTH) continue
                    walk(child, depth + 1)
                    continue
                }
                if (!child.isFile || name.startsWith(".")) continue
                val kind = kind(child) ?: continue
                files++
                runCatching {
                    when (kind) {
                        Kind.MBOX -> MboxIndex.scan(child.toPath(), isCancelled).mapTo(entries) { it.withFile(child) }
                        Kind.MSG -> entries += msgEntry(child)
                        Kind.FILE -> entries += fileEntry(child)
                    }
                }
            }
        }
        walk(dir, 0)
        return entries
    }

    private enum class Kind { FILE, MSG, MBOX }

    private fun kind(file: File): Kind? {
        val extension = file.extension.lowercase()
        val parent = file.parentFile
        return when {
            extension == "msg" -> Kind.MSG
            extension in FILE_EXTENSIONS -> Kind.FILE
            extension == "mbox" || extension == "mbx" -> Kind.MBOX
            // Maildir: Dateinamen wie „1700000000.M1P2.host,S=1234:2,S“ in cur/ und new/.
            parent != null && parent.name in setOf("cur", "new") && isMaildirFolder(parent.parentFile) -> Kind.FILE
            extension.isEmpty() -> if (startsLikeMbox(file)) Kind.MBOX else null
            else -> null
        }
    }

    private fun isMaildirFolder(dir: File?): Boolean = dir != null && File(dir, "cur").isDirectory && File(dir, "new").isDirectory

    private fun startsLikeMbox(file: File): Boolean = runCatching {
        file.inputStream().use { input -> looksLikeMbox(input.readNBytes(4096)) }
    }.getOrDefault(false)

    /** „From “ am Anfang, darunter Kopfzeilen einer Mail (wie Thunderbird-Ordner „Inbox“, „Sent“ ohne Endung). */
    fun looksLikeMbox(head: ByteArray): Boolean {
        if (head.size < 6 || String(head, 0, 5, Charsets.ISO_8859_1) != "From ") return false
        val text = String(head, Charsets.ISO_8859_1)
        return Regex("""(?im)^(Date|Subject|Message-ID|Return-Path|Received|X-Mozilla-Status|Delivered-To):""").findAll(text).count() >= 2
    }

    private fun fileEntry(file: File): MboxEntry {
        val header = ByteArrayOutputStream()
        var attachments = 0
        BufferedInputStream(file.inputStream(), 1 shl 16).use { input ->
            val line = ByteArrayOutputStream()
            var inHeader = true
            var first = true
            while (true) {
                line.reset()
                var b = input.read()
                if (b < 0) break
                while (b >= 0) { line.write(b); if (b == '\n'.code) break; b = input.read() }
                val bytes = line.toByteArray()
                // .emlx: erste Zeile ist die Länge in Bytes.
                if (first && file.extension.equals("emlx", true) && bytes.all { it in '0'.code.toByte()..'9'.code.toByte() || it == '\n'.code.toByte() || it == '\r'.code.toByte() || it == ' '.code.toByte() }) { first = false; continue }
                first = false
                if (inHeader) {
                    if (bytes.all { it == '\n'.code.toByte() || it == '\r'.code.toByte() }) inHeader = false
                    else if (header.size() < MAX_HEADER_BYTES) header.write(bytes)
                } else if (MboxIndex.isAttachmentLine(bytes)) attachments++
            }
        }
        return MboxIndex.entry(0, file.length(), header.toByteArray(), attachments).withFile(file)
    }

    private fun msgEntry(file: File): MboxEntry {
        val mail = MailParser.parse(file.readBytes())
        val from = mail.from.firstOrNull()?.let { it.name?.takeIf(String::isNotBlank) ?: it.address }
        val to = mail.to.joinToString(", ") { it.name?.takeIf(String::isNotBlank) ?: it.address.orEmpty() }.takeIf { it.isNotEmpty() }
        return MboxEntry(0, file.length(), mail.subject?.trim(), from, mail.date, mail.attachments.size, to, file = file)
    }

    /** Rohdaten einer Mail: ganze Datei oder der Ausschnitt aus einer mbox. */
    fun read(entry: MboxEntry): ByteArray {
        val file = entry.file ?: error("no file")
        return if (entry.start == 0L && entry.end == file.length() && kind(file) != Kind.MBOX) file.readBytes()
        else MboxIndex.read(file.toPath(), entry)
    }

    /**
     * Hat der Ordner Mails (oder ist ein Maildir bzw. Thunderbird-Ordner), direkt oder in Unterordnern bis zur Tiefe 2?
     * Für den Menüeintrag; ein Sammelordner wie „postfach-ordner/{eml,Mail,Maildir}“ zählt also auch.
     */
    fun looksLikeMailFolder(dir: VirtualFile, depth: Int = 2): Boolean {
        if (!dir.isDirectory || !dir.isInLocalFileSystem) return false
        val children = dir.children ?: return false
        if (children.any { it.isDirectory && it.name == "cur" } && children.any { it.isDirectory && it.name == "new" }) return true
        // Thunderbird: zu jedem Ordner eine .msf-Datei, Unterordner in „<Name>.sbd“.
        if (children.any { child ->
                if (child.isDirectory) child.name.endsWith(".sbd")
                else child.extension?.lowercase() in FILE_EXTENSIONS || isMbox(child) || child.name.endsWith(".msf")
            }) return true
        return depth > 0 && children.any { it.isDirectory && !it.name.startsWith(".") && it.name !in SKIP_DIRS && looksLikeMailFolder(it, depth - 1) }
    }

    /** Liste der Mails in [dir] als eigener Tab (ein vorhandener wird nach vorn geholt). */
    fun open(project: Project, dir: VirtualFile) {
        val file = project.service<FileEditorManager>().openFiles.firstOrNull { it.getUserData(SOURCE) == dir }
            ?: LightVirtualFile(MailViewBundle.message("folder.tab", dir.name), MboxFileType, "").apply {
                putUserData(SOURCE, dir)
                isWritable = false
            }
        OpenFileDescriptor(project, file).navigate(true)
    }
}

/** Kopie mit Datei, aus der die Mail stammt (Ordner als Postfach). */
fun MboxEntry.withFile(file: File) = MboxEntry(start, end, subject, from, date, attachments, to, decodedQp, file)

/** Tab mit der Liste der Mails eines Ordners (wie bei mbox, ohne Textreiter). */
class MailFolderEditorProvider : FileEditorProvider, DumbAware {
    override fun accept(project: Project, file: VirtualFile) = file.getUserData(MailFolder.SOURCE) != null
    override fun createEditor(project: Project, file: VirtualFile): FileEditor = MboxEditor(project, file)
    override fun getEditorTypeId() = "mail-view-folder"
    override fun getPolicy() = FileEditorPolicy.HIDE_DEFAULT_EDITOR
}

/** Projektbaum, Rechtsklick auf einen Ordner: „Als Postfach öffnen“. */
class OpenMailFolderAction : DumbAwareAction() {
    override fun update(e: AnActionEvent) {
        val dir = e.getData(CommonDataKeys.VIRTUAL_FILE)
        e.presentation.isEnabledAndVisible = e.project != null && dir != null && MailFolder.looksLikeMailFolder(dir)
    }

    override fun actionPerformed(e: AnActionEvent) {
        MailFolder.open(e.project ?: return, e.getData(CommonDataKeys.VIRTUAL_FILE) ?: return)
    }

    override fun getActionUpdateThread() = ActionUpdateThread.BGT
}

/** Thunderbird-Ordner ohne Endung („Inbox“, „Sent“): am Inhalt als mbox erkennen. */
class MboxFileTypeDetector : FileTypeRegistry.FileTypeDetector {
    override fun detect(file: VirtualFile, firstBytes: ByteSequence, firstCharsIfText: CharSequence?): FileType? {
        if (file.extension != null && file.name.contains('.')) return null
        return if (MailFolder.looksLikeMbox(firstBytes.toBytes())) MboxFileType else null
    }

    override fun getDesiredContentPrefixLength(): Int = 4096
}
