# stats-standouts Specification

## Purpose

Shows the signed-in reader, at the end of the Stats page's time range recap, the records of the chosen range: its longest, shortest and fastest books, its biggest day and week, and what they read most.

## Requirements

### Requirement: Standout tiles
The recap MUST end with one tile per standout the range has, in the order below. Each tile MUST show its label (shown in capitals), a headline below it, and a detail below that. A headline MUST wrap to at most two lines and then end in "…". The tiles MUST NOT respond to taps. When the range has no standouts, none MUST be shown.

#### Scenario: Long title
- **WHEN** the Fastest read headline is "The Hunger Games" in a 160dp tile
- **THEN** the title wraps onto a second line instead of being cut off

#### Scenario: Nothing to show
- **WHEN** the reader hasn't read or listened this week and the recap shows Week
- **THEN** no standout tiles are shown

### Requirement: Book standouts
These standouts MUST show the book's title as the headline:

| Label | Book | Detail |
|---|---|---|
| "Longest book" | The range's book with the most pages | "{n} pages", or "1 page" |
| "Shortest book" | The range's book with the fewest pages | "{n} pages", or "1 page" |
| "Fastest read" | The book finished in the range in the fewest days | "in a day" or "in {n} days" |
| "Longest sitting" | The book of the range's longest sitting | The sitting's duration |

#### Scenario: Book standouts
- **WHEN** the range's longest book is Dune at 897 pages
- **THEN** the Longest book tile shows "Dune" and "897 pages"

### Requirement: Book standout rules
Shortest book MUST NOT be shown when it is the same book as Longest book or has the same number of pages. Fastest read MUST count days from the reader's first recorded session of the book to the day they finished it, and MUST only consider books with at least 30 minutes of recorded time. Longest sitting MUST only consider sittings of at least a minute.

#### Scenario: One book
- **WHEN** the reader read only one book in the range
- **THEN** Longest book is shown and Shortest book isn't

### Requirement: Time standouts
These standouts MUST show the range's time as the detail:

| Label | Headline | Detail |
|---|---|---|
| "Biggest day" | The day, such as "17 Nov 2026" | That day's time |
| "Busiest week" | "Week of {d} {Mon} {yyyy}", from its Monday | That week's time |
| "Most-read author" | The author's name | Time with their books |
| "Most-read subject" | The subject's name | Time with books on it |

#### Scenario: Busiest week
- **WHEN** the reader's busiest week of the range started on Monday 16 November 2026 with 5 hours 30 minutes
- **THEN** the tile shows "Week of 16 Nov 2026" and "5 h 30 m"

### Requirement: Time standout rules
Biggest day MUST only be shown when its time is at least a minute. Busiest week, Most-read author and Most-read subject MUST only be shown when their time is over 0. Busiest week MAY start before the range does.

#### Scenario: Week starting last month
- **WHEN** the recap shows Month for December, and the busiest week started on Monday 30 November
- **THEN** the tile shows "Week of 30 Nov 2026"

### Requirement: Lead standout
The first standout shown MUST stand out from the others: its surface MUST be tinted toward the accent color, its border MUST be in the accent color, and its label MUST be in the accent color.

#### Scenario: No longest book
- **WHEN** the range has no Longest book or Shortest book but has a Fastest read
- **THEN** the Fastest read tile is the one tinted toward the accent

### Requirement: Fastest read note
When Fastest read is shown, the recap MUST show below the standouts: "Fastest read counts days from your first tracked session, over books with at least 30 m of recorded time — reading done before tracking, or on a device that reports nothing, can only make a book look faster than it was."

#### Scenario: Note shown
- **WHEN** the standouts include Fastest read
- **THEN** the note is shown below the last standout tile

### Requirement: Screen reader
A screen reader MUST read each standout tile as one item: its label, its headline and its detail, such as "Longest book, Dune, 897 pages".

#### Scenario: TalkBack
- **WHEN** a TalkBack user moves to the Biggest day tile
- **THEN** TalkBack reads "Biggest day, 17 Nov 2026, 2 h 9 m"
