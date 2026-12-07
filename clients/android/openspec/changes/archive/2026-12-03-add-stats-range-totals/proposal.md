# Proposal

## Why

The time range recap needs its headline numbers: how much the reader finished, read, listened and how they rated books in the chosen range, and whether that is up or down on the range before. Without them the recap has no cards.

## What Changes

- The recap starts with four tiles: Finished, Pages read, Listening and How you rated.
- Each tile has a badge comparing the range so far with the same stretch of the previous range ("+18", "−12%", "flat", "new"), and a bar showing the same comparison.
- In Lifetime the badges and bars are dropped, and the tiles keep their height.
- The tiles aren't tappable.

## Out of Scope

- A sheet with trends and detail behind each tile.
- Days active and books open tiles.

## Capabilities

### New Capabilities

- `stats-range-totals`: the four range totals tiles in the time range recap.

### Modified Capabilities

None.

## Impact

- **App code:** `feature/stats/` (tiles and their pure formatting), `data/stats/` (totals and the comparison fields read from the range summary).
- **Server:** none. Reads the range `GET /api/stats` answer the page loads.
