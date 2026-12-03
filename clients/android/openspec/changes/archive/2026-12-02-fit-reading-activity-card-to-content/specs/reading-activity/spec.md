# Spec Delta

## MODIFIED Requirements

### Requirement: Card
The chart, its month labels and its legend MUST be shown together in one card below the "Activity" label. The card MUST have its own surface, set apart from the page background, with rounded corners. It MUST be only as wide as that content, and no wider than the page, with its leading edge lined up with the label's. The label MUST stay outside the card. The card MUST NOT scroll sideways; only the squares and month labels inside it do.

#### Scenario: Chart in a card
- **WHEN** the chart is shown
- **THEN** the squares, the month labels and the legend are all inside one card
- **AND** the label "ACTIVITY" is above the card, not inside it

#### Scenario: Scrolling inside the card
- **WHEN** the reader scrolls the chart sideways
- **THEN** the squares and month labels move inside the card
- **AND** the card's edges and the legend stay where they are

#### Scenario: Card hugs its content
- **WHEN** the window is wider than the chart and its legend
- **THEN** the card is only as wide as the chart and legend, with page background beside it

### Requirement: Legend
Below the chart, inside the card, the page MUST show a legend: the word "Less", five squares running from the empty shade to solid accent, and the word "More". The legend's trailing edge MUST line up with the trailing edge of the chart's visible area.

#### Scenario: Legend
- **WHEN** the whole chart is visible
- **THEN** the legend appears below the chart, and the end of the word "More" is directly below the right edge of the last column

#### Scenario: Legend on a narrow phone
- **WHEN** the chart is scrolled inside the card
- **THEN** the end of the word "More" is directly below the right edge of the visible area of the chart

### Requirement: Fitting the window
When the chart is wider than the card, it MUST scroll sideways inside the card and MUST first appear scrolled to the newest day. The month labels MUST scroll with the squares. The title, section label, card and legend MUST NOT scroll sideways. Rotating the device or reloading MUST NOT move a chart the reader has scrolled.

#### Scenario: Narrow phone
- **WHEN** the page opens on a window too narrow for all 26 columns
- **THEN** the card is as wide as the page allows, and today's column is fully visible
- **AND** the reader can scroll back to the oldest column

#### Scenario: Wide window
- **WHEN** the window is wide enough for all 26 columns
- **THEN** the whole chart is visible inside a card that is only as wide as the chart and its legend, with its leading edge lined up with the section label
- **AND** the chart does not scroll sideways
