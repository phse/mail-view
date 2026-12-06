package app.heckit.ide.mailview

import com.intellij.openapi.options.BoundConfigurable
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogPanel
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.COLUMNS_TINY
import com.intellij.ui.dsl.builder.Cell
import com.intellij.ui.dsl.builder.bindIntText
import com.intellij.ui.dsl.builder.bindItem
import com.intellij.ui.dsl.builder.bindSelected
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.columns
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.dsl.builder.rows
import com.intellij.ui.dsl.builder.selected
import com.intellij.ui.dsl.builder.toNullableProperty
import com.intellij.ui.dsl.listCellRenderer.textListCellRenderer
import com.intellij.ui.layout.not
import com.intellij.ui.layout.selectedValueIs
import com.intellij.ide.BrowserUtil
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ApplicationNamesInfo
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.util.SystemInfo
import javax.swing.JButton
import javax.swing.JCheckBox
import javax.swing.JEditorPane

/**
 * Settings | Tools | Mail View: Aussehen beim Öffnen; Kürzel für Antworten/Weiterleiten und die Zeile über dem Zitat
 * nur, solange diese Funktionen sichtbar sind (MailHtmlRenderer.SHOW_COMPOSE).
 */
class MailViewConfigurable : BoundConfigurable(MailViewBundle.message("settings.title")) {
    override fun apply() {
        super.apply()
        IdeInbox.getInstance().apply()
    }

    override fun createPanel(): DialogPanel = panel {
        row(MailViewBundle.message("settings.appearance")) {
            comboBox(MailViewSettings.Appearance.entries, textListCellRenderer { MailViewBundle.message("settings.appearance." + it!!.name.lowercase()) })
                .bindItem(MailViewSettings::appearance.toNullableProperty())
        }
        row(MailViewBundle.message("settings.zoom")) {
            comboBox(MailViewSettings.ZOOM_STEPS, textListCellRenderer { "$it %" })
                .bindItem(MailViewSettings::zoom.toNullableProperty())
                .comment(MailViewBundle.message("settings.zoom.comment"))
        }
        lateinit var remember: Cell<JCheckBox>
        row {
            remember = checkBox(MailViewBundle.message("settings.rememberTab")).bindSelected(MailViewSettings::rememberTab)
        }
        row(MailViewBundle.message("settings.startTab")) {
            comboBox(MailViewSettings.StartTab.entries, textListCellRenderer { MailViewBundle.message("settings.startTab." + it!!.name.lowercase()) })
                .bindItem(MailViewSettings::startTab.toNullableProperty())
                .comment(MailViewBundle.message("settings.startTab.comment"))
        }.enabledIf(remember.selected.not())
        row {
            checkBox(MailViewBundle.message("settings.preferText")).bindSelected(MailViewSettings::preferText)
                .comment(MailViewBundle.message("settings.preferText.comment"))
        }
        group(MailViewBundle.message("settings.remote")) {
            lateinit var mode: Cell<ComboBox<MailViewSettings.RemoteContent>>
            row(MailViewBundle.message("settings.remote.mode")) {
                mode = comboBox(MailViewSettings.RemoteContent.entries,
                    textListCellRenderer { MailViewBundle.message("settings.remote." + it!!.name.lowercase()) })
                    .bindItem(MailViewSettings::remoteContent.toNullableProperty())
            }
            row(MailViewBundle.message("settings.trusted")) {
                textArea().bindText(MailViewSettings::trustedSenders).rows(4).align(AlignX.FILL)
                    .comment(MailViewBundle.message("settings.trusted.comment"))
            }.enabledIf(mode.component.selectedValueIs(MailViewSettings.RemoteContent.TRUSTED))
        }
        group(MailViewBundle.message("settings.attachments")) {
            row {
                checkBox(MailViewBundle.message("settings.expandAttachments")).bindSelected(MailViewSettings::expandAttachments)
            }
            row {
                checkBox(MailViewBundle.message("settings.revealUnknown")).bindSelected(MailViewSettings::revealUnknown)
                    .comment(MailViewBundle.message("settings.revealUnknown.comment"))
            }
        }
        group(MailViewBundle.message("settings.inbox")) {
            lateinit var enabled: Cell<JCheckBox>
            row {
                enabled = checkBox(MailViewBundle.message("settings.inbox.enabled")).bindSelected(MailViewSettings::inboxEnabled)
                    .comment(MailViewBundle.message("settings.inbox.comment"))
            }
            row(MailViewBundle.message("settings.inbox.port")) {
                intTextField(1..65535).bindIntText(MailViewSettings::inboxPort).columns(COLUMNS_TINY)
            }.enabledIf(enabled.selected)
            row {
                checkBox(MailViewBundle.message("settings.inbox.network")).bindSelected(MailViewSettings::inboxNetwork)
                    .comment(MailViewBundle.message("settings.inbox.network.comment"))
            }.enabledIf(enabled.selected)
        }
        if (SystemInfo.isMac) group(MailViewBundle.message("settings.appleMail")) {
            lateinit var status: Cell<JEditorPane>
            lateinit var button: Cell<JButton>
            fun show(state: AppleMail.Permission) {
                val granted = state == AppleMail.Permission.GRANTED ||
                    state == AppleMail.Permission.NOT_RUNNING && MailViewSettings.mailDrop
                val denied = state == AppleMail.Permission.DENIED
                status.component.text = (when {
                    granted -> MailViewBundle.message("settings.appleMail.granted")
                    denied -> MailViewBundle.message("settings.appleMail.denied", ApplicationNamesInfo.getInstance().fullProductName)
                    else -> MailViewBundle.message("settings.appleMail.ask")
                })
                button.component.text = MailViewBundle.message(if (granted || denied) "settings.appleMail.systemSettings" else "settings.appleMail.allow")
                button.component.isEnabled = true
            }
            row { status = text("") }
            row {
                button = button("") {
                    if (button.component.text == MailViewBundle.message("settings.appleMail.allow")) {
                        button.component.isEnabled = false
                        button.component.text = MailViewBundle.message("settings.appleMail.requesting")
                        // Die Abfrage von macOS blockiert, bis entschieden ist.
                        ApplicationManager.getApplication().executeOnPooledThread {
                            val state = AppleMail.request()
                            ApplicationManager.getApplication().invokeLater({ show(state) }, ModalityState.any())
                        }
                    } else BrowserUtil.browse(AppleMail.AUTOMATION_SETTINGS)
                }
            }
            val state = AppleMail.permission(false)
            if (state == AppleMail.Permission.GRANTED || state == AppleMail.Permission.DENIED) MailViewSettings.mailDrop = state == AppleMail.Permission.GRANTED
            show(state)
        }
        if (MailHtmlRenderer.SHOW_COMPOSE) group(MailViewBundle.message("settings.compose")) {
            row(MailViewBundle.message("settings.replyPrefix")) {
                textField().bindText(MailViewSettings::replyPrefix).columns(COLUMNS_TINY)
            }
            row(MailViewBundle.message("settings.forwardPrefix")) {
                textField().bindText(MailViewSettings::forwardPrefix).columns(COLUMNS_TINY)
            }
            row(MailViewBundle.message("settings.quoteHeader")) {
                textField().bindText(MailViewSettings::quoteHeader).align(AlignX.FILL)
                    .comment(MailViewBundle.message("settings.quoteHeader.comment"))
            }
        }
    }
}
