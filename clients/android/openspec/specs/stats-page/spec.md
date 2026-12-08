# stats-page Specification

## Purpose

Defines the Stats tab as a page: its title, the sections it is made of, and how it scrolls. What each section shows is defined by that section's own spec.

## Requirements

### Requirement: Stats page
The Stats tab MUST show a page titled "Stats", with its content below the title. The title MUST stay on screen in every state of the page. The page MUST scroll vertically when it is taller than the window. The page MUST show only the signed-in reader's own stats.

#### Scenario: Opening the tab
- **WHEN** the reader selects the Stats tab
- **THEN** the page shows the title "Stats"
- **AND** no "UNDER CONSTRUCTION" text or illustration is shown

#### Scenario: Short window
- **WHEN** the page is shown on a phone held sideways
- **THEN** the reader can scroll to reach all of the page's content

### Requirement: Sections
Below the title, the page MUST show three sections, in this order: the header, the time range recap, and general stats. The sections MUST have no headings of their own. The header MUST sit on the page background, with no card around it. A section with nothing to show MUST take no space.

#### Scenario: Section order
- **WHEN** the reader scrolls the page from top to bottom
- **THEN** they pass the header, then the time range recap, then the general stats

### Requirement: Card grid
The time range recap's tiles and cards MUST share one grid, and general stats' cards MUST form another. Items MUST fill a grid's rows in their order, at a minimum width of 160dp for a tile and 320dp for a card. Every row MUST fill the grid's width, sharing the space left over at minimum widths among its items in proportion to their minimum widths.
The reason is that one rule then lays out a phone, a tablet and a foldable, with no row left part empty.

#### Scenario: Narrow phone
- **WHEN** the page is shown in a window with room for one card but two tiles
- **THEN** each card fills its own row, and tiles sit two to a row

#### Scenario: Unfolded foldable
- **WHEN** the page is shown in a window with room for two cards
- **THEN** general stats' cards sit two to a row, each half the row's width

#### Scenario: Last row not full
- **WHEN** the items in a row would leave space after them at their minimum widths
- **THEN** they grow until they fill the row, with no space left after them

#### Scenario: Window narrower than a card
- **WHEN** the grid is narrower than a card's minimum width
- **THEN** each card takes a row of its own at the grid's width

#### Scenario: Tile beside a card
- **WHEN** a row of the recap holds one tile and one card
- **THEN** together they fill the row, the card twice as wide as the tile
- **AND** the tile is as tall as the card

### Requirement: Grid rows
Cards in a row MUST be as tall as the tallest of them. Grids MUST line up with the page title's leading edge, and the gap between cards MUST be the same across and down.

#### Scenario: Cards of different heights
- **WHEN** two cards share a row and one has more content
- **THEN** both cards are as tall as the taller of them

### Requirement: Card order
Cards MUST appear in the order their section lists them, skipping any that aren't shown:

| Section | Order |
|---|---|
| Time range recap | The range totals tiles, the reading clock, the time split, then the standouts |
| General stats | Reading activity, in progress, recently finished, then books by month |

#### Scenario: Recap order
- **WHEN** the recap shows a range with data for every card
- **THEN** it shows the range totals tiles, then the reading clock, then the time split, then the standouts

#### Scenario: A card is hidden
- **WHEN** a card in general stats is not shown
- **THEN** the next card in the order takes its place, with no gap

### Requirement: Time range recap
The time range recap MUST be one full-width band with its own surface, set apart from the page background. Along its top it MUST show four tabs, "Week", "Month", "Year" and "Lifetime" (shown in capitals), with the chosen tab marked. Below the tabs it MUST show the range label, and below that the cards for the chosen range, on a surface raised from the band's. The range MUST change only when the reader taps a tab. Swiping the band MUST NOT change it.

#### Scenario: Picking a range
- **WHEN** the reader taps "YEAR"
- **THEN** the "YEAR" tab is marked and the recap's cards show the year so far

#### Scenario: Swiping the recap
- **WHEN** the reader swipes sideways across the recap
- **THEN** the chosen range does not change

### Requirement: Range label
The range label MUST name the chosen range, counted to today:

| Range | Label |
|---|---|
| Week | "Week of {d} {Mon} {yyyy} · to date", where the week starts on Monday |
| Month | "{Month} {yyyy} · month to date" |
| Year | "{yyyy} · year to date" |
| Lifetime | "Everything you have tracked" |

Today MUST be the server's today for the reader's time zone. Before the first load of a range finishes, the label MUST use the device's today.

#### Scenario: Week label
- **WHEN** today is Wednesday 2 December 2026 and the reader picks "WEEK"
- **THEN** the label reads "Week of 30 Nov 2026 · to date"

#### Scenario: Month label
- **WHEN** today is 2 December 2026 and the range is Month
- **THEN** the label reads "December 2026 · month to date"

### Requirement: Chosen range
The recap MUST open on Month. The chosen range MUST be kept when the device rotates, and when the reader leaves the Stats tab and comes back. It MUST be Month again after the app is closed and reopened.

#### Scenario: Rotating
- **WHEN** the reader picks "YEAR" and rotates the device
- **THEN** the recap still shows Year

#### Scenario: Reopening the app
- **WHEN** the reader picks "YEAR", closes the app from the recent apps list, and opens the Stats tab again
- **THEN** the recap shows Month

### Requirement: Loading
While the page loads for the first time, it MUST show the header, the recap and general stats with every card drawn in its loaded layout: its labels shown, and a placeholder block in place of each figure, chart or list. When the reader picks a range whose data is not on screen, the recap's cards MUST show placeholders in the same way until that range's data arrives, while the header and general stats keep what they show. The page MUST NOT show a spinner in place of its content.

#### Scenario: First open
- **WHEN** the reader opens the Stats tab and the server hasn't answered yet
- **THEN** the page shows the title, the header, the recap's tabs and the cards, each with placeholders in place of its figures

#### Scenario: Switching range
- **WHEN** the recap shows Month and the reader taps "YEAR"
- **THEN** the recap's cards keep their labels and show placeholders until the year's data arrives
- **AND** the header and general stats don't change

### Requirement: Load failure with nothing to show
When the load of the reader's overall stats fails and there are no stats on screen, the page MUST show an error below the title, in place of the sections, with a "Try again" button that loads the whole page again. The heading and message MUST follow "Error text".

#### Scenario: Session expired
- **WHEN** the server rejects the session on first open
- **THEN** the page shows "Stats aren't loading", "Your session expired. Sign in again." and "Try again"

#### Scenario: Offline on first open
- **WHEN** the device is offline and the reader opens the Stats tab for the first time since the app started
- **THEN** the page shows "Can't reach your server", "Check your connection, then try again." and "Try again"

#### Scenario: Retry succeeds
- **WHEN** the server is reachable again and the reader taps "Try again"
- **THEN** the page shows its placeholders and then the stats

### Requirement: Error text
Each error on the page MUST use the heading and message for its cause:

| Cause | Heading | Message |
|---|---|---|
| Server can't be reached | "Can't reach your server" | "Check your connection, then try again." |
| Session rejected | "Stats aren't loading" | "Your session expired. Sign in again." |
| Any other failure | "Stats aren't loading" | "Your server couldn't load your stats. Try again in a moment." |

#### Scenario: Server error
- **WHEN** the server answers the first load with an error
- **THEN** the page shows "Stats aren't loading" and "Your server couldn't load your stats. Try again in a moment."

### Requirement: Range load failure
When the load of the chosen range fails and that range has nothing on screen, the recap MUST show an error below its tabs, in place of its cards, with a "Try again" button that loads that range again. The heading and message MUST follow "Error text". The tabs MUST stay usable, and the header and general stats MUST NOT change.

#### Scenario: A range fails
- **WHEN** the page is on screen, the device goes offline, and the reader taps "YEAR"
- **THEN** the recap shows "Can't reach your server" and "Try again" below its tabs
- **AND** the header and general stats stay as they were
- **AND** tapping "MONTH" shows the month again

### Requirement: Reloading
The page MUST load its stats again each time it comes on screen, including when the reader returns to the app, and when the reader pulls down to refresh. A reload MUST cover every section and the chosen range. A reload MUST keep the page's current stats on screen, without placeholders, until new data arrives. A reload that fails MUST leave what is on screen unchanged and show no error.

#### Scenario: Returning to the tab
- **WHEN** the reader reads a book and then returns to the Stats tab
- **THEN** the page reloads without showing placeholders

#### Scenario: Pull to refresh while offline
- **WHEN** stats are on screen, the device is offline and the reader pulls to refresh
- **THEN** the refresh indicator goes away and the page stays as it was

### Requirement: No saved stats
The app MUST NOT keep the reader's stats on the device once the app is closed. Stats loaded while the app runs MAY be kept in memory and shown again when the reader returns to the tab.
The reason is that stats are only useful when they are current.

#### Scenario: Offline after an earlier visit
- **WHEN** the reader has seen their stats, closes the app, goes offline, and opens the Stats tab
- **THEN** the page shows "Can't reach your server"

### Requirement: New reader
When the reader has never read, never listened and never finished a book, the page MUST show "No reading activity yet" with the message "Open a book or start an audiobook and your stats will begin to fill in." below the title, in place of the sections. It MUST NOT show this when the reader has any reading, listening or finished book on record, however old.

#### Scenario: Brand-new account
- **WHEN** a reader who has never opened a book opens the Stats tab
- **THEN** the page shows "No reading activity yet" and "Open a book or start an audiobook and your stats will begin to fill in."
- **AND** no header, recap or cards are shown

#### Scenario: Old activity only
- **WHEN** the reader's only reading was two years ago
- **THEN** the page shows its sections, not "No reading activity yet"

### Requirement: Formats
Figures on the page MUST use these formats, in English whatever the device's language:

| Kind | Format | Examples |
|---|---|---|
| Duration | Hours and minutes, spaced, whole minutes rounded down. A part that is zero is left out, except "0 m". | "42 m", "3 h", "3 h 20 m", "0 m" |
| Day | Day, three-letter month, year | "17 Nov 2026" |
| Whole number | Thousands separated by commas | "1,167" |

#### Scenario: Duration with no minutes
- **WHEN** a card shows a duration of exactly three hours
- **THEN** it reads "3 h"

### Requirement: Footer
Below general stats, the page MUST show "Stats are accurate to the last ~60 seconds." centred. The footer MUST NOT be shown with an error or with the new-reader state.
The reason is that the server caches each reader's stats for 60 seconds, so a book finished a moment ago can be missing.

#### Scenario: Bottom of the page
- **WHEN** the reader scrolls to the bottom of the page
- **THEN** the last thing shown is "Stats are accurate to the last ~60 seconds."

### Requirement: Recap band edges
The recap band MUST reach both sides of the window, with square corners and no border at its sides. A hairline MUST run along its top and its bottom. Its contents MUST sit within the page gutter, so its cards line up with the general stats cards.
The reason is that a card's rounded corners and side borders look cut off where they meet the screen edge.

#### Scenario: Phone
- **WHEN** the recap is on screen on a phone
- **THEN** its surface reaches both sides of the window, and its cards start and end at the page gutter

#### Scenario: Unfolded foldable
- **WHEN** the recap is on screen in a window with room for two cards
- **THEN** its surface still reaches both sides of the window, and its cards start and end in line with the general stats cards

### Requirement: Row balance
A grid MUST use the fewest rows that hold its items, in order, at their minimum widths. Of the ways to split the items into that many rows, it MUST use the one that leaves the most even leftover space across its rows. When two splits are equally even, it MUST use the one with fuller rows first.
The reason is that a short last row under full ones leaves a few items far wider than the rest.

#### Scenario: Recap at 600dp
- **WHEN** the recap shows all four totals, both cards and all eight standouts in a 600dp window
- **THEN** its rows hold: Finished, Pages read and Listening; How you rated and the reading clock; the time split and Longest book; three standouts; two standouts; two standouts

#### Scenario: Recap at 1200dp
- **WHEN** the recap shows all four totals, both cards and all eight standouts in a 1200dp window
- **THEN** its rows hold: the four totals and the reading clock; the time split and the next three standouts; the last five standouts

#### Scenario: Card alone on the last row
- **WHEN** general stats shows three cards and two fit in a row
- **THEN** the first two cards share a row, and the third fills the next row on its own

#### Scenario: Fewer cards than fit
- **WHEN** general stats shows three cards and three fit in a row
- **THEN** the three cards share one row, each a third of its width
