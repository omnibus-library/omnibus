# Spec Delta

## Purpose

Lets a reader move between a book's ebook and its audiobook and land on the same sentence, using a map that someone with permission asks the server to prepare for that book. Version 1 ships on the web; the iOS and Android apps don't offer it.

## ADDED Requirements

### Requirement: Reading resumes the audiobook on the same sentence
When a reader has linked a book's formats and the book has a usable map, the position the audiobook resumes at from a newer reading position SHALL be the start of the sentence that position falls in. The audio SHALL start no later than that sentence's first spoken word and no more than 1 second before it. This binds the web client and the REST API's cross-format resume. Follow mode still decides whether the jump is applied or offered.

#### Scenario: Follow mode on
- **WHEN** a reader with follow mode on reads to the middle of a sentence in chapter 12 and then opens the audiobook
- **THEN** playback starts at the beginning of that sentence without asking

#### Scenario: Follow mode off
- **WHEN** a reader with follow mode off reads to a sentence and then opens the audiobook
- **THEN** the player offers to jump, and accepting starts playback at the beginning of that sentence

#### Scenario: Position on a sentence boundary
- **WHEN** the reading position is the first character of a sentence
- **THEN** playback starts at that sentence, not the one before it

### Requirement: Listening resumes the ebook on the same sentence
When a reader has linked a book's formats and the book has a usable map, the position the ebook resumes at from a newer listening position SHALL be the sentence being spoken at that moment. The web reader SHALL open on the page containing it. The REST API SHALL return that sentence's position, as a CFI when one is requested. Follow mode decides whether the jump is applied or offered.

#### Scenario: Paused mid-sentence
- **WHEN** a reader pauses the audiobook partway through a sentence and opens the ebook
- **THEN** the reader opens on the page containing that sentence

#### Scenario: Paused in the silence between sentences
- **WHEN** the listening position falls in the pause after one sentence and before the next
- **THEN** the ebook resumes at the sentence that follows the pause

### Requirement: Synced devices follow on their next sync
For a book whose formats are linked with follow mode on, a Kobo or KOReader device SHALL receive, on its next sync, the ebook position of the sentence a newer listening position is in. Devices SHALL need no new software, and the position SHALL use each device's existing position format.

#### Scenario: Listening then picking up a Kobo
- **WHEN** a reader listens to chapter 5 on the web player, stops mid-chapter, and syncs their Kobo
- **THEN** the Kobo opens the book at the sentence where listening stopped

#### Scenario: Reading on KOReader then listening
- **WHEN** a reader's KOReader pushes a position through progress sync and the reader then opens the audiobook on the web
- **THEN** playback resumes at the sentence KOReader reported

### Requirement: Immersive reading starts the audio at the reader's sentence
On the web, opening immersive reading for a book with a usable map SHALL start the audio at the sentence the reading position falls in.

#### Scenario: Opening immersive reading mid-chapter
- **WHEN** a reader whose ebook position is mid-chapter opens immersive reading
- **THEN** the docked audio starts at the beginning of the sentence the reader is on

### Requirement: The iOS and Android apps don't support Omnisync in version 1
The iOS and Android apps SHALL offer no Omnisync controls, no Omnisync status and no offline map in version 1, and SHALL need no change for this release. Their online cross-format resume SHALL keep calling the existing endpoint, which returns whatever position the server maps, map-backed or not. Switching formats offline on iOS SHALL behave as it does today.

#### Scenario: iOS book with a map
- **WHEN** a reader opens a book with a usable map in the iOS app
- **THEN** the app shows no Omnisync status or action

#### Scenario: iOS online resume on a mapped book
- **WHEN** a linked reader on iOS, online, opens the audiobook after reading on the web
- **THEN** the app jumps to the position the server returns, which is the matched sentence

#### Scenario: iOS offline switch
- **WHEN** a reader in airplane mode switches formats in the iOS app
- **THEN** nothing is offered, as before this change

### Requirement: A map never turns sync on
A map SHALL change only how a linked book's positions are mapped. A book whose formats the reader has not linked SHALL keep each format's position separate, whether or not it has a map.

#### Scenario: Unlinked book with a map
- **WHEN** a reader who has never linked a book's formats reads its ebook and then opens its audiobook
- **THEN** the audiobook resumes at its own last position, and no jump is offered

### Requirement: A usable map outranks declared sync points
When a usable map exists, it SHALL decide the mapped position, ahead of any sync points the reader declared and of chapter matching. Declared sync points SHALL stay stored, and SHALL apply again whenever the book has no usable map.

#### Scenario: Map ready after the reader declared sync points
- **WHEN** a reader declared sync points before the book's map was ready
- **THEN** once the map is ready, positions map by sentence and the sync points are kept

#### Scenario: Map removed
- **WHEN** the book's map is removed or goes out of date
- **THEN** positions map through the reader's declared sync points again

### Requirement: Text and audio with no counterpart map to the nearest matched sentence
Text the audiobook does not narrate, such as front matter, footnotes or appendices, SHALL map to the start of the next matched sentence. If no sentence follows, it SHALL map to the end of the audio. Audio with no text, such as credits, music or intros, SHALL map to the next matched sentence. A position SHALL never map to text or audio the map did not match.

#### Scenario: Reading the copyright page
- **WHEN** the reading position is on the copyright page, which is not narrated, and the reader opens the audiobook
- **THEN** playback starts at the first narrated sentence after that page

#### Scenario: Listening to the opening credits
- **WHEN** the listening position is in the publisher's opening credits and the reader opens the ebook
- **THEN** the ebook opens at the first sentence the audio narrates

#### Scenario: Reading an unnarrated appendix
- **WHEN** the reading position is in an appendix after the last narrated sentence
- **THEN** the mapped audio position is the end of the audiobook

### Requirement: Books without a usable map keep today's sync
A book SHALL map positions through the existing tiers, exactly as before this change, when it has no usable map. That is the case when it has never been matched, or its map is queued, running, failed or out of date.

#### Scenario: Map still being made
- **WHEN** a linked reader switches formats while the book's map is being generated
- **THEN** the position maps by matched chapters or percentage, as it did before this change

### Requirement: Partly matched books use their matched stretches
A map SHALL be used even when only part of the narrated text matched. Positions inside matched stretches SHALL map by sentence. Positions in unmatched stretches longer than one chapter SHALL map through the existing tiers for that stretch.

#### Scenario: Abridged middle section
- **WHEN** a book's audio skips a long section the ebook contains, and the reader is in a matched chapter after it
- **THEN** the position maps by sentence

### Requirement: Maps are generated only when someone asks
A map SHALL be generated only when a permitted user presses *Generate* (or *Regenerate*) for that book in the **Files & Details** tab of the web book page. Nothing else SHALL start generation: not a scan, a new or changed file, a link being confirmed, a server restart, a model change, or the admin turning Omnisync on.

#### Scenario: Turning Omnisync on with an existing library
- **WHEN** an admin turns Omnisync on for a library of 300 books, 120 of which have both formats
- **THEN** no map is generated until someone asks for one

#### Scenario: Adding the audiobook to an existing ebook
- **WHEN** a scan adds an audiobook to a book that already had its EPUB
- **THEN** no map is generated, and the book's Files & Details tab offers *Generate*

#### Scenario: Generating a map
- **WHEN** a permitted user presses *Generate* on a book with both formats
- **THEN** the book is queued, and its sync row shows it waiting, then its progress, then the result

### Requirement: The generate controls follow the admin setting and a permission
The Files & Details tab SHALL show *Generate*, *Regenerate* and *Remove* only while an admin has Omnisync turned on, its model is installed, the book has both an EPUB and an audiobook, and the viewer holds the `can_initiate_omnisync` permission. Admins SHALL hold it implicitly, and new users SHALL not hold it. The REST API SHALL refuse generate, regenerate and remove requests from anyone else, and nothing SHALL change.

#### Scenario: Omnisync off
- **WHEN** Omnisync is off and an admin opens a book's Files & Details tab
- **THEN** no generate control is shown

#### Scenario: Reader without the permission
- **WHEN** a user without `can_initiate_omnisync` opens Files & Details while Omnisync is on
- **THEN** no generate control is shown, and a direct REST request to generate answers 403 with nothing queued

#### Scenario: Granting the permission
- **WHEN** an admin edits a user while Omnisync is on
- **THEN** the user's permissions include a grant for starting sentence sync, and while Omnisync is off that grant is not shown

### Requirement: Generation runs one book at a time
The server SHALL generate at most one map at a time. Further requests SHALL wait in the order they were made, so scans, transcoding and serving keep working.

#### Scenario: Two requests at once
- **WHEN** two books are queued while a third is generating
- **THEN** they start one after another, in the order they were requested

#### Scenario: Generation alongside a library scan
- **WHEN** a library scan starts while a map is being generated
- **THEN** the scan runs to completion, and at most one map is generated at any moment

### Requirement: Regenerating keeps the current map until the new one is ready
While a book's map is being regenerated, the existing map SHALL stay in use unless it is out of date. The new map SHALL replace it only once it is ready.

#### Scenario: Regenerating a usable map
- **WHEN** a permitted user regenerates a book whose map is ready
- **THEN** positions keep mapping by sentence through the old map until the new one finishes

### Requirement: A permitted user can remove a book's map
Pressing *Remove* SHALL delete the book's map, and SHALL cancel the book's generation if it is queued or running. The book SHALL then map through the existing tiers until someone generates a map again.

#### Scenario: Removing a bad map
- **WHEN** a permitted user removes a book's map
- **THEN** positions map through the existing tiers, and nothing regenerates the map on its own

#### Scenario: Removing a queued request
- **WHEN** a permitted user removes a book's map while its generation is waiting in the queue
- **THEN** the request leaves the queue and no map is generated

### Requirement: A book whose files change stops using its map
When a book's EPUB or any of its audio files changes after its map was made, the map SHALL stop being used at once. Nothing SHALL regenerate it automatically. The sync row SHALL say the map is out of date and offer *Regenerate* to permitted users.

#### Scenario: Replacing the EPUB with a new edition
- **WHEN** a book's EPUB file is replaced and rescanned
- **THEN** positions stop mapping by sentence immediately, and the book is not queued until someone presses *Regenerate*

### Requirement: Only English books can be matched
Books whose language is not English SHALL not offer *Generate*, and their sync row SHALL say the language is not supported yet. The REST API SHALL refuse to queue them. A book with no recorded language SHALL be treated as English.

#### Scenario: A French audiobook and ebook pair
- **WHEN** Omnisync is on and a book's EPUB declares French
- **THEN** *Generate* isn't offered, and the sync row says the language isn't supported yet

### Requirement: Readers can see how a book is matched on the web
For a book with both formats, the web Files & Details tab SHALL say whether its formats are matched sentence by sentence, waiting to be matched, being matched (with progress), partly matched, out of date, or failed and why. The REST API's resume and alignment responses SHALL say when a position came from a map. The UI SHALL describe this in plain words, without terms such as "alignment", "CTC" or "media overlay".

#### Scenario: Map ready
- **WHEN** a reader opens the Files & Details tab of a book with a usable map
- **THEN** the sync row says the formats are matched sentence by sentence

#### Scenario: Map in progress
- **WHEN** the book's map is being generated
- **THEN** the sync row says sentences are being matched and shows how far along it is

#### Scenario: Partly matched
- **WHEN** less than 70% of the book's narrated text matched
- **THEN** the sync row says the book is partly matched, with the share that matched

### Requirement: Admins control Omnisync
An admin SHALL be able to turn Omnisync on and off from the Admin page. Turning it on SHALL fetch the model before any control is offered, and SHALL show download progress and any failure. Turning it off SHALL hide every generate control, cancel queued requests and stop the one running. Maps already made SHALL stay in use while it is off. The Admin page SHALL show the book being generated and how many are waiting.

#### Scenario: First enable
- **WHEN** an admin turns Omnisync on for the first time
- **THEN** the admin card shows the model downloading, and the generate controls appear once it is installed

#### Scenario: Model download fails
- **WHEN** the model cannot be downloaded or fails its checksum
- **THEN** the admin card says why, no generate control is offered, and every book keeps its current sync

#### Scenario: Turning Omnisync off mid-generation
- **WHEN** an admin turns Omnisync off while one map is generating and two are queued
- **THEN** the running generation stops, the queue is emptied, the controls disappear, and finished maps keep mapping by sentence

### Requirement: Older clients keep working
Responses SHALL keep reporting mapping confidence with the three values clients already decode. Any new information SHALL arrive in optional fields that older clients can ignore. An older client SHALL get sentence-level positions through the endpoints it already calls.

#### Scenario: Shipped iOS build reads a map-backed resume
- **WHEN** an iOS build from before this change asks for a cross-format resume on a book with a usable map
- **THEN** the response decodes, and the build jumps to the sentence-level position
