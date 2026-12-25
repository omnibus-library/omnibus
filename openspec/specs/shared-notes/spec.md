# shared-notes Specification

## Purpose

Lets a reader share an EPUB highlight, with or without a note on it, with a club or with everyone on the server — whether it was made in Omnibus or synced in from a device — while making sure no other reader sees it before they have read that far.

## Requirements

### Requirement: Every highlight has an audience
Every highlight SHALL have exactly one audience: only its author, one or more clubs the author belongs to, or everyone on the server. Everyone and only-author SHALL NOT combine with clubs: choosing everyone SHALL clear every club. A note shared with several clubs SHALL reach the members of each, and SHALL name to another reader only the clubs that reader belongs to. Existing highlights, and highlights synced in from a Kobo or KOReader, SHALL start as only-author. Binds: REST API, web, iOS.

#### Scenario: Existing highlights after the upgrade
- **WHEN** the server upgrades with highlights already stored
- **THEN** each of them is visible only to its author

#### Scenario: Highlight made on a Kobo
- **WHEN** a highlight syncs in from a Kobo or KOReader
- **THEN** its audience starts as only-author

#### Scenario: Sharing with two clubs
- **WHEN** a member of two clubs reading the book shares a highlight with both
- **THEN** a member of either club can see it once unlocked, a reader in neither cannot, and a member of only one sees only that club named on it

#### Scenario: Picking everyone clears the clubs
- **WHEN** the author of a highlight shared with two clubs picks everyone
- **THEN** it is shared with everyone and with no club

### Requirement: The reader's selection menu sets the audience
When a reader highlights a passage in the EPUB reader, the selection menu SHALL let them choose the audience. The default SHALL be the club whose current book this is when the reader belongs to exactly one such club, and only-author otherwise. When several of the reader's clubs have this book current, the menu SHALL list each and default to only-author. The reader SHALL be able to pick several clubs at once; picking everyone or only-author SHALL unpick every club. Binds: web, iOS.

#### Scenario: Highlighting during a club read
- **WHEN** a member of one club reading this book highlights a passage
- **THEN** the audience defaults to that club

#### Scenario: Highlighting outside any club read
- **WHEN** a reader highlights a passage in a book none of their clubs is reading
- **THEN** the audience defaults to only-author

### Requirement: The book page sets the audience of existing highlights
The book page's highlights list SHALL let the author change the audience of any of their own highlights in that book, whenever and wherever it was made, including highlights synced in from a Kobo or KOReader. Binds: REST API, web, iOS.

#### Scenario: Sharing a Kobo highlight
- **WHEN** a member opens the club's book page and shares a highlight they made on their Kobo with the club
- **THEN** it becomes a club note with its own stored position, and their Kobo still holds it unchanged

#### Scenario: Sharing a KOReader highlight
- **WHEN** a reader shares a highlight synced in from KOReader with everyone
- **THEN** it becomes a shared note under the same unlock rule as one made in the reader

### Requirement: A club audience must be a club reading the book
A highlight SHALL be shareable with a club only if the author is a member and the book is that club's current book or in its history; every club in the audience SHALL meet this, or none is applied. A club the highlight is already shared with SHALL stay allowed after its author leaves or is removed from it, so the author can change the rest of the audience without losing it. Binds: REST API.

#### Scenario: Sharing with a club that never read the book
- **WHEN** a member shares a highlight with a club that has never had this book
- **THEN** the request is rejected and the audience is unchanged

#### Scenario: One club of two never read the book
- **WHEN** a member shares a highlight with two clubs, one of which has never had this book
- **THEN** the request is rejected and the audience is unchanged

#### Scenario: Keeping a club after leaving it
- **WHEN** an author who left one of a highlight's two clubs sends both clubs again
- **THEN** the highlight stays shared with both

#### Scenario: Adding a club after leaving it
- **WHEN** an author shares a highlight with a club they left that it was never shared with
- **THEN** the request is rejected and the audience is unchanged

### Requirement: Shared notes are EPUB-only
Only highlights in EPUB books SHALL be shareable; a highlight in any other format SHALL stay only-author. Binds: REST API, web.

#### Scenario: Sharing a PDF highlight
- **WHEN** a request sets a club or everyone audience on a highlight in a PDF
- **THEN** it is rejected

### Requirement: The audience can change at any time
The author SHALL be able to change a highlight's audience at any time, and the change SHALL take effect for every reader at once. Making a highlight only-author SHALL remove it from every other reader's view. Binds: REST API, web, iOS.

#### Scenario: Unsharing a note
- **WHEN** the author changes a club-shared highlight to only-author
- **THEN** no other member can see it from that moment

### Requirement: Several highlights can be shared at once
The highlights list, in the reader and on the book page, SHALL let the author select several highlights and set one audience for all of them in one action. There SHALL be no action that shares every highlight in a book without selecting them. Binds: REST API, web, iOS.

#### Scenario: Sharing three highlights
- **WHEN** the author selects three highlights in the list and shares them with their club
- **THEN** all three have the club as their audience

### Requirement: A shared note stores its place in the book
When a highlight is given a club or everyone audience, the server SHALL store its position in the book as a fraction of the whole book at the end of the highlighted passage, rounded up. When the position inside its chapter cannot be found, the stored position SHALL be the end of its chapter, and when its chapter cannot be found either, the end of the book. Binds: REST API.

#### Scenario: Precise position
- **WHEN** a highlight 60% of the way through a chapter spanning 40%–50% of the book is shared
- **THEN** its stored position is at least 46% of the book

#### Scenario: Position inside the chapter unknown
- **WHEN** the passage's place inside its chapter cannot be resolved
- **THEN** its stored position is the end of that chapter

### Requirement: A note unlocks once the reader passes it
Another reader SHALL see a shared note only when their furthest position in the book, across formats and rounded down, is at or past the note's stored position, or when they have marked the book read. A reader whose position is unknown SHALL see no other readers' notes. The author SHALL always see their own. Binds: REST API, web, iOS, MCP.

#### Scenario: Reader behind the note
- **WHEN** a reader at 30% views a book with a shared note stored at 45%
- **THEN** the note's text, passage and author are withheld from them

#### Scenario: Reader past the note
- **WHEN** a reader at 46% views the same book
- **THEN** the note is shown to them

#### Scenario: Reader with no known position
- **WHEN** a reader with no stored position views a book with shared notes
- **THEN** none of the notes are shown

#### Scenario: Reader who finished the book
- **WHEN** a reader who has marked the book read views it
- **THEN** every note shared with them is shown

### Requirement: Locked notes show only as a count
Notes a reader can see but has not unlocked SHALL appear only as a count of notes ahead of them, with no author, text, passage, chapter or position. There SHALL be no way to reveal a locked note early. Binds: REST API, web, iOS, MCP.

#### Scenario: Notes ahead of the reader
- **WHEN** a reader has two unlocked notes and three locked ones in a book
- **THEN** they see the two notes and "3 notes ahead of you"

### Requirement: The book page gathers every note the reader can see
The book page's highlights tab SHALL show, in a shared-notes section, every unlocked note on that book from other readers that is shared with everyone or with a club the reader belongs to, alongside the locked count. Opening them SHALL NOT open the reader. Binds: REST API, web, iOS.

#### Scenario: Notes from two audiences
- **WHEN** a reader has unlocked one note shared with everyone and one shared with their club
- **THEN** the book page shows both

### Requirement: The club page shows that club's notes
The club page SHALL show the unlocked notes from other members shared with that club, whether or not also with other clubs, on its current book, alongside the locked count. Binds: REST API, web, iOS.

#### Scenario: A note shared with everyone
- **WHEN** a member has a note on the club's book shared with everyone, not with the club
- **THEN** it does not appear on the club page

### Requirement: The club's Notes tab maps the club's notes
The club page's Notes tab SHALL open with the Book Map's map of the book: each chapter's unlocked notes in their colours, up to three member avatars on a column then "+N", and "You · N%" at the reader's place. On a phone the map SHALL be decorative, with a "Jump to chapter" control. Locked notes SHALL never appear on the map. Binds: web, iOS.

#### Scenario: Notes ahead stay off the map
- **WHEN** three of the club's notes lie past the member's place
- **THEN** the map and the chapter rows show none of them, and one line at the list's foot reads "3 notes ahead of you"

### Requirement: The club's notes group by chapter like the Book Map
The tab SHALL list notes in the Book Map's chapter rows, with a count, a colour-mix bar, avatars and "Reading now", and SHALL apply the Book Map's open-chapter rule counting every note on the tab. A By chapter / All switch SHALL offer one list of every note on the tab, with the Book Map's sorts. Binds: web, iOS.

#### Scenario: Newest first
- **WHEN** a member picks All and sorts by newest
- **THEN** every note on the tab, theirs and other members', is in one list, newest first

#### Scenario: Your notes and a clubmate's in one chapter
- **WHEN** a member and a clubmate have each shared notes on passages in the same chapter
- **THEN** the chapter lists them in the order their passages come in the chapter, whoever wrote each

### Requirement: The club's notes filter by colour and search like the Book Map
The tab SHALL offer the Book Map's one-tap colour filters and its search over passages, notes or both, with matches marked, counted on the map, and summed up in one line. Binds: web, iOS.

#### Scenario: Searching a club's notes
- **WHEN** a member searches "fire" and it matches four notes in two chapters
- **THEN** only those two chapters show, open, the map counts the matches in their columns and dims the rest, and one line reads "4 matches in 2 chapters"

### Requirement: Club note cards keep only the actions that apply
Cards on the tab SHALL carry no audience tag, since every note there is shared with that club, and the tab SHALL have no select mode, since sharing starts from Share highlights. Recolour and delete SHALL appear only on the reader's own notes, and "Open in book" only where the reader holds the note's anchor. Binds: web, iOS.

#### Scenario: A clubmate's note
- **WHEN** a member opens the actions of another member's note
- **THEN** there is no recolour, no delete and no "Open in book"

### Requirement: Club notes follow membership
A note shared with a club SHALL stay visible to that club's members after the club finishes the book and after its author leaves or is removed from the club; its audience SHALL be unchanged. A note whose author deletes their account is removed with it (account-deletion). A user who leaves or is removed SHALL no longer see that club's notes from other members. Binds: REST API.

#### Scenario: Author leaves the club
- **WHEN** a member who shared notes with a club leaves it
- **THEN** remaining members still see those notes

#### Scenario: Author leaves one of two clubs
- **WHEN** a member who shared a note with two clubs leaves one of them
- **THEN** the note stays shared with both clubs, and members of each still see it

#### Scenario: Removed member
- **WHEN** a member is removed from a club
- **THEN** that club's notes from other members disappear from their book pages

### Requirement: Turning clubs off hides only club notes
While the clubs switch is off, notes shared with a club SHALL be hidden from everyone but their author, and notes shared with everyone SHALL remain visible under the same unlock rule. Binds: REST API.

#### Scenario: Clubs turned off
- **WHEN** an admin turns clubs off
- **THEN** readers stop seeing club notes but still see unlocked notes shared with everyone

### Requirement: Other readers' notes never reach a device
Kobo and KOReader sync SHALL carry only the device owner's own highlights, and changing a highlight's audience SHALL NOT change what any device receives. Binds: Kobo, KOReader.

#### Scenario: A clubmate shares a note
- **WHEN** a club member shares a note on a book another member syncs to a Kobo
- **THEN** the Kobo receives nothing new for that book

#### Scenario: Changing an audience
- **WHEN** an author changes their own highlight's audience
- **THEN** their own devices still hold it unchanged and no deletion reaches them

### Requirement: Shared notes have no replies and stay out of the reader
Shared notes SHALL be one-way: there SHALL be no replies to a note, and other readers' notes SHALL NOT be drawn inside the reader. Binds: web, iOS.

#### Scenario: Reading in a club book
- **WHEN** a member opens the club's book in the reader
- **THEN** only their own highlights are drawn on the page

### Requirement: An offline highlight keeps its audience
On iOS, a highlight made offline SHALL keep the audience chosen when it was made and take effect once it syncs. A club the author is no longer in when it syncs SHALL be dropped from its audience, and with no club left the highlight SHALL be saved as only-author. Binds: iOS, REST API.

#### Scenario: Highlighting offline during a club read
- **WHEN** a member highlights offline with the club as audience and later reconnects
- **THEN** the highlight syncs and is shared with the club

#### Scenario: Removed before syncing
- **WHEN** the member was removed from the club before the highlight synced
- **THEN** the highlight is saved as only-author

### Requirement: The assistant reads unlocked notes only
The MCP tools SHALL return the shared notes the signed-in user has unlocked, and the locked count, under exactly the same rule as the apps. Binds: MCP.

#### Scenario: Assistant asked about notes ahead
- **WHEN** the assistant lists notes for a book the user is 20% through
- **THEN** it returns only notes at or before 20% and a count of the rest

### Requirement: The assistant can share notes for the user
The MCP tools SHALL let the assistant, on the signed-in user's behalf, set the audience of the user's own highlights and write a new note — a comment on a passage it quotes from an EPUB book — under the same audience rules as the apps. A tool that makes a note visible to anyone but its author SHALL refuse to run without explicit confirmation. Binds: MCP, REST API.

#### Scenario: Assistant shares a note with the club
- **WHEN** the user approves a note the assistant drafted on a passage, and the assistant writes it with the club as audience
- **THEN** it is stored as the user's highlight shared with the club, and unlocks for members like any other note

#### Scenario: Sharing without confirmation
- **WHEN** the assistant calls a sharing tool without confirmation
- **THEN** nothing is written and the tool asks for the user's approval

### Requirement: A note the assistant writes is labelled
The server SHALL anchor an assistant-written note to the quoted passage, and SHALL reject a quote it does not find exactly once in the named chapter. Every client SHALL show such a note, to its author and to everyone it is shared with, as written by the assistant. Binds: REST API, web, iOS, MCP.

#### Scenario: Reading an assistant-written note
- **WHEN** a member unlocks a note the assistant wrote for another member
- **THEN** it shows that member as its author and is marked as written by their assistant

#### Scenario: A quote that is not in the chapter
- **WHEN** the assistant writes a note on a quote that does not appear in the named chapter, or appears more than once
- **THEN** it is rejected and nothing is saved
