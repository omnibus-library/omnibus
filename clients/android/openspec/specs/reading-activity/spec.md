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
When the chart is wider than the card, it MUST scroll sideways inside the card and MUST first appear scrolled to the newest day. When the chart is narrower than the card, it MUST sit at the card's leading edge and MUST NOT scroll. The month labels MUST scroll with the squares. The label and legend MUST NOT scroll sideways. Rotating the device or reloading MUST NOT move a chart the reader has scrolled.

#### Scenario: Narrow phone
- **WHEN** the page opens in a window too narrow for all 26 columns
- **THEN** today's column is fully visible at the card's trailing edge
- **AND** the reader can scroll back to the oldest column

#### Scenario: Wide window
- **WHEN** the card is wider than all 26 columns
- **THEN** the whole chart is visible from the card's leading edge
- **AND** the chart does not scroll sideways

### Requirement: No activity
When the chart is shown and no day in it has any reading or listening, the chart MUST show every square empty, and MUST show the text "No reading or listening in the last 26 weeks." below it. The text MUST NOT appear otherwise.

#### Scenario: Only older activity
- **WHEN** the reader's only reading was 200 days ago
- **THEN** the card shows an empty grid, the legend and "No reading or listening in the last 26 weeks."

#### Scenario: New reader
- **WHEN** a reader who has never read or listened opens the Stats tab
- **THEN** the chart isn't shown, because the page shows its new-reader state instead

### Requirement: Screen reader summary
A screen reader MUST read the chart as a single item, saying "Reading activity, last 26 weeks. N active days.", where N is the number of days in the chart with any reading or listening; with one such day it MUST say "1 active day". It MUST NOT stop on individual squares or on the legend.
The reason is that 182 separate squares can't be usefully stepped through.

#### Scenario: TalkBack
- **WHEN** a TalkBack user moves to a chart with 12 active days
- **THEN** TalkBack reads "Reading activity, last 26 weeks. 12 active days."
- **AND** the next swipe moves past the chart and its legend

### Requirement: Card in the grid
The chart, its month labels, its legend and the label "Reading Activity" (shown in capitals) MUST be shown together in one card, sized as a card in the general stats grid that `stats-page` defines. The label MUST sit in the card's top left corner, above the chart. The card MUST have its own surface with rounded corners, and MUST take its share of its row's width and its row's height. Only the squares and month labels scroll sideways, not the card.

#### Scenario: Chart in a card
- **WHEN** the chart is shown
- **THEN** the squares, the month labels, the legend and the label "READING ACTIVITY" are all inside one card
- **AND** the label is in the card's top left corner, above the chart

#### Scenario: Scrolling inside the card
- **WHEN** the reader scrolls the chart sideways
- **THEN** the squares and month labels move inside the card
- **AND** the card's edges, the label and the legend stay where they are

#### Scenario: Card beside another card
- **WHEN** the window has room for two cards in a row
- **THEN** the card is as wide as the card beside it, and as tall as the taller of the two

### Requirement: Scroll edge fades
Each side of the chart that has squares scrolled out of view MUST fade into the card's surface over about 28dp, covering the squares and month labels there. A side with nothing beyond it MUST NOT fade.
The reason is that a hard cut at the card's edge doesn't show that there is more to scroll to.

#### Scenario: Opened on today
- **WHEN** the chart first appears in a card too narrow for all 26 columns
- **THEN** the leading side fades, and the trailing side doesn't

#### Scenario: Scrolled partway
- **WHEN** the reader has scrolled the chart so that columns are hidden on both sides
- **THEN** both sides fade

#### Scenario: Chart fits
- **WHEN** the card is wider than all 26 columns
- **THEN** neither side fades

### Requirement: Square size
The squares MUST be at least 11dp wide and tall. When the card is taller than the chart needs at that size, because a taller card shares its row, the squares MUST grow until the label, month labels, chart and legend fill the card's height. The squares MUST stay square, and the gap between them MUST stay 3/11 of a square's width. The label, the month labels and the legend MUST keep their size. There is no largest size.

#### Scenario: Card alone in its row
- **WHEN** the card fills its own row on a phone
- **THEN** the squares are 11dp

#### Scenario: Taller card beside it
- **WHEN** the card shares a row with a card twice its natural height
- **THEN** the squares are larger, so the chart fills the card's height
- **AND** the month labels are still shown above the columns, at their usual size
- **AND** the legend is still shown below the chart
