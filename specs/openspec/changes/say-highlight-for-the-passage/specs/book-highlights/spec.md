# Spec Delta

## RENAMED Requirements

- FROM: `### Requirement: Unlocked notes from other readers appear with yours`
- TO: `### Requirement: Unlocked highlights from other readers appear with yours`

- FROM: `### Requirement: Notes still ahead show as one count`
- TO: `### Requirement: Highlights still ahead show as one count`

- FROM: `### Requirement: Shared notes show even with no highlights of your own`
- TO: `### Requirement: Shared highlights show even with no highlights of your own`

## MODIFIED Requirements

### Requirement: One tap filters by colour
The tab SHALL offer All and the five highlight colours as one-tap filters, each named for its colour to assistive technology. These filters SHALL be the only place colours are named: the map SHALL have no colour legend. With a colour chosen, the map, rows and lists SHALL show only highlights of that colour, other readers' highlights included. Binds: web, iOS, Android.

#### Scenario: Only rose
- **WHEN** the reader chooses rose
- **THEN** only rose highlights show in the map and the list, and choosing All shows every highlight again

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
- **WHEN** the reader opens the actions of another reader's highlight
- **THEN** there is no recolour and no delete

### Requirement: The tab stays quiet without clubs or sharing
A reader who belongs to no club, has shared no highlight in the book, and can see no shared highlight on it, unlocked or locked, SHALL see no audience tag, avatar, shared highlight, locked count or "who can see it" control. Binds: web.

#### Scenario: Reading alone
- **WHEN** a reader with no club opens a book with no shared highlights
- **THEN** their highlights show with no audience tag, the map shows no avatar, and there is no locked count

### Requirement: Unlocked highlights from other readers appear with yours
Another reader's unlocked highlight SHALL appear in its chapter in the By chapter view and in search results, naming its author and marked "via assistant" when the assistant wrote its note. The map SHALL mark its chapter with the author's avatar. These highlights SHALL not count toward chapter counts or the open-chapter threshold, and the All view SHALL list only the reader's own highlights. Binds: web.

#### Scenario: A clubmate's note in an open chapter
- **WHEN** the reader opens chapter 28 and has unlocked Jordan's highlight in it
- **THEN** Jordan's highlight shows in chapter 28 with Jordan's name, Jordan's avatar marks chapter 28, and chapter 28's count is unchanged

### Requirement: Several clubmates on one chapter stack
When unlocked highlights from more than one other reader fall in a chapter, the map SHALL show their avatars overlapping, at most three, then "+N" for the rest. The chapter's mark SHALL be named for the count, such as "Highlights from 5 club members". Binds: web.

#### Scenario: Five clubmates in chapter 4
- **WHEN** the reader has unlocked highlights from five clubmates in chapter 4
- **THEN** chapter 4 shows three overlapping avatars and "+2", announced as "Highlights from 5 club members"

### Requirement: Highlights still ahead show as one count
The tab SHALL show the count of locked highlights, as defined by the `shared-notes` capability's lock rule, exactly once: as one line with a lock icon after the last chapter, such as "13 club highlights ahead". The map, on any width, SHALL show no locked count, and the tab SHALL show nothing else about those highlights, not even how they unlock. Binds: web.

#### Scenario: Notes ahead of the reader
- **WHEN** 13 highlights shared with the reader are still locked
- **THEN** the chapter list ends with "13 club highlights ahead" and the map shows no count

### Requirement: Shared highlights show even with no highlights of your own
A reader with no highlights in the book SHALL still see other readers' unlocked highlights and the locked count, beside the "No highlights yet" line. Binds: web.

#### Scenario: Nothing of your own
- **WHEN** a reader with no highlights has unlocked two club highlights
- **THEN** the tab says they have no highlights yet and shows the two club highlights

### Requirement: Select mode hides what can't be selected
While selecting, other readers' highlights and every card's own actions SHALL be hidden. Binds: web.

#### Scenario: Entering select mode
- **WHEN** the reader enters select mode in a chapter with a clubmate's highlight
- **THEN** the clubmate's highlight is hidden and no card shows its actions
