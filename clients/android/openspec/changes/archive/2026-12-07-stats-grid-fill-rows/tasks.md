# Tasks

## 1. PR 1: Stats grid rows fill the width, with the recap in one grid

- [x] 1.1 Add `statsGridRows(minWidths, width, gap)` to `StatsGrid.kt`, with KDoc, per design.md "Row split as a pure function". Replace `statsGridColumns` and its tests in `StatsGridColumnsTest` (rename it `StatsGridRowsTest`) with cases from the `stats-page` delta, in px at density 1 with 12px gaps:
  - recap items at 560 → [3, 2, 2, 3, 2, 2]
  - recap items at 1160 → [5, 4, 5]
  - recap items at 371 → [2, 2, 1, 1, 2, 2, 2, 2]
  - 3 cards at 760 → [2, 1]; 3 cards at 1160 → [3]
  - one card at 300 → [1]; no items → []

  Add property checks: every item is placed once and in order; the row count equals the greedy count; every row with more than one item fits at minimum widths; and on a tie the fuller row comes first. Run `./gradlew test`.
- [x] 1.2 Add `Modifier.statsGridItem(minWidth)` parent data and replace the `FlowRow` in `StatsGrid` with a `Layout`, per design.md "Items declare their minimum width as parent data" and "A custom `Layout` replaces `FlowRow`". Remember the row plan keyed on the minimum widths and the width. Drop the `minWidth` and `itemModifier` parameters and update the KDoc. Verify with `./gradlew assembleDebug`.
- [x] 1.3 Move each caller to the new API:
  - `GeneralStats` marks its cards.
  - `RecapCards` becomes one grid: `RangeTotalsTiles` and `StandoutTiles` emit their tiles without a grid of their own, and the clock and split are marked as cards.
  - Move the Fastest read note out of `StandoutTiles` and place it under the recap grid.

  Verify with `./gradlew assembleDebug`, and check that `stats-standouts` "Note shown" still passes in `StandoutTilesTest`.
- [x] 1.4 Rewrite `StatsGridTest` (instrumented) for the `stats-page` "Card grid" and "Row balance" scenarios:
  - each row's first item starts at the grid's start and its last ends at the grid's end, within 1px
  - a tile beside a card is half the card's width and as tall as it
  - a card alone on the last row spans the grid
  - a grid narrower than a card gives each card a row at the grid's width
  - keep the equal-heights test

  Wrap the standalone `RangeTotalsTiles` and `StandoutTiles` in `StandoutTilesTest` and `StatsScreenTest` (around line 670) in a `StatsGrid`. Add a `StatsScreenTest` case for the recap rows at 600dp. Run `./gradlew connectedAndroidTest`.
- [x] 1.5 Check `reading-activity` "Card in the grid". `StatsScreenTest`'s card-beside-card and square-size tests should pass unchanged. Run `./gradlew connectedAndroidTest`.
- [x] 1.6 Screenshots:
  - Wrap the standalone tiles in `StandoutsScreenshotTest` in a `StatsGrid`.
  - Add the recap at 600dp to `RangeTotalsScreenshotTest` and the page at 1200dp to `StatsScreenshotTest`, each in light and dark.
  - Re-record with `./gradlew updateDebugScreenshotTestDefaultTestSuite`. Check that the 360 and 411dp references show no change and the 800dp ones change only where the delta says. Compare the new ones against `mockups/`.
  - Run `./gradlew testDebugScreenshotTestDefaultTestSuite`.
- [x] 1.7 Run `./gradlew test` and `./gradlew lint`, and check both pass.

## Workflow follow-up

- Before archiving, run openspec-verify-change, then `openspec show stats-grid-fill-rows --diff` against the current `stats-page` and `reading-activity` main specs.
- Archive this change in PR 1.
