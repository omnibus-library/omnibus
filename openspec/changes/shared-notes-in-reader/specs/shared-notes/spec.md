# Spec Delta

## ADDED Requirements

### Requirement: Shared notes have no replies
Shared notes SHALL be one-way. There SHALL be no replies to a note, no likes, and no notification when someone shares one. Binds: web, iOS.

#### Scenario: Reading a clubmate's note
- **WHEN** a member opens a clubmate's note in the EPUB reader, on the book page or on the club page
- **THEN** there is no way to reply to it or like it

### Requirement: The EPUB reader marks shared notes on its screen
A note is shared with a reader when it is shared with a club they belong to or with everyone. The EPUB reader SHALL mark every note shared with the reader that their "Others' notes" choice includes when the note's passage is on the screen, whether or not the reader's saved position has passed it. A mark SHALL look different from the reader's own highlights. A private highlight SHALL never be marked for anyone but its author. Binds: web, iOS.

#### Scenario: A clubmate's note on the page
- **WHEN** a member turns to a page holding a passage a clubmate shared with their club
- **THEN** the passage is marked

#### Scenario: A note on the next page
- **WHEN** the next page holds a shared note
- **THEN** nothing on the current page shows it, and the EPUB reader marks it once the reader turns to that page

#### Scenario: Jumping ahead
- **WHEN** a reader at 30% jumps to the last chapter
- **THEN** the shared notes on the screen there are marked

#### Scenario: A private highlight
- **WHEN** another reader highlighted the passage on screen without sharing it
- **THEN** nothing marks it

### Requirement: The EPUB reader receives no note past its screen
The EPUB reader SHALL receive only the shared notes at or before the end of its screen, or at or before the reader's saved position when that is further on. A note past both SHALL never reach the reader's device. Binds: REST API, web, iOS.

#### Scenario: Notes later in the chapter
- **WHEN** a reader's screen ends at 45.2% of the book, their saved position is 45.0%, and a clubmate's note is stored at 46%
- **THEN** the reader's device never receives that note

### Requirement: Every mark looks the same
Every mark SHALL be the same dotted line in one neutral colour that suits the reading theme, whatever colour the note's author chose and however many readers noted the words. Binds: web, iOS.

#### Scenario: Notes in different colours
- **WHEN** one clubmate's note is rose and another's is blue
- **THEN** both dotted lines are the same neutral colour

#### Scenario: Three readers on the same words
- **WHEN** three readers shared notes on the same sentence
- **THEN** the sentence carries one dotted line, drawn as for a single note

### Requirement: Overlapping notes draw as one line
Where shared notes overlap, or one starts at the word after another ends, the EPUB reader SHALL draw one unbroken dotted line under all their words. Dotted lines SHALL never stack. Binds: web, iOS.

#### Scenario: Two notes that partly overlap
- **WHEN** one note covers sentences 1 and 2, and another covers sentences 2 and 3
- **THEN** one unbroken line runs under all three sentences

#### Scenario: Two notes that touch
- **WHEN** one note ends at the last word of sentence 1, and another starts at the first word of sentence 2
- **THEN** one unbroken line runs under both sentences

#### Scenario: Two notes apart
- **WHEN** one note covers sentence 1, another covers sentence 3, and none covers sentence 2
- **THEN** sentences 1 and 3 each carry their own line

### Requirement: Marks show over the reader's own highlights
Marks SHALL be drawn over the reader's own highlights, with or without a comment. On iOS, the dotted line SHALL stay readable beside the solid line under a commented highlight. Shared notes SHALL never change how the reader's own highlights look. Binds: web, iOS.

#### Scenario: A clubmate's note under the reader's comment
- **WHEN** a clubmate's note covers words the reader highlighted and commented on
- **THEN** the dotted line shows there, and on iOS the reader's solid line shows too

### Requirement: A tap lists every note on the line
Tapping a dotted line SHALL list every shared note on that line and no other. The whole line SHALL be tinted while the list is open. Each listed comment SHALL show its author and its audience, which is "Everyone" or the clubs it is shared with that the reader belongs to. A note the assistant wrote SHALL carry the assistant mark. Binds: web, iOS.

#### Scenario: Tapping one end of an overlap
- **WHEN** one note covers sentences 1 and 2, another covers sentences 2 and 3, and the reader taps sentence 1
- **THEN** both notes are listed, and all three sentences are tinted

#### Scenario: A phrase inside a noted paragraph
- **WHEN** one note covers a paragraph, another covers a phrase in it, and the reader taps the paragraph outside the phrase
- **THEN** both notes are listed

#### Scenario: Two lines on the page
- **WHEN** a page carries two separate dotted lines and the reader taps one
- **THEN** only the notes on that line are listed

### Requirement: Listed comments are grouped by passage
Comments on the same passage SHALL be listed together, newest first. When the list holds more than one passage, each SHALL be quoted once above its comments, from the earliest start to the latest end of its highlights. Passages under the tap SHALL come first, then the others, each in reading order. When every comment is on one passage, the list SHALL NOT quote it. Binds: web, iOS.

#### Scenario: The passage under the tap
- **WHEN** a line holds comments on sentences 1 and 2 and on sentences 2 and 3, and the reader taps sentence 3
- **THEN** the comment on sentences 2 and 3 comes first, under those words, and the other follows under its own

#### Scenario: Four comments on two passages
- **WHEN** a line holds three comments on one passage and one on another
- **THEN** each passage is quoted once, with its comments under it

#### Scenario: Every comment on one passage
- **WHEN** a line holds three comments on the same sentence
- **THEN** the three are listed with no quoted words

### Requirement: Nearly the same highlights are one passage
Two highlights SHALL count as the same passage when they start within three words of each other, end within three words of each other, and share at least half the words of the longer one. Each highlight SHALL be compared with the oldest highlight in the passage. Binds: web, iOS.

#### Scenario: One word apart
- **WHEN** two readers comment on the same sentence, and one highlight leaves out its first word
- **THEN** both comments are listed under one passage

#### Scenario: Four words apart
- **WHEN** one highlight starts four words after another and both end together
- **THEN** each comment is listed under its own passage

#### Scenario: One word inside a phrase
- **WHEN** one reader comments on a single word, and another on the seven-word phrase around it
- **THEN** each comment is listed under its own passage

### Requirement: Readers without a comment share one line
Shared notes with no comment SHALL be listed after the comments as one line of names, whatever words they cover. The line SHALL name up to three readers, then how many others there are. It SHALL name each reader once, and SHALL leave out anyone whose comment is already listed. Binds: web, iOS.

#### Scenario: Highlights without comments
- **WHEN** a line holds two comments, and Omar, Priya and Jonah highlighted it without commenting
- **THEN** the two comments are listed, followed by one line naming Omar, Priya and Jonah

#### Scenario: Nobody commented
- **WHEN** nobody commented on the tapped line's words
- **THEN** the list is only the line of names

### Requirement: The reader's own part of the list stays in view
When the tapped word is in the reader's own highlight, the list SHALL end with the reader's own comment, when there is one. On iOS, that highlight's colours and actions SHALL follow. When the list is too long for the screen, other readers' notes SHALL scroll while the reader's own part stays in view. Binds: web, iOS.

#### Scenario: Eight notes over the reader's highlight on iOS
- **WHEN** a reader taps their own commented highlight and eight other readers noted it
- **THEN** the reader's comment, colours and actions show without scrolling, and the other notes scroll above them

#### Scenario: The reader's comment on the web
- **WHEN** a web reader clicks a dotted line over their own commented highlight
- **THEN** their comment is listed after the other readers' notes, with no colours or actions

### Requirement: A note is marked only where its passage matches
A shared note SHALL be marked only when the text at its place in the open book matches its passage. A note that does not match SHALL NOT be marked, and the book page and the club page SHALL still list it. Binds: web, iOS.

#### Scenario: A different edition
- **WHEN** a reader opens a different EPUB file of the book, in which a note's place holds other words
- **THEN** that note is not marked, and the book page still lists it

### Requirement: Shared notes never delay the page
The EPUB reader SHALL load shared notes without delaying the page or its controls. Without a connection it SHALL mark no shared notes and SHALL show no error about them. Binds: web, iOS.

#### Scenario: Reading offline
- **WHEN** a reader opens a club book with no connection
- **THEN** the page opens as usual, with no shared notes marked and no error

### Requirement: Readers choose whose notes are marked
Readers SHALL choose whose notes the EPUB reader marks: "None", "Book clubs" for notes shared with a club they belong to, or "Everyone" for those and notes shared with everyone. The choice SHALL be in the EPUB reader's display settings and in their account settings. It SHALL belong to their account, start on "Everyone", and apply on every device they sign in on. It SHALL NOT change what the book page or the club page lists. Binds: web, iOS.

#### Scenario: None chosen on the phone
- **WHEN** a reader chooses "None" on iOS and then reads on the web
- **THEN** no shared notes are marked on the web either

#### Scenario: Book clubs
- **WHEN** a reader chooses "Book clubs" and the screen holds one note shared with their club and one shared with everyone
- **THEN** only the club's note is marked

#### Scenario: A clubmate's note shared with everyone
- **WHEN** a reader chooses "Book clubs" and a clubmate shared a note with everyone, not with the club
- **THEN** that note is not marked

#### Scenario: Book page with None chosen
- **WHEN** a reader who chose "None" opens the book page's Highlights tab
- **THEN** shared notes are listed there as before

## MODIFIED Requirements

### Requirement: Locked notes show only as a count
Notes a reader can see but has not unlocked SHALL appear only as a count of notes ahead of them, with no author, text, passage, chapter or position. There SHALL be no way to reveal a locked note early, except that the EPUB reader marks a locked note whose passage is on its screen. Binds: REST API, web, iOS, MCP.

#### Scenario: Notes ahead of the reader
- **WHEN** a reader has two unlocked notes and three locked ones in a book
- **THEN** they see the two notes and "3 notes ahead of you"

#### Scenario: A note on the screen ahead of the saved position
- **WHEN** a reader jumps ahead in the EPUB reader to a page holding a note past their saved position
- **THEN** the EPUB reader marks it, and the book page counts it as ahead until the reader saves a position at or past it

### Requirement: Club note cards keep only the actions that apply
Cards on the tab SHALL carry no audience tag, since every note there is shared with that club, and the tab SHALL have no select mode, since sharing starts from Share highlights. Recolour and delete SHALL appear only on the reader's own notes. "Open in book" SHALL appear on every note whose passage is in the book's EPUB, other members' included. Binds: web, iOS.

#### Scenario: A clubmate's note
- **WHEN** a member opens the actions of another member's note
- **THEN** there is no recolour and no delete, and "Open in book" opens the EPUB reader at its passage

## REMOVED Requirements

### Requirement: Shared notes have no replies and stay out of the reader
**Reason**: The EPUB reader now marks other readers' notes ("The EPUB reader marks shared notes on its screen").
**Migration**: The one-way rule moves to "Shared notes have no replies".
