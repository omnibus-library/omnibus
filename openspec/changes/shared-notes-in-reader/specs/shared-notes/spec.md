# Spec Delta

## ADDED Requirements

### Requirement: Shared notes have no replies
Shared notes SHALL be one-way. There SHALL be no replies to a note, no likes, and no notification when someone shares one. Binds: web, iOS.

#### Scenario: Reading a clubmate's note
- **WHEN** a member opens a clubmate's note in the EPUB reader, on the book page or on the club page
- **THEN** there is no way to reply to it or like it

### Requirement: The EPUB reader marks shared notes on its screen
A note is shared with a reader when it is shared with a club they belong to or with everyone. The EPUB reader SHALL mark every note shared with the reader when the note's passage is on the screen, whether or not the reader's saved position has passed it. A mark SHALL look different from the reader's own highlights. A private highlight SHALL never be marked for anyone but its author. Binds: web, iOS.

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

### Requirement: Overlapping notes draw as one mark
Where shared notes overlap, the EPUB reader SHALL draw one mark per stretch of words, never stacked, in the colour of the newest note covering that stretch. Nothing on the page SHALL show how many readers noted a passage. Binds: web, iOS.

#### Scenario: Two notes that partly overlap
- **WHEN** an older amber note covers sentences 1 and 2, and a newer blue note covers sentences 2 and 3
- **THEN** sentence 1 is marked amber, and sentences 2 and 3 blue, as one unbroken line

#### Scenario: Three readers on the same words
- **WHEN** three readers shared notes on the same sentence
- **THEN** the sentence carries one mark, drawn as for a single note

### Requirement: A tap lists the notes under it
Tapping a marked word SHALL list every shared note covering that word and no other. Each listed note SHALL show its author, its comment, and its audience, which is "Everyone" or the clubs it is shared with that the reader belongs to. A note the assistant wrote SHALL carry the assistant mark. The listed notes' words SHALL be tinted while the list is open. Binds: web, iOS.

#### Scenario: A phrase inside a noted paragraph
- **WHEN** one note covers a paragraph, another covers a phrase in it, and the reader taps the phrase
- **THEN** both notes are listed

#### Scenario: Elsewhere in the paragraph
- **WHEN** the reader taps a word of that paragraph outside the phrase
- **THEN** only the paragraph's note is listed

#### Scenario: Partly overlapping notes
- **WHEN** one note covers sentences 1 and 2, another covers sentences 2 and 3, and the reader taps sentence 1
- **THEN** only the first note is listed

### Requirement: Listed notes quote their passage only when they differ
When the listed notes cover different stretches of words, each SHALL quote the start of its own passage. When they all cover the same words, none SHALL quote its passage. Binds: web, iOS.

#### Scenario: Notes on different stretches
- **WHEN** a tap lists two notes covering different sentences
- **THEN** each note opens with the start of its own passage

#### Scenario: Notes on the same words
- **WHEN** a tap lists three notes on the same sentence
- **THEN** no note quotes its passage

### Requirement: The tap keeps the reader's own highlight actions
When the tapped word is also in the reader's own highlight, the list of shared notes SHALL appear above that highlight's colours and actions. Binds: iOS.

#### Scenario: A clubmate's note over the reader's highlight
- **WHEN** a reader taps their own highlight where a clubmate's note also covers it
- **THEN** the clubmate's note is listed, followed by the reader's colours and actions

### Requirement: The web tap lists shared notes alone
On the web, tapping a marked word SHALL list the shared notes under it and nothing else, whether or not the word is also in the reader's own highlight. Binds: web.

#### Scenario: A clubmate's note over the reader's highlight on the web
- **WHEN** a web reader clicks a clubmate's mark that lies over their own highlight
- **THEN** only the clubmate's note is listed

### Requirement: The reader's commented highlight hides a mark beneath it
Where the reader's own highlight carries a comment, other readers' marks SHALL NOT be drawn on its words. Tapping those words SHALL still list the shared notes covering them. Marks SHALL still be drawn over the reader's highlights that have no comment. Binds: iOS.

#### Scenario: A clubmate's note under the reader's comment
- **WHEN** a clubmate's note covers words the reader highlighted and commented on
- **THEN** no mark shows there, and tapping those words lists the clubmate's note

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

### Requirement: Readers can turn other readers' notes off
A reader SHALL be able to turn off other readers' notes in the EPUB reader, from both its display settings and their account settings. The setting SHALL belong to their account, SHALL start on, and SHALL apply on every device they sign in on. It SHALL NOT change what the book page or the club page lists. Binds: web, iOS.

#### Scenario: Turned off on the phone
- **WHEN** a reader turns other readers' notes off on iOS and then reads on the web
- **THEN** no shared notes are marked on the web either

#### Scenario: Book page with notes turned off
- **WHEN** a reader with other readers' notes off opens the book page's Highlights tab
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
