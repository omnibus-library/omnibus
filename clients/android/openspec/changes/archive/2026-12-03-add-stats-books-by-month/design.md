# Design

## Context

Paths are relative to `app/src/main/java/com/omnibus/omnibus/`. Builds on `define-stats-page-layout`.

- The overall summary's `books_per_month` is `[{month: "YYYY-MM", books}]`: 12 entries, oldest first, ending with the current month. The range never cuts it. `add-stats-in-progress` already reads it.
- The web chart (`frontend-js/src/pages/Stats/MonthlyChart.tsx`, `monthly.ts`) is the reference, read at upstream commit `9c96ae4`.

## Goals / Non-Goals

**Goals:**
- The web chart's columns, highlights and average.

**Non-Goals:**
- The web's narrow layout, which drops the counts. At 320dp a card has room for 12 counts.

## Decisions

### Pure helper, one canvas

`feature/stats/BooksByMonth.kt` turns the series into 12 columns: initial, count, height fraction and tone (current, peak or plain), the average, and the summary. The peak is the latest month with the highest count, when that count is over 0 and isn't the current month. Initials come from the month number, in English. The bars are one `Canvas`, 80dp tall with a 3dp stub, and the counts and initials are text above and below it.

### Missing months

If the server sends fewer than 12 entries, the helper fills the missing months with 0, ending at the as-of day's month, so the chart always has 12 columns.

### Placeholders

While the overall summary loads, the card shows its label, a placeholder in place of the average, and 12 stubs.

## Risks / Trade-offs

- [12 counts at 320dp are tight with three-digit counts] → Counts use the 8.5sp mono style. A reader finishing 100 books in a month is rare enough to accept.
