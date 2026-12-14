package app.heckit.ide.mailview

import jakarta.mail.MessagingException
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.FileSystemException
import java.nio.file.NoSuchFileException

/** Ladefehler zeigen einen Grund statt des rohen Ausnahmetexts (bei zu großen Dateien war das nur der Pfad). */
class MailLoadErrorTest {
    private fun reason(error: Throwable) = MailLoadError.reason(error, null)

    @Test
    fun namesTheReason() {
        assertEquals(MailViewBundle.message("preview.error.missing"), reason(NoSuchFileException("/tmp/a.eml")))
        assertEquals(MailViewBundle.message("preview.error.denied"), reason(AccessDeniedException("/tmp/a.eml")))
        assertEquals(MailViewBundle.message("preview.error.memory"), reason(OutOfMemoryError("Java heap space")))
        assertEquals(MailViewBundle.message("preview.error.format", "Missing start boundary"), reason(MessagingException("Missing start boundary")))
        assertEquals(MailViewBundle.message("preview.error.format", "Not a TNEF file"), reason(IOException("Not a TNEF file")))
        assertEquals(MailViewBundle.message("preview.error.io", "/tmp/a.eml"), reason(FileSystemException("/tmp/a.eml")))
        assertEquals(MailViewBundle.message("preview.error.other", "IllegalStateException: boom"), reason(IllegalStateException("boom")))
        assertEquals(MailViewBundle.message("preview.error.other", "IndexOutOfBoundsException"), reason(IndexOutOfBoundsException()))
    }

    @Test
    fun oneLineTextContainsReason() {
        val text = MailLoadError.text(NoSuchFileException("/tmp/a.eml"), null)
        assertEquals(MailViewBundle.message("preview.error", MailViewBundle.message("preview.error.missing")), text)
    }
}
