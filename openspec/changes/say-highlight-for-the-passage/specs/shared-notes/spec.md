# Spec Delta

## ADDED Requirements

### Requirement: A highlight is the passage and a note is the words on it
Clients SHALL call a marked passage a highlight, whoever marked it, and SHALL say note only for words someone wrote, such as the ones on a highlight. A highlight nobody wrote on SHALL never be called a note. Binds: web, iOS.

#### Scenario: A clubmate's highlight with nothing written on it
- **WHEN** a member has unlocked a clubmate's highlight that has no note
- **THEN** the club page lists and counts it as a highlight, and nothing on its card says note

#### Scenario: Searching only the written words
- **WHEN** a reader searches the club page's Highlights tab with Notes chosen
- **THEN** only highlights whose note matches are listed

### Requirement: [web] Links to a club's old Notes tab open Highlights
A link to the club page's Notes tab, made before the tab was named Highlights, SHALL open the Highlights tab. Binds: web.

#### Scenario: An old bookmark
- **WHEN** a member opens a bookmarked link to a club's Notes tab
- **THEN** the club page opens on its Highlights tab

## RENAMED Requirements

- FROM: `### Requirement: Shared notes are EPUB-only`
- TO: `### Requirement: Only EPUB highlights can be shared`

- FROM: `### Requirement: The book page gathers every note the reader can see`
- TO: `### Requirement: The book page gathers every shared highlight the reader can see`

- FROM: `### Requirement: The club page shows that club's notes`
- TO: `### Requirement: The club page shows that club's highlights`

- FROM: `### Requirement: The club's Notes tab maps the club's notes`
- TO: `### Requirement: The club's Highlights tab maps the club's highlights`

- FROM: `### Requirement: The club's notes group by chapter like the Book Map`
- TO: `### Requirement: The club's highlights group by chapter like the Book Map`

- FROM: `### Requirement: The club's notes filter by colour and search like the Book Map`
- TO: `### Requirement: The club's highlights filter by colour and search like the Book Map`

- FROM: `### Requirement: Club notes follow membership`
- TO: `### Requirement: Club highlights follow membership`

- FROM: `### Requirement: Turning clubs off hides only club notes`
- TO: `### Requirement: Turning clubs off hides only club highlights`

- FROM: `### Requirement: Other readers' notes never reach a device`
- TO: `### Requirement: Other readers' highlights never reach a device`

- FROM: `### Requirement: The assistant reads unlocked notes only`
- TO: `### Requirement: The assistant reads unlocked highlights only`

- FROM: `### Requirement: The assistant can share notes for the user`
- TO: `### Requirement: The assistant can share highlights for the user`

## MODIFIED Requirements

### Requirement: Every highlight has an audience
Every highlight SHALL have exactly one audience: only its author, one or more clubs the author belongs to, or everyone on the server. Everyone and only-author SHALL NOT combine with clubs: choosing everyone SHALL clear every club. A highlight shared with several clubs SHALL reach the members of each, and SHALL name to another reader only the clubs that reader belongs to. Existing highlights, and highlights synced in from a Kobo or KOReader, SHALL start as only-author. Binds: REST API, web, iOS.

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

### Requirement: The book page sets the audience of existing highlights
The book page's highlights list SHALL let the author change the audience of any of their own highlights in that book, whenever and wherever it was made, including highlights synced in from a Kobo or KOReader. Binds: REST API, web, iOS.

#### Scenario: Sharing a Kobo highlight
- **WHEN** a member opens the club's book page and shares a highlight they made on their Kobo with the club
- **THEN** it becomes a club highlight with its own stored position, and their Kobo still holds it unchanged

#### Scenario: Sharing a KOReader highlight
- **WHEN** a reader shares a highlight synced in from KOReader with everyone
- **THEN** it becomes a shared highlight under the same unlock rule as one made in the reader

### Requirement: Only EPUB highlights can be shared
Only highlights in EPUB books SHALL be shareable; a highlight in any other format SHALL stay only-author. Binds: REST API, web.

#### Scenario: Sharing a PDF highlight
- **WHEN** a request sets a club or everyone audience on a highlight in a PDF
- **THEN** it is rejected

### Requirement: The book page gathers every shared highlight the reader can see
The book page's highlights tab SHALL show every unlocked highlight on that book from other readers that is shared with everyone or with a club the reader belongs to, alongside the locked count. Opening them SHALL NOT open the reader. Binds: REST API, web, iOS.

#### Scenario: Notes from two audiences
- **WHEN** a reader has unlocked one highlight shared with everyone and one shared with their club
- **THEN** the book page shows both

### Requirement: The club page shows that club's highlights
The club page SHALL show the unlocked highlights from other members shared with that club, whether or not also with other clubs, on its current book, alongside the locked count. Binds: REST API, web, iOS.

#### Scenario: A note shared with everyone
- **WHEN** a member has a highlight on the club's book shared with everyone, not with the club
- **THEN** it does not appear on the club page

### Requirement: The club's Highlights tab maps the club's highlights
The club page's Highlights tab SHALL open with the Book Map's map of the book: each chapter's unlocked highlights in their colours, up to three member avatars on a column then "+N", and "You · N%" at the reader's place. On a phone the map SHALL be decorative, with a "Jump to chapter" control. Locked highlights SHALL never appear on the map. Binds: web, iOS.

#### Scenario: Notes ahead stay off the map
- **WHEN** three of the club's highlights lie past the member's place
- **THEN** the map and the chapter rows show none of them, and one line at the list's foot reads "3 highlights ahead of you"

### Requirement: The club's highlights group by chapter like the Book Map
The tab SHALL list highlights in the Book Map's chapter rows, with a count, a colour-mix bar, avatars and "Reading now", and SHALL apply the Book Map's open-chapter rule counting every highlight on the tab. A By chapter / All switch SHALL offer one list of every highlight on the tab, with the Book Map's sorts. Binds: web, iOS.

#### Scenario: Newest first
- **WHEN** a member picks All and sorts by newest
- **THEN** every highlight on the tab, theirs and other members', is in one list, newest first

#### Scenario: Your notes and a clubmate's in one chapter
- **WHEN** a member and a clubmate have each shared highlights in the same chapter
- **THEN** the chapter lists them in the order their passages come in the chapter, whoever made each

### Requirement: The club's highlights filter by colour and search like the Book Map
The tab SHALL offer the Book Map's one-tap colour filters and its search over passages, notes or both, with matches marked, counted on the map, and summed up in one line. Binds: web, iOS.

#### Scenario: Searching a club's notes
- **WHEN** a member searches "fire" and it matches four highlights in two chapters
- **THEN** only those two chapters show, open, the map counts the matches in their columns and dims the rest, and one line reads "4 matches in 2 chapters"

### Requirement: Club highlights follow membership
A highlight shared with a club SHALL stay visible to that club's members after the club finishes the book and after its author leaves or is removed from the club; its audience SHALL be unchanged. A highlight whose author deletes their account is removed with it (account-deletion). A user who leaves or is removed SHALL no longer see that club's highlights from other members. Binds: REST API.

#### Scenario: Author leaves the club
- **WHEN** a member who shared highlights with a club leaves it
- **THEN** remaining members still see those highlights

#### Scenario: Author leaves one of two clubs
- **WHEN** a member who shared a highlight with two clubs leaves one of them
- **THEN** the highlight stays shared with both clubs, and members of each still see it

#### Scenario: Removed member
- **WHEN** a member is removed from a club
- **THEN** that club's highlights from other members disappear from their book pages

### Requirement: Turning clubs off hides only club highlights
While the clubs switch is off, highlights shared with a club SHALL be hidden from everyone but their author, and highlights shared with everyone SHALL remain visible under the same unlock rule. Binds: REST API.

#### Scenario: Clubs turned off
- **WHEN** an admin turns clubs off
- **THEN** readers stop seeing club highlights but still see unlocked highlights shared with everyone

### Requirement: Other readers' highlights never reach a device
Kobo and KOReader sync SHALL carry only the device owner's own highlights, and changing a highlight's audience SHALL NOT change what any device receives. Binds: Kobo, KOReader.

#### Scenario: A clubmate shares a note
- **WHEN** a club member shares a highlight on a book another member syncs to a Kobo
- **THEN** the Kobo receives nothing new for that book

#### Scenario: Changing an audience
- **WHEN** an author changes their own highlight's audience
- **THEN** their own devices still hold it unchanged and no deletion reaches them

### Requirement: The assistant reads unlocked highlights only
The MCP tools SHALL return the shared highlights the signed-in user has unlocked, and the locked count, under exactly the same rule as the apps. Binds: MCP.

#### Scenario: Assistant asked about notes ahead
- **WHEN** the assistant lists shared highlights for a book the user is 20% through
- **THEN** it returns only those at or before 20% and a count of the rest

### Requirement: The assistant can share highlights for the user
The MCP tools SHALL let the assistant, on the signed-in user's behalf, set the audience of the user's own highlights and write a new note on a passage it quotes from an EPUB book, under the same audience rules as the apps. A tool that makes a highlight visible to anyone but its author SHALL refuse to run without explicit confirmation. Binds: MCP, REST API.

#### Scenario: Assistant shares a note with the club
- **WHEN** the user approves a note the assistant drafted on a passage, and the assistant writes it with the club as audience
- **THEN** it is stored as the user's highlight shared with the club, and unlocks for members like any other highlight

#### Scenario: Sharing without confirmation
- **WHEN** the assistant calls a sharing tool without confirmation
- **THEN** nothing is written and the tool asks for the user's approval
