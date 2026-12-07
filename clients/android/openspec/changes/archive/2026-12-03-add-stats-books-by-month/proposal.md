# Proposal

## Why

The recap's Finished tile counts books in one range. Readers also want to see the rhythm of their year: which months they finished books in and how this month compares.

## What Changes

- General stats gain a "Books finished · trailing 12 months" card: one bar per month, oldest first, ending with the current month, with the count above each bar and the month's initial below.
- The current month is in the accent color, and the busiest month in a darker accent.
- The card shows the monthly average.

## Out of Scope

- Tapping a month.
- More than 12 months.

## Capabilities

### New Capabilities

- `stats-books-by-month`: the books-finished-by-month card in the Stats page's general stats.

### Modified Capabilities

None.

## Impact

- **App code:** `feature/stats/` (the card, its drawing and pure helpers), `data/stats/` (`books_per_month` from the overall summary, already read by `add-stats-in-progress`).
- **Server:** none.
