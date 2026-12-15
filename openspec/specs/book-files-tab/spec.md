# book-files-tab Specification

## Purpose

The Files tab of a book's page: what the library holds of the book, what a reader can do with each held format, which missing formats they can ask for, and the record's descriptive facts. It covers [web], [iOS] and [Android]. The flows the tab only opens (deleting files, merging, linking an ebook to its audiobook, sending to Kindle, physical copies and the wishlist, requests after they start) belong to their own capabilities; this spec covers only where the tab offers them and who sees them.

## Requirements

### Requirement: The Files tab is the book page's last tab
The book page SHALL offer the Files tab as the fourth and last of its tabs, after Overview, Reviews and Highlights, for every book and every reader, whatever formats the book holds. The page SHALL open on Overview, and nothing on the page SHALL switch to the Files tab except the reader choosing it.

#### Scenario: Book with no files
- **WHEN** a reader opens the page of a book that has only a physical copy
- **THEN** the Files tab is offered, fourth of four

#### Scenario: Opening a book's page
- **WHEN** a reader opens any book's page
- **THEN** the Overview tab is selected, not Files

### Requirement: [web] The tab is labelled "Files & Details" and is not kept in the URL
On web, the tab SHALL be named "Files & Details", showing only "Files" on screens 720px wide or narrower while keeping "Files & Details" as its accessible name. The selected tab SHALL NOT be kept in the URL, so a reload or a shared link opens on Overview.

#### Scenario: Narrow screen
- **WHEN** the book page is 720px wide or narrower
- **THEN** the tab reads "Files" and its accessible name is "Files & Details"

#### Scenario: Reload on the Files tab
- **WHEN** a web reader on the Files tab reloads the page
- **THEN** the page opens on Overview

### Requirement: [iOS] [Android] The tab is labelled "Files"
On iOS and Android, the tab SHALL be named "Files".

#### Scenario: Reading the tab strip
- **WHEN** a reader opens a book's page on iOS or Android
- **THEN** the fourth tab reads "Files"

### Requirement: The tab draws from the book's record
The tab SHALL draw its rows from the book's record (`GET /api/ebooks/{uuid}`) that the page loads, and SHALL have no loading or error state of its own: while the record loads, or when it fails, the page as a whole says so.

#### Scenario: Record fails to load
- **WHEN** the book's record cannot be loaded
- **THEN** the page shows its error state, and the Files tab shows no error of its own

### Requirement: [iOS] The tab draws offline from the stored record
On iOS, the tab SHALL draw from the last stored copy of the book's record when the device is offline.

#### Scenario: Opening a book offline
- **WHEN** an offline iOS reader opens a book whose record was stored earlier
- **THEN** the Files tab shows that record's rows

### Requirement: A missing format can be requested from the tab
The tab SHALL offer a "Not in the library" Request slot for each format kind the book lacks, Ebook before Audiobook, to a reader whose account may start requests (`can_start_requests`, which is false for everyone while the server has book requests off). Each slot SHALL read "Ebook" or "Audiobook" with a "Request" button whose accessible name is "Request ebook" or "Request audiobook". A slot SHALL be offered whether or not the reader already has a live request for that kind.

#### Scenario: Ebook-only book
- **WHEN** a reader who may start requests opens the Files tab of a book holding only an EPUB
- **THEN** one slot reads "Audiobook" with a "Request" button, and there is no Ebook slot

#### Scenario: Paper-only book
- **WHEN** a reader who may start requests opens the Files tab of a book holding only PRINT
- **THEN** an Ebook slot and then an Audiobook slot are offered

#### Scenario: Reader who may not start requests
- **WHEN** a reader without `can_start_requests` opens the Files tab of a book lacking an audiobook
- **THEN** no Request slot is offered

### Requirement: Which formats count as held for a request
For the Request slots, a book SHALL count as holding an audiobook when any of its formats is M4B, M4A or MP3, ignoring case, and as holding an ebook when any of its formats is neither PRINT nor one of those three.

#### Scenario: PDF counts as an ebook
- **WHEN** a book holds only a PDF and an M4B
- **THEN** no Request slot is offered

#### Scenario: FLAC does not count as an audiobook
- **WHEN** a reader who may start requests opens the Files tab of a book holding only a FLAC file
- **THEN** an Audiobook slot is offered and no Ebook slot

### Requirement: Pressing Request starts the request or opens the live one
Pressing Request SHALL send `POST /api/books/{uuid}/requests` with that kind, without a confirmation step. While it is in flight, the pressed button SHALL read "Requesting…" and SHALL NOT start a second request. When it succeeds, whether it started a request or returned the reader's live one, the reader SHALL be taken to that request.

#### Scenario: Request already live
- **WHEN** a reader presses Request for a kind they already have a live request for
- **THEN** the server returns that request and the reader is taken to it, and no new request starts

### Requirement: A refused request says why
When a start fails, the reader SHALL be told "You have a lot of requests going. Try again in a few minutes." for 429, "Your account can't make requests." for 403, "That book is no longer in the library." for 404, and "Couldn't start the request." for anything else, including no answer.

#### Scenario: Too many requests
- **WHEN** the server answers the start with 429
- **THEN** the reader is told "You have a lot of requests going. Try again in a few minutes."

#### Scenario: No audiobook library
- **WHEN** the server answers an audiobook start with 409
- **THEN** the reader is told "Couldn't start the request."

### Requirement: [web] A started request opens the Requests page and failures show as a toast
On web, a successful start SHALL open the Requests page filtered to the book (`/requests?book={uuid}`), and a failed start SHALL be told in a toast.

#### Scenario: Starting an audiobook request
- **WHEN** a web reader presses Request on the Audiobook slot and the server answers 201
- **THEN** the Requests page opens, filtered to that book

### Requirement: [iOS] [Android] A started request opens the book's request page
On iOS and Android, a successful start SHALL open the book's request page. While a start is in flight, and while the device is offline, every Request button on the tab SHALL be disabled, and nothing SHALL be queued for later. iOS SHALL show a failure as a line under the slots; Android SHALL show it as a snackbar.

#### Scenario: Offline reader
- **WHEN** an offline iOS or Android reader opens the Files tab of a book lacking an audiobook
- **THEN** the Audiobook slot's Request button is disabled

#### Scenario: Failure on iOS
- **WHEN** an iOS reader's start is answered with 403
- **THEN** "Your account can't make requests." shows under the slots

### Requirement: The tab shows the book's descriptive details
The tab SHALL hold a "Details" section listing the book record's descriptive facts.

#### Scenario: Book with a publisher
- **WHEN** a reader opens the Files tab of a book whose record names a publisher
- **THEN** the Details section shows that publisher

### Requirement: [web] The Details list shows every field, inviting the unset ones
On web, Details SHALL list, in order: Title; Author, all authors joined with ", ", left out when there are none; Publisher; Published; Language, as stored; the book's identifiers, ISBNs first, with an "ISBN" row when it has none; UUID; and Added, left out when unknown.

#### Scenario: Book without authors
- **WHEN** a web reader opens the Files tab of a book with no authors
- **THEN** Details has no Author row, and still has Title and UUID

### Requirement: [web] Unset details invite the reader to add them
On web, a Publisher, Published, Language or ISBN row with no value SHALL read "Not set" beside an "Add" link, named "Add publisher", "Add publication date", "Add language" or "Add ISBN", that opens the book's edit page at that field.

#### Scenario: Book with no publisher
- **WHEN** a web reader opens the Files tab of a book with no publisher
- **THEN** the Publisher row reads "Not set" with an "Add" link to the edit page's publisher field

### Requirement: [iOS] [Android] The Details list shows only the fields the record holds
On iOS and Android, Details SHALL list, in order, Publisher, Published, Series, Language, ISBN, Added and File, leaving out every row whose value is missing or blank. ISBN SHALL be the ISBN-13. Each value SHALL be selectable, span at most two lines, and be cut in the middle when it does not fit.

#### Scenario: Missing ISBN
- **WHEN** a book has no ISBN-13
- **THEN** Details has no ISBN row

### Requirement: [iOS] [Android] The File row names only the primary file
On iOS and Android, the Details "File" row SHALL show one filename, the book's primary file: its EPUB when it has one. Every other file the book holds SHALL be left out of Details.

#### Scenario: Ebook and audiobook in one record
- **WHEN** a reader opens the Files tab of a book holding an EPUB and an M4B
- **THEN** the File row shows only the EPUB's filename

#### Scenario: Audiobook in several files
- **WHEN** a reader opens the Files tab of an audiobook made of three M4B files
- **THEN** the File row shows one filename

### Requirement: [iOS] [Android] Details values are written for reading
On iOS and Android, Published SHALL keep the precision the date has (a year, a month and year, or a full date) and show a value it cannot read as sent. Series SHALL read "<series>, book <index>", or the name alone when there is no index. Language SHALL show the language's name, or "Unknown" for an undetermined, multiple-language or no-language code. Added SHALL show a date.

#### Scenario: Book with a series index
- **WHEN** a book is the 2nd in "The Expanse"
- **THEN** the Series row reads "The Expanse, book 2"

#### Scenario: Year-only publication date
- **WHEN** a book's published date is "1925"
- **THEN** the Published row reads "1925"

#### Scenario: Language code
- **WHEN** a book's language is "en-US"
- **THEN** the Language row reads "English"

### Requirement: [Android] A copied or spoken detail is the whole value
On Android, copying a Details value that was cut in the middle SHALL copy the whole value, and TalkBack SHALL read each row as one item, its label then its whole value. When no row has a value, the "Details" heading SHALL be hidden too.

#### Scenario: Copying a long filename
- **WHEN** an Android reader copies a File value shown cut in the middle
- **THEN** the clipboard holds the whole filename

### Requirement: [web] The tab is laid out as Files, Physical copies, then Details
On web, the tab SHALL show, in order: a "Files" section, when the book has files or a Request slot applies, holding the format rows, the Export menu, the ebook and audiobook sync row and the Request slots; a "Physical copies" panel; and the "Details" section followed by the curator actions. The sections SHALL sit in two columns, collapsing to one at 720px wide or narrower.

#### Scenario: Paper-only book, requests off
- **WHEN** a web reader opens the Files tab of a paper-only book and may not start requests
- **THEN** no "Files" section is shown, and Physical copies and Details are

### Requirement: [web] Each format has a row with its files and actions
On web, the "Files" section SHALL hold one row per distinct format the book has, matched case-insensitively, with M4A files shown in the M4B row. A row with one file SHALL show the format, the file's size, its playing time for audio, and its filename. File paths and validators SHALL NOT be shown.

#### Scenario: Single audiobook file
- **WHEN** a book holds one M4B file
- **THEN** its row shows "M4B", the file's size, its playing time and its filename

### Requirement: [web] A format with several files lists each file
On web, a format row holding several files SHALL show the format and how many files it holds, then one sub-row per file with the file's label (or "Part <ordinal + 1>" when it has none), its size, its filename and its own actions.

#### Scenario: Two EPUB editions
- **WHEN** a web reader opens the Files tab of a book holding two EPUB files
- **THEN** the EPUB row shows two sub-rows, each with its own label, size, filename and Read action

### Requirement: [web] A format row offers what can be done with that format
On web, an EPUB file SHALL offer "Read", opening the reader on that file; a PDF file SHALL offer "Read", opening the PDF reader on that file; an audio file SHALL offer "Listen", opening the player on that file; any other format SHALL read "No actions yet". An EPUB row SHALL also offer Send to Kobo, which downloads the book as a KEPUB.

#### Scenario: Comic book
- **WHEN** a book holds only a CBZ
- **THEN** its row reads "No actions yet"

### Requirement: [web] EPUB and PDF files can be sent to a Kindle from their row
On web, EPUB and PDF files SHALL offer Send to Kindle. A file over 50,000,000 bytes SHALL offer a "Send to Kindle…" link to Amazon's Send to Kindle page instead of sending. The send's outcome SHALL show in the row: "Sent to your Kindle.", clearing itself after 4 seconds, or "Send failed: <reason>", kept until dismissed.

#### Scenario: Oversize EPUB
- **WHEN** an EPUB file is larger than 50,000,000 bytes
- **THEN** its row links to Amazon's Send to Kindle page instead of offering the send button

### Requirement: [web] The Export menu offers whole-book downloads and sends
On web, when the book has an EPUB, a PDF or audio, the "Files" section SHALL hold an "Export" menu offering "Download EPUB" (or "Download PDF" when there is no EPUB), "Download audiobook" when the book has audio, "Send to Kindle", and "Send to Kobo" when it has an EPUB. A book with none of these SHALL get no Export menu.

#### Scenario: Comic-only book
- **WHEN** a book holds only a CBZ
- **THEN** the Files tab has no Export menu

#### Scenario: PDF-only book
- **WHEN** a book holds only a PDF
- **THEN** the Export menu offers "Download PDF" and no "Send to Kobo"

### Requirement: [web] The sync row shows the ebook and audiobook link
On web, when the book holds both an EPUB and audio, the "Files" section SHALL show the link between them, read from `GET /api/books/{uuid}/alignment`: that positions aren't synced, that the audiobook files changed since they were linked and sync is paused, or that they are linked, with a switch to follow the other format. It SHALL always offer an "Immersive" link opening the reader with the audiobook loaded, and SHALL offer Retry when the link can't be read.

#### Scenario: Stale link
- **WHEN** a book's link is stale
- **THEN** the sync row says the audiobook files changed since they were linked and sync is paused

#### Scenario: Alignment fails to load
- **WHEN** the alignment read fails
- **THEN** the sync row says it couldn't load the sync status and offers Retry

### Requirement: [web] The Physical copies panel lists copies and the wishlist entry
On web, the "Physical copies" panel SHALL list the book's physical copies and, where it applies, its print wishlist entry or an offer to add one. Editing a copy's note and removing a copy SHALL be offered to the reader who filed it and to admins.

#### Scenario: Book with a physical copy
- **WHEN** a web reader opens the Files tab of a book with a recorded copy
- **THEN** the panel lists that copy with who added it and when

### Requirement: [web] The curator actions sit under Details
On web, Details SHALL be followed by "Edit metadata", opening the book's edit page; "Merge with…", for an admin or a reader with edit permission when the book has files; and, for an admin, "Delete files…", or "Delete record…" when the book has no files, opening the delete dialog.

#### Scenario: Non-admin reader
- **WHEN** a reader who is not an admin opens the Files tab
- **THEN** no "Delete files…" or "Delete record…" action is offered

#### Scenario: Admin on a book without files
- **WHEN** an admin opens the Files tab of a book with no files
- **THEN** "Delete record…" is offered

### Requirement: [iOS] The tab is laid out as the phone's copies, requests, downloads, link, then Details
On iOS, the tab SHALL show, in order: "On this phone", when the book has an ebook, an audiobook or a physical copy; the "Not in the library" Request slots; a progress bar for each running or queued download; the ebook and audiobook link row, when the book has both; and "Details". Export and Delete SHALL NOT be on the tab.

#### Scenario: Ebook with a missing audiobook
- **WHEN** an iOS reader who may start requests opens the Files tab of an EPUB-only book
- **THEN** "On this phone" with an Ebook row comes first, then an Audiobook Request slot, then Details

### Requirement: [iOS] "On this phone" has a row per kind the book holds
On iOS, "On this phone" SHALL show an "Ebook" row when the book has an EPUB, KEPUB, PDF, MOBI, AZW3, CBZ or CBR; an "Audiobook" row when it has an M4B, M4A, MP3, AAC, FLAC, OGG, Opus or WAV; and a "Physical copy" row when it has a physical copy, reading its ISBN, or "On your shelf" without one. The Ebook and Audiobook rows SHALL each carry a download control; the Physical copy row SHALL carry none.

#### Scenario: Physical copy without an ISBN
- **WHEN** a book has a physical copy and no ISBN
- **THEN** the Physical copy row reads "On your shelf"

### Requirement: [iOS] The Ebook and Audiobook rows describe what is held
On iOS, the Ebook row SHALL read the book's ebook formats, the ebook's size, and "downloaded" when a download is held. The Audiobook row SHALL read the first audio file's format, the number of audio files when more than one, the playing time when known, the files' combined size, and "downloaded" when a download is held or "streams" when not.

#### Scenario: Streamed audiobook
- **WHEN** an iOS reader opens the Files tab of a single-file M4B audiobook not on the phone
- **THEN** the Audiobook row reads like "M4B · 4 h 49 m · 138 MB · streams"

#### Scenario: Downloaded ebook
- **WHEN** an iOS reader holds a download of a book's EPUB
- **THEN** the Ebook row reads like "EPUB · 412 KB · downloaded"

### Requirement: [iOS] Each held format can be downloaded to the phone
On iOS, the download control SHALL offer "Download the ebook" or "Download the audiobook" when nothing is held, starting the download. While downloading it SHALL show a progress ring that cancels the download without asking, discarding partial bytes. After a failure it SHALL offer a retry with the reason beside it.

#### Scenario: Cancelling a download
- **WHEN** an iOS reader taps the progress ring of a running download
- **THEN** the download stops, its partial bytes are discarded, and the control offers the download again

### Requirement: [iOS] Downloads respect the network and playback
On iOS, downloads SHALL wait for Wi-Fi while the Wi-Fi-only setting is on, which it is by default, and SHALL pause while audio is streaming. An audiobook the server can only stream as it converts SHALL fail to download, saying so.

#### Scenario: Converted-on-the-fly audiobook
- **WHEN** an iOS reader downloads an audiobook the server serves only by converting it as it plays
- **THEN** the download fails, saying the audiobook can't be stored on this device

### Requirement: [iOS] A held download can be removed from the phone
On iOS, the control of a held download SHALL offer "Remove the download", which asks "Remove the download?" with "The copy on this phone goes. Your library and your place in the book stay." On "Remove download" it SHALL delete the phone's copy only, with no call to the server.

#### Scenario: Removing a download
- **WHEN** an iOS reader taps the control of a held ebook and confirms "Remove download"
- **THEN** the phone's copy is deleted, the book stays in the library, and the reader's place is kept

### Requirement: [iOS] A stale download offers an update
On iOS, a held copy SHALL be stale when the `etag` stored with it differs from the `etag` of the file it was taken from in the book's record, and its control SHALL then offer "Update download", fetching the current file.

#### Scenario: File changed on the server
- **WHEN** the EPUB a held copy was taken from now has a different `etag`
- **THEN** the control offers "Update download"

### Requirement: [iOS] Running downloads show their progress on the tab
On iOS, each running or queued download SHALL show a full-width progress bar with its state ("Downloading", "Paused while listening", "Waiting for Wi-Fi" or "Retrying — <reason>"), how much has arrived of the total, and, for an audiobook in parts, one row per part with its progress or "done".

#### Scenario: Waiting for Wi-Fi
- **WHEN** an iOS reader on cellular starts a download with Wi-Fi-only on
- **THEN** its progress bar reads "Waiting for Wi-Fi"

### Requirement: [iOS] [Android] The link row opens the ebook and audiobook link
On iOS and Android, when the book's formats can be linked, the tab SHALL show a row reading "Book and audiobook linked" when they are linked, "Check the book and audiobook link" when the files changed since they were linked, and "Link book and audiobook" otherwise, including while the link state is unknown or the device is offline. Tapping it SHALL open the link sheet.

#### Scenario: Offline
- **WHEN** an offline reader opens the Files tab of a book with both formats
- **THEN** the row reads "Link book and audiobook"

#### Scenario: Stale link
- **WHEN** the audiobook's files changed since the reader linked the book
- **THEN** the row reads "Check the book and audiobook link"

#### Scenario: After linking
- **WHEN** a reader confirms the link in the sheet
- **THEN** the row reads "Book and audiobook linked" without the page being reopened

### Requirement: [Android] The tab holds the Request slots, the link row and Details
On Android, the tab SHALL show the "Not in the library" Request slots, then the ebook and audiobook link row when the book's formats can be linked, then "Details", and nothing else: no section of per-format rows, no downloads, and no Export or Delete. When none of these applies, the tab SHALL be blank.

#### Scenario: Book with several files
- **WHEN** an Android reader opens the Files tab of an audiobook made of three files
- **THEN** no section lists formats, and the Details Files row lists all three files

#### Scenario: Ebook and audiobook
- **WHEN** an Android reader opens the Files tab of a book holding an EPUB and an M4B
- **THEN** the link row shows above Details

### Requirement: [web] The sync row opens the Position sync dialog
On web, the sync row SHALL offer one button that opens the Position sync dialog: "Link formats" when the formats are not linked, "Manage link" when they are, and "Review link" when the link is stale. It SHALL offer none while the link is loading or can't be read.

#### Scenario: Not linked
- **WHEN** a web reader opens the Files tab of a book with an EPUB and audio that are not linked
- **THEN** the sync row says positions aren't synced and offers "Link formats"

#### Scenario: Linked
- **WHEN** the formats are linked
- **THEN** the sync row offers the follow switch and "Manage link"

#### Scenario: Stale link
- **WHEN** the link is stale
- **THEN** the sync row offers "Review link" and no follow switch

#### Scenario: Alignment fails to load
- **WHEN** the alignment read fails
- **THEN** the sync row offers Retry and no button to link
