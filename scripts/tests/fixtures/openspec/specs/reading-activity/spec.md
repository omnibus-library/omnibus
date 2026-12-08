# reading-activity Specification

## Purpose

Shows the signed-in reader, on the Stats tab, a calendar grid of how much they read and listened on each recent day.

## Requirements

### Requirement: Days shown
The chart MUST show one square for each of the 182 days ending today, in 26 columns of 7. Days MUST run oldest first, top to bottom and then left to right, so today is the bottom square of the last column. A day MUST start and end at midnight in the device's time zone.

#### Scenario: Today
- **WHEN** the reader reads today and then reloads the page
- **THEN** the bottom square of the last column is shaded

#### Scenario: Day outside the chart
- **WHEN** the reader's only activity is 200 days old
- **THEN** every square in the chart is empty

### Requirement: Day shading
A day with no reading or listening MUST have a faint neutral square. Any other day MUST use the accent color, growing more opaque with the time read and listened that day, measured against the reader's busiest day on record. The busiest day MUST count even when it is older than the chart, so a day's shade doesn't change when an older day leaves the chart.

#### Scenario: Reading and listening on one day
- **WHEN** one day has 30 minutes of reading, another has 15 minutes of reading and 15 of listening
- **THEN** both squares have the same shade

#### Scenario: Busiest day is older than the chart
- **WHEN** the busiest day on record is a 4-hour day from a year ago, and a day in the chart has 1 hour
- **THEN** that day is shaded a quarter of the way from the lightest accent shade to solid accent

#### Scenario: Very short activity
- **WHEN** a day has only one minute of reading and the busiest day has 4 hours
- **THEN** its square is still visibly accent colored and differs from an empty square

### Requirement: Month labels
The chart MUST show a three-letter English month name, such as "Mar", above each column whose top day is in a different month from the top day of the column before it. The first column MUST NOT have a label.

#### Scenario: Month starts in the middle of a column
- **WHEN** a month's first day is the fourth square of a column
- **THEN** the label for that month is above the next column
- **AND** each month is labelled at most once

### Requirement: Legend
Below the chart, inside the card, the page MUST show a legend: the word "Less", five squares running from the empty shade to solid accent, and the word "More". The legend's trailing edge MUST line up with the trailing edge of the chart's visible area.

#### Scenario: Legend
- **WHEN** the whole chart is visible
- **THEN** the legend appears below the chart, and the end of the word "More" is directly below the right edge of the last column

#### Scenario: Legend on a narrow phone
- **WHEN** the chart is scrolled inside the card
- **THEN** the end of the word "More" is directly below the right edge of the visible area of the chart

### Requirement: Fitting the window
When the chart is wider than the card, it MUST scroll sideways inside the card and MUST first appear scrolled to the newest day. The month labels MUST scroll with the squares. The title, card, label and legend MUST NOT scroll sideways. Rotating the device or reloading MUST NOT move a chart the reader has scrolled.

#### Scenario: Narrow phone
- **WHEN** the page opens on a window too narrow for all 26 columns
- **THEN** the card is as wide as the page allows, and today's column is fully visible
- **AND** the reader can scroll back to the oldest column

#### Scenario: Wide window
- **WHEN** the window is wide enough for all 26 columns
- **THEN** the whole chart is visible inside a card that is only as wide as the chart and its legend, with its leading edge lined up with the page title
- **AND** the chart does not scroll sideways

### Requirement: No activity
When no day in the chart has any reading or listening, the page MUST still show the chart with every square empty, and MUST show the text "No reading or listening in the last 26 weeks." below it. The text MUST NOT appear otherwise.

#### Scenario: New reader
- **WHEN** a reader who has never read or listened opens the Stats tab
- **THEN** the page shows an empty grid, the legend and "No reading or listening in the last 26 weeks."

### Requirement: Loading
While the first load is in progress and there is no chart to show, the page MUST show a spinner with the text "Loading" below the title.

#### Scenario: First open
- **WHEN** the reader opens the Stats tab, nothing has been loaded or saved, and the server hasn't answered yet
- **THEN** the page shows the title, a spinner and "Loading"

### Requirement: Load failure with nothing to show
When a load fails and there is no chart to show, the page MUST show an error below the title with a "Try again" button that loads again. The text MUST be:

| Cause | Heading | Message |
|---|---|---|
| Server can't be reached | "Can't reach your server" | "Check your connection, then try again." |
| Session rejected | "Stats aren't loading" | "Your session expired. Sign in again." |
| Any other failure | "Stats aren't loading" | "Your server couldn't load your stats. Try again in a moment." |

#### Scenario: Offline on first open
- **WHEN** the device is offline, no activity is saved and the reader opens the Stats tab
- **THEN** the page shows "Can't reach your server", "Check your connection, then try again." and "Try again"

#### Scenario: Retry succeeds
- **WHEN** the server is reachable again and the reader taps "Try again"
- **THEN** the page shows the loading state and then the chart

### Requirement: Reloading
The page MUST load the activity again each time it comes on screen, including when the reader returns to the app, and when the reader pulls down to refresh. A reload MUST keep the current chart on screen until new data arrives. A reload that fails MUST leave the chart unchanged and show no error.

#### Scenario: Returning to the tab
- **WHEN** the reader reads a book and then returns to the Stats tab
- **THEN** the chart reloads without being replaced by the loading state

#### Scenario: Pull to refresh while offline
- **WHEN** the chart is on screen, the device is offline and the reader pulls to refresh
- **THEN** the refresh indicator goes away and the chart stays as it was

### Requirement: Saved activity
The app MUST save on the device the activity it last loaded successfully for each library and username. When the reader opens the page, the chart saved for the library and username in use MUST appear without waiting for the server, and a successful load MUST replace it. A saved chart MUST end on the day it ended when it was loaded, because the app doesn't know what happened after that.

#### Scenario: Offline after an earlier visit
- **WHEN** the reader has seen the chart before, closes the app, goes offline, and opens the Stats tab
- **THEN** the saved chart is shown, with no error

#### Scenario: Server answers after the saved chart is shown
- **WHEN** the saved chart is on screen and the server returns newer activity
- **THEN** the chart updates to the newer activity

### Requirement: Saved activity belongs to one account
Saved activity MUST only be shown for the library and username it was loaded for. Loading activity for one library or username MUST NOT replace what is saved for another. Removing a library MUST delete all of its saved activity.
The reason is that activity is a reader's own, and the same username in two libraries isn't the same account.

#### Scenario: Another library
- **WHEN** the reader switches to a library whose activity has never been loaded, while offline
- **THEN** no other library's chart is shown, and the page shows "Can't reach your server"

#### Scenario: Each library keeps its own chart
- **WHEN** the reader has seen the chart in two libraries, and the activity can't be loaded in either
- **THEN** each library's Stats page shows the chart saved for that library

#### Scenario: Another account on the same server
- **WHEN** the reader removes a library, adds the same server with a different account, and the new account's activity can't be loaded
- **THEN** the first account's chart is not shown

### Requirement: Screen reader summary
A screen reader MUST read the chart as a single item, saying "Reading activity, last 26 weeks. N active days.", where N is the number of days in the chart with any reading or listening; with one such day it MUST say "1 active day". It MUST NOT stop on individual squares or on the legend.
The reason is that 182 separate squares can't be usefully stepped through.

#### Scenario: TalkBack
- **WHEN** a TalkBack user moves to a chart with 12 active days
- **THEN** TalkBack reads "Reading activity, last 26 weeks. 12 active days."
- **AND** the next swipe moves past the chart and its legend

### Requirement: Card
The chart, its month labels, its legend and the label "Reading Activity" (shown in capitals) MUST be shown together in one card. The label MUST sit in the card's top left corner, above the chart. The card MUST have its own surface, set apart from the page background, with rounded corners. It MUST be only as wide as its content, and no wider than the page, with its leading edge lined up with the page title's. The card MUST NOT scroll sideways; only the squares and month labels inside it do.

#### Scenario: Chart in a card
- **WHEN** the chart is shown
- **THEN** the squares, the month labels, the legend and the label "READING ACTIVITY" are all inside one card
- **AND** the label is in the card's top left corner, above the chart

#### Scenario: Scrolling inside the card
- **WHEN** the reader scrolls the chart sideways
- **THEN** the squares and month labels move inside the card
- **AND** the card's edges, the label and the legend stay where they are

#### Scenario: Card hugs its content
- **WHEN** the window is wider than the chart and its legend
- **THEN** the card is only as wide as the chart and legend, with page background beside it
