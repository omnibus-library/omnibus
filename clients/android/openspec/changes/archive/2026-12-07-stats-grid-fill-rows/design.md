# Design

## Context

Paths are relative to `app/src/main/java/com/omnibus/omnibus/`.

- `feature/stats/ui/StatsGrid.kt`: `StatsGrid(minWidth, modifier, content: (itemModifier) -> Unit)` wraps a `FlowRow` in `BoxWithConstraints`. It works out equal columns with `statsGridColumns(width, minWidth, gap)`, gives every item `Modifier.width(cellWidth).fillMaxRowHeight()`, and caps rows at `maxItemsInEachRow = columns`. A grid takes one item width, so tiles and cards can't share one.
- `feature/stats/ui/RangeRecap.kt` → `RecapCards` stacks three grids in a `Column`:
  - `RangeTotalsTiles`, a tile grid of 4 tiles
  - a card grid holding `ReadingClockCard` and `TimeSplitCard`
  - `StandoutTiles`, a tile grid of 0 to 8 tiles, with the Fastest read note under the grid in its own `Column`
- `feature/stats/ui/StatsScreen.kt` → `GeneralStats` is one card grid of 3 or 4 cards.
- Tests:
  - `StatsGridColumnsTest` (JVM) covers `statsGridColumns`.
  - `StatsGridTest` (instrumented) covers items per row, a lone last item and equal heights.
  - `StandoutTilesTest`, `StatsScreenTest` (around line 670) and `StandoutsScreenshotTest` call `StandoutTiles` and `RangeTotalsTiles` on their own.

## Goals / Non-Goals

**Goals:**
- The recap's tiles and cards share one grid, and every row fills its width as the `stats-page` delta defines.
- The layout stays cheap: no subcomposition, one measure per item, and rows worked out only when the width or the items change.

**Non-Goals:**
- Reordering items to pack rows tighter. Order is fixed by "Card order".
- Widths based on content. Widths depend only on whether an item is a tile or a card, so nothing moves when the range changes or data replaces placeholders.
- A maximum item width, or top-aligning a tile beside a card. The user accepted tiles that stretch to the card's height.

## Mockups

These are mock renders, not the app. Each pair shows the same window today and with this change, dark theme. The phone and 600dp pairs leave out general stats, which hold one card per row there.

![Current vs mixed, balanced at 411 and 600dp](mockups/mixed-phone-600-dark.png)

![Current vs mixed, balanced at 840 and 1200dp](mockups/mixed-840-1200-dark.png)

Approved alongside the mockups above: the rejected alternative (greedy), against balanced rows, at 600dp in the light theme.

![Greedy vs balanced at 600dp](mockups/greedy-vs-balanced-600-light.png)

## Decisions

### Items declare their minimum width as parent data

`Modifier.statsGridItem(minWidth)` sets a `ParentDataModifier`. It is not called `statsCard`, because `Modifier.statsCard()` already means the card's surface. The grid reads it from each measurable before measuring, just as `weight` works in `Row`. `StatsGrid` loses its `minWidth` and `itemModifier` parameters and takes plain `content`. An item with no parent data counts as a tile.

**Alternatives:** passing a list of item kinds next to the content keeps two lists in step by hand. A sealed item model with `item(index)` changes every caller more and buys nothing.

### Row split as a pure function

`statsGridRows(minWidths: List<Int>, width: Int, gap: Int): List<Int>` returns each row's item count, in pixels so it matches the layout exactly. It sits beside the gap and minimum-width constants and gets JVM tests.

1. Greedy pass: fill each row in order while the minimum widths plus gaps fit. This gives the fewest rows, `r`. An item wider than the grid takes a row alone.
2. Balance: dynamic programming over `(row, last item)` picks the split into exactly `r` rows that minimises the sum of each row's squared leftover space. On equal cost it takes fuller rows first.

With n ≤ 14 items and r ≤ n rows, step 2 is at most n²·r ≈ 2,700 cheap steps, and in practice far fewer, since r is 2 to 6 off a phone. The grid remembers the result keyed on `(minWidths, width)`, so it runs only when the window width or the item list changes, not on recomposition or on data loading.

**Why balanced over greedy:** greedy leaves whatever is left on the last row, such as a single standout spanning 560dp at 600dp. The user approved balanced rows from the mockups. A Knuth–Plass-style split is the standard way to even out rows, and at this size it costs nothing measurable.

**Alternatives:** brute-forcing every split (2ⁿ⁻¹) is fast enough at n = 14 but grows badly and isn't needed. A cap of `base + 1` per row through `FlowRow.maxItemsInEachRow` can't express mixed widths at all.

### A custom `Layout` replaces `FlowRow`

1. It reads each measurable's minimum width from parent data, converts it to pixels and gets the row plan from `statsGridRows`.
2. For each row it computes `slack = width - Σmin - gap·(k-1)`. Each item gets `min + slack·min/Σmin`, in whole pixels, with the rounding pixels going to the first items so the row ends flush.
3. The row's height is the largest `maxIntrinsicHeight(itemWidth)` among its items. Each item is then measured once with exact width and height constraints. This keeps "Grid rows" (as tall as the tallest) and is how a tile beside a card stretches.
4. Rows are placed `GRID_GAP` apart. The grid reports the sum of its rows and gaps.

`BoxWithConstraints` and `LocalDensity` go: the layout's own constraints give the width.

### The recap emits into one grid

`RecapCards` becomes one `StatsGrid` whose content calls, in order:
- `RangeTotalsTiles(tiles)`, which now emits its four tiles with no grid of its own
- `ReadingClockCard` and `TimeSplitCard`, which are marked as cards
- `StandoutTiles(standouts)`, which emits its tiles with no grid of its own

A composable that emits several children with no wrapping layout places them straight into the parent `Layout`, so this costs no extra nodes. The Fastest read note moves out of `StandoutTiles` into its own composable, which `RecapCards` places under the grid. It still shows "below the last standout tile", as `stats-standouts` requires.

The tests and screenshot tests that call `RangeTotalsTiles` or `StandoutTiles` on their own wrap them in a `StatsGrid`.

### The activity chart and other cards

Cards already fill whatever exact size they are given (`reading-activity` "Square size" grows the squares to the card's height). A tile given a taller height keeps its content at the top and its bar at the bottom, as the mockups show.

## Risks / Trade-offs

- [An item reports an intrinsic height different from what it draws, such as the horizontally scrolled activity chart, so its row comes out too short or too tall] → `StatsGridTest`'s equal-heights test and the screenshot references catch it. `FlowRow`'s `fillMaxRowHeight` already depends on the same intrinsics today. If it fails, fall back to `SubcomposeLayout` for that grid, keeping the same row plan.
- [Tiles beside cards stretch to about twice their height, such as How you rated at 600dp] → Accepted by the user.
- [Item widths differ between rows, so edges don't line up vertically] → Accepted by the user.
- [Very wide items on tablets] → Accepted. No maximum width.
- [Dropping `minWidth` from `StatsGrid` and moving the standouts note touch code that other tests use] → Covered by the test updates in tasks.md.
