# Spec Delta

## MODIFIED Requirements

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
