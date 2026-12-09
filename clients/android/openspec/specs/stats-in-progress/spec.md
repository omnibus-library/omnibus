# stats-in-progress Specification

## Purpose

Shows the signed-in reader, in the Stats page's general stats, the books they have open and how far through each they are, with how many books they are on pace to finish this year.

## Requirements

### Requirement: In progress card
General stats MUST show a card labelled "In progress" (shown in capitals) listing the reader's open books, most recently opened first, up to three. Each row MUST show the book's cover, its title, its first author, a progress bar and a readout. When the reader has more than three open books, the card MUST show "Showing the 3 most recently opened." below the rows. The card MUST NOT change with the recap's range.

#### Scenario: Two open books
- **WHEN** the reader has Catching Fire and The Way of Kings open
- **THEN** the card shows a row for each, the most recently opened first

#### Scenario: Many open books
- **WHEN** the reader has five open books
- **THEN** the card shows the three most recently opened and "Showing the 3 most recently opened."

### Requirement: Progress readout
Each row's readout MUST be the reader's progress as "{n}%" when known. Otherwise it MUST be "Ch {n} of {m}" when the chapter is known with confidence, or else "Pt {n} of {m}" for an audiobook in parts. Otherwise it MUST be empty. The bar MUST fill to the percent, or stay empty when the percent isn't known.

#### Scenario: Percent known
- **WHEN** the reader is 31% through Catching Fire
- **THEN** the row reads "31%" with the bar a little under a third full

#### Scenario: Only the chapter known
- **WHEN** the server knows the reader is in chapter 4 of 30 but not the percent
- **THEN** the row reads "Ch 4 of 30" with an empty bar

### Requirement: Opening a book
Tapping a row MUST open that book's details.

#### Scenario: Tap a row
- **WHEN** the reader taps the Catching Fire row
- **THEN** the Catching Fire book details open

### Requirement: Nothing open
When the reader has no open books, the card MUST show "Nothing open right now." in place of the rows.

#### Scenario: No open books
- **WHEN** the reader has finished or never started every book
- **THEN** the card shows "Nothing open right now."

### Requirement: Year pace
Below the rows, the card MUST show "At this pace you finish the year on" with "{n} books", or "1 book", in the accent color, where n is the books finished this year divided by the fraction of the year gone, rounded to the nearest whole number. It MUST NOT be shown before 15% of the year has gone, or when the reader has finished no books this year.
The reason for the 15% floor is that a projection from a few weeks swings wildly.

#### Scenario: Pace
- **WHEN** today is 2 December 2026, 336 of 365 days in, and the reader has finished 18 books this year
- **THEN** the footer reads "At this pace you finish the year on 20 books"

#### Scenario: Early in the year
- **WHEN** today is 10 January and the reader has finished 2 books this year
- **THEN** no pace is shown

### Requirement: Load failure
The open books MUST load separately from the rest of the page. When they fail to load and there are none on screen, the card MUST NOT be shown, and the rest of the page MUST be unaffected. A failed reload MUST leave the card as it was.
The reason is that "Nothing open right now." would be wrong when the app simply couldn't ask.

#### Scenario: Open books fail
- **WHEN** the overall stats load but the open books fail to load on first open
- **THEN** general stats show every other card, with no In progress card and no error

### Requirement: Screen reader
A screen reader MUST read each row as one item: its title, author and readout, such as "Catching Fire, Suzanne Collins, 31%", with an action to open the book.

#### Scenario: TalkBack
- **WHEN** a TalkBack user moves to the Catching Fire row
- **THEN** TalkBack reads "Catching Fire, Suzanne Collins, 31%" and a double tap opens the book
