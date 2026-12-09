# Spec Delta

## MODIFIED Requirements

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

## ADDED Requirements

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
