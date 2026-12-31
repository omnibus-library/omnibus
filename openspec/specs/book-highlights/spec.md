# book-highlights Specification

## Purpose

Sets what a book page's Highlights tab shows and how a reader finds, filters and acts on their highlights there, and, once clubs exist, how other readers' unlocked highlights appear beside them.

## Requirements

### Requirement: The tab opens with a map of the whole book
The tab SHALL show a map with one column per table-of-contents entry, each as wide as its share of the book, marked with its highlights in their colours. A highlight before the first entry SHALL count in the first column. A marker labelled "You · N%" SHALL sit at the reader's current position, in the chapter that position falls in, and SHALL be absent when the position is unknown. Binds: web, iOS, Android.

#### Scenario: A book with 45 entries
- **WHEN** a reader at 62% opens a book whose table of contents has 45 entries, with highlights in 28 of them
- **THEN** the map shows 45 columns sized by length, marks in those 28, and "You · 62%" in the chapter holding 62%

#### Scenario: Position unknown
- **WHEN** the reader has no stored position in the book
- **THEN** the map shows no position marker

### Requirement: Entries that share a document still get a column
Table-of-contents entries that start in the same spine document SHALL split that document's width evenly, and every column SHALL have a minimum visible width. Binds: web, iOS, Android.

#### Scenario: Two entries in one document
- **WHEN** chapters 3 and 4 both start in the same spine document
- **THEN** each gets a visible column of half that document's width

### Requirement: The map draws dots or bars by count
When no column holds more highlights than the dot limit, the map SHALL draw one dot per highlight. Otherwise every column SHALL be a bar scaled to the busiest column and split by colour. The choice SHALL depend only on the counts, and SHALL be the same at every viewport width. Binds: web, iOS, Android.

#### Scenario: Fifteen highlights
- **WHEN** a book has 15 highlights spread over three chapters
- **THEN** each highlight is one dot in its colour, on a phone and on a desktop alike

#### Scenario: Five hundred highlights
- **WHEN** a book has 512 highlights and one chapter holds 41
- **THEN** every column is a bar, and that chapter's bar is the tallest

### Requirement: The map follows the book's structure without a table of contents
An EPUB with no table of contents SHALL show one equal-width column per section, labelled "Section N". A PDF SHALL use its outline, else equal page ranges labelled like "Pages 1–25". A book with both an EPUB and a PDF SHALL use the EPUB's structure and list PDF-anchored highlights in a separate "PDF pages" group, off the map. Binds: web, iOS, Android.

#### Scenario: EPUB without a table of contents
- **WHEN** an EPUB has no table of contents and 12 sections
- **THEN** the map has 12 equal columns, "Section 1" to "Section 12"

#### Scenario: PDF without an outline
- **WHEN** a 200-page PDF has no outline
- **THEN** the columns and groups are page ranges, such as "Pages 1–25"

#### Scenario: EPUB and PDF in one book
- **WHEN** a book has an EPUB and a PDF, with a highlight made in the PDF
- **THEN** the map follows the EPUB, and the PDF highlight is listed under "PDF pages", not in an EPUB chapter

### Requirement: A single-document book shows a plain list
A book with no chapters and only one section SHALL show no map and no By chapter / All switch, and SHALL list its highlights in book order. Binds: web, iOS, Android.

#### Scenario: One undivided document
- **WHEN** a book's text is one document with no table of contents
- **THEN** the tab shows no map and lists every highlight in book order

### Requirement: Highlights that can't be placed stay listed
A highlight with no readable position SHALL appear in an "Unplaced" group after the placed ones, and SHALL not appear on the map. Binds: web, iOS, Android.

#### Scenario: A Kobo highlight the server couldn't place
- **WHEN** a highlight has no position
- **THEN** it is listed under "Unplaced" and has no mark on the map

### Requirement: The map and the groups wait for the book's structure
The map and the chapter groups SHALL show a loading state until the book's structure and the reader's position have loaded, and SHALL never draw provisional columns. If the structure fails to load, the tab SHALL list the highlights in book order without a map and say the chapters couldn't load. Binds: web, iOS, Android.

#### Scenario: Structure still loading
- **WHEN** the highlights have loaded but the chapters have not
- **THEN** the map area shows the loading state, not a set of section columns

#### Scenario: Structure fails
- **WHEN** the chapters request fails
- **THEN** the highlights are listed in book order with a note that the chapters couldn't load

### Requirement: Chapter rows summarise their highlights
In the By chapter view each chapter with highlights SHALL be one row with its name, its count of the reader's own highlights, and a bar of its colour mix, which the web and Android SHALL drop in a window 720 px or dp wide and under. After the last row, a row SHALL say how many chapters (or parts) have no highlights yet. Binds: web, iOS, Android.

#### Scenario: Three parts with highlights of seven
- **WHEN** a book has highlights in parts one to three of seven
- **THEN** three rows show names and counts, with colour bars where the window is wide enough, then a row reads "4 more parts, no highlights yet"

### Requirement: Which chapters start open
With fewer than 30 own highlights, every chapter SHALL start open. With 30 or more, only the nearest chapter with highlights at or before the reader's position SHALL start open, else the first chapter with highlights. This SHALL be applied when the tab opens and when a search is cleared. Opening or closing a chapter by hand SHALL hold while the reader types a search. Binds: web, iOS, Android.

#### Scenario: Twenty-nine highlights
- **WHEN** a book with 29 highlights is opened
- **THEN** every chapter with highlights starts open

#### Scenario: Thirty highlights
- **WHEN** a reader in chapter 28, which has no highlights, opens a book with 30 highlights whose nearest highlighted chapter before it is 27
- **THEN** only chapter 27 starts open

#### Scenario: Clearing a search
- **WHEN** the reader clears a search in a book with 512 highlights
- **THEN** the open chapters return to the rule's choice

### Requirement: The open chapter comes first
When the open-chapter rule leaves one chapter open, that chapter SHALL be listed first, open, and every other chapter with highlights SHALL fold into one "N other chapters" row that expands in place to list them in book order. No other chapter SHALL be listed above it, at any width. Binds: web, iOS, Android.

#### Scenario: Chapter 28 of a long book
- **WHEN** a reader in chapter 28 opens a book with 512 highlights
- **THEN** chapter 28 is listed first and open, followed by one "27 other chapters" row and nothing else

#### Scenario: Expanding the other chapters
- **WHEN** the reader taps the "27 other chapters" row
- **THEN** those chapters are listed in book order, closed

#### Scenario: Same order on a desktop
- **WHEN** the same reader opens the book in a 1440-pixel-wide browser
- **THEN** chapter 28 is listed first and open, followed by one "27 other chapters" row

### Requirement: The map jumps to a chapter
Choosing a column SHALL bring that chapter into view and open it in the By chapter view. In the All view it SHALL switch the sort to book order and scroll to that chapter's first highlight. Each column SHALL be a button named for its chapter and count, reachable by keyboard. On a phone the map SHALL be decorative, and a labelled "Jump to chapter" control SHALL do the jumping. Binds: web, iOS, Android.

#### Scenario: Jumping to a closed chapter
- **WHEN** the reader chooses the "Chapter 17, 41 highlights" column while chapter 17 is closed
- **THEN** chapter 17 opens and scrolls into view

#### Scenario: Jumping from the All view
- **WHEN** the reader, in the All view sorted by newest, chooses chapter 9's column
- **THEN** the sort becomes book order and chapter 9's first highlight scrolls into view

#### Scenario: Phone
- **WHEN** the tab is 390 pixels wide
- **THEN** a "Jump to chapter" control lists the chapters with highlights and opens the chosen one

### Requirement: Motion respects reduced-motion settings
Jump scrolling and opening or closing a chapter SHALL not animate when the reader prefers reduced motion. Binds: web, iOS, Android.

#### Scenario: Reduced motion
- **WHEN** a reader who prefers reduced motion jumps to a chapter
- **THEN** the chapter opens and scrolls into place without animation

### Requirement: The All view lists highlights without grouping
A By chapter / All switch SHALL swap the chapter rows for one list of the reader's own highlights, sortable by book order, newest, oldest, colour, or notes first, with each card naming its chapter. The sort menu SHALL name the current sort, with no heading restating it. Book order SHALL follow position within a document, not creation time. The map SHALL stay above the list. Binds: web, iOS, Android.

#### Scenario: Newest first
- **WHEN** the reader picks All and sorts by newest
- **THEN** every own highlight appears in one list, newest first, each card naming its chapter

#### Scenario: Two highlights in one document
- **WHEN** a passage early in a chapter was highlighted after a later one
- **THEN** book order lists the earlier passage first

### Requirement: One tap filters by colour
The tab SHALL offer All and the five highlight colours as one-tap filters, each named for its colour to assistive technology. These filters SHALL be the only place colours are named: the map SHALL have no colour legend. With a colour chosen, the map, rows and lists SHALL show only highlights of that colour, other readers' notes included. Binds: web, iOS, Android.

#### Scenario: Only rose
- **WHEN** the reader chooses rose
- **THEN** only rose highlights show in the map and the list, and choosing All shows every highlight again

### Requirement: Search matches passages and notes as the reader sees them
Search SHALL match, ignoring case, the passage text, the note's displayed text, or both, as the reader chooses. Link addresses and the text inside spoiler markers SHALL never be matched or marked. Matches SHALL be marked where they appear. Binds: web, iOS, Android.

#### Scenario: A match in a note
- **WHEN** the reader searches "fire" with both chosen and a note reads "fire imagery again"
- **THEN** that highlight is listed and "fire" is marked in its note

#### Scenario: Notes only
- **WHEN** the reader searches "fire" with notes chosen
- **THEN** a highlight whose only match is in its passage is not listed

#### Scenario: Hidden text never matches
- **WHEN** "fire" appears only in a note's link address or inside a spoiler marker
- **THEN** the highlight is not listed and the spoiler stays hidden

### Requirement: Searching narrows the map and the rows
While a search is active, the map SHALL draw each matching chapter's matches as a bar sized by their count and dim the columns without matches, with no caption. One line SHALL summarise the result, such as "14 matches in 7 chapters". Every chapter with a match SHALL be open and the others hidden. A search with no matches SHALL say so and offer to clear it. Binds: web, iOS, Android.

#### Scenario: Fourteen matches in seven chapters
- **WHEN** a search matches 14 highlights in 7 chapters
- **THEN** those 7 columns draw their matches with the count above each on the desktop web, the rest are dimmed, the summary reads "14 matches in 7 chapters", and only those 7 chapters are listed, open

#### Scenario: Counts on a phone
- **WHEN** a search matches on a phone, where a column is too narrow for a numeral
- **THEN** each matching column's bar carries its count by height alone, and no number is written above it

#### Scenario: No matches
- **WHEN** a search matches nothing
- **THEN** the tab says no highlights match and offers to clear the search

### Requirement: Each highlight offers its actions
Actions SHALL sit at the end of the card's meta line and never add a row. On a pointer device, "Open in book" SHALL be visible at rest, and Quote card, Copy and a menu SHALL show beside it on hover or keyboard focus. On a coarse pointer the card SHALL show only a menu button, whose sheet SHALL lead with "Open in book". The rest of the card SHALL keep its own links and spoilers working. Recolour and delete SHALL appear only on the reader's own highlights. Binds: web.

#### Scenario: Keyboard focus on desktop
- **WHEN** a keyboard user tabs onto a highlight
- **THEN** its actions show and each can be reached by keyboard

#### Scenario: Phone
- **WHEN** a reader taps a spoiler in a note on a phone, then taps the card's menu button
- **THEN** the spoiler is revealed, and only the menu button opens the actions sheet

#### Scenario: Open in book on a phone
- **WHEN** a reader on a coarse pointer opens a highlight's menu
- **THEN** the card shows no "Open in book" link of its own, and the sheet's first action is "Open in book"

#### Scenario: A clubmate's note
- **WHEN** the reader opens the actions of another reader's note
- **THEN** there is no recolour and no delete

### Requirement: Quote card and Copy need text
Quote card SHALL turn the highlight to its share face, from which "Save image…" opens the quote card editor, as today. When a highlight has no saved text, Quote card and Copy SHALL be shown disabled. Binds: web.

#### Scenario: No saved text
- **WHEN** a highlight has no saved text
- **THEN** Quote card and Copy are disabled

### Requirement: Delete waits for the server
Delete SHALL ask "Delete this passage?" first. It SHALL remove the highlight only once the server confirms, SHALL keep it and say so when the delete fails, and SHALL ignore Escape while the request is in flight. Binds: web, Android.

#### Scenario: Delete fails
- **WHEN** the server rejects a delete
- **THEN** the highlight stays listed and the dialog shows the error

### Requirement: The tab stays quiet without clubs or sharing
A reader who belongs to no club, has shared no highlight in the book, and can see no shared note on it, unlocked or locked, SHALL see no audience tag, avatar, shared note, locked count or "who can see it" control. Binds: web.

#### Scenario: Reading alone
- **WHEN** a reader with no club opens a book with no shared notes
- **THEN** their highlights show with no audience tag, the map shows no avatar, and there is no locked count

### Requirement: Your highlights show who can see them
Outside the quiet state, each own highlight SHALL show its audience (only me, a club's name, or everyone), and its menu SHALL offer to change it. The tag SHALL update as soon as a change is saved. Binds: web.

#### Scenario: Sharing one highlight
- **WHEN** a member of Ash & Ink changes a highlight from only me to Ash & Ink
- **THEN** its tag reads "Ash & Ink" once the change is saved

### Requirement: Unlocked notes from other readers appear with yours
Another reader's unlocked note SHALL appear in its chapter in the By chapter view and in search results, naming its author and marked "via assistant" when the assistant wrote it. The map SHALL mark its chapter with the author's avatar. These notes SHALL not count toward chapter counts or the open-chapter threshold, and the All view SHALL list only the reader's own highlights. Binds: web.

#### Scenario: A clubmate's note in an open chapter
- **WHEN** the reader opens chapter 28 and has unlocked Jordan's note in it
- **THEN** Jordan's note shows in chapter 28 with Jordan's name, Jordan's avatar marks chapter 28, and chapter 28's count is unchanged

### Requirement: Several clubmates on one chapter stack
When unlocked notes from more than one other reader fall in a chapter, the map SHALL show their avatars overlapping, at most three, then "+N" for the rest. The chapter's mark SHALL be named for the count, such as "Notes from 5 club members". Binds: web.

#### Scenario: Five clubmates in chapter 4
- **WHEN** the reader has unlocked notes from five clubmates in chapter 4
- **THEN** chapter 4 shows three overlapping avatars and "+2", announced as "Notes from 5 club members"

### Requirement: Notes still ahead show as one count
The tab SHALL show the locked-note count that the shared-notes read returns, as defined by the `shared-notes` capability's lock rule, exactly once: as one line with a lock icon after the last chapter, such as "13 club notes ahead". The map, on any width, SHALL show no locked count, and the tab SHALL show nothing else about those notes, not even how they unlock. Binds: web.

#### Scenario: Notes ahead of the reader
- **WHEN** the shared-notes read reports 13 locked notes
- **THEN** the chapter list ends with "13 club notes ahead" and the map shows no count

### Requirement: Shared notes show even with no highlights of your own
A reader with no highlights in the book SHALL still see other readers' unlocked notes and the locked count, beside the "No highlights yet" line. Binds: web.

#### Scenario: Nothing of your own
- **WHEN** a reader with no highlights has unlocked two club notes
- **THEN** the tab says they have no highlights yet and shows the two notes

### Requirement: Select mode ticks only what is shown
Select mode SHALL tick only the reader's own highlights that pass the current colour, search and select filters ("Not shared yet", "Has a note"). Changing a filter SHALL untick highlights it hides. A chapter's box, or its map column, SHALL tick that chapter's shown highlights and SHALL show when only some are ticked. The bar SHALL give the exact ticked count. Binds: web.

#### Scenario: Filter hides ticked highlights
- **WHEN** the reader ticks three highlights, then filters to rose and one of the three is amber
- **THEN** the amber one is unticked and the bar reads "2 selected"

#### Scenario: Ticking a chapter from the map
- **WHEN** the reader, in select mode with "Not shared yet" on, chooses chapter 4's column
- **THEN** every unshared highlight in chapter 4 is ticked, and chapter 4's box shows partly ticked if it has shared ones

### Requirement: Select mode hides what can't be selected
While selecting, other readers' notes and every card's own actions SHALL be hidden. Binds: web.

#### Scenario: Entering select mode
- **WHEN** the reader enters select mode in a chapter with a clubmate's note
- **THEN** the note is hidden and no card shows its actions

### Requirement: The select bar shares, recolours or deletes
The bar SHALL share every ticked highlight with one audience in one request. It SHALL recolour or delete them with one request per highlight. If some of those requests fail, the ones that succeeded SHALL take effect, the failed ones SHALL stay ticked, and the bar SHALL say how many failed. Binds: web.

#### Scenario: Seven shared with a club
- **WHEN** the reader ticks seven highlights and shares them with Ash & Ink
- **THEN** one request sets all seven to Ash & Ink

#### Scenario: One delete fails
- **WHEN** the reader deletes four ticked highlights and the server rejects one
- **THEN** three are removed, the fourth stays ticked, and the bar says one couldn't be deleted
