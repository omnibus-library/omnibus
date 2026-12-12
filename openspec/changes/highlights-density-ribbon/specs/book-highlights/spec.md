# Spec Delta

## MODIFIED Requirements

### Requirement: The tab opens with a map of the whole book
The tab SHALL open with a ribbon across its full width that stands for the whole book, from start to end. The ribbon SHALL be cut into slices of equal width that do not depend on the chapters: each slice 3 points wide (px on the web, pt on iOS, dp on Android). Each slice holding highlights SHALL be drawn in the colour most of them share. It SHALL be stronger the more it holds, and the busiest slice SHALL be drawn at full strength. Chapter boundaries SHALL be ticks in a band under the slices. A highlight SHALL be drawn within its chapter's span. A highlight before the first entry SHALL count in the first chapter. A pin labelled "You · N%" SHALL sit at the reader's current position, and SHALL be absent when the position is unknown. Binds: web, iOS, Android.

#### Scenario: A book with 196 chapters
- **WHEN** a reader at 62% opens a book whose table of contents has 196 entries and which holds 91 highlights, on a 390-point-wide phone
- **THEN** the ribbon spans the tab's width in 3-point slices, the busiest slice is drawn at full strength, chapter ticks sit under it, and "You · 62%" marks 62%

#### Scenario: The same book on a desktop
- **WHEN** the same reader opens the book in a 1440-pixel-wide browser
- **THEN** the ribbon draws more slices, not wider chapters, and every highlight is drawn in its own chapter's span

#### Scenario: Position unknown
- **WHEN** the reader has no stored position in the book
- **THEN** the ribbon shows no pin

### Requirement: Entries that share a document still get a column
Table-of-contents entries that start in the same spine document SHALL split that document's span of the ribbon evenly, each with its own tick, and each SHALL be its own chapter in the loupe. Binds: web, iOS, Android.

#### Scenario: Two entries in one document
- **WHEN** chapters 3 and 4 both start in the same spine document
- **THEN** each takes half that document's span, with a tick at each start, and the loupe shows them as two chapters

### Requirement: The map follows the book's structure without a table of contents
An EPUB with no table of contents SHALL split the ribbon into equal sections, labelled "Section N" in the loupe. A PDF SHALL use its outline, else equal page ranges labelled like "Pages 1–25". A book with both an EPUB and a PDF SHALL use the EPUB's structure, and SHALL list PDF-anchored highlights in a separate "PDF pages" group that is off the ribbon. Binds: web, iOS, Android.

#### Scenario: EPUB without a table of contents
- **WHEN** an EPUB has no table of contents and 12 sections
- **THEN** the ribbon has 12 equal spans with ticks between them, and the loupe names them "Section 1" to "Section 12"

#### Scenario: PDF without an outline
- **WHEN** a 200-page PDF has no outline
- **THEN** the spans and groups are page ranges, such as "Pages 1–25"

#### Scenario: EPUB and PDF in one book
- **WHEN** a book has an EPUB and a PDF, with a highlight made in the PDF
- **THEN** the ribbon follows the EPUB, and the PDF highlight is listed under "PDF pages", not drawn on the ribbon

### Requirement: The map and the groups wait for the book's structure
The ribbon and the chapter groups SHALL show a loading state until the book's structure and the reader's position have loaded, and SHALL never draw provisional slices or ticks. If the structure fails to load, the tab SHALL list the highlights in book order without a ribbon and say the chapters couldn't load. Binds: web, iOS, Android.

#### Scenario: Structure still loading
- **WHEN** the highlights have loaded but the chapters have not
- **THEN** the ribbon area shows the loading state, not slices or ticks

#### Scenario: Structure fails
- **WHEN** the chapters request fails
- **THEN** the highlights are listed in book order with a note that the chapters couldn't load

### Requirement: The map jumps to a chapter
Pressing the ribbon SHALL open a loupe and pick the chapter under the press, and dragging SHALL move that pick. Releasing SHALL close the loupe, bring the picked chapter into view and open it in the By chapter view. In the All view, releasing SHALL switch the sort to book order and scroll to the chapter's first highlight. Releasing on a chapter with no highlights SHALL scroll to the nearest chapter with highlights. Cancelling the press, with Escape or by dragging off the ribbon vertically, SHALL jump nowhere. The ribbon SHALL behave this way with a mouse, a pen and a finger alike, at every width. Hovering SHALL show nothing. Binds: web, iOS, Android.

#### Scenario: Jumping to a closed chapter
- **WHEN** the reader presses the ribbon, drags until the loupe centres "Chapter 17 · 12 highlights", and releases while chapter 17 is closed
- **THEN** chapter 17 opens and scrolls into view

#### Scenario: Jumping from the All view
- **WHEN** the reader, in the All view sorted by newest, releases on chapter 9
- **THEN** the sort becomes book order and chapter 9's first highlight scrolls into view

#### Scenario: Phone
- **WHEN** the tab is 390 points wide and the reader drags a finger along the ribbon
- **THEN** the loupe follows the finger above the ribbon, and lifting it jumps to the centred chapter, with no "Jump to chapter" control on the tab

#### Scenario: Hover
- **WHEN** a mouse moves over the ribbon without pressing
- **THEN** no loupe, tooltip or highlight appears

#### Scenario: Cancelling
- **WHEN** the reader opens the loupe and presses Escape
- **THEN** the loupe closes and the list does not move

### Requirement: One tap filters by colour
The tab SHALL offer All and the five highlight colours as one-tap filters, each named for its colour to assistive technology. These filters SHALL be the only place colours are named: the ribbon SHALL have no colour legend. With a colour chosen, the rows and lists SHALL show only highlights of that colour, other readers' notes included. The ribbon SHALL draw only that colour's highlights in colour, and every other lit slice in grey. Binds: web, iOS, Android.

#### Scenario: Only rose
- **WHEN** the reader chooses rose
- **THEN** only rose highlights show in the list and in colour on the ribbon, the other lit slices turn grey, and choosing All restores every colour

### Requirement: Searching narrows the map and the rows
While a search is active, the ribbon SHALL tint the slices holding a match and grey every other lit slice, with no caption. The loupe SHALL give each chapter's match count. One line SHALL summarise the result, such as "14 matches in 7 chapters". Every chapter with a match SHALL be open and the others hidden. A search with no matches SHALL say so and offer to clear it. Binds: web, iOS, Android.

#### Scenario: Fourteen matches in seven chapters
- **WHEN** a search matches 14 highlights in 7 chapters
- **THEN** the slices holding those 14 are tinted and the rest are grey, the summary reads "14 matches in 7 chapters", and only those 7 chapters are listed, open

#### Scenario: Counts in the loupe
- **WHEN** the reader presses the ribbon during that search
- **THEN** the loupe shows each nearby chapter's match count, and the ribbon itself carries no numbers

#### Scenario: No matches
- **WHEN** a search matches nothing
- **THEN** the tab says no highlights match and offers to clear the search

### Requirement: Unlocked notes from other readers appear with yours
Another reader's unlocked note SHALL appear in its chapter in the By chapter view and in search results, naming its author and marked "via assistant" when the assistant wrote it. The loupe SHALL show the author's avatar on that chapter, and the ribbon SHALL not draw other readers' notes. These notes SHALL not count toward chapter counts or the open-chapter threshold, and the All view SHALL list only the reader's own highlights. Binds: web.

#### Scenario: A clubmate's note in an open chapter
- **WHEN** the reader opens chapter 28 and has unlocked Jordan's note in it
- **THEN** Jordan's note shows in chapter 28 with Jordan's name, the loupe shows Jordan's avatar on chapter 28, and chapter 28's count is unchanged

### Requirement: Several clubmates on one chapter stack
When unlocked notes from more than one other reader fall in a chapter, the loupe SHALL show their avatars overlapping on that chapter, at most three, then "+N". The chapter SHALL be named for the count, such as "Notes from 5 club members". Binds: web.

#### Scenario: Five clubmates in chapter 4
- **WHEN** the reader has unlocked notes from five clubmates in chapter 4 and the loupe shows chapter 4
- **THEN** chapter 4 shows three overlapping avatars and "+2", announced as "Notes from 5 club members"

### Requirement: Notes still ahead show as one count
The tab SHALL show the locked-note count that the shared-notes read returns, as defined by the `shared-notes` capability's lock rule, exactly once: as one line with a lock icon after the last chapter, such as "13 club notes ahead". The ribbon and the loupe, at any width, SHALL show no locked count and no mark for a locked note, and the tab SHALL show nothing else about those notes, not even how they unlock. Binds: web.

#### Scenario: Notes ahead of the reader
- **WHEN** the shared-notes read reports 13 locked notes
- **THEN** the chapter list ends with "13 club notes ahead", and neither the ribbon nor the loupe shows a count

### Requirement: Select mode ticks only what is shown
Select mode SHALL tick only the reader's own highlights that pass the current colour, search and select filters ("Not shared yet", "Has a note"). Changing a filter SHALL untick highlights it hides. A chapter's box SHALL tick that chapter's shown highlights and SHALL show when only some are ticked. In select mode, releasing on the ribbon SHALL scroll to the chapter without ticking anything. The bar SHALL give the exact ticked count. Binds: web.

#### Scenario: Filter hides ticked highlights
- **WHEN** the reader ticks three highlights, then filters to rose and one of the three is amber
- **THEN** the amber one is unticked and the bar reads "2 selected"

#### Scenario: Ticking a chapter after a jump
- **WHEN** the reader, in select mode with "Not shared yet" on, releases on chapter 4 and then ticks its box
- **THEN** the release only scrolls, and the box ticks every unshared highlight in chapter 4, showing partly ticked if it has shared ones

## REMOVED Requirements

### Requirement: The map draws dots or bars by count
**Reason**: The ribbon draws each slice's strength from its count at every size, so there is no dots-or-bars switch and no dot limit. Individual dots move into the loupe, which caps a chapter's column at eight and writes "+N" for the rest.
**Migration**: None for readers. The `DOT_LIMIT` rule and its tests are deleted in each client.

## ADDED Requirements

### Requirement: Few highlights stay visible on the ribbon
When fewer than twelve slices are lit, each lit slice SHALL be drawn at least 5 points wide, kept clear of the ribbon's rounded ends, with a dot under it in the tick band. A press within 24 points of a marked chapter SHALL pick that chapter. Binds: web, iOS, Android.

#### Scenario: First and last chapters only
- **WHEN** a book with 196 chapters has highlights only in chapter 1 and chapter 196
- **THEN** both are drawn as visible marks with a dot under each, neither is clipped by the ribbon's ends, and a press within 24 points of either picks it

#### Scenario: A busy book
- **WHEN** a book has highlights lighting 60 slices
- **THEN** slices are drawn at their natural width, with no dots in the tick band

### Requirement: The loupe shows the chapters near the press
The loupe SHALL open above the ribbon, inside the tab, with the picked chapter in its middle. It SHALL show 7 chapters where the tab is narrower than 600 points, and 9 where it is wider. Each chapter SHALL be a column of its own highlights as dots in their colours, at most eight, then "+N". The loupe SHALL name the picked chapter and its count, such as "Chapter 17 · 12 highlights", and its dots SHALL follow the colour filter and the search. Binds: web, iOS, Android.

#### Scenario: Narrow and wide
- **WHEN** the reader presses chapter 40 on a 390-point phone, then on a 1024-point tablet
- **THEN** the loupe shows chapters 37 to 43 on the phone, and 36 to 44 on the tablet

#### Scenario: A busy chapter
- **WHEN** the loupe shows a chapter with 23 highlights
- **THEN** its column draws eight dots and "+15"

#### Scenario: Near the start
- **WHEN** the reader presses chapter 2
- **THEN** the loupe stays inside the tab and still names chapter 2 as picked

### Requirement: The ribbon marks what's in view
While the list is in book order, the ribbon SHALL bracket the span of the chapters whose rows are on screen, and SHALL move the bracket as the list scrolls. In any other sort it SHALL show no bracket. Binds: web, iOS, Android.

#### Scenario: Scrolling through chapter 28
- **WHEN** the reader scrolls the By chapter view so chapters 28 and 29 fill the screen
- **THEN** the bracket spans chapters 28 and 29 on the ribbon

#### Scenario: Sorted by newest
- **WHEN** the All view is sorted by newest
- **THEN** the ribbon shows no bracket

### Requirement: The ribbon stays reachable while scrolling
Once the ribbon scrolls out of view, a compact strip of the same ribbon, with its pin and bracket, SHALL pin to the top of the list. Pressing it SHALL open the loupe and jump like the full ribbon. It SHALL go when the full ribbon is back in view. Binds: web, iOS, Android.

#### Scenario: Deep in a long chapter list
- **WHEN** the reader scrolls past the ribbon
- **THEN** a compact strip pins above the list, and pressing it opens the loupe below the strip

### Requirement: The ribbon works by keyboard
The ribbon SHALL be one focusable control, named for what it is, that announces the picked chapter and its count. With focus on it:
- Left and Right SHALL move the pick to the previous or next chapter with highlights.
- Page Up and Page Down SHALL move the pick by a tenth of the book.
- Home and End SHALL move the pick to the first or last chapter with highlights.
- Enter SHALL jump to the pick.
- Escape SHALL close the loupe.

Binds: web, iOS, Android.

#### Scenario: Keyboard
- **WHEN** a keyboard user focuses the ribbon, presses Right three times and then Enter
- **THEN** the loupe follows each pick, the third chapter with highlights after the first is announced, and Enter jumps to it

### Requirement: The ribbon works with a screen reader
A screen reader SHALL reach the ribbon's picks as an adjustable control that steps between chapters with highlights, and SHALL jump to the pick with its activate action. Binds: web, iOS, Android.

#### Scenario: VoiceOver
- **WHEN** a VoiceOver user swipes up on the ribbon
- **THEN** the next chapter with highlights and its count are read out, and a double tap jumps to it

### Requirement: Ribbon motion respects reduced-motion settings
The loupe SHALL open and close without animation, and the jump SHALL scroll without animation, when the reader prefers reduced motion. Binds: web, iOS, Android.

#### Scenario: Reduced motion
- **WHEN** a reader who prefers reduced motion releases on a chapter
- **THEN** the loupe disappears and the chapter is in place, without animation
