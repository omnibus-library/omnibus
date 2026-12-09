# Design

## Context

Paths are relative to `app/src/main/java/com/omnibus/omnibus/`. Builds on `define-stats-page-layout`.

- The overall summary's `finished_books` is `[{book_uuid, title, author?, finished_at, cover_url?, rating?}]`, newest first, capped at 100. `rating` is 0.5 to 5 or null.
- `ui/components/BookCover.kt` draws covers by book UUID. `feature/bookdetail/reviews/stars/StarRow.kt` draws a read-only row of stars with half steps. `BookDetailRoute(bookUuid)` opens a book.
- The web card (`frontend-js/src/pages/Stats/BooksNow.tsx`) is the reference, read at upstream commit `9c96ae4`. Its accent title is a mouse-hover effect, which has no touch equivalent.

## Goals / Non-Goals

**Goals:**
- The web card's rows, with Android navigation.

**Non-Goals:**
- iOS's range-scoped cover rail. This card is all-time, as on the web.

## Decisions

### All-time list from the overall summary

The overall summary is already loaded, so the card takes the first four of `finished_books`. Rejected: the range summary, which would empty the card in a quiet week.

### Reuse `StarRow`

`StarRow` is moved from `feature/bookdetail/reviews/stars/` to `ui/components/` so stats can use it without depending on the book detail feature. It is drawn with the accent tint at a 10dp star size. Its semantics are cleared, and the row's content description carries the rating.

### Placeholders

While the overall summary loads, the card shows its label and four placeholder rows.

## Risks / Trade-offs

- [Moving `StarRow` touches book detail imports] → A mechanical move in the same PR, with book detail's tests as the check.
