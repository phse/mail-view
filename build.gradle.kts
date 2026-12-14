import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import java.util.Properties

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.4.20"
    id("org.jetbrains.intellij.platform") version "2.19.0"
}

// Rechnerspezifische Einstellungen (nicht eingecheckt), z. B. platformLocalPath=/Applications/PhpStorm.app
val localProperties = Properties().apply {
    file("local.properties").takeIf { it.exists() }?.reader()?.use { load(it) }
}
val platformLocalPath: String? = localProperties.getProperty("platformLocalPath")?.takeIf { file(it).exists() }

group = providers.gradleProperty("pluginGroup").get()
version = providers.gradleProperty("pluginVersion").get()

kotlin {
    jvmToolchain(25)
    compilerOptions { jvmDefault.set(org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode.NO_COMPATIBILITY) }
}

// ./gradlew runIde -Pscreenshots=<ordner> baut den Screenshot-Helfer mit ein (nie für Releases verwenden).
val screenshotDir = providers.gradleProperty("screenshots").orNull

sourceSets {
    main {
        if (screenshotDir != null) kotlin.srcDir("src/screenshot/kotlin")
    }
}

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

// slf4j bringt die IDE selbst mit; eine zweite Kopie im Plugin führt zu Classloader-Konflikten.
configurations.runtimeClasspath {
    exclude(group = "org.slf4j")
}

dependencies {
    // MIME-Parser (RFC 5322/2045 ff.), wird ins Plugin gepackt. Nur angus-core (Streams für base64/quoted-printable,
    // Inhalts-Handler) statt angus-mail: Dessen SMTP/IMAP/POP3 braucht das Plugin nicht (spart rund 390 KB).
    implementation("jakarta.mail:jakarta.mail-api:2.1.3")
    implementation("org.eclipse.angus:angus-core:2.0.3") {
        // Mailcap-Registrierung (Jakarta Activation): getContent()/writeTo() nutzt das Plugin bewusst nicht.
        exclude(group = "org.eclipse.angus", module = "angus-activation")
    }
    // RTF → HTML für Outlook-.msg ohne HTML-Teil (.msg selbst liest der eigene CfbReader).
    implementation("com.github.bbottema:rtf-to-html:1.1.1")
    testImplementation("junit:junit:4.13.2")

    intellijPlatform {
        if (platformLocalPath != null) {
            local(platformLocalPath)
            // Ab 2026.3 liegt JNA (AppleMailDrop) in einem eigenen Plugin; zur Laufzeit bekommen Fremd-Plugins es von selbst.
            if (file("$platformLocalPath/Contents/plugins/jna-plugin").exists()) bundledPlugin("com.intellij.modules.jna")
        } else {
            create(IntelliJPlatformType.PhpStorm, providers.gradleProperty("platformVersion").get())
        }
        // Eingebetteter Browser (seit 2026.x ein eigenes, mitgeliefertes Plugin).
        bundledPlugin("com.intellij.modules.jcef")
    }
}

intellijPlatform {
    // Zoom-Diagnose in eigener Sandbox, damit eine offene Test-Sandbox weiterlaufen kann.
    if (providers.gradleProperty("zoomtest").isPresent) sandboxContainer = layout.projectDirectory.dir(".intellijPlatform/sandbox-zoomtest")
    // Bilder-Test (Rechts-/Doppelklick auf eingebettete Bilder) ebenso in eigener Sandbox.
    if (providers.gradleProperty("imagetest").isPresent) sandboxContainer = layout.projectDirectory.dir(".intellijPlatform/sandbox-imagetest")
    pluginConfiguration {
        version = providers.gradleProperty("pluginVersion")
        ideaVersion {
            sinceBuild = providers.gradleProperty("pluginSinceBuild")
            untilBuild = provider { null }
        }
        changeNotes = """
            <h3>1.6.0</h3>
            <ul>
              <li><b>Open embedded images</b> in their own editor tab: double-click an image in the mail (inline <code>cid:</code>
                  images, <code>data:</code> images, images of .mht pages) to see it in the IDE's image viewer. Right-click an image for
                  <i>Open Image in Editor Tab</i>, <i>Save Image As…</i> and <i>Save Image to Project…</i>; linked images also
                  keep <i>Open Link</i> and <i>Copy Link Address</i>.</li>
              <li>Opening an attachment or image again shows its existing tab instead of a second copy.</li>
              <li>Mails larger than 20 MB (big attachments) open instead of showing <i>This file could not be read as an
                  e-mail</i>; <i>Compare Mails</i> and saving a copy work for them too.</li>
              <li>A mail that can't be read shows a notice in the <i>Mail</i> tab with the reason (e.g. a malformed MIME
                  structure), the file name and size instead of a bare file path.</li>
            </ul>
            <h3>1.5.0</h3>
            <ul>
              <li><b>Zoom</b> the mail content: buttons at the top right, ⌘+ / ⌘- (Ctrl on Windows/Linux) or ⌘ + mouse wheel;
                  click the percentage or press ⌘0 to reset. The header keeps its size. The zoom applies to the open view, also
                  while browsing an mbox or Mailpit; new views start with the <i>Default zoom</i> from the settings.
                  PDF export stays at 100 %.</li>
            </ul>
            <h3>1.4.0</h3>
            <ul>
              <li><b>Check tab</b>: Gmail clipping above 102 KB, links whose text shows another address, links and images on localhost
                  or staging hosts, missing alt texts, inbox preview (sender, subject, preheader), known gaps of mail clients and the
                  headers bulk senders need. For mails from Mailpit, its HTML check (caniemail) is shown as well.</li>
              <li><b>Folder as mailbox</b>: right-click a folder with .eml/.msg files, a Maildir or Thunderbird mail folder -
                  <i>Open Folder as Mailbox</i> lists all mails with full-text search. Thunderbird folders without extension open as mbox.</li>
              <li>Link target shown at the bottom left on hover, <i>Copy Link Address</i> and <i>Open Link</i> in the right-click menu.</li>
              <li>The view buttons no longer cover the mail text in desktop width.</li>
              <li>The tool window is now called <b>Mail View</b> (tabs for Mailpit and the IDE mail server).</li>
            </ul>
            <h3>1.3.0</h3>
            <ul>
              <li><b>Mail server in the IDE</b>: receives the mails your application sends via SMTP on 127.0.0.1:2525
                  (no TLS, any login, nothing is sent on) and shows them as the tab <i>IDE</i> in the Mailpit tool window -
                  without Docker or Mailpit. Turn it on with <i>+</i> in the tool window or in <i>Settings | Tools | Mail View</i>;
                  <i>Copy Connection Settings…</i> has the settings for Laravel, Symfony, Spring Boot, Django, Rails and Nodemailer.</li>
              <li><b>Mails in logs</b>: Laravel logs (<code>MAIL_MAILER=log</code>, the default), Django's <code>filebased</code>
                  backend and Rails' <code>:file</code> delivery: <i>Show Mails</i> lists the mails of the log like an mbox, new
                  mails appear while the log grows.</li>
              <li><b>Mails in the run console</b>: the subject of a mail printed by Django's <code>console</code> backend or the
                  Rails log is a link that opens the mail in Mail View.</li>
            </ul>
            <h3>1.2.0</h3>
            <ul>
              <li><b>Phone and tablet width</b>: a new button at the top right of the mail shows it 375 px (phone) or
                  768 px (tablet) wide, so media queries of responsive mails apply.</li>
              <li><b>Mailpit</b>: instances in the project's Docker Compose file (e.g. Laravel Sail) and running Mailpit
                  containers (docker run, Testcontainers) get a tab automatically, with the real port of the container.</li>
              <li><b>Mailpit</b>: tags are shown in the list and can be filtered; <i>Release via SMTP…</i> sends mails to
                  real addresses if Mailpit has an SMTP relay configured.</li>
              <li>Unencoded umlauts and other non-ASCII characters in headers (subject, names, file names) are shown
                  correctly instead of garbled; the Headers tab still warns about them.</li>
              <li>Smaller download: only the parts of Jakarta Mail the plugin needs are bundled (about 1 MB instead of 1.4 MB).</li>
            </ul>
            <h3>1.1.0</h3>
            <ul>
              <li><b>Mailpit</b> tool window: lists the mails in Mailpit test servers (one tab per instance), refreshes
                  automatically and opens them in Mail View. DDEV projects are detected; Basic Auth and sign-in through a
                  single sign-on proxy in an embedded browser are supported.</li>
            </ul>
            <h3>1.0.0</h3>
            <p>First stable release.</p>
            <ul>
              <li><b>Compare Mails</b>: select two mails in the project tree and compare them decoded in the diff viewer -
                  transfer encoding, charsets, MIME boundaries and header order don't show up as differences.</li>
              <li><b>Format warnings</b> in the <i>Headers</i> tab: missing Date/Message-ID/From, unparseable date,
                  unterminated MIME boundary, unknown or mismatching charset, unencoded non-ASCII headers.</li>
              <li><b>Text</b> tab: highlighted header names, foldable MIME parts (base64 folded by default) and
                  RFC 2047 encoded header values shown readable when folded.</li>
            </ul>
            <h3>0.8.0</h3>
            <ul>
              <li><b>Drag mails from Apple Mail</b> (macOS) onto a folder in the project tree to save them as .eml. Mail View
                  asks before saving and lists each mail with sender, time and subject; mails of a conversation can be
                  deselected. Needs a one-time permission, requested only via the button in <i>Settings | Tools | Mail View</i>.</li>
            </ul>
            <h3>0.7.1</h3>
            <ul>
              <li>No deprecated API anymore, compatible with 2026.3.</li>
              <li>Errors and UI freezes can be reported to the developer from the IDE.</li>
            </ul>
            <h3>0.7.0</h3>
            <ul>
              <li><b>Open Mail from Clipboard</b> (File | Open): copy the source of a mail (Gmail "Show original", Outlook
                  "View Message Source", a mail log) and read it in Mail View; <i>Save as .eml</i> keeps it. Mail files
                  copied in Finder/Explorer open directly.</li>
              <li>Text files that contain a mail source (e.g. pasted into a scratch file) get a bar <b>Show in Mail View</b>;
                  after dismissing it, the same entry is in the context menu of the editor, the editor tab and the project tree.</li>
              <li>Attachments as <b>tiles</b> with the IDE's file type icon, name and size instead of a line of links.
                  Click opens the menu; ⌘-click opens the attachment, ⌥-click shows it in the file manager, ⌃-click opens it
                  with the system application (Ctrl, Alt, Shift on Windows/Linux). The menu shows these hints on the right.</li>
              <li>Drag an attachment tile into the project tree, Finder/Explorer or another application.</li>
              <li>Attachments: <b>Save to Project…</b> in the context menu picks a project folder (remembers the last one)
                  and selects the file in the project tree.</li>
              <li>Expanding or collapsing the attachments no longer makes the mail jump.</li>
            </ul>
            <h3>0.6.1</h3>
            <ul>
              <li>Images wider than the editor (e.g. plans pasted into Outlook mails) are scaled down to fit instead of
                  being cut off on the right.</li>
            </ul>
            <h3>0.6.0</h3>
            <ul>
              <li><b>Calendar invitations and contacts</b>: .ics and .vcf attachments are summarized above the mail
                  (event with time, place and organizer; contact with name, company, mail and phone).</li>
              <li><b>Save as .eml</b> for Outlook .msg/.oft and winmail.dat (converted, named after the file), and for a
                  mail in the mbox preview; <b>Save Copy</b> for .eml files (keeps the file name).</li>
              <li>mbox: right-click mails to open them in a tab, save them as .eml or save their attachments. The buttons
                  next to the search export the attachments or all mails of the whole mbox. Runs in the background,
                  existing files are never overwritten.</li>
              <li><b>Find in the mail</b> (Cmd+F / Ctrl+F): matches in header and text are highlighted, Enter jumps to the
                  next one.</li>
              <li><b>Save as PDF</b>: the mail as shown in the Mail tab, always printed light.</li>
              <li>Headers tab: <b>spam score</b> (SpamAssassin, rspamd) as a badge next to SPF, DKIM and DMARC.</li>
              <li>mbox: <b>search the mail text</b> (text icon in the search field) and an optional <b>To</b> column
                  (right-click the column header).</li>
              <li><b>Open in Mail App</b>: opens the mail in the default mail program (.msg and mbox mails as .eml).</li>
              <li>Mail links and text selection in the Mail tab work again (mouse input did not reach the embedded
                  browser since 2026.1).</li>
              <li>Click an address in the mail header to add it (or all addresses) to your contacts, copy it or write a
                  mail. Mail View hands a .vcf to the system address book, which creates a new contact or updates an
                  existing one.</li>
              <li>Switching dark mode fades over and keeps the scroll position.</li>
              <li>Opened and saved attachments keep the dot before their extension (was <i>report_pdf</i>), so the IDE and
                  the system recognize the file type again.</li>
              <li>HTML/Plain Text and Dark/Light toggles at the top right of the mail content (HTML/Plain Text for mails with both versions).</li>
              <li>Headers tab shows the sending software and List-Unsubscribe links.</li>
              <li>Thumbnails for image attachments.</li>
              <li>mbox remembers the last viewed mail.</li>
              <li>Settings (Tools | Mail View): appearance on open (last used, IDE theme, light, dark), start tab, remember the last tab per file, plain text instead of HTML, remote content (never, trusted senders, always), expanded attachment list, reveal unknown attachments instead of opening them.</li>
              <li>"Always for example.com" on the remote content banner adds the sender's domain to the trusted senders.</li>
              <li>Slim context menus: Copy and Mail View Settings instead of the browser or full editor menu.</li>
              <li>Feedback address in the description: plugin-mail-view@heckit.app.</li>
            </ul>
            <h3>0.5.0</h3>
            <ul>
              <li><b>winmail.dat</b> (Outlook TNEF): instead of the single winmail.dat attachment, the files inside are listed
                  as normal attachments; the formatted text packed into it is shown when the mail has no HTML part.
                  A winmail.dat file can also be opened on its own.</li>
              <li><b>.mbox</b> archives (Thunderbird, Google Takeout, mailing list archives): a <i>Mails</i> tab lists
                  attachments, sender, subject, date and size with a search field. Click a mail to read it below the list
                  (↑/↓ to browse, with a smooth transition), double-click or Enter opens it in its own tab. Column
                  widths fit the content; widths you set by hand are kept per file, column order and sorting for all files. In the <i>Text</i> tab a line separates the mails. Large archives are read in the
                  background, the file is never changed.</li>
              <li>Attachments unpacked from a winmail.dat are listed under <i>From winmail.dat</i>.</li>
            </ul>
            <h3>0.4.0</h3>
            <ul>
              <li>More formats: Apple Mail <b>.emlx</b>, saved web pages <b>.mht/.mhtml</b> (with their images) and
                  Outlook templates <b>.oft</b>.</li>
              <li>Mails attached to a .msg are listed as attachments and open in Mail View again.</li>
              <li>Headers tab: SPF, DKIM and DMARC results as badges and the delivery path (Received chain) as a table
                  with time and delay per hop above the header lines; header names are highlighted.</li>
              <li>Dark mode: no white area below short mails after switching.</li>
            </ul>
            <h3>0.3.1</h3>
            <ul>
              <li>No deprecated API anymore.</li>
            </ul>
            <h3>0.3.0</h3>
            <ul>
              <li>Right-click an attachment for more: open, show in file manager, open with the system application, save.
                  ZIP attachments can be extracted (protected against path traversal); executables and installers only run
                  after a warning.</li>
              <li>Attached mails are named after their subject instead of <i>message.eml</i>.</li>
              <li>.msg from Exchange sent items: the sender address is found even without transport headers.</li>
              <li>New plugin icon.</li>
            </ul>
            <h3>0.2.0</h3>
            <ul>
              <li>Outlook <b>.msg</b> files open like .eml: header, rendered message (HTML, plain text or RTF),
                  embedded images and attachments. Own lightweight reader, the plugin stays below 1 MB.</li>
              <li>New <b>Headers</b> tab with all header lines of the mail (Received chain, authentication results, ...).</li>
              <li>Clearer description: read-only, so your mails stay untouched.</li>
            </ul>
            <h3>0.1.1</h3>
            <ul>
              <li>No deprecated API anymore; softer dark display of mails.</li>
            </ul>
            <h3>0.1.0</h3>
            <ul>
              <li>First release: .eml files open in a rendered mail view (subject, sender, recipients, CC, BCC,
                  date, body, attachments), a content view (HTML or plain text part) and the raw text.</li>
              <li>Read-only by default; remote content is blocked until you load it.</li>
              <li>Optional dark display of the mail (follows the IDE theme by default).</li>
            </ul>
        """.trimIndent()
    }

    // Optional: Plugin signieren (Zertifikat siehe README). Ohne Umgebungsvariablen wird nicht signiert.
    signing {
        certificateChain = providers.environmentVariable("CERTIFICATE_CHAIN")
        privateKey = providers.environmentVariable("PRIVATE_KEY")
        password = providers.environmentVariable("PRIVATE_KEY_PASSWORD")
    }

    // Für ./gradlew publishPlugin (erst nach dem ersten manuellen Upload möglich).
    publishing {
        token = providers.environmentVariable("PUBLISH_TOKEN")
            .orElse(providers.gradleProperty("jetbrainsMarketplaceToken"))
    }

    // ./gradlew verifyPlugin prüft gegen die lokale IDE und die älteste unterstützte Version.
    pluginVerification {
        ides {
            platformLocalPath?.let { local(it) }
            create(IntelliJPlatformType.PhpStorm, providers.gradleProperty("verifyOldestVersion").get())
            // Neueste EAP: Der Marketplace prüft auch neuere Builds und meldet dort Deprecations
            create(IntelliJPlatformType.PhpStorm, providers.gradleProperty("verifyNewestVersion").get())
        }
    }
}

// Apache 2.0 verlangt, dass LICENSE und NOTICE mit dem Plugin verteilt werden.
tasks.jar {
    from(files("LICENSE", "NOTICE")) { into("META-INF") }
}

// ./gradlew test -Psamples=<ordner mit .eml> parst echte Mails und gibt die Teile aus.
tasks.test {
    providers.gradleProperty("samples").orNull?.let { systemProperty("mailview.samples", it) }
    testLogging { showStandardStreams = true }
}

// Für Screenshots wird das Demo-Projekt an einen neutralen Ort kopiert, damit kein lokaler
// Benutzerpfad im Bild erscheint.
val screenshotProjectDir = "/Users/Shared/mail-demo"

val prepareScreenshotProject = tasks.register<Sync>("prepareScreenshotProject") {
    from("marketplace/demo-project")
    into(screenshotProjectDir)
}

tasks.runIde {
    if (screenshotDir != null) {
        dependsOn(prepareScreenshotProject)
        args(screenshotProjectDir)
        jvmArgs("-Dmailview.screenshots=${file(screenshotDir).absolutePath}")
        providers.gradleProperty("zoomtest").orNull?.let { jvmArgs("-Dmailview.zoomtest=$it", "-Didea.trust.all.projects=true") }
        providers.gradleProperty("imagetest").orNull?.let { jvmArgs("-Dmailview.imagetest=$it", "-Didea.trust.all.projects=true") }
    } else {
        // ./gradlew runIde -PopenProject=/pfad/zum/projekt öffnet direkt ein Projekt in der Sandbox.
        providers.gradleProperty("openProject").orNull?.let { args(it) }
        // ./gradlew runIde -PjcefDebugPort=9333 öffnet die DevTools-Schnittstelle der eingebetteten Browser.
        providers.gradleProperty("jcefDebugPort").orNull?.let { jvmArgs("-Dide.browser.jcef.debug.port=$it") }
        // ./gradlew runIde -PmailpitSlow=2500 verzögert jede Mailpit-Anfrage (Ladeanzeigen testen).
        providers.gradleProperty("mailpitSlow").orNull?.let { jvmArgs("-Dmailview.mailpit.slowMs=$it") }
    }
}

// Ohne -Pscreenshots bleibt aus dem Build-Cache sonst ein leeres screenshot/-Verzeichnis in den Jars.
tasks.withType<Zip>().configureEach {
    includeEmptyDirs = false
}

// Release nie gegen die lokale IDE bauen: Gegen 2026.3 kompiliert landet z. B. FileEditorManager.getInstance auf
// FileEditorManager.Companion, das ältere IDEs nicht haben (ai-handoff 1.11.1, LatherIt 1.4.0). Vor dem Veröffentlichen
// local.properties wegbenennen.
tasks.named("publishPlugin") {
    // Plain value, not the script variable: doFirst must not reference the script (configuration cache).
    val localPlatform = platformLocalPath != null
    doFirst {
        if (localPlatform) throw GradleException(
            "platformLocalPath is set (local.properties): rename local.properties and rebuild against platformVersion before publishing."
        )
    }
}
