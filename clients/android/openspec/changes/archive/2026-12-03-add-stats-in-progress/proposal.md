# Proposal

## Why

Stats are about what the reader has done, but the books they are in the middle of are what they will do next. Showing them on the Stats page, with progress and a year-end projection, connects the two and gives a way back into a book.

## What Changes

- General stats gain an "In progress" card: up to three open books with cover, title, author, a progress bar and a readout ("31%", "Ch 4 of 30", "Pt 2 of 5").
- Tapping a row opens the book.
- A footer projects the year: "At this pace you finish the year on 20 books", once 15% of the year has gone.
- The card loads on its own, and is hidden when it can't load, instead of claiming nothing is open.

## Out of Scope

- Resuming a book straight from the row.
- Time left for audiobooks.

## Capabilities

### New Capabilities

- `stats-in-progress`: the In progress card in the Stats page's general stats.

### Modified Capabilities

None.

## Impact

- **App code:** `feature/stats/` (the card, the pace helper, navigation to book details), `data/library/` (a limit for the recent progress request), `data/stats/` (`books_per_month` from the overall summary).
- **Server:** none.
