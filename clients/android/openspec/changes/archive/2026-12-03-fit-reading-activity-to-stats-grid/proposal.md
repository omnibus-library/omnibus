# Proposal

## Why

The reading activity card is the only card on the Stats page today, so it sizes itself: as wide as its chart, no wider than the page. The page is getting a grid of cards (`define-stats-page-layout`), and a card that sizes itself would be the only one that doesn't follow the grid. When the chart scrolls, nothing shows that more of it is out of view.

## What Changes

- The card becomes a card-sized cell of the general stats grid. It takes its column's width and its row's height, instead of hugging the chart.
- When the card is taller than the chart, because a taller card shares the row, the squares grow to fill it. They stay square, at least 11dp, and the month labels and legend keep their size.
- When the chart is narrower than the card it sits at the leading edge.
- Edges with squares scrolled out of view fade into the card.

## Out of Scope

- The chart's days, shading, month labels, legend and screen reader summary. They don't change.
- Loading, errors, reloading and saved activity, which `define-stats-page-layout` moves to `stats-page` or removes.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `reading-activity`: "Fitting the window" changes, "Card" is replaced by "Card in the grid", and "Scroll edge fades" and "Square size" are added.

## Impact

- **App code:** `feature/stats/ui/ActivityChart.kt`.
- **Server:** none.
