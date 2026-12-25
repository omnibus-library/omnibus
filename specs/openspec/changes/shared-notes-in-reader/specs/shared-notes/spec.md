# Spec Delta

## ADDED Requirements

### Requirement: Shared highlights have no replies
Shared highlights SHALL be one-way. There SHALL be no replies to a highlight or its note, no likes, and no notification when someone shares one. Binds: web, iOS.

#### Scenario: Reading a clubmate's note
- **WHEN** a member opens a clubmate's highlight in the EPUB reader, on the book page or on the club page
- **THEN** there is no way to reply to it or like it

### Requirement: The EPUB reader marks shared highlights on its screen
A highlight is shared with a reader when it is shared with a club they belong to or with everyone, whether or not its author wrote a note on it. The EPUB reader SHALL mark every highlight shared with the reader that their "Others' highlights" choice includes when its passage is on the screen, whether or not the reader's saved position has passed it. A mark SHALL look different from the reader's own highlights. A private highlight SHALL never be marked for anyone but its author. Binds: web, iOS.

#### Scenario: A clubmate's highlight on the page
- **WHEN** a member turns to a page holding a passage a clubmate shared with their club
- **THEN** the passage is marked

#### Scenario: A highlight on the next page
- **WHEN** the next page holds a shared highlight
- **THEN** nothing on the current page shows it, and the EPUB reader marks it once the reader turns to that page

#### Scenario: Jumping ahead
- **WHEN** a reader at 30% jumps to the last chapter
- **THEN** the shared highlights on the screen there are marked

#### Scenario: A private highlight
- **WHEN** another reader highlighted the passage on screen without sharing it
- **THEN** nothing marks it

### Requirement: The EPUB reader receives no highlight past its screen
The EPUB reader SHALL receive only the shared highlights at or before the end of its screen, or at or before the reader's saved position when that is further on. A highlight past both SHALL never reach the reader's device. Binds: REST API, web, iOS.

#### Scenario: Highlights later in the chapter
- **WHEN** a reader's screen ends at 45.2% of the book, their saved position is 45.0%, and a clubmate's highlight is stored at 46%
- **THEN** the reader's device never receives that highlight

### Requirement: Every mark looks the same
Every mark SHALL be the same dotted line in one neutral colour that suits the reading theme, whatever colour the highlight's author chose and however many readers highlighted the words. Binds: web, iOS.

#### Scenario: Highlights in different colours
- **WHEN** one clubmate's highlight is rose and another's is blue
- **THEN** both dotted lines are the same neutral colour

#### Scenario: Three readers on the same words
- **WHEN** three readers shared highlights on the same sentence
- **THEN** the sentence carries one dotted line, drawn as for a single highlight

### Requirement: Overlapping highlights draw as one line
Where shared highlights overlap, or one starts at the word after another ends in the same paragraph, the EPUB reader SHALL draw one unbroken dotted line under all their words. Highlights that only meet at a paragraph break SHALL each carry their own line. Dotted lines SHALL never stack. Binds: web, iOS.

#### Scenario: Two highlights that partly overlap
- **WHEN** one highlight covers sentences 1 and 2, and another covers sentences 2 and 3
- **THEN** one unbroken line runs under all three sentences

#### Scenario: Two highlights that touch
- **WHEN** one highlight ends at the last word of sentence 1, and another starts at the first word of sentence 2
- **THEN** one unbroken line runs under both sentences

#### Scenario: Two highlights either side of a paragraph break
- **WHEN** one highlight ends at the last word of a paragraph, another starts at the first word of the next, and none runs across the break
- **THEN** each carries its own line, and a tap on one lists only that line's highlights

#### Scenario: Two highlights apart
- **WHEN** one highlight covers sentence 1, another covers sentence 3, and none covers sentence 2
- **THEN** sentences 1 and 3 each carry their own line

### Requirement: Marks show over the reader's own highlights
Marks SHALL be drawn over the reader's own highlights, with or without a note. On iOS, the dotted line SHALL stay readable beside the solid line under a highlight that has a note. Shared highlights SHALL never change how the reader's own highlights look. Binds: web, iOS.

#### Scenario: A clubmate's highlight under the reader's note
- **WHEN** a clubmate's highlight covers words the reader highlighted and wrote a note on
- **THEN** the dotted line shows there, and on iOS the reader's solid line shows too

### Requirement: Selecting text works over a mark
Readers SHALL be able to select words on a dotted line, and highlight them, in the same way as any other words. Holding on a dotted line on a touch screen, and dragging across it or double-clicking it with a mouse, SHALL select text rather than open the list. Binds: web, iOS.

#### Scenario: Highlighting what a clubmate highlighted
- **WHEN** a reader holds on a word on a clubmate's dotted line on iOS, or drags across the line on the web
- **THEN** the words are selected and the usual selection menu opens, not the list

#### Scenario: Double-clicking a word
- **WHEN** a web reader double-clicks a word on a dotted line
- **THEN** the word is selected and no list is open

#### Scenario: Both highlights on the same words
- **WHEN** the reader picks a colour for the selected words
- **THEN** the words show the reader's colour with the dotted line still under them

### Requirement: A tap lists every highlight on the line
Tapping a dotted line SHALL list every shared highlight on that line and no other. The whole line SHALL be tinted while the list is open. Each listed note SHALL show its author and its audience, which is "Everyone" or the clubs it is shared with that the reader belongs to. A note the assistant wrote SHALL carry the assistant mark. Binds: web, iOS.

#### Scenario: Tapping one end of an overlap
- **WHEN** one highlight covers sentences 1 and 2, another covers sentences 2 and 3, and the reader taps sentence 1
- **THEN** both are listed, and all three sentences are tinted

#### Scenario: A phrase inside a highlighted paragraph
- **WHEN** one highlight covers a paragraph, another covers a phrase in it, and the reader taps the paragraph outside the phrase
- **THEN** both are listed

#### Scenario: Two lines on the page
- **WHEN** a page carries two separate dotted lines and the reader taps one
- **THEN** only the highlights on that line are listed

### Requirement: Listed notes are grouped by passage
Notes on the same passage SHALL be listed together, newest first. When the list holds notes on more than one passage, each passage SHALL be quoted once above its notes, from the earliest start to the latest end of its highlights. Passages under the tap SHALL come first, then the others, each in reading order. When every note is on one passage, the list SHALL NOT quote it. Binds: web, iOS.

#### Scenario: The passage under the tap
- **WHEN** a line holds notes on sentences 1 and 2 and on sentences 2 and 3, and the reader taps sentence 3
- **THEN** the note on sentences 2 and 3 comes first, under those words, and the other follows under its own

#### Scenario: Four notes on two passages
- **WHEN** a line holds three notes on one passage and one on another
- **THEN** each passage is quoted once, with its notes under it

#### Scenario: Every note on one passage
- **WHEN** a line holds three notes on the same sentence
- **THEN** the three are listed with no quoted words

### Requirement: Nearly the same highlights are one passage
Two highlights SHALL count as the same passage when they start within three words of each other, end within three words of each other, and share at least half the words of the longer one. Each highlight SHALL be compared with the oldest highlight in the passage. Binds: web, iOS.

#### Scenario: One word apart
- **WHEN** two readers write notes on the same sentence, and one highlight leaves out its first word
- **THEN** both notes are listed under one passage

#### Scenario: Four words apart
- **WHEN** one highlight starts four words after another and both end together
- **THEN** each note is listed under its own passage

#### Scenario: One word inside a phrase
- **WHEN** one reader writes a note on a single word, and another on the seven-word phrase around it
- **THEN** each note is listed under its own passage

### Requirement: Readers without a note share one line
Shared highlights with no note SHALL be listed after the notes as one line of names, whatever words they cover. The line SHALL name up to three readers, then how many others there are. It SHALL name each reader once, and SHALL leave out anyone whose note is already listed. Binds: web, iOS.

#### Scenario: Highlights without notes
- **WHEN** a line holds two notes, and Omar, Priya and Jonah highlighted it without writing one
- **THEN** the two notes are listed, followed by one line naming Omar, Priya and Jonah

#### Scenario: Nobody wrote a note
- **WHEN** nobody wrote a note on the tapped line's words
- **THEN** the list is only the line of names

### Requirement: The reader's own part of the list stays in view
When the tapped word is in the reader's own highlight, the list SHALL end with the reader's own note, when there is one. On iOS, that highlight's colours and actions SHALL follow. When the list is too long for the screen, other readers' notes SHALL scroll while the reader's own part stays in view. Binds: web, iOS.

#### Scenario: Eight readers on the reader's highlight on iOS
- **WHEN** a reader taps their own highlight that has a note, and eight other readers highlighted it
- **THEN** the reader's note, colours and actions show without scrolling, and the other notes scroll above them

#### Scenario: The reader's note on the web
- **WHEN** a web reader clicks a dotted line over their own highlight that has a note
- **THEN** their note is listed after the other readers' notes, with no colours or actions

### Requirement: The menu leaves the tapped highlight readable
On iOS, the menu SHALL open above or below the tapped highlight without covering it. When neither has room and the reader shows two pages, the menu SHALL open on the page across from the highlight. It MAY cover part of the highlight only when none of these has room for it. Binds: iOS.

#### Scenario: A highlight halfway down an open iPhone Duo
- **WHEN** eight readers highlighted a passage halfway down the left page, and the reader taps it
- **THEN** the menu opens over the right page, and the whole passage stays in view

#### Scenario: Room beside the highlight
- **WHEN** the reader taps a highlight near the top of a page and the menu fits below it
- **THEN** the menu opens below it, pointing at it, whether one page shows or two

### Requirement: A highlight is marked only where its passage matches
A shared highlight SHALL be marked only when the text at its place in the open book matches its passage. One that does not match SHALL NOT be marked, and the book page and the club page SHALL still list it. Binds: web, iOS.

#### Scenario: A different edition
- **WHEN** a reader opens a different EPUB file of the book, in which a highlight's place holds other words
- **THEN** that highlight is not marked, and the book page still lists it

### Requirement: Shared highlights never delay the page
The EPUB reader SHALL load shared highlights without delaying the page or its controls. Without a connection it SHALL mark none and SHALL show no error about them. Binds: web, iOS.

#### Scenario: Reading offline
- **WHEN** a reader opens a club book with no connection
- **THEN** the page opens as usual, with no shared highlights marked and no error

### Requirement: Readers choose whose highlights are marked
Readers SHALL choose whose highlights the EPUB reader marks: "None", "Book clubs" for those shared with a club they belong to, or "Everyone" for those and ones shared with everyone. The "Others' highlights" choice SHALL be in the EPUB reader's display settings and in their account settings. It SHALL belong to their account, start on "Everyone", and apply on every device they sign in on. It SHALL NOT change what the book page or the club page lists. Binds: web, iOS.

#### Scenario: None chosen on the phone
- **WHEN** a reader chooses "None" on iOS and then reads on the web
- **THEN** no shared highlights are marked on the web either

#### Scenario: Book clubs
- **WHEN** a reader chooses "Book clubs" and the screen holds one highlight shared with their club and one shared with everyone
- **THEN** only the club's highlight is marked

#### Scenario: A clubmate's highlight shared with everyone
- **WHEN** a reader chooses "Book clubs" and a clubmate shared a highlight with everyone, not with the club
- **THEN** that highlight is not marked

#### Scenario: Book page with None chosen
- **WHEN** a reader who chose "None" opens the book page's Highlights tab
- **THEN** shared highlights are listed there as before

## MODIFIED Requirements

### Requirement: Locked notes show only as a count
Shared highlights a reader can see but has not unlocked SHALL appear only as a count of highlights ahead of them, with no author, note, passage, chapter or position. There SHALL be no way to reveal a locked highlight early, except that the EPUB reader marks a locked highlight whose passage is on its screen. Binds: REST API, web, iOS, MCP.

#### Scenario: Notes ahead of the reader
- **WHEN** a reader has two unlocked shared highlights and three locked ones in a book
- **THEN** they see the two highlights and "3 highlights ahead of you"

#### Scenario: A highlight on the screen ahead of the saved position
- **WHEN** a reader jumps ahead in the EPUB reader to a page holding a shared highlight past their saved position
- **THEN** the EPUB reader marks it, and the book page counts it as ahead until the reader saves a position at or past it

### Requirement: Club note cards keep only the actions that apply
Cards on the tab SHALL carry no audience tag, since every highlight there is shared with that club, and the tab SHALL have no select mode, since sharing starts from Share highlights. Recolour and delete SHALL appear only on the reader's own highlights. "Open in book" SHALL appear on every highlight whose passage is in the book's EPUB, other members' included. Binds: web, iOS.

#### Scenario: A clubmate's note
- **WHEN** a member opens the actions of another member's highlight
- **THEN** there is no recolour and no delete, and "Open in book" opens the EPUB reader at its passage

## REMOVED Requirements

### Requirement: Shared notes have no replies and stay out of the reader
**Reason**: The EPUB reader now marks other readers' highlights ("The EPUB reader marks shared highlights on its screen").
**Migration**: The one-way rule moves to "Shared highlights have no replies".
