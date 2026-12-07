# Proposal

## Why

The Stats page has no header. The first thing a reader should see is whether they are keeping a habit going: their current run of reading days, how it compares with their best, and the shape of their recent days. The web client opens its Stats page this way.

## What Changes

- A header at the top of the page shows the current run ("You are on a run", "1 day."), the longest run on record, and a spark of daily reading time.
- The spark shows as many whole weeks as fit the window, with bars at least 8dp wide, and highlights the current run.
- Beside the run, the header shows how many books the reader has finished this year ("2026 so far", "18 books").
- The header always shows all-time stats, whatever range the recap shows.

## Out of Scope

- Reading goals: the year goal ring, daily page and minute goals, and setting goals.
- Tapping the header or the spark.

## Capabilities

### New Capabilities

- `stats-streak`: the Stats page header: the current and longest run, the spark, and the year's finished books.

### Modified Capabilities

None.

## Impact

- **App code:** `feature/stats/` (a header composable and its pure helpers), `data/stats/` (three more fields read from the overall summary).
- **Server:** none. Reads the all-time `GET /api/stats` answer the page already loads.
