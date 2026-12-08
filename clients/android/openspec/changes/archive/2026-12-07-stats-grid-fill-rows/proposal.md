# Proposal

## Why

The Stats grids give every item one column's width and leave the rest of a row empty when it isn't full. On wider windows that looks unfinished. Four range totals at three columns leave a lone tile beside two empty columns. On a tablet the two recap cards sit in a three-column grid with a column's gap after them, and the standouts end with a row of two under a row of six. Each run of tiles or cards also starts its own grid, so a tile can never sit beside a card to fill a row.

## What Changes

- The time range recap becomes one grid. Its range totals, reading clock, time split and standouts share rows, in that order. General stats stays one grid of cards.
- Items fill rows in order at their minimum widths: 160dp for a tile, 320dp for a card. They are never reordered.
- Every row fills the grid's width. The space left over at minimum widths is shared in proportion to minimum width, so items in a row can differ in width. A card stays twice as wide as a tile beside it, and tiles in a row of tiles stay equal.
- Rows are balanced. A grid uses the fewest rows its items need, and among the splits into that many rows it uses the one that leaves the most even leftover space.
- Items in a row stay as tall as the tallest, so a tile beside a card stretches to the card's height.
- An item can sit alone on the last row and span it, such as the last of three general stats cards at two to a row.
- Items have no maximum width.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `stats-page`: "Card grid" puts the recap's tiles and cards in one grid, and rows fill the width in proportion to minimum width, in place of equal columns with the space after a short row left empty. A new "Row balance" requirement sets how items split into rows.
- `reading-activity`: "Card in the grid" sizes the card to its share of its row rather than to a grid column.

## Impact

- **App code:** `feature/stats/ui/StatsGrid.kt` gets a new layout. `RangeRecap.kt`, `RangeTotalsTiles.kt` and `StandoutTiles.kt` change so the recap emits its tiles and cards into one grid. `StatsScreen.kt` (general stats) keeps its call.
- **Tests:** `StatsGridColumnsTest` (JVM) becomes a test of the row split. `StatsGridTest` and `StatsScreenTest` (instrumented) cover the new rows. Screenshot references change where the recap packs differently.
- **Phones:** at 360 and 411dp the rows are the same as today.
- **Performance:** the rows are worked out from item types alone, at most 14 items, and only when the width changes. Each item is measured once.
- **Server:** none.
