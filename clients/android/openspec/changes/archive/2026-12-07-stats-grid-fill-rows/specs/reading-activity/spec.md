# Spec Delta

## MODIFIED Requirements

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
