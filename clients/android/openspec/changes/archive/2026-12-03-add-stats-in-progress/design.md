# Design

## Context

Paths are relative to `app/src/main/java/com/omnibus/omnibus/`. Builds on `define-stats-page-layout`.

- `GET /api/progress/recent?limit=<n>` returns resume points, most recent first. `data/library/DefaultLibraryRepository.getRecentProgressFlow()` already calls it with a fixed `RECENT_LIMIT` and maps each to a `ResumePoint`: the book (title, creators, cover) and a `ProgressRecord` with `progressPercent`, `resolved` (`chapterOrdinal`, `chaptersTotal`, `confidence`), plus `audioPart` and `audioPartCount`.
- The overall summary's `books_per_month` is `[{month: "YYYY-MM", books}]` for the last 12 months, ending with the current one.
- `ui/components/BookCover.kt` draws covers. `feature/bookdetail/BookDetailDestination.kt` and `BookDetailRoute(bookUuid)` open a book.
- The web card (`frontend-js/src/pages/Stats/BooksNow.tsx`, `readingNow.ts`) is the reference, read at upstream commit `9c96ae4`.

## Goals / Non-Goals

**Goals:**
- The web card's rows, readouts and pace, with Android navigation.

**Non-Goals:**
- iOS's time-left readout for audiobooks.

## Decisions

### Reuse the recent progress request

`getRecentProgressFlow` gains a `limit` parameter, defaulting to today's value so its current callers don't change. The Stats view model asks for 4, shows 3, and uses the fourth only to decide whether to show the "Showing the 3" note. The request runs alongside the two stats requests, and its result is held apart from them, so a failure only hides this card.

### Readout

`feature/stats/InProgress.kt` picks the readout: `progressPercent` (rounded to a whole percent), else the resolved chapter when `confidence == High` and both numbers are known, else the audio part when the count is over 1. The first author is the first creator with an author role.

### Pace

The same file computes the pace from `books_per_month` entries whose year matches the as-of day's, and the year fraction as day of year over days in the year, using the `GregorianCalendar` approach of `feature/stats/ActivityGrid.kt`. It returns nothing under 0.15 or with no books, and plural copy fixes the web's "1 books".

### Placeholders

While the open books load, the card shows its label and three placeholder rows.

## Risks / Trade-offs

- [An extra request per reload] → Accepted. It is small, and Home already makes it.
