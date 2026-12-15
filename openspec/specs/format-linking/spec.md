# format-linking Specification

## Purpose

Linking a book's ebook to its audiobook so a reader's place carries between them: what linking turns on, the preview a reader checks before confirming, the choice a book with several audio files needs, following, and unlinking. It covers [web], [iOS] and [Android]. Where the entry point sits belongs to the book-files-tab capability.

## Requirements

### Requirement: Places stay separate until the reader links the formats
A book's ebook and audiobook SHALL keep separate places until the reader links them. A link SHALL be per book and per reader: linking, following and unlinking SHALL change nothing for anyone else. Opening the link surface, or closing it without confirming, SHALL change nothing.

#### Scenario: Looking without confirming
- **WHEN** a reader opens the link surface of an unlinked book and closes it without confirming
- **THEN** the book is still unlinked and each format keeps its own place

#### Scenario: Two readers of one book
- **WHEN** one reader links a book's formats
- **THEN** another reader's page for that book still shows it as not linked

### Requirement: [web] [Android] Linking is offered for an EPUB with an audiobook
On web and Android, linking SHALL be offered only for a book that holds both an EPUB and an audiobook.

#### Scenario: PDF and audiobook
- **WHEN** a web or Android reader opens the Files tab of a book holding a PDF and an M4B, and no EPUB
- **THEN** nothing on the tab offers to link them

### Requirement: [iOS] Linking is offered for any ebook with an audiobook
On iOS, linking SHALL be offered for a book that holds an audiobook and an ebook of any format.

#### Scenario: PDF and audiobook
- **WHEN** an iOS reader opens the Files tab of a book holding a PDF and an M4B
- **THEN** the link row is offered

### Requirement: One surface links, checks and unlinks
Linking SHALL happen on one surface titled "Position sync". It SHALL show, in order: a short introduction, the preview, the audio-file choice when the book has several audio files, the match note, and the actions. Every reader who can open the book SHALL be able to use it.

#### Scenario: Unlinked book with one audio file
- **WHEN** a reader opens the surface for an unlinked book with one audio file
- **THEN** it shows the introduction, the preview, the match note and "Looks right — sync positions", with no audio-file choice, no follow switch and no Unlink

### Requirement: The introduction says whether sync is on
For a book that is not linked, or whose link is stale, the introduction SHALL read "Check that the mapped position lands about where it should, then confirm. Sync stays off until you do, and you can unlink any time." For a linked book it SHALL read "Check that the mapped position lands about where it should. Confirm again after a change, or unlink any time."

#### Scenario: Linked book
- **WHEN** a reader opens the surface for a linked book whose files have not changed
- **THEN** the introduction does not say that sync is off

### Requirement: [web] The surface is a dialog on the book page
On web, the surface SHALL be a dialog over the book page, with "Unlink" (when linked), "Cancel" and "Looks right — sync positions" in its footer. The follow switch SHALL stay in the sync row and SHALL NOT be repeated in the dialog.

#### Scenario: Managing a linked book
- **WHEN** a web reader opens the dialog for a linked book
- **THEN** the footer offers Unlink, Cancel and "Looks right — sync positions", and the dialog has no follow switch

### Requirement: [iOS] [Android] The surface is a sheet over the book page
On iOS and Android, the surface SHALL be a bottom sheet. For a linked book the follow switch and Unlink SHALL sit under the confirm button. iOS SHALL offer "Not now" to leave without confirming; Android SHALL offer a close button in the title row.

#### Scenario: Linked book on a phone
- **WHEN** an iOS or Android reader opens the sheet for a linked book whose files have not changed
- **THEN** "Looks right — sync positions", "Follow the other format" and "Unlink" are offered, in that order

### Requirement: [Android] Wide screens show a centred dialog
On Android, from 600dp wide, the surface SHALL be a centred dialog at most 560dp wide, with the same content and no drag handle.

#### Scenario: Tablet
- **WHEN** an Android reader opens the surface on a screen 800dp wide
- **THEN** it opens as a centred dialog holding what the sheet would

### Requirement: The preview shows both formats as lanes
The preview SHALL draw one lane for the ebook and one for the audiobook, each the length of the whole book, with a tick where each chapter starts. A solid marker on the ebook lane SHALL show the reader's place, a solid marker on the audio lane SHALL show where they last listened, and a dashed marker with "≈" SHALL show where the reading place lands in the audio.

#### Scenario: Both places known
- **WHEN** a reader at 38% of the ebook who last listened at 3h 17m opens the surface
- **THEN** the ebook lane has a solid marker at 38%, and the audio lane has a solid marker at 3h 17m and a dashed marker at the mapped place

### Requirement: The preview names every marker with its value
Under the lanes, each marker drawn SHALL be named with its value: "You're reading" with a percentage, "Maps to the audio" with "≈" and a time, and "Last listened" with a time. A marker that is not drawn SHALL have no line. With neither place known, the surface SHALL say "Nothing to compare yet — read or listen a little first, and the positions will land on these lanes.", and the reader SHALL still be able to confirm.

#### Scenario: Only the ebook has been opened
- **WHEN** a reader who has read to 12% and never listened opens the surface
- **THEN** "You're reading" and "Maps to the audio" are listed and "Last listened" is not

#### Scenario: Neither format opened
- **WHEN** a reader who has opened neither format opens the surface
- **THEN** the lanes carry no markers, the "Nothing to compare yet" line shows, and confirming is offered

### Requirement: The preview can be read without seeing it
The lanes SHALL be one item to a screen reader, whose description gives the same names and values as the list under them. No state SHALL be told by colour alone.

#### Scenario: Screen reader on the lanes
- **WHEN** a screen reader reaches the lanes of a book being read at 38% and last heard at 3h 17m
- **THEN** it reads the reading place, the mapped place and the last-listened place as text

### Requirement: Each lane is labelled with what it measures
The ebook lane SHALL be labelled "Ebook · <count> chapters", or "Ebook · percent of text" when its chapters are not known. The audio lane SHALL be labelled "Audiobook · <length>" for one file, "Audiobook · <count> files · <length>" for several in sequence, and "Audiobook · <file name> · <length>" for one chosen narration.

#### Scenario: Ebook not measured yet
- **WHEN** the server has not measured the book's EPUB yet
- **THEN** the ebook lane reads "Ebook · percent of text" and has no ticks

### Requirement: The preview follows the choice on screen
The audio lane's length, ticks, markers and label SHALL follow the audio-file choice as it stands on the surface, whether or not it is saved. With narrations chosen, only the chosen file SHALL be drawn, and the last-listened marker SHALL show only when the reader last listened to that file.

#### Scenario: Choosing a narration
- **WHEN** a reader switches a book with two audio files from "One book, in sequence" to "Different narrations"
- **THEN** the audio lane redraws to the chosen file alone, with its name and length in the label

#### Scenario: Last heard in the other narration
- **WHEN** the chosen narration is not the file the reader last listened to
- **THEN** the audio lane has no last-listened marker

### Requirement: An unsaved choice is previewed as an estimate
While the choice on screen differs from the saved link, or from "One book, in sequence" when there is no link, the mapped marker SHALL be placed percent for percent, and the match note SHALL read "This preview is an estimate. The chapters of the files you've chosen are matched when you confirm."

#### Scenario: Switching away from the saved choice
- **WHEN** a reader whose book is linked in sequence with 22 chapters matched selects "Different narrations"
- **THEN** the note says the preview is an estimate and no chapter count is shown

#### Scenario: Switching back
- **WHEN** that reader selects "One book, in sequence" again
- **THEN** the note reads "22 of 24 chapters matched — jumps land chapter-accurately." again

### Requirement: The match note says how accurate a jump will be
For the saved choice, the note SHALL state the first that applies: the reader's own sync points set the mapping; chapters matched, with the count; the audio's chapter marks couldn't be aligned, so jumps are a percent-for-percent estimate; or the audio has no chapter marks, so jumps are a percent-for-percent estimate.

#### Scenario: Chapters matched
- **WHEN** 22 of the ebook's 24 chapters pair with the audio's
- **THEN** the note reads "22 of 24 chapters matched — jumps land chapter-accurately."

#### Scenario: The reader's sync points set the mapping
- **WHEN** no chapters pair and the reader has set sync points
- **THEN** the note reads "Using your sync points — the audiobook's chapters didn't line up with the book's, so they're set aside.", and never "0 of 24 chapters matched"

#### Scenario: Marks that don't align
- **WHEN** the audio has chapter marks that don't pair with the ebook's and there are no sync points
- **THEN** the note reads "The audio's chapter marks couldn't be aligned with this ebook — the mapping is a straight percent-for-percent estimate, so jumps land close, not exact."

#### Scenario: No marks
- **WHEN** the audio has no chapter marks and there are no sync points
- **THEN** the note reads "No chapter marks in the audio — the mapping is a straight percent-for-percent estimate, so jumps land close, not exact."

### Requirement: A book with several audio files asks how they fit together
For a book with more than one audio file, the surface SHALL say "This book has <count> audio files" and offer "One book, in sequence" and "Different narrations", with the saved choice selected, or "One book, in sequence" when there is none. A book with one audio file SHALL NOT be asked.

#### Scenario: First time on a three-file book
- **WHEN** a reader opens the surface for an unlinked book with three audio files
- **THEN** "This book has 3 audio files" shows and "One book, in sequence" is selected

### Requirement: Narrations ask which file to sync
With "Different narrations" selected, the surface SHALL list the audio files by file name and length, not by folder path, with exactly one selected: the saved one, or the first when none is saved or the saved one is no longer in the book. Positions SHALL sync with that file only.

#### Scenario: Saved narration was deleted
- **WHEN** the narration a link was confirmed with is no longer in the book
- **THEN** the first file is selected and the audio lane shows it

#### Scenario: File in a folder
- **WHEN** an audio file is stored as "Frank Herbert/Dune/Dune (Full Cast).m4b"
- **THEN** it is listed as "Dune (Full Cast).m4b"

### Requirement: Confirming links the formats
"Looks right — sync positions" SHALL save the link with the choice on screen, reading "Saving…" while it runs and starting no second save. When it succeeds, the surface SHALL close and the book page SHALL show the book as linked. When it fails, the surface SHALL stay open with the reason and the reader's choice kept.

#### Scenario: Linking a three-file book
- **WHEN** a reader confirms "One book, in sequence" for a book with three audio files
- **THEN** the surface closes and the book page shows the formats as linked

#### Scenario: Confirm fails
- **WHEN** the server cannot save the link
- **THEN** the surface stays open and says why, the choice is kept, and the book is still not linked

### Requirement: The first link turns following on and later ones keep the setting
Linking a book that has no link SHALL turn following on. Confirming an existing link again, stale or not, SHALL keep the reader's follow setting.

#### Scenario: First link
- **WHEN** a reader links a book for the first time
- **THEN** following is on

#### Scenario: Confirming again with following off
- **WHEN** a reader who turned following off confirms the link again
- **THEN** following is still off

#### Scenario: Linking again after unlinking
- **WHEN** a reader with following off unlinks a book and links it again
- **THEN** following is on

### Requirement: Sync points survive only an unchanged link
Confirming again SHALL keep the reader's sync points when the audio files, the choice and the chosen narration are all unchanged, and SHALL discard them otherwise, because they were measured on the old audio.

#### Scenario: Confirming without a change
- **WHEN** a reader with three sync points confirms the same choice again and the files have not changed
- **THEN** the three sync points still apply

#### Scenario: Changing the narration
- **WHEN** a reader with sync points confirms a different narration
- **THEN** the sync points are gone

### Requirement: Following can be turned off without unlinking
A linked book SHALL offer a "Follow the other format" switch. On, opening one format picks up where the other left off; off, the link and the sync points are kept and the jumps stop. The surface holding the switch SHALL say that turning it off is not unlinking. The switch SHALL NOT be offered while the link is stale.

#### Scenario: Turning following off
- **WHEN** a reader turns following off
- **THEN** the book is still shown as linked, and opening either format no longer jumps to the other's place by itself

#### Scenario: Stale link
- **WHEN** the link is stale
- **THEN** no follow switch is offered

### Requirement: A follow change settles before it can change again
While a follow change is being saved, the switch SHALL NOT take another change. When the save fails, the switch SHALL show the setting still saved, with the reason beside it.

#### Scenario: Follow change fails
- **WHEN** a reader turns following off and the server cannot save it
- **THEN** the switch reads on again and the reason shows beside it

### Requirement: A link goes stale when the audio files change
When the book's audio files are added, removed, replaced or reordered after linking, the link SHALL be stale: sync is paused, neither format jumps, and the surface SHALL say "The audio files changed since you linked — sync is paused, and the alignment re-checks when you confirm again." in place of the match note. Confirming again SHALL resume sync.

#### Scenario: An audio file is replaced
- **WHEN** a linked book's audio file is replaced and the reader opens the surface
- **THEN** the surface says sync is paused, and the mapped marker is placed percent for percent

#### Scenario: Confirming a stale link
- **WHEN** the reader confirms again
- **THEN** the book is linked to the new files and sync resumes

### Requirement: Unlinking asks first
Unlink SHALL be offered only for a book with a link, stale or not. Choosing it SHALL ask before anything changes: "Your ebook and audiobook will keep separate places again." followed, when the reader has set sync points, by how many are discarded. The reader SHALL be offered "Keep linked" and "Unlink".

#### Scenario: Link with sync points
- **WHEN** a reader with three sync points chooses Unlink
- **THEN** they are told "Your ebook and audiobook will keep separate places again. The 3 sync points you set are discarded."

#### Scenario: Link without sync points
- **WHEN** a reader with no sync points chooses Unlink
- **THEN** they are asked without any mention of sync points

#### Scenario: Keeping the link
- **WHEN** the reader chooses "Keep linked"
- **THEN** nothing changes and they are back on the surface

### Requirement: Unlinking separates the formats and keeps both places
Confirming Unlink SHALL remove the link and its sync points, close the surface and show the book as not linked. The ebook's place and the audiobook's place SHALL each stay where they are. When unlinking fails, the surface SHALL stay open with the reason and the book SHALL still be linked.

#### Scenario: Places after unlinking
- **WHEN** a reader at 38% of the ebook and 3h 17m of the audiobook unlinks them
- **THEN** the ebook still opens at 38% and the audiobook at 3h 17m

#### Scenario: Unlink fails
- **WHEN** the server cannot remove the link
- **THEN** the reader is told why and the book is still shown as linked

### Requirement: Setting a sync point can link a one-file book
For a book with one audio file that has no link or a stale one, setting a sync point in the reader or the player SHALL link the formats, with no confirmation, turning following on when there was no link. For a book with several audio files it SHALL NOT link them: the reader has to confirm on the link surface first.

#### Scenario: First sync point on a one-file book
- **WHEN** a reader sets a sync point in an unlinked book with one audio file
- **THEN** the book is linked, following is on, and the link surface offers Unlink

#### Scenario: Sync point on a three-file book
- **WHEN** a reader sets a sync point in an unlinked book with three audio files
- **THEN** no sync point is saved and the book is still not linked

### Requirement: Linking needs a connection
Confirming, changing follow and unlinking SHALL be sent straight away or not at all: nothing SHALL be kept to send later. A change that gets no answer SHALL be reported as failed.

#### Scenario: Connection lost while confirming
- **WHEN** the connection drops while a link is being confirmed
- **THEN** the reader is told it failed, and nothing is sent when the connection returns

### Requirement: [iOS] [Android] The sheet says when linking is unavailable offline
On iOS and Android, while the device is offline, the confirm button, the follow switch and Unlink SHALL be disabled, and the sheet SHALL say "You're offline. Linking needs a connection." They SHALL become available again when the connection returns, without reopening the sheet.

#### Scenario: Going offline with the sheet open
- **WHEN** the device goes offline while the sheet is open
- **THEN** every action but leaving is disabled and the offline line shows

#### Scenario: Coming back online
- **WHEN** the connection returns
- **THEN** the actions are available again and the reader's choice is kept

### Requirement: The surface says when it can't load
While the surface loads it SHALL show that it is loading, and SHALL NOT show the book as unlinked. When loading fails it SHALL say so and offer to try again, and SHALL NOT offer to confirm or unlink.

#### Scenario: Load fails
- **WHEN** the surface cannot load the book's alignment
- **THEN** it says so with a retry, and no confirm button is shown

### Requirement: [Android] Leaving with an unsaved choice asks first
On Android, closing the sheet by any means after changing the audio-file choice, without confirming, SHALL ask whether to discard the change. With no change, the sheet SHALL close at once. While a confirm or unlink is running, the sheet SHALL NOT close.

#### Scenario: Swiping away a changed choice
- **WHEN** an Android reader selects "Different narrations" and swipes the sheet down
- **THEN** they are asked whether to discard the change, and the sheet stays if they decline

#### Scenario: Swiping away unchanged
- **WHEN** an Android reader opens the sheet, changes nothing and presses Back
- **THEN** the sheet closes at once
