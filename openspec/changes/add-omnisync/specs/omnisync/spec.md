# Spec Delta

## Purpose

Lets a reader move between a book's ebook and its audiobook and land on the same word, using a map an admin asks the server to prepare for one of the book's ebook files and one of its audio sources. Version 1 ships on the web; the iOS and Android apps don't offer it.

## ADDED Requirements

### Requirement: Reading resumes the audiobook on the same word
When a reader has linked a book's formats and the book has a usable map, the position the audiobook resumes at from a newer reading position SHALL be the start of the word that position falls in. The audio SHALL start no later than that word is spoken and no more than 1 second before it. This binds the web client and the REST API's cross-format resume. Follow mode still decides whether the jump is applied or offered.

#### Scenario: Follow mode on
- **WHEN** a reader with follow mode on reads to the middle of a sentence in chapter 12 and then opens the audiobook
- **THEN** playback starts at the word the reading position is on, without asking

#### Scenario: Follow mode off
- **WHEN** a reader with follow mode off reads to a word and then opens the audiobook
- **THEN** the player offers to jump, and accepting starts playback at that word

#### Scenario: Position on a word boundary
- **WHEN** the reading position is the first character of a word
- **THEN** playback starts at that word, not the one before it

### Requirement: Listening resumes the ebook on the same word
When a reader has linked a book's formats and the book has a usable map, the position the ebook resumes at from a newer listening position SHALL be the word being spoken at that moment. The web reader SHALL open on the page containing it. The REST API SHALL return that word's position, as a CFI when one is requested. Follow mode decides whether the jump is applied or offered.

#### Scenario: Paused mid-sentence
- **WHEN** a reader pauses the audiobook partway through a sentence and opens the ebook
- **THEN** the reader opens on the page containing the word being spoken when playback paused

#### Scenario: Paused in the silence between sentences
- **WHEN** the listening position falls in the pause after one sentence and before the next
- **THEN** the ebook resumes at the first word of the sentence that follows the pause

### Requirement: Synced devices follow on their next sync
For a book whose formats are linked with follow mode on, a Kobo or KOReader device SHALL receive, on its next sync, the ebook position of the word a newer listening position is in, as precisely as the device's existing position format can express it. Devices SHALL need no new software.

#### Scenario: Listening then picking up a Kobo
- **WHEN** a reader listens to chapter 5 on the web player, stops mid-chapter, and syncs their Kobo
- **THEN** the Kobo opens the book at the position holding the word where listening stopped

#### Scenario: Listening then picking up KOReader
- **WHEN** a reader listens on the web player, stops mid-chapter, and opens the book on a KOReader that syncs progress with the server
- **THEN** KOReader's next pull returns the position holding the word where listening stopped

#### Scenario: Reading on KOReader then listening
- **WHEN** a reader's KOReader pushes a position through progress sync and the reader then opens the audiobook on the web
- **THEN** playback resumes at the word KOReader reported

### Requirement: Immersive reading starts the audio at the reader's word
On the web, opening immersive reading for a book with a usable map SHALL start the audio at the word the reading position falls in.

#### Scenario: Opening immersive reading mid-chapter
- **WHEN** a reader whose ebook position is mid-chapter opens immersive reading
- **THEN** the docked audio starts at the word the reader is on

### Requirement: The iOS and Android apps don't support Omnisync in version 1
The iOS and Android apps SHALL offer no Omnisync controls, no Omnisync status and no offline map in version 1, and SHALL need no change for this release. Their online cross-format resume SHALL keep calling the existing endpoint, which returns whatever position the server maps, map-backed or not. Switching formats offline on iOS SHALL behave as it does today.

#### Scenario: iOS book with a map
- **WHEN** a reader opens a book with a usable map in the iOS app
- **THEN** the app shows no Omnisync status or action

#### Scenario: iOS online resume on a mapped book
- **WHEN** a linked reader on iOS, online, opens the audiobook after reading on the web
- **THEN** the app jumps to the position the server returns, which is the matched word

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
- **THEN** once the map is ready, positions map by word and the sync points are kept

#### Scenario: Map removed
- **WHEN** the book's map is removed or goes out of date
- **THEN** positions map through the reader's declared sync points again

### Requirement: Text and audio with no counterpart map to the nearest matched word
Text the audiobook does not narrate, such as front matter, footnotes or appendices, SHALL map to the start of the next matched word. If no word follows, it SHALL map to the end of the audio. Audio with no text, such as credits, music or intros, SHALL map to the next matched word. A word the map could not match SHALL map to the next matched word. A position SHALL never map to text or audio the map did not match.

#### Scenario: Reading the copyright page
- **WHEN** the reading position is on the copyright page, which is not narrated, and the reader opens the audiobook
- **THEN** playback starts at the first narrated word after that page

#### Scenario: Listening to the opening credits
- **WHEN** the listening position is in the publisher's opening credits and the reader opens the ebook
- **THEN** the ebook opens at the first word the audio narrates

#### Scenario: Reading an unnarrated appendix
- **WHEN** the reading position is in an appendix after the last narrated word
- **THEN** the mapped audio position is the end of the audiobook

#### Scenario: An unmatched word
- **WHEN** the reading position is on a word the map could not match
- **THEN** playback starts at the next matched word

### Requirement: Books without a usable map keep today's sync
A book SHALL map positions through the existing tiers, exactly as before this change, when it has no usable map. That is the case when it has never been matched, or its map is queued, running, failed or out of date.

#### Scenario: Map still being made
- **WHEN** a linked reader switches formats while the book's map is being generated
- **THEN** the position maps by matched chapters or percentage, as it did before this change

### Requirement: Matching picks up again after a cut
When the audio leaves out a stretch of the ebook's text, matching SHALL find where the audio picks up and continue from there, so the words after the cut can still match. The text the audio left out SHALL count as unmatched.

#### Scenario: Pages cut from a chapter
- **WHEN** a recording leaves out three pages from the middle of chapter 9
- **THEN** the words after the cut match, and the three pages are unmatched

#### Scenario: A whole chapter cut
- **WHEN** a recording leaves out chapter 14 entirely
- **THEN** matching picks up again at chapter 15

### Requirement: Matching doesn't depend on chapter labels
Matching SHALL find its place from the words spoken, and SHALL NOT depend on the audio's chapter marks agreeing with the ebook's chapters.

#### Scenario: Audio numbers its front matter
- **WHEN** an audiobook labels its credits and prologue "Chapter 1" to "Chapter 3", so the book's chapter 1 is its "Chapter 4"
- **THEN** the book's chapter 1 matches the audio of "Chapter 4"

#### Scenario: Tracks labelled as chapters
- **WHEN** a 32-chapter book's recording is 12 tracks labelled "Chapter 1" to "Chapter 12"
- **THEN** every chapter the recording narrates matches where it is spoken

### Requirement: A map is judged on its text and its audio
Text matched SHALL be the share of the ebook's narrated words the map matched, leaving out a trailing run of whole documents with almost none of their words matched, up to 15% of the narrated words. Audio matched SHALL be the share of the audio, in 30-second stretches, holding a matched word. A generation SHALL fail, with a reason giving the share, when audio matched is below 80% or text matched is below 50%, and SHALL NOT be used.

#### Scenario: Wrong pair picked
- **WHEN** an admin generates a map for an EPUB and an audiobook of different books, and 4% of the words match
- **THEN** the map fails, the sync row says it couldn't match and that only 4% of the text lined up, and readers keep today's sync

#### Scenario: Audio that doesn't follow the text
- **WHEN** 70% of the text matches but only 60% of the audio holds a matched word
- **THEN** the map fails, and the sync row says only 60% of the audio lined up

#### Scenario: Ebook-only text at the end
- **WHEN** the ebook ends with a bonus chapter and acknowledgments the audiobook doesn't narrate, 10% of its words, and the rest matches 96%
- **THEN** text matched leaves that text out, and the map is used as matched word by word

#### Scenario: Regenerating below the floor
- **WHEN** an admin regenerates a book whose map is ready, and the new run matches only 40% of the text
- **THEN** the new run fails and the previous map stays in use

### Requirement: A recording that stops early fails
When the trailing run of documents with almost none of their words matched holds more than 15% of the narrated words, the generation SHALL fail with a reason that says where the audio ends, and SHALL NOT be used.

#### Scenario: Recording that stops early
- **WHEN** a map's audio ends 80% of the way through the ebook and the text it covers matches 97%
- **THEN** the map fails, the sync row says the audio ends at 80% of the text, and readers keep today's sync

### Requirement: An abridged recording gives a partial map
A map that passes with text matched below 90% SHALL be used as an abridged map, at once and without an admin's approval. The sync row SHALL say it is abridged and give the share of the text matched. A map at 90% or above SHALL be called matched word by word.

#### Scenario: Dramatized recording
- **WHEN** a full-cast dramatization leaves out a third of the ebook's narration, and 64% of the text and 91% of the audio match
- **THEN** the map is used, and the sync row says the formats are matched, abridged, with 64% of the text

#### Scenario: Abridged recording
- **WHEN** a map's audio skips sections of the ebook and 84% of the words match
- **THEN** the map is used as an abridged map

### Requirement: Gaps in a map
In a map with 90% or more of its text matched, a position in an unmatched stretch that holds a whole chapter SHALL map through the existing tiers for that stretch. In an abridged map, a position in an unmatched stretch of any length SHALL map to the next matched word, as any unmatched word does.

#### Scenario: Short gap in a usable map
- **WHEN** a map reaches 96% of the text and its audio skips one long chapter the ebook contains
- **THEN** the map is used, positions in matched chapters map by word, and positions in the skipped chapter map through the existing tiers

#### Scenario: Chapter cut from an abridged map
- **WHEN** an abridged map's audio leaves out chapter 14, and a reader reading chapter 14 opens the audiobook
- **THEN** playback starts at the first matched word of chapter 15

### Requirement: Maps are generated only when an admin asks
A map SHALL be generated only when an admin completes the *Generate* (or *Regenerate*) flow for that book in the **Files & Details** tab of the web book page. Nothing else SHALL start generation: not a scan, a new or changed file, a link being confirmed, a server restart, a model change, or the admin turning Omnisync on.

#### Scenario: Turning Omnisync on with an existing library
- **WHEN** an admin turns Omnisync on for a library of 300 books, 120 of which have both formats
- **THEN** no map is generated until an admin asks for one

#### Scenario: Adding the audiobook to an existing ebook
- **WHEN** a scan adds an audiobook to a book that already had its EPUB
- **THEN** no map is generated, and the book's Files & Details tab offers *Generate* to admins

#### Scenario: Confirming a link
- **WHEN** a reader links a book's ebook and audiobook
- **THEN** no map is generated

#### Scenario: Generating a map
- **WHEN** an admin completes the *Generate* flow on a book with both formats
- **THEN** the book is queued, and its sync row shows it waiting, then its progress, then the result

### Requirement: Only admins can generate or remove a map
The Files & Details tab SHALL show *Generate*, *Cancel*, *Regenerate* and *Remove* only to admins, and only while Omnisync is turned on, its model is installed, and the book has both an EPUB and an audiobook. The REST API SHALL refuse generate, regenerate and remove requests from anyone else, and nothing SHALL change.

#### Scenario: Omnisync off
- **WHEN** Omnisync is off and an admin opens a book's Files & Details tab
- **THEN** no generate control is shown

#### Scenario: A reader who isn't an admin
- **WHEN** a user who isn't an admin opens Files & Details while Omnisync is on
- **THEN** no generate control is shown, and a direct REST request to generate answers 403 with nothing queued

### Requirement: An admin picks the ebook file and audio for a map
*Generate* SHALL open a flow listing the book's EPUB files and its audio sources, where the admin picks exactly one of each. The audio sources SHALL be each audio file on its own and, when the book has more than one audio file, *All files, played in order*. No other combination of audio files SHALL be offered, and the REST API SHALL refuse any pair outside these choices.

#### Scenario: Opening the flow
- **WHEN** an admin presses *Generate* on a book with two EPUBs and three audio files
- **THEN** the flow lists both EPUBs and four audio choices (*All files, played in order*, and each of the three files), with nothing selected and generation unavailable

#### Scenario: Choosing a pair
- **WHEN** the admin selects one EPUB and *All files, played in order*, then confirms
- **THEN** a map for that EPUB over the three files in order is queued

#### Scenario: A book with one audio file
- **WHEN** an admin presses *Generate* on a book with a single audio file
- **THEN** the audio side lists that file alone, with no *All files* choice

#### Scenario: A pair outside the choices
- **WHEN** a REST request to generate names an audio file from another book
- **THEN** the request is refused and nothing is queued

### Requirement: The admin's choice is the only source of a map's files
The generate flow SHALL open with nothing selected, and SHALL NOT start generation until one ebook file and one audio source are selected. The server SHALL NOT choose a map's files from any reader's link or from the book's served file. Before the admin confirms, the flow SHALL say that generation can take an hour or more and that one book is matched at a time.

#### Scenario: Nothing picked yet
- **WHEN** an admin opens the generate flow and picks only an EPUB
- **THEN** generation can't be started yet

#### Scenario: Confirming shows the cost
- **WHEN** an admin has picked an EPUB and an audio source
- **THEN** the flow says that matching can take an hour or more, and that one book is matched at a time, before the admin confirms

#### Scenario: Regenerating
- **WHEN** an admin presses *Regenerate* on a book with a map
- **THEN** the same flow opens with the current map's ebook file and audio source selected, and the admin can keep or change them before confirming

### Requirement: A map serves only readers on its pair
A book SHALL have at most one map in version 1, covering one EPUB file and one audio source. A reader's position SHALL map through it only when the position comes from the map's EPUB file and the reader's link plays exactly the map's audio: all of the book's audio files in order for a map over *All files*, or that single file for a map over one file. Every other reader of the book SHALL map through the existing tiers.

#### Scenario: Reader on the mapped pair
- **WHEN** the map covers the first EPUB with all three audio files in order, and a reader linked in sequence reads that EPUB and opens the audiobook
- **THEN** playback starts at the matched word

#### Scenario: Reader on another EPUB
- **WHEN** the map covers the first EPUB and a linked reader reads the second EPUB, then opens the audiobook
- **THEN** the position maps through the existing tiers

#### Scenario: Reader on another narration
- **WHEN** the map covers narration A's single file and a reader has linked the book with narration B as their narration
- **THEN** the position maps through the existing tiers

#### Scenario: Map over one file, reader linked in sequence
- **WHEN** the map covers one audio file of three and a reader has linked all the files in sequence
- **THEN** the position maps through the existing tiers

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
- **WHEN** an admin regenerates a book whose map is ready
- **THEN** positions keep mapping by word through the old map until the new one finishes

#### Scenario: Regenerating with a different pair
- **WHEN** an admin regenerates a book's map and picks a different audio source
- **THEN** readers on the old pair keep the old map until the new one is ready, and from then on only readers on the new pair map by word

### Requirement: An admin can remove a book's map
Pressing *Remove* SHALL delete the book's map. The book SHALL then map through the existing tiers until an admin generates a map again. While a book's generation is queued or running, the sync row SHALL offer *Cancel*, which SHALL stop it and take it out of the queue, and SHALL leave a map the book already has in use.

#### Scenario: Removing a bad map
- **WHEN** an admin removes a book's map
- **THEN** positions map through the existing tiers, and nothing regenerates the map on its own

#### Scenario: Cancelling a queued request
- **WHEN** an admin presses *Cancel* while a book's generation is waiting in the queue
- **THEN** the request leaves the queue and no map is generated

#### Scenario: Cancelling a regeneration
- **WHEN** an admin presses *Cancel* while a book with a usable map is being regenerated
- **THEN** the regeneration stops, and positions keep mapping by word through the existing map

### Requirement: A map stops being used when its own files change
When the map's EPUB file, or any audio file the map covers, changes after the map was made, the map SHALL stop being used at once. A map over *All files* SHALL also stop being used when an audio file is added to or removed from the book. A change to a file the map doesn't cover SHALL NOT affect it. Nothing SHALL regenerate a map automatically. The sync row SHALL say the map is out of date and offer *Regenerate* to admins.

#### Scenario: Replacing the EPUB with a new edition
- **WHEN** the map's EPUB file is replaced and rescanned
- **THEN** positions stop mapping by word immediately, and the book is not queued until an admin presses *Regenerate*

#### Scenario: Adding a second narration to a single-file map
- **WHEN** the map covers narration A's single file and a scan adds narration B's file
- **THEN** the map stays usable for readers whose link plays narration A

#### Scenario: Adding a file to an all-files map
- **WHEN** the map covers all of a book's audio files in order and a scan adds another audio file
- **THEN** the map stops being used and the sync row says it is out of date

### Requirement: Only English books can be matched
Books whose language is not English SHALL not offer *Generate*, and their sync row SHALL say the language is not supported yet. The REST API SHALL refuse to queue them. A book with no recorded language SHALL be treated as English.

#### Scenario: A French audiobook and ebook pair
- **WHEN** Omnisync is on and a book's EPUB declares French
- **THEN** *Generate* isn't offered, and the sync row says the language isn't supported yet

### Requirement: Readers can see how a book is matched on the web
For a book with both formats, the web Files & Details tab SHALL say whether its formats are matched word by word, matched but abridged (with the share of the text), waiting to be matched, being matched (with progress), out of date, or failed and why. The REST API's resume and alignment responses SHALL say when a position came from a map. The UI SHALL describe this in plain words, without terms such as "alignment", "CTC" or "media overlay".

#### Scenario: Map ready
- **WHEN** a reader opens the Files & Details tab of a book with a usable map
- **THEN** the sync row says the formats are matched word by word

#### Scenario: Map in progress
- **WHEN** the book's map is being generated
- **THEN** the sync row says the book is being matched and shows how far along it is

#### Scenario: Abridged map
- **WHEN** a reader opens the Files & Details tab of a book whose map matched 64% of the text
- **THEN** the sync row says the formats are matched, abridged, with 64% of the text

#### Scenario: Too little matched
- **WHEN** a book's map failed because 41% of its words matched
- **THEN** the sync row says the formats couldn't be matched and that 41% of the text lined up

### Requirement: The sync row names the mapped pair
When a book has a map, the web Files & Details sync row SHALL name the ebook file and the audio the map covers, so a reader on another pair can see why their book isn't matched word by word.

#### Scenario: Reader on an unmapped narration
- **WHEN** a book's map covers narration A's file and a reader of narration B opens Files & Details
- **THEN** the sync row names the mapped EPUB and narration A's file

### Requirement: Admins control Omnisync
An admin SHALL be able to turn Omnisync on and off from the Admin page. Turning it on SHALL fetch the model before any control is offered, and SHALL show download progress and any failure. After a failed download the Admin page SHALL offer to try again. Turning it off SHALL hide every generate control, cancel queued requests and stop the one running. Maps already made SHALL stay in use while it is off. The Admin page SHALL show the book being generated and how many are waiting.

#### Scenario: First enable
- **WHEN** an admin turns Omnisync on for the first time
- **THEN** the admin card shows the model downloading, and the generate controls appear once it is installed

#### Scenario: Model download fails
- **WHEN** the model cannot be downloaded or fails its checksum
- **THEN** the admin card says why and offers *Try again*, no generate control is offered, and every book keeps its current sync

#### Scenario: Turning Omnisync off mid-generation
- **WHEN** an admin turns Omnisync off while one map is generating and two are queued
- **THEN** the running generation stops, the queue is emptied, the controls disappear, and finished maps keep mapping by word

### Requirement: Older clients keep working
Responses SHALL keep reporting mapping confidence with the three values clients already decode. Any new information SHALL arrive in optional fields that older clients can ignore. An older client SHALL get word-level positions through the endpoints it already calls.

#### Scenario: Shipped iOS build reads a map-backed resume
- **WHEN** an iOS build from before this change asks for a cross-format resume on a book with a usable map
- **THEN** the response decodes, and the build jumps to the word-level position
