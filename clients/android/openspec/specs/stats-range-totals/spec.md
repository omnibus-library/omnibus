# stats-range-totals Specification

## Purpose

Shows the signed-in reader, at the top of the Stats page's time range recap, four totals for the chosen range, each compared with the same stretch of the range before.

## Requirements

### Requirement: Tiles
The recap MUST start with four tiles, in this order: "Finished", "Pages read", "Listening" and "How you rated". Each tile MUST show its value large with its unit after it, its label (shown in capitals) below, a comparison badge at the top right, and a bar along the bottom. The tiles MUST NOT respond to taps.

#### Scenario: Month
- **WHEN** the recap shows Month
- **THEN** the first four cards are the "FINISHED", "PAGES READ", "LISTENING" and "HOW YOU RATED" tiles

### Requirement: Finished
The Finished tile MUST show the number of books the reader finished in the range, with the unit "books", or "book" for one. Its value and its bar MUST use the accent color.

#### Scenario: Books finished
- **WHEN** the reader finished 18 books this year and the recap shows Year
- **THEN** the tile reads "18 books"

### Requirement: Pages read
The Pages read tile MUST show the estimated pages the reader read in the range, with the unit "pages", or "page" for one. When the server has no estimate, it MUST show "—" with no unit, unless every book in the range was an audiobook, in which case it MUST show "0 pages".

#### Scenario: Thousands
- **WHEN** the reader read an estimated 1,167 pages in the range
- **THEN** the tile reads "1,167 pages"

#### Scenario: Only audiobooks
- **WHEN** the reader only listened in the range
- **THEN** the tile reads "0 pages"

### Requirement: Listening
The Listening tile MUST show the time the reader listened in the range. Under an hour it MUST show whole minutes with the unit "min". From one hour and under ten it MUST show hours to one decimal, rounded down, with the unit "hours". From ten hours it MUST show whole hours, rounded down, with the unit "hours".

#### Scenario: Under an hour
- **WHEN** the reader listened for 42 minutes and 50 seconds
- **THEN** the tile reads "42 min"

#### Scenario: A few hours
- **WHEN** the reader listened for 3 hours 59 minutes
- **THEN** the tile reads "3.9 hours"

#### Scenario: Many hours
- **WHEN** the reader listened for 10 hours 40 minutes
- **THEN** the tile reads "10 hours"

### Requirement: How you rated
The How you rated tile MUST show the average of the star ratings the reader gave books finished in the range, to one decimal, rounded half up, with the unit "★ avg". When the reader rated none, it MUST show "—" with no unit.

#### Scenario: Average rating
- **WHEN** the books the reader rated in the range average 3.25 stars
- **THEN** the tile reads "3.3 ★ avg"

### Requirement: Comparison period
Each badge MUST compare the range so far with the same stretch of the range before it: the same number of days from the start of the previous week, month or year.

#### Scenario: Month to date
- **WHEN** today is 17 November and the recap shows Month
- **THEN** the badges compare 1–17 November with 1–17 October

### Requirement: Count badge
The Finished badge MUST show "+{n}" when the reader finished n more books than in the comparison period, "−{n}" (with a minus sign) when they finished n fewer, and "flat" when the counts are equal.

#### Scenario: More books
- **WHEN** the reader finished 18 books this year and none in the same stretch of last year
- **THEN** the Finished badge reads "+18"

### Requirement: Percent badge
The Pages read and Listening badges MUST show the change from the comparison period as "+{n}%" or "−{n}%", rounded to a whole percent. They MUST show "flat" when the change is under 0.5% either way. When the comparison period has none, they MUST show "new" if the range has some, and "flat" if it has none.

#### Scenario: Nothing to compare with
- **WHEN** the reader listened for 10 hours this year and not at all in the same stretch of last year
- **THEN** the Listening badge reads "new"

#### Scenario: Fewer pages
- **WHEN** the reader read 880 pages this month and 1,000 in the same stretch of last month
- **THEN** the Pages read badge reads "−12%"

### Requirement: Rating badge
The How you rated badge MUST show the change in average rating as "+{x}" or "−{x}", to one decimal. It MUST show "flat" when the change is under 0.05 either way, and "new" when the reader rated no books in the comparison period. It MUST show no badge when the reader rated no books in the range.

#### Scenario: First ratings
- **WHEN** the reader rated books this year but none in the same stretch of last year
- **THEN** the badge reads "new"

### Requirement: Badge color
A badge showing an increase or "new" MUST use the accent color. A decrease MUST use the secondary text color, and "flat" the tertiary text color.

#### Scenario: Decrease
- **WHEN** a badge reads "−12%"
- **THEN** it is in the secondary text color, not the accent

### Requirement: Bar fill
Each bar MUST fill in proportion to the range's value divided by the comparison period's, up to full. When the comparison period has none, the bar MUST be full if the range has some, and empty if not. The How you rated bar MUST instead fill in proportion to the average out of 5.

#### Scenario: Behind last period
- **WHEN** the reader read 880 pages this month and 1,000 in the same stretch of last month
- **THEN** the Pages read bar is 88% full

#### Scenario: Rating bar
- **WHEN** the average rating is 4.0
- **THEN** the How you rated bar is 80% full

### Requirement: Lifetime
When the recap shows Lifetime, the tiles MUST show no badges and no bars, and MUST keep the same height as in the other ranges.

#### Scenario: Switching to Lifetime
- **WHEN** the reader taps "LIFETIME"
- **THEN** the tiles show their values and labels only, and the cards below them don't move up

### Requirement: Screen reader
A screen reader MUST read each tile as one item: its label, then its value and unit, then its badge, such as "Finished, 18 books, +18".

#### Scenario: TalkBack
- **WHEN** a TalkBack user moves to the Listening tile showing "10 hours" and "new"
- **THEN** TalkBack reads "Listening, 10 hours, new" and the next swipe moves to the next tile
