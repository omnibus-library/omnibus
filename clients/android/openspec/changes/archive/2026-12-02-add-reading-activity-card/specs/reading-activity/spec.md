# Spec Delta

## ADDED Requirements

### Requirement: Card
The chart, its month labels and its legend MUST be shown together in one card below the "Activity" label. The card MUST have its own surface, set apart from the page background, with rounded corners. The "Activity" label MUST stay outside the card. The card MUST NOT scroll sideways; only the squares and month labels inside it do.

#### Scenario: Chart in a card
- **WHEN** the chart is shown
- **THEN** the squares, the month labels and the legend are all inside one card
- **AND** the label "ACTIVITY" is above the card, not inside it

#### Scenario: Scrolling inside the card
- **WHEN** the reader scrolls the chart sideways
- **THEN** the squares and month labels move inside the card
- **AND** the card's edges and the legend stay where they are

## MODIFIED Requirements

### Requirement: Legend
Below the chart, inside the card, the page MUST show a legend: the word "Less", five squares running from the empty shade to solid accent, and the word "More".

#### Scenario: Legend
- **WHEN** the chart is shown
- **THEN** the legend appears below it, inside the card, aligned to the card's trailing edge

### Requirement: Fitting the window
When the chart is wider than the card, it MUST scroll sideways inside the card and MUST first appear scrolled to the newest day. The month labels MUST scroll with the squares. The title, section label, card and legend MUST NOT scroll sideways. Rotating the device or reloading MUST NOT move a chart the reader has scrolled.

#### Scenario: Narrow phone
- **WHEN** the page opens on a window too narrow for all 26 columns
- **THEN** today's column is fully visible
- **AND** the reader can scroll back to the oldest column

#### Scenario: Wide window
- **WHEN** the window is wide enough for all 26 columns
- **THEN** the whole chart is visible inside the card, and the card is aligned with the section label
- **AND** the chart does not scroll sideways
