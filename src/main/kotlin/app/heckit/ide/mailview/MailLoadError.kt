package app.heckit.ide.mailview

import com.intellij.openapi.util.io.FileTooBigException
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.VirtualFile
import jakarta.mail.MessagingException
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.FileSystemException
import java.nio.file.NoSuchFileException

/**
 * Lesbarer Grund, warum eine Mail-Datei nicht geladen werden konnte. Der Text der Ausnahme allein hilft oft nicht:
 * Bei zu großen Dateien ist er nur der Pfad (FileTooBigException der IDE).
 */
object MailLoadError {
    fun reason(error: Throwable, file: VirtualFile?): String {
        val size = file?.let { StringUtil.formatFileSize(it.length) } ?: "?"
        return when (error) {
            // Die Ladegrenze selbst (FileSizeLimit) ist in 2026.1 interne API.
            is FileTooBigException -> MailViewBundle.message("preview.error.tooBig", size)
            is OutOfMemoryError -> MailViewBundle.message("preview.error.memory")
            is NoSuchFileException, is FileNotFoundException -> MailViewBundle.message("preview.error.missing")
            is AccessDeniedException -> MailViewBundle.message("preview.error.denied")
            is FileSystemException -> MailViewBundle.message("preview.error.io", detail(error))
            // Übrige IOExceptions kommen aus dem Zerlegen (base64, TNEF, Outlook-.msg), nicht vom Dateisystem.
            is MessagingException, is IOException -> MailViewBundle.message("preview.error.format", detail(error))
            else -> MailViewBundle.message("preview.error.other", listOfNotNull(error.javaClass.simpleName, error.message).joinToString(": "))
        }
    }

    /** Einzeilig für Reiter ohne eigene Hinweisfläche (Header, Inhalt, Check) und Dialoge. */
    fun text(error: Throwable, file: VirtualFile?): String = MailViewBundle.message("preview.error", reason(error, file))

    private fun detail(error: Throwable) = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
}
