# Proposal

## Why

The Stats page shows only the reading activity chart. It is about to gain a header with the reader's run, a recap of a chosen time range, and more general stats. Those need a page layout to sit in, a way to pick the range, and loading and error rules for the whole page rather than for one chart.

## What Changes

- The page is made of three sections, top to bottom: a header, a time range recap, and general stats.
- The time range recap is one container with Week, Month, Year and Lifetime tabs, a label naming the range, and the cards for that range. It opens on Month.
- Cards sit in an adaptive grid that fits as many cards in a row as it can at each card's minimum width. Tiles are at least 160dp wide and cards at least 320dp.
- Loading draws the page's cards with placeholder values instead of a spinner, on the first load and when the reader picks another range.
- Load failures are scoped. Only a failed load of the reader's overall stats with nothing on screen replaces the page with an error. A failed range load shows its error inside the recap.
- A reader with no reading, listening or finished books sees one "No reading activity yet" state instead of the sections.
- Stats are no longer saved on the device. **BREAKING** for `reading-activity`: the two "Saved activity" requirements are removed, so the chart is no longer shown offline.
- Loading, load failure and reloading move from `reading-activity` to `stats-page`, which now covers every section.
- The page ends with "Stats are accurate to the last ~60 seconds."
- Durations, dates and numbers on the page share one set of formats.

## Out of Scope

- What each card shows. Each card has its own spec: `stats-streak`, `stats-range-totals`, `stats-reading-clock`, `stats-time-split`, `stats-standouts`, `reading-activity`, `stats-in-progress`, `stats-recently-finished` and `stats-books-by-month`.
- Reading goals, and setting them.
- The library's stats (its size and what it is made of).
- Other readers' stats, and sharing stats with the household.
- Showing stats offline.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `stats-page`: gains the three sections, the card grid, the range tabs, page-wide loading, errors and reloading, the new-reader state, formats, and the footer.
- `reading-activity`: loses Loading, Load failure with nothing to show, Reloading and both Saved activity requirements. "No activity" no longer covers a reader who has never read.

## Impact

- **App code:** `feature/stats/` (screen, view model, a grid and skeleton for cards), `data/stats/` (the repository loses its saved activity and gains a range load).
- **Database:** the `reading_activity` table is dropped, which takes schema version 3 and a migration. `docs/engineering/local-storage.md` changes with it.
- **Server:** no change. The page reads `GET /api/stats` for all time and for the chosen range.
