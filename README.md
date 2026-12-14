# Mail View

<img src="marketplace/plugin-icon.png" width="360" alt="Mail View icon for light and dark themes">

Plugin ID `app.heckit.ide.mailview` · Vendor heck\it ([heckit.app](https://heckit.app)) · [JetBrains Marketplace](https://plugins.jetbrains.com/plugin/35284-mail-view) · Source: https://github.com/phse/mail-view · Support: [GitHub Sponsors](https://github.com/sponsors/phse) or [Ko-fi](https://ko-fi.com/phse_de) · Feedback and feature requests: [plugin-mail-view@heckit.app](mailto:plugin-mail-view@heckit.app)

![Mail View](marketplace/screenshots/01-mail.png)

A plugin for JetBrains IDEs (PhpStorm, IntelliJ IDEA, … 2026.1 and later) that opens `.eml`,
Outlook `.msg`/`.oft`, Apple Mail `.emlx` and `.mht`/`.mhtml` files the way a mail client shows them. Tabs at the bottom of the editor, like
*Text | Data* for CSV files:

- **Mail** (default): subject, from, to, CC, BCC, reply-to and date, then the rendered message
  (HTML in an embedded browser, plain text otherwise). `cid:` images are embedded, remote content
  is blocked until *Load remote content* is clicked (*Always for example.com* trusts the sender's domain).
  Scripts never run. Links open in the system browser; hovering a link shows its target at the bottom left, the
  right-click menu has *Open Link* and *Copy Link Address*.
- **Embedded images** (`cid:` parts, `data:` images, images of `.mht` pages): double-click one to open it in its own
  editor tab with the IDE's image viewer (zoom, background, size); opening it again shows the same tab. Right-click for
  *Open Image in Editor Tab*, *Save Image As…* and *Save Image to Project…*. Images inside a link open the link on click,
  so for them only the right-click menu opens the image. Remote images are not included.
- **Attachments** are listed above the message as tiles (collapsed, click to expand) with the IDE's file type icon,
  name and size. Click a tile for the menu (open, show in file manager, open with system application, save,
  *Save to Project…*); ⌘-click opens it directly, ⌥-click shows it in the file manager, ⌃-click opens it with the
  system application (Ctrl, Alt, Shift on Windows/Linux). Drag a tile into the project tree, Finder/Explorer or
  another application.
- **HTML / Plain Text**, **Light / Dark** and **Desktop / Tablet / Phone** float at the top right of the message (faded
  until the mouse comes near) and show the active state. They scroll with the mail until they reach the top, then stay.
  *Tablet* (768 px) and *Phone* (375 px) show the message centered at that width; the message is the viewport, so media
  queries of responsive mails apply. The width stays for further mails until the IDE restarts. In *Desktop* width the
  message leaves room on the right, so the buttons don't cover its text.
- **Zoom**: the toolbar at the top right zooms the message content (50-300 %, steps like Chrome), the header keeps its
  size; also ⌘+ / ⌘- / ⌘0 and ⌘ + mouse wheel (Ctrl on Windows/Linux). The zoom applies to the open view, also while
  browsing an mbox or Mailpit; new views start with *Default zoom* from the settings. The PDF export always uses 100 %.
- **Content**: the decoded HTML or plain text part (switch at the top), read-only, highlighted.
- **Headers**: at the top format warnings (missing Date/Message-ID/From, unparseable date, unterminated MIME boundary, unknown or mismatching charset, unencoded non-ASCII headers; hints only, the file is never changed), then the SPF, DKIM and DMARC badges, the sending software and *List-Unsubscribe* links, and the delivery path (Received chain from sender to recipient) with time and delay per hop; delays over 5 minutes are red. Below, all header lines of the mail, read-only, header names highlighted.
  For `.msg` these are the transport headers Outlook stores for received mails; drafts and sent
  mails have none.
- **Check**: checks for mail developers, hints only: size of the HTML part (Gmail clips above 102 KB), links (text that
  shows another address than the target, localhost/`.test`/`.ddev.site`/private IPs, staging-looking hosts, http, empty,
  relative or placeholder targets, UTM count; also URLs in the plain text part), images (missing alt, `cid:` without part,
  local/staging/http sources, data URLs, embedded images over 1 MB), inbox preview (sender name, subject length, the
  preheader as Gmail/Apple Mail show it), accessibility (`lang`, `<title>`, layout tables without `role="presentation"`),
  a selection of known gaps of mail clients (per caniemail.com: flex/grid, position, background images, SVG, forms, web
  fonts …) and delivery headers for bulk senders (plain text part, one-click unsubscribe, DKIM alignment, Reply-To).
  Mails opened from Mailpit also show Mailpit's own HTML check (caniemail data, `/api/v1/message/{id}/html-check`).
- **Text**: the raw file in the regular editor, **read-only by default** (view and select only). Header
  names and MIME boundaries are highlighted, every MIME part can be folded (base64 parts start folded), and
  header values with RFC 2047 encoded words start folded and show the decoded text.
  *Edit* in the bar above unlocks it for this file until the IDE restarts; edits show up in the
  other tabs after a moment. Not for `.msg`/`.oft`: they are a binary format and have no *Text* tab.

**Compare Mails** (project tree, two mails selected): opens both decoded in the IDE diff viewer. Headers are
unfolded, decoded and sorted by name; text, HTML and attachments (size and SHA-256) follow. Transfer encoding,
charsets, MIME boundaries and header order don't show up as differences.

**Mailpit** (tool window *Mail View* on the right): lists the mails in [Mailpit](https://mailpit.axllent.org/) test mail servers,
one tab per instance (tabs that don't fit go behind the IDE's overflow arrow). The visible tab refreshes every few
seconds, the others every minute; unread mails are bold and counted in the tab title, the sum in the tool window
title. Click opens a mail in Mail View (preview tab), double-click or Enter keeps it open. Context menu: save as
`.eml`, open in the Mailpit web UI, delete (also `Delete`); the toolbar deletes all mails.

- **Instances**: `+` in the tool window header adds one (name, address, *Show in all projects*), the gear edits it.
  Found automatically: a DDEV project (`.ddev/config.yaml`, `http://<name>.<project_tld>:<mailpit_http_port>`), a Mailpit
  service in the project's Compose file (`compose.yaml`, `docker-compose.yml` …, e.g. Laravel Sail; port variables from
  `.env`) and running Mailpit containers (`docker ps` every 10 s while the tool window is visible: `docker run`,
  Testcontainers, Compose containers of this project). Without any instance the tab shows `http://localhost:8025`.
- **Tags** are shown next to the sender; the filter button lists all tags and shows only the mails of the chosen one (a dot on the button marks an active filter).
- **Release via SMTP…** (context menu, only if Mailpit has an SMTP relay configured) sends mails to real addresses;
  the relay's allowed/blocked recipients are checked first.
- **Login**: Basic Auth (Mailpit `--ui-auth` or a proxy) is stored in the IDE password safe. Behind single sign-on
  (OIDC proxy, e.g. Traefik), *Sign in in browser…* opens the login in an embedded browser and takes over the
  session cookie (until it expires or the IDE restarts). Passkeys work via QR code on the phone; passkeys of the Mac
  itself are not offered in the embedded browser.

**Mail server in the IDE** (*Settings | Tools | Mail View*, or `+` in the Mail View tool window): receives the mails your
application sends via SMTP on `127.0.0.1:2525` (port configurable, no TLS, any or no login), without Docker or Mailpit.
They show up as the tab *IDE* in the Mail View tool window, right when they arrive, with search, tags and read state like
the Mailpit tabs. *Copy Connection Settings…* copies the settings for Laravel, Symfony, Spring Boot, Django, Rails or
Nodemailer. Nothing is sent on; the mails stay in the IDE's system folder (the latest 1,000).

**Mails in logs and consoles**: Laravel's default mailer `log` writes mails into `storage/logs/laravel.log`, Django's
`filebased` backend and Rails' `:file` delivery into files, Django's `console` backend into the run console. Log files
with mails show a bar *This log contains N mails*; *Show Mails* (also in the context menu, for logs of any size) lists
them like an mbox, and new mails appear while the log grows. In the run and debug console the subject of a printed mail
is a link that opens it in Mail View.

Mails attached to a `.msg` are converted to `.eml` and open in Mail View again.

**winmail.dat** (Outlook TNEF): other mail clients only show this one file. Mail View lists the files inside
as normal attachments (under *From winmail.dat*) and shows the formatted text packed into it if the mail itself has no HTML part. A
`winmail.dat` (or `.tnef`) file opens on its own too. Test files: `test-data/hmef` in the Apache POI repository.

**.mbox / .mbx** (Thunderbird, Google Takeout, mailing list archives): the **Mails** tab lists attachments
(paperclip and count), sender, subject, date and size, sortable, with a search field (all words must appear in
sender, recipients or subject; the text icon inside the field also searches the mail text in the background).
Right-click the column header to show the *To* column. Column order, widths and sorting are remembered for all mbox files,
the last viewed mail per file. A click shows the mail
below the list; ↑/↓ (or the arrows above it) browse in list order. Double-click, Enter or *Open in Tab* opens
it as its own tab with all views. Mails are written to a temp folder as `.eml`; the mbox itself is never
changed. In the *Text* tab a line separates the mails (not in edit mode). Right-click mails to open them in a
tab, save them as `.eml` or save their attachments. The buttons next to the search field export the attachments
or all mails of the whole mbox into a folder. Existing files are never overwritten (`name (2).pdf`).

**Folder as mailbox** (project tree, right-click a folder → *Open Folder as Mailbox*): lists all mails below the folder
in the same list as mbox files, with full-text search - `.eml`/`.emlx`/`.msg` files, Maildir folders (`cur`/`new`, also
Maildir++ subfolders like `.Sent`) and mbox files, including Thunderbird mail folders without extension (`Inbox`, `Sent`,
subfolders in `*.sbd`). The entry shows up for folders with mail files, a Maildir or Thunderbird `.msf` files, directly or up to two levels below. The list
follows new files; nothing is changed. Thunderbird folder files without extension are recognized by their content and
open with the mbox list directly.

**Docker**: containers in Docker Desktop reach the IDE mail server as `host.docker.internal:2525` even when it only
listens on 127.0.0.1 (checked with Docker Desktop on macOS). Docker on Linux needs *Accept connections from Docker containers and other computers* and
`extra_hosts: ["host.docker.internal:host-gateway"]`.

**Calendar invitations and contacts**: `.ics` and `.vcf` attachments get a line above the mail with the event
(title, time, place, organizer) or the contact (name, company, mail, phone), with *Open* and *Save…*.
**Find** (Cmd+F / Ctrl+F in the *Mail* tab) highlights matches in header and text; Enter / Shift+Enter jump
between them, Esc closes. **Save as PDF…** prints the mail as shown, always light. The *Headers* tab also shows
the **spam score** of SpamAssassin or rspamd as a badge.

**Open in Mail App** (bar above the mail) opens the mail in the default mail program; `.msg`/`.oft` and mails from
an mbox are handed over as `.eml`. There you can reply or forward with the program's own quoting and attachments.

Clicking an address in the mail header (it turns into a button on hover) offers *Add to Contacts…* (that one or all addresses of the mail),
*Copy Address* and *Write Mail*: Mail View writes a `.vcf` and opens it with the system address book, which
creates a new contact or updates an existing one.

**Save as .eml**: for `.msg`, `.oft` and `winmail.dat` the *Mail* tab offers *Save as .eml…* (converted with all
attachments, named after the file); in the mbox preview it saves the mail unchanged; for `.eml` files it is *Save
Copy…*.

**Open Mail from Clipboard** (*File | Open*, or *Find Action*): copy the source of a mail (Gmail *Show original*,
Outlook *View Message Source*, a mail log) and Mail View shows it as an unsaved `.eml`; *Save as .eml…* keeps it.
Mail files copied in Finder/Explorer are opened directly. Text files that contain a mail source (e.g. a scratch
file) show a bar *Show in Mail View*; the same entry is in the context menu of the editor, its tab and the project tree.
**Drag mails from Apple Mail** (macOS): drop one or more mails onto a folder in the project tree and Mail View
saves them there as `.eml`, after asking (each mail as a tile with sender, time and subject; mails of a dragged
conversation can be deselected). Apple Mail only hands out a file promise that Java can't take, so Mail View reads the
selected mails from Mail via JavaScript for Automation. macOS asks once for permission (*Automation | Mail*) - only
after clicking the button in *Settings | Tools | Mail View*, never on its own.

**Settings** (*Settings | Tools | Mail View*, also in the right-click menus): appearance on open (last used, IDE
theme, light, dark), default zoom, start tab or the last tab per file, plain text instead of HTML, remote content (never, from
trusted senders, always), expanded attachment list, reveal unknown attachments instead of opening them. The
right-click menus only offer *Copy* and the settings (plus the image and link entries in the message) instead of the
browser or full editor menu.

The mbox file is streamed once and only the headers are read, so archives of several GB work too.

The plugin never writes to the mail file itself; only the unlocked *Text* tab can change an `.eml`.
The UI is available in English and German.

## Installation

In the IDE, go to *Settings | Plugins | Marketplace* and search for **Mail View**, or use the
[Marketplace page](https://plugins.jetbrains.com/plugin/35284-mail-view). Bugs and ideas are
welcome as [GitHub issues](https://github.com/phse/mail-view/issues).

## Build and run

Gradle needs JDK 17 or later. The toolchain (JDK 25) is downloaded by Gradle via foojay if needed.

```
./gradlew runIde        # start a sandbox IDE with the plugin
./gradlew buildPlugin   # build/distributions/mail-view-<version>.zip
./gradlew test          # unit tests
```

Verify against the local IDE and the oldest supported version (`verifyOldestVersion`):

```
./gradlew verifyPlugin
```

Options (`-P…`):

- `openProject=/path/to/project` opens a project in the sandbox right away
- `samples=<folder with .eml/.msg>` (with `test`) parses real mails and prints their parts or the error.
  Good `.msg` test files: `test-data/hsmf` in the [Apache POI](https://github.com/apache/poi) repository.

Install a self-built ZIP: *Settings | Plugins | ⚙ | Install Plugin from Disk…*

By default Gradle downloads PhpStorm `platformVersion` (from `gradle.properties`) as the target
platform. With an installed IDE it's faster: create `local.properties` (not checked in) containing
e.g.

```
platformLocalPath=/Applications/PhpStorm.app
```

## Publishing (JetBrains Marketplace)

The Marketplace description lives in `src/main/resources/META-INF/plugin.xml`, the change notes in
`build.gradle.kts`, the icon in `META-INF/pluginIcon.svg` (light theme) and `pluginIcon_dark.svg`
(dark theme). The IDE and the Marketplace read the icon straight from the ZIP, it doesn't have to be
uploaded separately. `marketplace/plugin-icon.png` at the top of this README is a preview of both.

1. Bump the version in `gradle.properties`, add change notes.
2. `./gradlew clean buildPlugin verifyPlugin` (fix any deprecated API it reports before releasing)
3. `PUBLISH_TOKEN=… ./gradlew publishPlugin` with a token from
   https://plugins.jetbrains.com/author/me/tokens (or `jetbrainsMarketplaceToken=…` in
   `~/.gradle/gradle.properties`), or upload the ZIP from `build/distributions/` by hand on the
   [Marketplace page](https://plugins.jetbrains.com/plugin/35284-mail-view). JetBrains reviews
   every version before it is released.
4. Tag the commit (`git tag v<version>`) and push.
5. If `marketplace/custom-pages/` changed, paste the page into the Marketplace by hand (plugin page,
   *Custom Pages* tab, Markdown). `publishPlugin` doesn't upload custom pages. `configuration.md` is the
   *Configuration* tab: file types, settings, fixed behaviour.

Signing is optional (variables `CERTIFICATE_CHAIN`, `PRIVATE_KEY`, `PRIVATE_KEY_PASSWORD`,
see https://plugins.jetbrains.com/docs/intellij/plugin-signing.html).

## Regenerating the screenshots

```
marketplace/mailpit-demo/start.sh
./gradlew runIde -Pscreenshots=marketplace/screenshots
```

Copies `marketplace/demo-project` to `/Users/Shared/mail-demo` (so no user path shows up in the
images), opens it in the sandbox and writes PNGs to `marketplace/screenshots/` (mail, attachments,
content tab, dark theme, headers tab, mbox list, text tab, Mailpit, phone width, mails of a Laravel log, mail server in
the IDE, run console with a mail and the mail opened from it). For the Mailpit image, start the demo container first
with `marketplace/mailpit-demo/start.sh` (Docker, web UI on port 18030, neutral demo mails); without it that image is
skipped. The IDE paints its own window for this, no screen recording permission is
needed. The helper lives in `src/screenshot/` and is only compiled with `-Pscreenshots`, never into a
release. Close any running sandbox first, and close the sandbox afterwards.

If the sandbox asks on the first run, confirm "Trust Project" once and run the command again.

## How it works

| File | Contents |
| --- | --- |
| `EmlFileType.kt` | File types `.eml` (text, so the regular editor shows the raw data) and `.msg` (binary), icon |
| `MailParser.kt` | MIME parsing with Jakarta/Angus Mail (headers, HTML/text part, inline images, attachments); hands `.msg` to `MsgParser` |
| `MsgParser.kt` | Outlook `.msg` (MS-OXMSG): properties, recipients, attachments, codepages, RTF-only bodies via `rtf-to-html` |
| `CfbReader.kt` | Read-only reader for the OLE2 container of `.msg` (MS-CFB: FAT, DIFAT, mini stream, directory) |
| `CompressedRtf.kt` | Decompresses the RTF body of `.msg` (MS-OXRTFCP, LZFu) |
| `ClipboardMail.kt` | *Open Mail from Clipboard* and *Show in Mail View*: detects mail source, opens it as an unsaved `.eml` |
| `AppleMailDrop.kt` | Drop from Apple Mail into the project tree: permission (Apple Events), drop target in front of the tree's, reading the selection via `osascript`, confirmation dialog |
| `AttachmentChip.kt` | Attachment tiles: file type icon, click menu with modifier shortcuts, drag image |
| `MailSource.kt` | Parses in the background and again after edits (unsaved document or file bytes; local files directly from disk, also over the IDE's 20 MB limit) |
| `MailLoadError.kt` | Readable reason when a file can't be read as a mail (notice in the *Mail* tab, one line in the other tabs) |
| `MailHtmlRenderer.kt` | HTML page of the *Mail* tab: header, message in a sandboxed iframe, CSP, dark display |
| `MailImages.kt` | Embedded images in the message: numbers them in the HTML, decodes `cid:`/`data:` images for the editor tab |
| `MailPreviewEditor.kt` | *Mail* tab (JCEF), scrolling, zoom, remote content banner, attachments, *Dark* and width switches |
| `ViewToggles.kt` | Floating HTML/Text, Light/Dark and Desktop/Tablet/Phone buttons |
| `MailViewSettings.kt` | Settings shared by all projects (dark display) |
| `MailContentEditor.kt` | *Content* tab (read-only editor, HTML/Text switch) |
| `MailHeaderEditor.kt` | *Headers* tab (read-only editor) |
| `MailLint.kt` | Format warnings for the *Headers* tab |
| `MailCheck.kt` | Checks of the *Check* tab (size, links, images, inbox preview, accessibility, clients, delivery) |
| `MailCheckEditor.kt` | *Check* tab, Mailpit's HTML check for mails opened from Mailpit |
| `MailFolder.kt` | Folder as mailbox (.eml/.msg, Maildir, mbox, Thunderbird), mbox detection for files without extension |
| `MailTextStructure.kt` | *Text* tab: header names, folding of MIME parts and encoded header values |
| `MailCompare.kt` | *Compare Mails*: normalized text of a mail, diff viewer |
| `MailLog.kt` | Mails in logs (Laravel, Django, Rails): detection, list tab for a log file |
| `MailConsoleFilter.kt` | Subject of a mail printed in the run console as a link |
| `IdeInbox.kt` | Mail server in the IDE: SMTP server (receive only), storage, tab in the Mail View tool window |
| `Mailpit.kt` | Mailpit REST client (list, tags, relay), instances (global/project, detected ones), credentials |
| `MailpitDiscovery.kt` | Mailpit in the Compose file (minimal YAML reading, `.env` variables) and in running containers (`docker ps`) |
| `MailpitReleaseDialog.kt` | Recipients for *Release via SMTP…*, checked against the relay's allowed/blocked recipients |
| `HkLoading.kt` | heck\\it loading animations (envelope, backslash, dots, rings), self-contained for reuse in other plugins |
| `MailpitDialog.kt` | Add/edit an instance (name, address, scope, Basic Auth) |
| `MailpitLogin.kt` | Sign-in in the embedded browser, session cookies |
| `MailpitToolWindow.kt` | *Mail View* tool window (Mailpit and IDE tabs): list, polling, open/delete/save |
| `MailEditMode.kt` | Read-only by default, edit mode per file, bar above the *Text* tab |
| `MailEditorProviders.kt` | Registers the tabs before the regular editor |
| `MailViewBundle.kt` | UI texts (English, German) in `resources/messages/` |

Since 2026.x JCEF always renders off-screen, and scrolling inside Chromium stutters then. The page
therefore reports its height, the browser gets the full height and a regular Swing scroll pane
scrolls, like in the other tabs. Very long mails (over 8000 px) scroll inside Chromium to keep the
off-screen buffer small.

`getContent()` of Jakarta Mail is avoided on purpose: it needs Jakarta Activation's mailcap
registry, which doesn't work reliably in a plugin class loader. Multiparts are read via
`MimePartDataSource`, text parts as decoded bytes with their charset. That's also why the plugin
only bundles `jakarta.mail-api` and `angus-core` (base64/quoted-printable streams) instead of the
full `angus-mail` with its SMTP/IMAP/POP3 providers, and no mailcap implementation (`angus-activation`).

`.msg` is read without Apache POI: the plugin only needs the OLE2 container and the RTF
decompression, both openly documented by Microsoft. POI would add about 7 MB for that.

## License

Apache License 2.0, see [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE).
Copyright 2026 Peter Heck (heck\it). The name and logo are not covered by the license.
