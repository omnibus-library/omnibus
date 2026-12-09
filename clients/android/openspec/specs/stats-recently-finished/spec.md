# stats-recently-finished Specification

## Purpose

Shows the signed-in reader, in the Stats page's general stats, the last books they finished and how they rated them.

## Requirements

### Requirement: Recently finished card
General stats MUST show a card labelled "Recently finished" (shown in capitals) listing the four books the reader finished most recently, newest first, from all time. Each row MUST show the book's cover, its title, its author and its rating. Every title MUST be in the same color. The card MUST NOT change with the recap's range.

#### Scenario: Last four books
- **WHEN** the reader has finished ten books
- **THEN** the card shows the four finished most recently, newest at the top

#### Scenario: Changing the recap's range
- **WHEN** the reader picks "WEEK" in the recap and finished nothing this week
- **THEN** the card still shows the four books finished most recently

### Requirement: Rating
Each row MUST show the reader's rating as five stars at its trailing edge, filled to the rating in half-star steps, with the filled stars in the accent color. A book the reader hasn't rated MUST show "–" instead.

#### Scenario: Half stars
- **WHEN** the reader rated a book 1.5 stars
- **THEN** its row shows one full star, one half star and three empty stars

#### Scenario: Not rated
- **WHEN** the reader didn't rate Reaper
- **THEN** its row shows "–"

### Requirement: Opening a book
Tapping a row MUST open that book's details.

#### Scenario: Tap a row
- **WHEN** the reader taps the Morning Star row
- **THEN** the Morning Star book details open

### Requirement: Nothing finished
When the reader has never finished a book, the card MUST show "Nothing finished yet." in place of the rows.

#### Scenario: No finished books
- **WHEN** the reader has read but never finished a book
- **THEN** the card shows "Nothing finished yet."

### Requirement: Screen reader
A screen reader MUST read each row as one item: its title, author and rating, such as "The Hunger Games, Suzanne Collins, rated 4 out of 5", or "not rated", with an action to open the book. It MUST NOT stop on individual stars.

#### Scenario: TalkBack
- **WHEN** a TalkBack user moves to a row for a book rated 4.5
- **THEN** TalkBack reads its title, author and "rated 4.5 out of 5"
