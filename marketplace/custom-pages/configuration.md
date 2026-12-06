## File types

| Type | Extensions | Tabs |
| --- | --- | --- |
| EML | `.eml`, `.emlx`, `.mht`, `.mhtml` | Mail, Content, Headers, Check, Text |
| Outlook MSG | `.msg`, `.oft` | Mail, Content, Headers, Check (binary, no Text tab) |
| Outlook TNEF | `.tnef`, `winmail.dat` | Mail, Content, Headers, Check (binary, no Text tab) |
| MBOX | `.mbox`, `.mbx`, Thunderbird folders without extension (recognized by content) | Mails (list + preview), Text |

**Folder as mailbox**: right-click a folder in the project view → *Open Folder as Mailbox* lists all `.eml`/`.emlx`/`.msg` files, Maildir folders (`cur`/`new`) and mbox files below it in the mbox list. The entry shows up when the folder or a subfolder up to two levels down has mail files, a Maildir or Thunderbird `.msf` files.

**Check tab**: hints for mail developers (Gmail clipping above 102 KB, links, images, inbox preview, accessibility, known gaps of mail clients, delivery headers). Mails opened from Mailpit add Mailpit's HTML check (caniemail).

The associations can be changed under *Settings | Editor | File Types*. Text files that contain a mail source show a *Show in Mail View* bar.

**Mails in logs**: log files with mails in them (Laravel `MAIL_MAILER=log`, Django `filebased` backend, Rails `:file` delivery in `tmp/mails/`, Rails `development.log`) show a bar *This log contains N mails* with *Show Mails*; the project view and editor menus have *Show Mails in Mail View* (also for logs over 20 MB). The list works like the one of an mbox and picks up new mails while the log grows. A mail starts with a header block that has at least three of the usual fields, one of them `MIME-Version` or `Message-ID`; it ends at its closing MIME boundary, at Django's line of 79 dashes, at the next Laravel log line or where the next mail starts.

**Run and debug consoles**: when an application prints a mail (Django `console` backend, Rails log), its subject becomes a link that opens the mail in Mail View.

## Settings

**Settings | Tools | Mail View** (also in the right-click menus of the mail). IDE-wide, not per project.

| Option | Values | Default |
| --- | --- | --- |
| Open mails in | Last used / IDE theme / Light / Dark | Last used |
| Default zoom | 50 % – 300 % (steps like Chrome) | 100 % |
| Remember the last tab per file | on / off | off |
| Open mails on tab | Mail / Content / Headers (ignored if the last tab is remembered; mbox files always open on the list) | Mail |
| Show the plain text version instead of HTML | on / off (only for mails with both, can be switched per mail) | off |

The buttons at the top right of a mail switch HTML / Plain Text, Light / Dark and the width: *Desktop* (full width), *Tablet* (768 px) and *Phone* (375 px). The mail is then the viewport, so media queries of responsive mails apply. The width stays for further mails until the IDE restarts.

The zoom buttons next to them (also ⌘+ / ⌘- / ⌘0 and ⌘ + mouse wheel, Ctrl on Windows/Linux) zoom the message content of the open view, also while browsing an mbox or Mailpit; the header keeps its size. New views start with *Default zoom*. The PDF export always uses 100 %.

**Remote content**

| Option | Values | Default |
| --- | --- | --- |
| Load images and other content from the web | Never (ask per mail) / From trusted senders / Always | Never |
| Trusted senders | addresses or domains, one per line or comma-separated (`news@example.com`, `example.com`) | empty |

*Always for example.com* in a mail's remote content bar adds the domain to the trusted senders and switches *Never* to *From trusted senders*. Scripts never run.

**Attachments**

| Option | Default |
| --- | --- |
| Show the attachment list expanded | off |
| Reveal attachments of unknown type in Finder/Explorer instead of opening them | off |

Archives and executables are always only revealed. Running them is possible from the context menu, after a warning.

**Drag & Drop from Apple Mail** (macOS only)

| Option | Values | Default |
| --- | --- | --- |
| Allow Dropping Mails from Apple Mail… | button: asks macOS for *Automation \| Mail* once | not allowed |

When allowed, mails dragged from Apple Mail onto a folder in the project view are saved there as `.eml`. Mail View reads them from Mail via JavaScript for Automation, because Apple Mail only hands out a file promise that Java can't take. Mail View never asks for the permission on its own. Once it is denied, it can only be changed in System Settings (*Privacy & Security | Automation | <IDE> | Mail*); the button then opens them.

**Mail Server in the IDE**

| Option | Values | Default |
| --- | --- | --- |
| Receive mails via SMTP | on / off (also `+` in the Mail View tool window) | off |
| Port | 1–65535 | 2525 |
| Accept connections from Docker containers and other computers | on: all network interfaces, containers use `host.docker.internal` / off: only 127.0.0.1 | off |

The server accepts every mail and sends nothing on: no TLS (not offered, so clients stay unencrypted), any or no login (AUTH PLAIN and LOGIN), up to 50 MB per mail. Mails are stored as `.eml` in the IDE's system folder (`mail-view/inbox`, the latest 1,000) and show up in the Mail View tool window as the tab *IDE*. Each mail gets `Return-Path` and `Received` like from a delivering server; recipients that are only in the SMTP envelope are added as `Bcc`. *Copy Connection Settings…* in the tab copies the settings for Laravel, Symfony, Spring Boot, Django, Rails or Nodemailer. If the port is taken, the tab says so and links to the settings.

## Mailpit

Tool window **Mail View** (right side): one tab per [Mailpit](https://mailpit.axllent.org/) instance, plus *IDE* for the mail server in the IDE. `+` in the header adds a Mailpit instance or turns on the mail server, the gear edits a tab, `−` removes it (the mails stay in Mailpit).

| Field | Values | Default |
| --- | --- | --- |
| Name | tab title | host name |
| Address | web UI of Mailpit, `http://` or `https://` | – |
| Show in all projects | on: stored IDE-wide / off: stored in the project | off |
| User, Password | Basic Auth (Mailpit `--ui-auth` or a proxy); stored in the IDE password safe, per address | empty (no login) |

- Tabs that appear on their own (not stored, can't be removed; the gear stores them as a regular instance):
  - DDEV: `http://<name>.<project_tld>:<mailpit_http_port>` from `.ddev/config.yaml` (defaults `ddev.site`, `8025`).
  - *Compose*: a service with a Mailpit image (`axllent/mailpit`) in `compose.yaml`, `compose.yml`, `docker-compose.yaml` or `docker-compose.yml` in the project folder. The address comes from the published port of the web UI (8025 in the container), variables like `${FORWARD_MAILPIT_DASHBOARD_PORT:-8025}` from the `.env` next to it. While the container runs, its real port is used (also for random ports).
  - Running Docker containers with a Mailpit image and a published web UI (`docker ps`, checked every 10 s while the tool window is visible, otherwise every minute): containers started with `docker run` or by Testcontainers, and Compose containers of this project. Compose containers of other projects are left out.
  - An address that is already stored or detected shows up only once. Without any instance the tab shows `http://localhost:8025`.
- Single sign-on proxy (OIDC, e.g. Traefik) in front of Mailpit: *Sign in in browser…* opens the login in an embedded browser and keeps the session cookie (survives an IDE restart while the proxy accepts it). Passkeys work via QR code on the phone.
- The visible tab refreshes every 3 s, the others every minute. Unread mails count in the tab title, the sum in the tool window title.
- Search uses Mailpit's full-text search (subject, addresses, text; also `from:`, `subject:` …).
- Click opens a mail in a preview tab, double-click or Enter keeps it open and marks it read. Context menu: save as `.eml`, open in the web UI, mark as read/unread, delete.
- Tags (Mailpit `X-Tags` header, tagging rules) appear next to the sender. The filter button in the toolbar lists all tags of the instance; choose one to show only its mails, or *All mails* to show everything again. A dot on the button shows that a tag filter is active; it combines with the search field.
- *Release via SMTP…* (context menu) only appears if Mailpit has an SMTP relay configured (`--smtp-relay-config` or `MP_SMTP_RELAY_HOST`). It sends the selected mails to the addresses entered (prefilled with the mail's recipients); the allowed and blocked recipients of the relay configuration are checked before sending.

## Behaviour that isn't configurable

- The mail file is never written. Only the *Text* tab can change an `.eml`, after *Edit* (until the IDE restarts).
- mbox: only the headers are streamed, mails are extracted as `.eml` into a temp folder, and the mbox itself stays unchanged. Column order, widths and sorting are remembered IDE-wide, the last viewed mail per file.
- Exports never overwrite existing files (`name (2).pdf`).
- Laravel decodes quoted-printable before logging but keeps the header; Mail View treats such parts as 8bit, so `=` in the HTML stays intact.
