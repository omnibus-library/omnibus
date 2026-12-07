# Proposal

## Why

The totals count finished books, but don't name them. Readers want to see what they finished last and how they rated it, and to get back to those books.

## What Changes

- General stats gain a "Recently finished" card: the four books finished most recently, from all time, with cover, title, author and a half-star rating or "–".
- Tapping a row opens the book.

## Out of Scope

- A full list of finished books.
- Rating a book from the card.

## Capabilities

### New Capabilities

- `stats-recently-finished`: the Recently finished card in the Stats page's general stats.

### Modified Capabilities

None.

## Impact

- **App code:** `feature/stats/` (the card and navigation to book details), `data/stats/` (`finished_books` from the overall summary).
- **Server:** none.
