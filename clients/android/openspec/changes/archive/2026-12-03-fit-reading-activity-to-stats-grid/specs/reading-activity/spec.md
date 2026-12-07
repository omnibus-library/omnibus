# Spec Delta

## MODIFIED Requirements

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

## REMOVED Requirements

### Requirement: Card
**Reason**: The card no longer sizes itself to the chart. It is a card in the page's grid, so its width and height come from the grid.
**Migration**: See "Card in the grid" in this spec. The label, the surface and what scrolls inside the card are unchanged.

## ADDED Requirements

### Requirement: Card in the grid
The chart, its month labels, its legend and the label "Reading Activity" (shown in capitals) MUST be shown together in one card, sized as a card in the general stats grid that `stats-page` defines. The label MUST sit in the card's top left corner, above the chart. The card MUST have its own surface with rounded corners, and MUST take its grid column's width and its row's height. Only the squares and month labels scroll sideways, not the card.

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
